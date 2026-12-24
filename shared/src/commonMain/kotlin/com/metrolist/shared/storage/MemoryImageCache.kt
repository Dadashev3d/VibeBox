package com.metrolist.shared.storage

import coil3.disk.DiskCache
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import okio.Buffer
import okio.ByteString
import okio.FileHandle
import okio.FileMetadata
import okio.FileNotFoundException
import okio.FileSystem
import okio.IOException
import okio.Path
import okio.Path.Companion.toPath
import okio.Sink
import okio.Source
import okio.Timeout

/**
 * Keeps the encoded covers in memory, so browsing and listening leave no pictures on the device.
 *
 * Coil treats it as its disk cache, but the files behind the paths exist only in [fileSystem] and go away with the process.
 */
class MemoryImageCache(
    override val maxSize: Long,
) : DiskCache {
    init {
        require(maxSize > 0)
    }

    private class Entry(
        val metadata: ByteString,
        val data: ByteString,
    ) {
        val size: Long get() = metadata.size.toLong() + data.size
    }

    private val lock = SynchronizedObject()

    // Oldest use first.
    private val entries = LinkedHashMap<String, Entry>()
    private val editedKeys = mutableSetOf<String>()

    // Every open snapshot and editor has its own paths, so replacing or evicting an entry never pulls data from under a reader.
    private val files = mutableMapOf<Path, ByteString>()
    private val writablePaths = mutableSetOf<Path>()
    private var nextHandle = 0L
    private var totalSize = 0L
    private var closed = false

    override val directory: Path = "/memory-images".toPath()
    override val size: Long get() = synchronized(lock) { totalSize }
    override val fileSystem: FileSystem = MemoryFiles()

    override fun openSnapshot(key: String): DiskCache.Snapshot? =
        synchronized(lock) {
            val entry = entries.remove(key) ?: return@synchronized null
            entries[key] = entry
            Snapshot(key, entry)
        }

    override fun openEditor(key: String): DiskCache.Editor? =
        synchronized(lock) {
            if (closed || !editedKeys.add(key)) null else Editor(key)
        }

    override fun remove(key: String): Boolean =
        synchronized(lock) {
            val removed = entries.remove(key) ?: return@synchronized false
            totalSize -= removed.size
            true
        }

    override fun clear() =
        synchronized(lock) {
            entries.clear()
            totalSize = 0L
        }

    override fun shutdown() =
        synchronized(lock) {
            closed = true
            entries.clear()
            totalSize = 0L
        }

    private fun store(
        key: String,
        entry: Entry,
    ) {
        if (closed) return
        entries.remove(key)?.let { totalSize -= it.size }
        if (entry.size > maxSize) return
        entries[key] = entry
        totalSize += entry.size
        while (totalSize > maxSize) {
            val oldest = entries.keys.first()
            totalSize -= checkNotNull(entries.remove(oldest)).size
        }
    }

    private inner class Snapshot(
        private val key: String,
        entry: Entry,
    ) : DiskCache.Snapshot {
        private val handle = nextHandle++
        private var finished = false
        override val metadata = directory / "$handle.metadata"
        override val data = directory / "$handle.data"

        init {
            files[metadata] = entry.metadata
            files[data] = entry.data
        }

        override fun close() =
            synchronized(lock) {
                finished = true
                files.remove(metadata)
                files.remove(data)
                Unit
            }

        override fun closeAndOpenEditor(): DiskCache.Editor? =
            synchronized(lock) {
                if (finished) return@synchronized null
                close()
                openEditor(key)
            }
    }

    private inner class Editor(
        private val key: String,
    ) : DiskCache.Editor {
        private val handle = nextHandle++
        private var finished = false
        override val metadata = directory / "$handle.metadata"
        override val data = directory / "$handle.data"

        init {
            writablePaths += metadata
            writablePaths += data
        }

        // A part that was not written keeps its previous content, like a real disk cache entry.
        private fun finish(save: Boolean): Entry? {
            check(!finished)
            finished = true
            editedKeys -= key
            writablePaths -= metadata
            writablePaths -= data
            val newMetadata = files.remove(metadata)
            val newData = files.remove(data)
            if (!save || closed) return null
            val previous = entries[key]
            val entry =
                Entry(
                    metadata = newMetadata ?: previous?.metadata ?: ByteString.EMPTY,
                    data = newData ?: previous?.data ?: ByteString.EMPTY,
                )
            store(key, entry)
            return entry
        }

        override fun commit() =
            synchronized(lock) {
                finish(save = true)
                Unit
            }

        override fun abort() =
            synchronized(lock) {
                finish(save = false)
                Unit
            }

        // The caller has already used up the network response, so even a picture too big to keep must stay readable here.
        override fun commitAndOpenSnapshot(): DiskCache.Snapshot? =
            synchronized(lock) {
                finish(save = true)?.let { Snapshot(key, it) }
            }
    }

    private inner class MemoryFiles : FileSystem() {
        private fun unsupported(): Nothing = throw IOException("Pictures in memory support only reading and writing whole files")

        override fun canonicalize(path: Path): Path = path.normalized()

        override fun metadataOrNull(path: Path): FileMetadata? =
            synchronized(lock) {
                val file = files[path]
                when {
                    file != null -> FileMetadata(isRegularFile = true, size = file.size.toLong())
                    path == directory -> FileMetadata(isDirectory = true)
                    else -> null
                }
            }

        override fun list(dir: Path): List<Path> = listOrNull(dir) ?: throw FileNotFoundException("No such directory: $dir")

        override fun listOrNull(dir: Path): List<Path>? =
            synchronized(lock) { if (dir == directory) files.keys.sortedBy { it.name } else null }

        override fun source(file: Path): Source {
            val bytes = synchronized(lock) { files[file] } ?: throw FileNotFoundException("No such file: $file")
            return Buffer().write(bytes)
        }

        override fun sink(
            file: Path,
            mustCreate: Boolean,
        ): Sink {
            synchronized(lock) {
                if (file !in writablePaths) throw FileNotFoundException("Not open for writing: $file")
                if (mustCreate && file in files) throw IOException("$file already exists")
                files[file] = ByteString.EMPTY
            }
            return object : Sink {
                private val buffer = Buffer()
                private var open = true

                override fun write(
                    source: Buffer,
                    byteCount: Long,
                ) {
                    check(open) { "closed" }
                    buffer.write(source, byteCount)
                }

                override fun flush() = Unit

                override fun timeout(): Timeout = Timeout.NONE

                override fun close() {
                    if (!open) return
                    open = false
                    val bytes = buffer.readByteString()
                    synchronized(lock) { if (file in writablePaths) files[file] = bytes }
                }
            }
        }

        override fun delete(
            path: Path,
            mustExist: Boolean,
        ) = synchronized(lock) {
            if (files.remove(path) == null && mustExist) throw FileNotFoundException("No such file: $path")
        }

        override fun createDirectory(
            dir: Path,
            mustCreate: Boolean,
        ) = Unit

        override fun openReadOnly(file: Path): FileHandle = unsupported()

        override fun openReadWrite(
            file: Path,
            mustCreate: Boolean,
            mustExist: Boolean,
        ): FileHandle = unsupported()

        override fun appendingSink(
            file: Path,
            mustExist: Boolean,
        ): Sink = unsupported()

        override fun atomicMove(
            source: Path,
            target: Path,
        ) = unsupported()

        override fun createSymlink(
            source: Path,
            target: Path,
        ) = unsupported()
    }
}
