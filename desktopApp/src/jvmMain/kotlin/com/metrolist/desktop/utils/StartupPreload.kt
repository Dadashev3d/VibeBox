package com.metrolist.desktop.utils

import com.metrolist.shared.utils.OsUtil
import org.jetbrains.skiko.Library
import java.awt.GraphicsEnvironment
import java.io.File
import java.io.InputStream
import kotlin.concurrent.thread

/**
 * Does the slow parts of a start on other threads while the main one reads the settings. Nothing waits for them on purpose:
 * code that needs a part that is still loading waits for exactly that part, as it did when it loaded it itself.
 */
internal object StartupPreload {
    private const val CLASS_LIST = "vibebox.classlist"

    // The list is in the order of use. What follows is used after the first screen.
    private const val EARLY_CLASSES = 12_000

    /** Loads the classes of the first screen without running them. Worth it only when they come from the class archive. */
    fun classes() {
        if (!OsUtil.isWindows) return
        val cache = System.getProperty("metrolist.cds.cache") ?: return
        inBackground("PreloadClasses") {
            if (File(cache).list().orEmpty().none { it.endsWith(".jsa") }) return@inBackground
            val loader = StartupPreload::class.java.classLoader
            val list = loader.getResourceAsStream(CLASS_LIST) ?: return@inBackground
            earlyClasses(list, EARLY_CLASSES) { name -> val _ = runCatching { Class.forName(name, false, loader) } }
        }
    }

    /** Must follow the process identity: AWT creates its first hidden window here. */
    fun graphics() {
        if (!OsUtil.isWindows) return
        inBackground("StartupSplash") { StartupSplash.play() }
        inBackground("PreloadSkiko") { Library.load() }
        inBackground("PreloadAwt") { val _ = GraphicsEnvironment.getLocalGraphicsEnvironment().defaultScreenDevice.defaultConfiguration }
    }

    internal fun earlyClasses(
        list: InputStream,
        limit: Int,
        action: (String) -> Unit,
    ) = list.bufferedReader().useLines { lines ->
        lines
            .filterNot { it.isEmpty() || it[0] == '@' || it[0] == '#' }
            .take(limit)
            .map { it.substringBefore(' ').replace('/', '.') }
            // Java has most of its own classes by now.
            .filterNot { it.startsWith("java.") }
            .forEach(action)
    }

    private fun inBackground(
        name: String,
        work: () -> Unit,
    ) {
        val _ = thread(name = name, isDaemon = true) { val _ = runCatching(work) }
    }
}
