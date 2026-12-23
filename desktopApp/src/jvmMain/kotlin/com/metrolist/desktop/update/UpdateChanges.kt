package com.metrolist.desktop.update

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest
import java.util.zip.Inflater
import java.util.zip.InflaterInputStream

/** One file of the Windows archive and where its packed bytes are. */
@Serializable
internal data class PackedFile(
    val path: String,
    val size: Long,
    val sha256: String,
    val offset: Long,
    val packed: Long,
    val deflated: Boolean,
)

@Serializable
internal data class PackedFiles(
    val archive: String,
    val files: List<PackedFile>,
)

/**
 * Downloads only the changed files out of the Windows archive of a release. The list of files is a file of the release
 * itself, GitHub gives its checksum, and the list has the checksum of every file.
 */
internal class UpdateChanges(
    private val client: OkHttpClient,
    private val userAgent: String,
    private val onCall: (Call?) -> Unit,
) {
    suspend fun readList(
        list: GitHubDesktopAsset,
        archive: GitHubDesktopAsset,
    ): List<PackedFile> {
        val bytes = ByteArrayOutputStream()
        open(list.downloadUrl, null).use { copyVerifiedUpdate(it, bytes, list.size, parseGitHubSHA256(list.digest)) {} }
        val content = json.decodeFromString<PackedFiles>(bytes.toByteArray().decodeToString())
        check("sha256:${content.archive}" == archive.digest) { "The list belongs to another archive" }
        content.files.forEach {
            check(VibeBoxInstaller.isSafeEntry(it.path)) { "Unsafe path in the list: ${it.path}" }
            check(it.size >= 0 && it.packed >= 0 && it.offset >= 0 && it.offset + it.packed <= archive.size) { "Wrong place of ${it.path}" }
        }
        return content.files
    }

    /** Takes the files that did not change from [root]. Returns the others and their size. */
    suspend fun reuse(
        files: List<PackedFile>,
        root: Path,
        target: Path,
    ): Pair<List<PackedFile>, Long> {
        val same = files.parallelStream().filter { isSame(root.resolve(it.path), it) }.toList().toSet()
        for (file in same) {
            currentCoroutineContext().ensureActive()
            val copy = target.resolve(file.path)
            Files.createDirectories(copy.parent)
            try {
                Files.createLink(copy, root.resolve(file.path))
            } catch (_: UnsupportedOperationException) {
                Files.copy(root.resolve(file.path), copy)
            } catch (_: IOException) {
                Files.copy(root.resolve(file.path), copy)
            }
        }
        val missing = files.filterNot(same::contains)
        return missing to missing.sumOf { it.size }
    }

    suspend fun fetch(
        archive: GitHubDesktopAsset,
        files: List<PackedFile>,
        target: Path,
        onProgress: (Int) -> Unit,
    ) {
        val total = files.sumOf { it.packed }.coerceAtLeast(1)
        var done = 0L
        var shown = -1
        for (group in groupNeighbours(files)) {
            val start = group.first().offset
            open(archive.downloadUrl, start until group.last().let { it.offset + it.packed }).use { input ->
                var position = start
                for (file in group) {
                    input.skipNBytes(file.offset - position)
                    val part = Part(input, file.packed)
                    unpack(part, file, target.resolve(file.path)) {
                        val percent = ((done + file.packed - part.left) * 100 / total).toInt()
                        if (percent != shown) {
                            shown = percent
                            onProgress(percent)
                        }
                    }
                    input.skipNBytes(part.left)
                    done += file.packed
                    position = file.offset + file.packed
                }
            }
        }
    }

    private suspend fun unpack(
        part: InputStream,
        file: PackedFile,
        target: Path,
        onRead: () -> Unit,
    ) {
        Files.createDirectories(target.parent)
        val digest = MessageDigest.getInstance("SHA-256")
        val inflater = Inflater(true)
        try {
            val content = if (file.deflated) InflaterInputStream(part, inflater, BUFFER) else part
            var size = 0L
            Files.newOutputStream(target).use { output ->
                val buffer = ByteArray(BUFFER)
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val count = content.read(buffer)
                    if (count < 0) break
                    size += count
                    check(size <= file.size) { "${file.path} is too large" }
                    output.write(buffer, 0, count)
                    digest.update(buffer, 0, count)
                    onRead()
                }
            }
            check(size == file.size && digest.digest().toHexString() == file.sha256) { "${file.path} is damaged" }
        } finally {
            inflater.end()
        }
    }

    private suspend fun open(
        url: String,
        range: LongRange?,
    ): InputStream {
        val request = Request.Builder().url(url).header("User-Agent", userAgent)
        // Without this the server may pack the answer once more, and the byte positions would be of something else.
        if (range != null) request.header("Range", "bytes=${range.first}-${range.last}").header("Accept-Encoding", "identity")
        val call = client.newCall(request.build())
        onCall(call)
        currentCoroutineContext().ensureActive()
        val response = call.execute()
        val expected = if (range == null) 200 else 206
        val right =
            response.code == expected &&
                (range == null || response.header("Content-Range")?.startsWith("bytes ${range.first}-${range.last}/") == true)
        if (!right) {
            response.close()
            throw IOException("The server answered ${response.code} to $range")
        }
        return response.body.byteStream()
    }

    /** The packed bytes of one file inside a longer answer. */
    private class Part(
        input: InputStream,
        var left: Long,
    ) : FilterInputStream(input) {
        override fun read(): Int {
            if (left <= 0) return -1
            val value = super.read()
            if (value < 0) throw EOFException()
            left--
            return value
        }

        override fun read(
            buffer: ByteArray,
            offset: Int,
            length: Int,
        ): Int {
            if (left <= 0) return -1
            val count = `in`.read(buffer, offset, minOf(length.toLong(), left).toInt())
            if (count < 0) throw EOFException()
            left -= count
            return count
        }
    }

    companion object {
        private const val BUFFER = 1 shl 16
        private const val NEAR_BYTES = 256L * 1024
        private val json = Json { ignoreUnknownKeys = true }

        private fun isSame(
            path: Path,
            file: PackedFile,
        ): Boolean =
            runCatching {
                Files.size(path) == file.size &&
                    Files.newInputStream(path).use { input ->
                        val digest = MessageDigest.getInstance("SHA-256")
                        val buffer = ByteArray(BUFFER)
                        while (true) {
                            val count = input.read(buffer)
                            if (count < 0) break
                            digest.update(buffer, 0, count)
                        }
                        digest.digest().toHexString() == file.sha256
                    }
            }.getOrDefault(false)

        /** One request for files that lie side by side, small gaps are read and dropped. */
        internal fun groupNeighbours(files: List<PackedFile>): List<List<PackedFile>> {
            val groups = mutableListOf<MutableList<PackedFile>>()
            for (file in files.sortedBy { it.offset }) {
                val last = groups.lastOrNull()?.last()
                if (last != null && file.offset >= last.offset + last.packed && file.offset - (last.offset + last.packed) <= NEAR_BYTES) {
                    groups.last() += file
                } else {
                    groups += mutableListOf(file)
                }
            }
            return groups
        }
    }
}
