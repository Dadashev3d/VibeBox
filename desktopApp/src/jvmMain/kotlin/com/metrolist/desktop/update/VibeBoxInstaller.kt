package com.metrolist.desktop.update

import com.metrolist.desktop.utils.AppLogger
import com.metrolist.desktop.utils.prepareDesktopRelaunch
import com.metrolist.shared.BuildConfig
import com.metrolist.shared.network.sharedOkHttpClient
import com.metrolist.shared.utils.OsUtil
import com.metrolist.shared.utils.XdgUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.util.zip.ZipEntry
import java.util.zip.ZipException
import java.util.zip.ZipFile

/** Why an update stopped. The window has a plain explanation for each. */
internal enum class UpdateFailure { NETWORK, BROKEN_FILE, NO_SPACE, FOLDER }

internal class UpdateException(
    val reason: UpdateFailure,
    message: String,
    cause: Throwable? = null,
) : Exception(message, cause)

/**
 * Downloads the Windows archive of a release, checks it, unpacks it next to the program and swaps the program files.
 *
 * Only [PROGRAM_FILES] are ever replaced: people may keep the program in a folder with files of their own.
 */
internal class VibeBoxInstaller(
    private val appDirectory: Path?,
    private val cacheDirectory: Path,
    private val client: OkHttpClient,
) {
    private val mutex = Mutex()

    @Volatile private var activeCall: Call? = null
    private val stage = appDirectory?.resolve(STAGE_NAME)
    private val resultFile = cacheDirectory.resolve("result.txt")

    fun cancel() {
        activeCall?.cancel()
    }

    /** Leaves a checked copy of [release] unpacked in the program folder. [onProgress] gets null while unpacking. */
    suspend fun prepare(
        release: GitHubDesktopRelease,
        onProgress: (Int?) -> Unit,
    ) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val asset = release.windowsFile ?: throw UpdateException(UpdateFailure.BROKEN_FILE, "No Windows file in ${release.tagName}")
            val root = appDirectory ?: throw UpdateException(UpdateFailure.FOLDER, "The program folder is unknown")
            val stage = root.resolve(STAGE_NAME)
            if (isPrepared(stage, asset, release.version)) return@withLock
            try {
                stage.deleteTree()
                Files.createDirectories(stage)
                Files.createDirectories(cacheDirectory)
            } catch (e: IOException) {
                throw UpdateException(UpdateFailure.FOLDER, "Cannot write to the program folder", e)
            }
            try {
                val target = stage.resolve("new")
                if (!takeChanges(release, asset, root, target, onProgress)) {
                    val archive = download(asset, onProgress)
                    onProgress(null)
                    unpack(archive, target, release.version)
                }
                onProgress(null)
                // The antivirus checks every new file when it is first read. Better here than while the new version opens.
                FastStart.readAll(target)
                Files.writeString(stage.resolve(READY_NAME), asset.digest.orEmpty())
            } catch (e: Throwable) {
                val _ = runCatching { stage.deleteTree() }
                // A cancelled call ends as an I/O error; report the cancellation instead.
                currentCoroutineContext().ensureActive()
                throw e
            }
        }
    }

    /** The files were unpacked and checked before, and the program was closed without installing them. */
    private fun isPrepared(
        stage: Path,
        asset: GitHubDesktopAsset,
        version: String,
    ): Boolean =
        runCatching {
            val ready = Files.readString(stage.resolve(READY_NAME))
            ready.isNotEmpty() && ready == asset.digest && checkVersion(stage.resolve("new"), version).let { true }
        }.getOrDefault(false)

    /**
     * Puts the new version together from the files that are already here and the changed parts of the archive. Returns false
     * when that is not possible, then the whole archive is downloaded. Every file is checked either way.
     */
    private suspend fun takeChanges(
        release: GitHubDesktopRelease,
        asset: GitHubDesktopAsset,
        root: Path,
        target: Path,
        onProgress: (Int?) -> Unit,
    ): Boolean {
        val list = release.windowsList ?: return false
        if (Files.isRegularFile(archivePath(asset))) return false
        try {
            onProgress(0)
            val changes = UpdateChanges(client, "VibeBox-Desktop/${BuildConfig.APP_VERSION}") { activeCall = it }
            val files = changes.readList(list, asset).filter { it.path.substringBefore('/') in PROGRAM_FILES }
            val (missing, bytes) = changes.reuse(files, root, target)
            requireSpace(target.parent, bytes)
            changes.fetch(asset, missing, target, onProgress)
            checkVersion(target, release.version)
            AppLogger.info("Updates", "Downloaded ${missing.size} of ${files.size} files")
            return true
        } catch (e: Exception) {
            currentCoroutineContext().ensureActive()
            if (e is UpdateException && e.reason == UpdateFailure.NO_SPACE) throw e
            AppLogger.warning("Updates", "Downloading the whole archive instead of the changes", e)
            target.deleteTree()
            return false
        } finally {
            activeCall = null
        }
    }

    private fun archivePath(asset: GitHubDesktopAsset): Path =
        cacheDirectory.resolve("VibeBox-${parseGitHubSHA256(asset.digest).toHexString().take(16)}.zip")

    private suspend fun download(
        asset: GitHubDesktopAsset,
        onProgress: (Int?) -> Unit,
    ): Path {
        val digest = parseGitHubSHA256(asset.digest)
        val archive = archivePath(asset)
        val partial = cacheDirectory.resolve("${archive.fileName}.part")
        Files.newDirectoryStream(cacheDirectory, "VibeBox-*").use { files ->
            files.filter { it != archive }.forEach { Files.deleteIfExists(it) }
        }
        if (Files.isRegularFile(archive)) {
            // Already downloaded, the user chose "Later" then.
            val intact =
                runCatching {
                    Files.newInputStream(archive).use { copyVerifiedUpdate(it, OutputStream.nullOutputStream(), asset.size, digest) {} }
                }.isSuccess
            currentCoroutineContext().ensureActive()
            if (intact) return archive
            Files.delete(archive)
        }
        requireSpace(cacheDirectory, asset.size)
        val request =
            Request
                .Builder()
                .url(asset.downloadUrl)
                .header("User-Agent", "VibeBox-Desktop/${BuildConfig.APP_VERSION}")
                .build()
        try {
            val call = client.newCall(request)
            activeCall = call
            currentCoroutineContext().ensureActive()
            call.execute().use { response ->
                if (!response.isSuccessful) throw IOException("The download returned ${response.code}")
                val body = checkNotNull(response.body)
                check(body.contentLength() < 0 || body.contentLength() == asset.size) { "The download has a wrong size" }
                var shown = -1
                body.byteStream().use { input ->
                    Files.newOutputStream(partial).buffered().use { output ->
                        copyVerifiedUpdate(input, output, asset.size, digest) { percent ->
                            if (percent != shown) {
                                shown = percent
                                onProgress(percent)
                            }
                        }
                    }
                }
            }
            Files.move(partial, archive, StandardCopyOption.REPLACE_EXISTING)
            return archive
        } catch (e: IOException) {
            throw UpdateException(UpdateFailure.NETWORK, "The download failed", e)
        } catch (e: IllegalStateException) {
            currentCoroutineContext().ensureActive()
            throw UpdateException(UpdateFailure.BROKEN_FILE, "The downloaded file is wrong", e)
        } finally {
            activeCall = null
            val _ = runCatching { Files.deleteIfExists(partial) }
        }
    }

    /** Takes only the program files from the archive, either from its root or from its VibeBox folder. */
    internal suspend fun unpack(
        archive: Path,
        target: Path,
        version: String,
    ) {
        try {
            ZipFile(archive.toFile()).use { zip ->
                val entries = zip.entries().asSequence().map { it to it.name.replace('\\', '/') }.toList()
                val unsafe = entries.firstOrNull { (_, name) -> !isSafeEntry(name) }
                if (unsafe != null) throw UpdateException(UpdateFailure.BROKEN_FILE, "Unsafe path in the archive: ${unsafe.second}")
                val prefix = if (entries.any { it.second == "VibeBox/$PROGRAM_EXE" }) "VibeBox/" else ""
                val files =
                    entries.filter { (entry, name) ->
                        !entry.isDirectory && !name.endsWith('/') && name.startsWith(prefix) &&
                            name.removePrefix(prefix).substringBefore('/') in PROGRAM_FILES
                    }
                requireSpace(target.parent, files.sumOf { (entry, _) -> entry.size.coerceAtLeast(0) })
                for ((entry, name) in files) {
                    currentCoroutineContext().ensureActive()
                    write(zip, entry, target.resolve(name.removePrefix(prefix)))
                }
            }
        } catch (e: ZipException) {
            throw UpdateException(UpdateFailure.BROKEN_FILE, "The archive cannot be read", e)
        } catch (e: IOException) {
            throw UpdateException(UpdateFailure.FOLDER, "The archive cannot be unpacked", e)
        }
        checkVersion(target, version)
    }

    private fun checkVersion(
        target: Path,
        version: String,
    ) {
        val complete = REQUIRED_FILES.all { Files.isRegularFile(target.resolve(it)) }
        // An archive of another version would be offered again after every update.
        val rightVersion =
            complete && Files.readAllLines(target.resolve(PROGRAM_CONFIG)).any { it == "java-options=-Djpackage.app-version=$version" }
        if (!rightVersion) throw UpdateException(UpdateFailure.BROKEN_FILE, "These are not the files of VibeBox $version")
    }

    private fun write(
        zip: ZipFile,
        entry: ZipEntry,
        file: Path,
    ) {
        Files.createDirectories(file.parent)
        zip.getInputStream(entry).use { input -> Files.copy(input, file) }
    }

    private fun requireSpace(
        directory: Path,
        bytes: Long,
    ) {
        val free = Files.getFileStore(directory).usableSpace
        if (free < bytes + SPARE_BYTES) throw UpdateException(UpdateFailure.NO_SPACE, "Needs $bytes bytes, only $free are free")
    }

    /** Starts the swap. It waits until this program has closed, so the caller must close it right after. */
    suspend fun launchSwap() =
        withContext(Dispatchers.IO) {
            mutex.withLock {
                val root = appDirectory
                val stage = stage
                if (root == null || stage == null || REQUIRED_FILES.any { !Files.isRegularFile(stage.resolve("new").resolve(it)) }) {
                    throw UpdateException(UpdateFailure.FOLDER, "The unpacked update is gone")
                }
                try {
                    Files.writeString(cacheDirectory.resolve(SCRIPT_NAME), SWAP_SCRIPT.lines().joinToString("\r\n"), Charsets.US_ASCII)
                    Files.deleteIfExists(resultFile)
                    // The packaged program is two processes, the launcher and the one running this code.
                    val self = ProcessHandle.current()
                    val exe = root.resolve(PROGRAM_EXE)
                    val launcher =
                        self.parent().orElse(null)?.takeIf { parent ->
                            val command = parent.info().command().orElse(null)
                            command != null && runCatching { Files.isSameFile(Path.of(command), exe) }.getOrDefault(false)
                        }
                    val builder =
                        ProcessBuilder(File(System.getenv("SystemRoot"), "System32/cmd.exe").path, "/d", "/c", ".\\$SCRIPT_NAME")
                            .directory(cacheDirectory.toFile())
                            .redirectInput(ProcessBuilder.Redirect.from(File("NUL")))
                            .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                            .redirectError(ProcessBuilder.Redirect.DISCARD)
                            .prepareDesktopRelaunch()
                    builder.environment() +=
                        mapOf(
                            "VB_APP" to root.toString(),
                            "VB_CACHE" to cacheDirectory.toString(),
                            "VB_PIDS" to listOfNotNull(self.pid(), launcher?.pid()).joinToString(" "),
                        )
                    builder.start()
                } catch (e: IOException) {
                    throw UpdateException(UpdateFailure.FOLDER, "The swap did not start", e)
                }
            }
        }

    /** Removes leftovers of an earlier update. Returns true when its swap failed and the old version is still here. */
    suspend fun finishPrevious(): Boolean =
        withContext(Dispatchers.IO) {
            mutex.withLock {
                val failed = runCatching { Files.readString(resultFile).trim() != "ok" }.getOrDefault(false)
                val waiting =
                    stage != null && Files.isRegularFile(stage.resolve(READY_NAME)) &&
                        REQUIRED_FILES.all { Files.isRegularFile(stage.resolve("new").resolve(it)) }
                if (failed || !waiting) {
                    val _ = runCatching { stage?.deleteTree() }
                }
                val _ = runCatching { Files.deleteIfExists(resultFile) }
                failed
            }
        }

    companion object {
        const val STAGE_NAME = ".vibebox-update"
        private const val PROGRAM_EXE = "VibeBox.exe"
        private const val PROGRAM_CONFIG = "app/VibeBox.cfg"
        private const val SCRIPT_NAME = "apply.bat"

        /** Written last, holds the digest of the archive the files in the stage belong to. */
        private const val READY_NAME = "ready.txt"
        private const val SPARE_BYTES = 100L * 1024 * 1024
        private val PROGRAM_FILES = setOf(PROGRAM_EXE, "app", "runtime")
        private val REQUIRED_FILES = listOf(PROGRAM_EXE, PROGRAM_CONFIG, "runtime/lib/modules", "runtime/bin/server/jvm.dll")

        fun default(): VibeBoxInstaller =
            VibeBoxInstaller(
                appDirectory =
                    System
                        .getProperty("jpackage.app-path")
                        ?.takeIf { OsUtil.isWindows && it.isNotBlank() }
                        ?.let { Path.of(it).toAbsolutePath().parent },
                cacheDirectory = XdgUtils.getXdgCacheHome().toPath().resolve("metrolist/update"),
                client = sharedOkHttpClient,
            )

        internal fun isSafeEntry(name: String): Boolean =
            name.isNotEmpty() && !name.startsWith('/') && name.none { it == ':' || it < ' ' } &&
                name.removeSuffix("/").split('/').none { it.isEmpty() || it.trimEnd('.', ' ').isEmpty() }

        private fun Path.deleteTree() {
            if (!Files.exists(this)) return
            Files.walk(this).use { paths -> paths.sorted(Comparator.reverseOrder()).toList() }.forEach {
                it.toFile().setWritable(true)
                Files.delete(it)
            }
        }

        /**
         * Runs after the program has closed. Everything is renamed inside one folder, so nothing is half copied, and any
         * failed step puts the old files back. ASCII only: cmd reads the file in the system code page.
         */
        private val SWAP_SCRIPT =
            """
            @echo off
            setlocal EnableExtensions DisableDelayedExpansion
            set "PATH=%SystemRoot%\System32;%PATH%"
            set "U=$STAGE_NAME"
            >"%VB_CACHE%\result.txt" echo failed
            >"%VB_CACHE%\update.log" echo %date% %time% waiting for %VB_PIDS%
            cd /d "%VB_APP%" || goto launch
            for %%P in (%VB_PIDS%) do call :gone %%P
            if not exist %U%\new\VibeBox.exe goto launch
            if exist %U%\old rd /s /q %U%\old
            md %U%\old
            call :log old files out
            call :mv runtime %U%\old\runtime 30 || goto back
            call :mv app %U%\old\app 15 || goto back
            call :mv VibeBox.exe %U%\old\VibeBox.exe 15 || goto back
            call :log new files in
            call :mv %U%\new\runtime runtime 15 || goto back
            call :mv %U%\new\app app 15 || goto back
            call :mv %U%\new\VibeBox.exe VibeBox.exe 15 || goto back
            >"%VB_CACHE%\result.txt" echo ok
            del /f /q "%VB_CACHE%\VibeBox-*.zip"
            call :log done
            call :start
            goto clean
            :back
            call :log failed, putting the old files back
            for %%F in (runtime app VibeBox.exe) do call :restore %%F
            for %%F in (runtime app VibeBox.exe) do if exist %U%\old\%%F goto launch
            call :start
            :clean
            rd /s /q %U%
            exit /b
            :launch
            call :start
            exit /b
            :start
            call :log starting
            if exist "%VB_APP%\VibeBox.exe" start "" "%VB_APP%\VibeBox.exe"
            exit /b
            :restore
            if not exist %U%\old\%1 exit /b 0
            if exist %1 call :mv %1 %U%\bad_%1 15
            call :mv %U%\old\%1 %1 30
            exit /b
            :gone
            set /a N=0
            :gone_try
            tasklist /fi "PID eq %1" /fo csv /nh 2>nul | find "%1" >nul || exit /b 0
            set /a N+=1
            if %N% geq 60 exit /b 1
            rem tasklist itself takes a moment, so the first tries need no pause
            if %N% geq 30 ping -n 2 127.0.0.1 >nul
            goto gone_try
            :mv
            set /a N=0
            :mv_try
            if exist %1 if not exist %2 move %1 %2 >nul 2>nul
            if not exist %1 if exist %2 exit /b 0
            set /a N+=1
            if %N% geq %3 call :log cannot move %1
            if %N% geq %3 exit /b 1
            if %N% leq 3 (tasklist /fi "PID eq 0" >nul 2>nul) else ping -n 2 127.0.0.1 >nul
            goto mv_try
            :log
            >>"%VB_CACHE%\update.log" echo %time% %*
            exit /b 0
            """.trimIndent()
    }
}
