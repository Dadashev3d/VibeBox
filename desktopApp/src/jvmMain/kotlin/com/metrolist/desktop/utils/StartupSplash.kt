package com.metrolist.desktop.utils

import java.awt.AlphaComposite
import java.awt.SplashScreen
import java.awt.geom.AffineTransform
import java.io.File
import java.lang.management.ManagementFactory
import javax.imageio.ImageIO
import kotlin.math.roundToInt

/**
 * Java itself shows the start picture before the program is loaded, but plays it with 10 frames a second at most.
 * This plays the equalizer smoothly over it from the moment the program runs until the first window closes the picture.
 * The files and the numbers come from packaging/windows/splash.py.
 */
internal object StartupSplash {
    private const val LOOP_MS = 1_200L
    private const val STEPS = 72
    private const val LEFT = 200
    private const val TOP = 140

    fun play() {
        val folder = System.getProperty("jna.boot.library.path") ?: return
        val splash = SplashScreen.getSplashScreen() ?: return
        val graphics = splash.createGraphics() ?: return
        val percent = (graphics.transform.scaleX * 100).roundToInt()
        val strip = ImageIO.read(File(folder, "splash-bars@${percent}pct.png").takeIf(File::isFile) ?: return)
        val height = strip.height / STEPS
        val left = LEFT * percent / 100
        val top = TOP * percent / 100
        // The whole picture is copied on every step, so large displays get fewer of them.
        val pauseMs = if (percent < 200) 12L else 28L
        // The picture appears together with Java, which keeps this in step with its frames.
        val shownAt = ManagementFactory.getRuntimeMXBean().startTime
        graphics.transform = AffineTransform()
        graphics.composite = AlphaComposite.Src
        // Drawing fails once the first window has closed the picture.
        while (splash.isVisible) {
            val step = (Math.floorMod(System.currentTimeMillis() - shownAt, LOOP_MS) * STEPS / LOOP_MS).toInt()
            graphics.drawImage(strip, left, top, left + strip.width, top + height, 0, step * height, strip.width, (step + 1) * height, null)
            splash.update()
            Thread.sleep(pauseMs)
        }
    }
}
