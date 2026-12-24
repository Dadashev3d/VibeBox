package com.metrolist.shared.playback.ffmpeg

import javax.sound.sampled.AudioFormat
import javax.sound.sampled.SourceDataLine

/**
 * Windows puts the sound device to rest as soon as nothing plays, and waking it takes up to a quarter of a second at the
 * start of every song. A silent line keeps it awake while music plays and for [lingerMs] after the last [touch].
 */
internal class OutputKeepAlive(
    private val lingerMs: Long = 30_000L,
    private val nowMs: () -> Long = { System.nanoTime() / 1_000_000L },
    private val openLine: () -> SourceDataLine,
) {
    private val lock = Any()

    @Volatile
    private var lastTouchMs = 0L

    @Volatile
    private var running = false

    fun touch() {
        lastTouchMs = nowMs()
        if (running) return
        synchronized(lock) {
            if (running) return
            running = true
        }
        Thread(::keepAwake, "AudioKeepAlive-Thread").apply {
            isDaemon = true
            start()
        }
    }

    private fun keepAwake() {
        var line: SourceDataLine? = null
        try {
            val silent = openLine().also { line = it }
            silent.start()
            val silence = ByteArray(silent.format.frameSize * (silent.format.frameRate * CHUNK_SECONDS).toInt())
            while (true) {
                synchronized(lock) {
                    if (nowMs() - lastTouchMs > lingerMs) {
                        running = false
                        return
                    }
                }
                // A device that went away stops taking data; the next song opens a new line.
                if (silent.write(silence, 0, silence.size) < silence.size) break
            }
        } catch (_: Exception) {
            // Without the silent line songs only start a little later.
        } finally {
            val _ = runCatching { line?.close() }
        }
        Thread.sleep(RETRY_MS)
        synchronized(lock) { running = false }
    }

    companion object {
        private const val CHUNK_SECONDS = 0.25f
        private const val RETRY_MS = 2_000L

        val shared: OutputKeepAlive? =
            if (System.getProperty("os.name").startsWith("Windows", ignoreCase = true)) {
                OutputKeepAlive {
                    val format = AudioFormat(48_000f, 16, 2, true, false)
                    openAudioLine(format, format.frameSize * format.frameRate.toInt())
                }
            } else {
                null
            }
    }
}
