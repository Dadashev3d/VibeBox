package com.metrolist.shared.playback.ffmpeg

import com.metrolist.innertubex.sabr.SabrBootstrap
import com.metrolist.innertubex.sabr.SabrChunk
import com.metrolist.innertubex.sabr.SabrFormatId
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.minutes

@OptIn(ExperimentalCoroutinesApi::class)
class SabrHeadStartTest {
    private fun bootstrap(videoId: String = "song") =
        SabrBootstrap(
            videoId = videoId,
            serverAbrStreamingUrl = "https://example.invalid",
            videoPlaybackUstreamerConfig = ByteArray(0),
            clientName = 1,
            clientVersion = "1",
            audioFormat = SabrFormatId(251, 1L),
            discardVideoFormat = SabrFormatId(160, 1L),
            discardVideoHeight = 144,
            durationMs = 100_000,
            contentLengthBytes = 20L,
            mimeType = "audio/webm",
        )

    private fun chunk(at: Long) = SabrChunk(ByteArray(10), at, false, null, null, null)

    @Test
    fun theSameStreamGoesOnWhenTheSongIsPlayed() =
        runTest {
            val heads = SabrHeadStart(backgroundScope)
            val song = bootstrap()
            var opened = 0
            heads.prepare(song) { position ->
                opened++
                flow {
                    emit(chunk(0))
                    while (position() < 5_000L) delay(100)
                    emit(chunk(10))
                }
            }
            runCurrent()
            assertNull(heads.take(bootstrap("other")) { 0L })
            val played = assertNotNull(heads.take(song) { 6_000L })
            assertEquals(listOf(0L, 10L), played.toList().map { it.startRange })
            assertEquals(1, opened)
            assertNull(heads.take(song) { 0L })
        }

    @Test
    fun aFailedOrOldStreamIsNotUsed() =
        runTest {
            val heads = SabrHeadStart(backgroundScope, lifetime = 5.minutes, timeSource = testScheduler.timeSource)
            val failing = bootstrap()
            heads.prepare(failing) { flow { throw IOException("offline") } }
            runCurrent()
            assertNull(heads.take(failing) { 0L })

            val old = bootstrap()
            var stopped = false
            heads.prepare(old) {
                flow {
                    try {
                        awaitCancellation()
                    } finally {
                        stopped = true
                    }
                }
            }
            delay(6.minutes)
            assertNull(heads.take(old) { 0L })
            runCurrent()
            assertTrue(stopped)
        }

    @Test
    fun stoppingThePlaybackStopsTheRequest() =
        runTest {
            val heads = SabrHeadStart(backgroundScope)
            val song = bootstrap()
            var stopped = false
            heads.prepare(song) {
                flow {
                    try {
                        var at = 0L
                        while (true) {
                            emit(chunk(at++))
                            delay(10)
                        }
                    } finally {
                        stopped = true
                    }
                }
            }
            val playing = launch { assertNotNull(heads.take(song) { 0L }).collect {} }
            delay(100)
            playing.cancel()
            delay(100)
            assertTrue(stopped)
        }

    @Test
    fun aNewNonceIsStillTheSameStream() =
        runTest {
            val heads = SabrHeadStart(backgroundScope)
            val song = bootstrap()
            heads.prepare(song, "first") { flow { emit(chunk(0)) } }
            runCurrent()
            val again = song.copy(serverAbrStreamingUrl = "https://example.invalid?cpn=second")
            assertNull(heads.claimNonce(bootstrap("other")))
            assertEquals("first", heads.claimNonce(again))
            assertNull(heads.claimNonce(again))
            assertNotNull(heads.take(again) { 0L })
        }
}
