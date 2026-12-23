package com.metrolist.desktop.update

import com.metrolist.desktop.utils.AppLogger
import com.metrolist.shared.utils.OsUtil
import com.sun.jna.platform.win32.Kernel32
import com.sun.jna.platform.win32.WinDef
import com.sun.jna.platform.win32.WinNT
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.lang.management.ManagementFactory
import java.nio.charset.Charset
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.io.path.name

/**
 * Keeps VibeBox quick to open on Windows.
 *
 * Java can map ready-made classes from one archive instead of reading them from the libraries. It can write that archive
 * itself while the program runs (AutoCreateSharedArchive), but then every class is looked up in all 170 libraries on disk:
 * the first start took 18 seconds and closing took 7. A separate low priority process writes it here instead, once per
 * version, and without an archive the program simply starts half a second later.
 */
internal object FastStart {
    private const val ARCHIVE_OPTION = "-XX:SharedArchiveFile="
    private const val CLASS_LIST = "vibebox.classlist"
    private const val NEEDED_BYTES = 600L * 1024 * 1024
    private const val READERS = 8

    /**
     * The antivirus checks a new file when it is first opened, one after another as the program needs them. Reading them all
     * at once on the first start of a version takes a second instead of eight.
     */
    fun readNewFiles() {
        val cache = System.getProperty("metrolist.cds.cache") ?: return
        val exe = File(System.getProperty("jpackage.app-path") ?: return)
        if (!OsUtil.isWindows) return
        val seen = File(cache, "seen.txt")
        val mark = "${System.getProperty("jpackage.app-version")} ${exe.path} ${exe.lastModified()}"
        if (seen.isFile && seen.readText() == mark) return
        seen.writeText(mark)
        Thread({ readAll(exe.toPath().parent) }, "ReadNewFiles").apply { isDaemon = true }.start()
    }

    /** Reads the program files in [root] with several threads. Returns when all of them have been read. */
    fun readAll(root: Path) {
        val files =
            PROGRAM_FOLDERS.map(root::resolve).filter(Files::isDirectory).flatMap { folder ->
                Files.walk(folder).use { paths -> paths.filter(Files::isRegularFile).toList() }
            } + root.resolve("VibeBox.exe")
        val next = AtomicInteger()
        List(READERS) {
            Thread({
                val buffer = ByteArray(1 shl 16)
                while (true) {
                    val file = files.getOrNull(next.getAndIncrement()) ?: break
                    val _ = runCatching { Files.newInputStream(file).use { while (it.read(buffer) >= 0) Unit } }
                }
            }, "ReadFiles-$it").apply {
                isDaemon = true
                start()
            }
        }.forEach(Thread::join)
    }

    /** Writes the class archive of this version when there is none, and removes the archives of other versions. */
    suspend fun prepareArchive() =
        withContext(Dispatchers.IO) {
            val root = System.getProperty("jpackage.app-path")?.takeIf { OsUtil.isWindows }?.let { Path.of(it).parent } ?: return@withContext
            val options = ManagementFactory.getRuntimeMXBean().inputArguments
            val archive = options.firstOrNull { it.startsWith(ARCHIVE_OPTION) }?.let { Path.of(it.removePrefix(ARCHIVE_OPTION)) }
            val java = root.resolve("runtime/bin/java.exe")
            if (archive == null || !Files.isRegularFile(java)) return@withContext
            try {
                Files.createDirectories(archive.parent)
                removeOthers(archive)
                val classPath = System.getProperty("java.class.path")
                val state = describe(classPath)
                val note = archive.resolveSibling("${archive.name}.txt")
                if (Files.isRegularFile(archive) && Files.isRegularFile(note) && Files.readString(note) == state) return@withContext
                if (Files.getFileStore(archive.parent).usableSpace < NEEDED_BYTES) return@withContext
                val started = System.nanoTime()
                Files.deleteIfExists(note)
                // An archive that does not fit these files any more slows every start down.
                Files.deleteIfExists(archive)
                if (write(java, options, classPath, archive)) {
                    Files.writeString(note, state)
                    AppLogger.info("FastStart", "The class archive took ${(System.nanoTime() - started) / 1_000_000_000} s")
                } else {
                    AppLogger.warning("FastStart", "The class archive was not written")
                }
            } catch (e: IOException) {
                AppLogger.warning("FastStart", "The class archive was not written", e)
            }
        }

    private suspend fun write(
        java: Path,
        options: List<String>,
        classPath: String,
        archive: Path,
    ): Boolean {
        val folder = archive.parent
        val classes = folder.resolve("classes.tmp")
        val arguments = folder.resolve("arguments.tmp")
        val partial = folder.resolve("archive.tmp")
        val list = FastStart::class.java.classLoader.getResourceAsStream(CLASS_LIST) ?: return false
        try {
            list.use { Files.copy(it, classes, StandardCopyOption.REPLACE_EXISTING) }
            val lines = archiveArguments(options, classPath, classes, partial)
            // The launcher reads this file in the system code page. A path outside it gives no archive, nothing worse.
            Files.write(arguments, lines, Charset.forName(System.getProperty("native.encoding") ?: "UTF-8"))
            val process =
                ProcessBuilder(java.toString(), "@$arguments")
                    .directory(folder.toFile())
                    .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                    .redirectError(ProcessBuilder.Redirect.DISCARD)
                    .start()
            try {
                lowerPriority(process.pid())
                val finished = runInterruptible { process.waitFor(5, TimeUnit.MINUTES) }
                if (!finished || process.exitValue() != 0 || !Files.isRegularFile(partial)) return false
            } finally {
                // It must not hold the program files when VibeBox closes for an update.
                process.destroyForcibly()
            }
            Files.move(partial, archive, StandardCopyOption.ATOMIC_MOVE)
            return true
        } finally {
            listOf(classes, arguments, partial).forEach { file -> val _ = runCatching { Files.deleteIfExists(file) } }
        }
    }

    /** The options must be those of the program itself, Java refuses an archive made with other ones. */
    internal fun archiveArguments(
        options: List<String>,
        classPath: String,
        classes: Path,
        archive: Path,
    ): List<String> {
        val own =
            options.filter {
                it.startsWith("-") && !it.startsWith("-Xshare") && !it.startsWith("-Djava.class.path=") &&
                    !it.startsWith(ARCHIVE_OPTION) && !it.contains("AutoCreateSharedArchive")
            }
        val all = own + listOf("-Xshare:dump", "-XX:SharedClassListFile=$classes", "$ARCHIVE_OPTION$archive", "-Xlog:disable", "-cp", classPath)
        return all.map { "\"${it.replace("\\", "\\\\").replace("\"", "\\\"")}\"" }
    }

    /** Java compares the place, size and date of every library with those in the archive. */
    internal fun describe(classPath: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
        classPath.split(File.pathSeparatorChar).map(::File).forEach {
            digest.update("${it.path}|${it.length()}|${it.lastModified()}\n".encodeToByteArray())
        }
        return digest.digest().toHexString()
    }

    private fun removeOthers(archive: Path) {
        Files.newDirectoryStream(archive.parent, "appcds-*").use { files ->
            files.filterNot { it.name.startsWith(archive.name) }.forEach { file -> val _ = runCatching { Files.delete(file) } }
        }
    }

    private fun lowerPriority(pid: Long) {
        val kernel = Kernel32.INSTANCE
        val process = kernel.OpenProcess(WinNT.PROCESS_SET_INFORMATION, false, pid.toInt()) ?: return
        val _ = kernel.SetPriorityClass(process, WinDef.DWORD(BELOW_NORMAL_PRIORITY_CLASS))
        val _ = kernel.CloseHandle(process)
    }

    private const val BELOW_NORMAL_PRIORITY_CLASS = 0x4000L
    private val PROGRAM_FOLDERS = listOf("app", "runtime")
}
