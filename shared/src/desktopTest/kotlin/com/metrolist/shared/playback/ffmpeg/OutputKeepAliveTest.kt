package com.metrolist.shared.playback.ffmpeg

import java.lang.reflect.Proxy
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import javax.sound.sampled.AudioFormat
import javax.sound.sampled.LineUnavailableException
import javax.sound.sampled.SourceDataLine
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class OutputKeepAliveTest {
    private val opened = AtomicInteger()
    private val closed = AtomicInteger()
    private val written = AtomicInteger()

    private fun line(): SourceDataLine {
        opened.incrementAndGet()
        return Proxy.newProxyInstance(javaClass.classLoader, arrayOf(SourceDataLine::class.java)) { _, method, args ->
            when (method.name) {
                "getFormat" -> AudioFormat(48_000f, 16, 2, true, false)
                "write" -> {
                    assertTrue((args[0] as ByteArray).all { it == 0.toByte() })
                    written.incrementAndGet()
                    Thread.sleep(5)
                    args[2]
                }
                "close" -> closed.incrementAndGet().let { null }
                else -> null
            }
        } as SourceDataLine
    }

    private fun waitFor(condition: () -> Boolean) {
        val end = System.nanoTime() + 5_000_000_000L
        while (!condition() && System.nanoTime() < end) Thread.sleep(5)
        assertTrue(condition())
    }

    @Test
    fun theLineStaysWhileMusicPlaysAndClosesAfterwards() {
        val now = AtomicLong(1_000L)
        val keepAlive = OutputKeepAlive(lingerMs = 100L, nowMs = now::get, openLine = ::line)
        repeat(5) { keepAlive.touch() }
        waitFor { written.get() > 3 }
        assertEquals(1, opened.get())
        assertEquals(0, closed.get())
        now.addAndGet(101L)
        waitFor { closed.get() == 1 }
        keepAlive.touch()
        waitFor { opened.get() == 2 }
        now.addAndGet(101L)
        waitFor { closed.get() == 2 }
    }

    @Test
    fun aMissingDeviceIsNotAskedAgainAtOnce() {
        val tries = AtomicInteger()
        val keepAlive =
            OutputKeepAlive {
                tries.incrementAndGet()
                throw LineUnavailableException()
            }
        repeat(20) {
            keepAlive.touch()
            Thread.sleep(5)
        }
        assertEquals(1, tries.get())
    }
}
