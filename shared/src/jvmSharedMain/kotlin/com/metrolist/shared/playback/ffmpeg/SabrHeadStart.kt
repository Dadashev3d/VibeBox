package com.metrolist.shared.playback.ffmpeg

import com.metrolist.innertubex.sabr.SabrBootstrap
import com.metrolist.innertubex.sabr.SabrChunk
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.consumeAsFlow
import kotlinx.coroutines.launch
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.TimeMark
import kotlin.time.TimeSource

/**
 * Opens the SABR streams of the songs around the current one before they are asked for and keeps their first seconds in
 * memory. A stream is told that playback stands at zero, so it stops by itself once its readahead is full, and it goes on
 * from there when the song is played.
 */
internal class SabrHeadStart(
    private val scope: CoroutineScope,
    private val lifetime: Duration = 5.minutes,
    private val timeSource: TimeSource = TimeSource.Monotonic,
) {
    private class Head(
        val bootstrap: SabrBootstrap,
        var nonce: String?,
        val opened: TimeMark,
    ) {
        val chunks = Channel<SabrChunk>(MAX_CHUNKS)
        lateinit var job: Job

        @Volatile
        var position: () -> Long = { 0L }

        @Volatile
        var failed = false

        fun close() {
            job.cancel()
            chunks.cancel()
        }
    }

    private val heads = ArrayDeque<Head>()

    fun prepare(
        bootstrap: SabrBootstrap,
        nonce: String? = null,
        open: (playbackPositionMs: () -> Long) -> Flow<SabrChunk>,
    ) = synchronized(heads) {
        dropStale()
        if (heads.any { it.bootstrap.isSameStream(bootstrap) }) return@synchronized
        while (heads.size >= MAX_HEADS) heads.removeFirst().close()
        val head = Head(bootstrap, nonce, timeSource.markNow())
        head.job =
            scope.launch {
                try {
                    open { head.position() }.collect { head.chunks.send(it) }
                    head.chunks.close()
                } catch (cancelled: CancellationException) {
                    head.chunks.cancel(cancelled)
                    throw cancelled
                } catch (error: Exception) {
                    // Before the song is played this only means that it opens the usual way.
                    head.failed = true
                    head.chunks.close(error)
                }
            }
        heads.addLast(head)
    }

    /** The playback nonce the prepared stream of [bootstrap] was opened with. It is given out once, as one nonce is one playback. */
    fun claimNonce(bootstrap: SabrBootstrap): String? =
        synchronized(heads) {
            dropStale()
            heads.firstOrNull { it.bootstrap.isSameStream(bootstrap) }?.let { head -> head.nonce.also { head.nonce = null } }
        }

    /** The prepared stream of [bootstrap], now following [playbackPositionMs], or null when there is none. */
    fun take(
        bootstrap: SabrBootstrap,
        playbackPositionMs: () -> Long,
    ): Flow<SabrChunk>? =
        synchronized(heads) {
            dropStale()
            val head = heads.firstOrNull { it.bootstrap.isSameStream(bootstrap) } ?: return null
            heads.remove(head)
            head.position = playbackPositionMs
            // Ending the collection cancels the channel, and with it the request behind it.
            head.chunks.consumeAsFlow()
        }

    fun clear() =
        synchronized(heads) {
            heads.forEach { it.close() }
            heads.clear()
        }

    // Copies of one player response differ only in the nonce inside the address and share the same configuration array.
    private fun SabrBootstrap.isSameStream(other: SabrBootstrap): Boolean =
        copy(serverAbrStreamingUrl = "") == other.copy(serverAbrStreamingUrl = "")

    private fun dropStale() {
        heads.filter { it.failed || it.opened.elapsedNow() > lifetime }.forEach {
            heads.remove(it)
            it.close()
        }
    }

    private companion object {
        const val MAX_HEADS = 4
        const val MAX_CHUNKS = 64
    }
}
