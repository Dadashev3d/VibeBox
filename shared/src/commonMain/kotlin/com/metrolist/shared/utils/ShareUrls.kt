package com.metrolist.shared.utils

import com.metrolist.shared.settings.Settings
import com.metrolist.shared.settings.SongShareLink
import io.ktor.http.Url

/**
 * Links for other people. By default they lead to the page of VibeBox, where one can choose between VibeBox and YouTube:
 * a youtube.com link belongs to YouTube, and the phone opens it there without asking.
 */
object ShareUrls {
    private const val MUSIC_DOMAIN = "https://music.youtube.com"
    private const val PAGE_HOST = "dadashev3d.github.io"
    private const val PAGE = "https://$PAGE_HOST/VibeBox/"

    private val opensPage: Boolean get() = Settings.shared.songShareLink == SongShareLink.VIBEBOX.name

    /** Link for sharing a song in the format chosen in settings. song.link has no timestamps, so those stay on YouTube Music. */
    fun song(
        videoId: String,
        startSeconds: Long? = null,
    ): String =
        when {
            opensPage -> "$PAGE?v=$videoId" + (startSeconds?.let { "&t=${it.coerceAtLeast(0)}" } ?: "")
            startSeconds == null && Settings.shared.songShareLink == SongShareLink.SONG_LINK.name -> "https://song.link/y/$videoId"
            else -> youtubeMusicSong(videoId, startSeconds)
        }

    /** song.link knows no podcasts. */
    fun episode(videoId: String): String = if (opensPage) song(videoId) else youtubeMusicSong(videoId)

    fun youtubeMusicSong(
        videoId: String,
        startSeconds: Long? = null,
    ): String = "$MUSIC_DOMAIN/watch?v=$videoId" + (startSeconds?.let { "&t=${it.coerceAtLeast(0)}s" } ?: "")

    fun party(
        roomCode: String,
        usePartyParam: Boolean = true,
    ): String =
        if (usePartyParam) {
            "https://metrolist.cc/party?r=$roomCode"
        } else {
            "https://metrolist.cc/listen?code=$roomCode"
        }

    fun playlist(playlistId: String): String =
        playlistId.removePrefix("VL").let { if (opensPage) "$PAGE?list=$it" else "$MUSIC_DOMAIN/playlist?list=$it" }

    fun album(albumId: String): String = if (opensPage) "$PAGE?album=$albumId" else youtubeMusicAlbum(albumId)

    fun youtubeMusicAlbum(albumId: String): String = "$MUSIC_DOMAIN/browse/$albumId"

    fun artist(artistId: String): String = if (opensPage) "$PAGE?artist=$artistId" else "$MUSIC_DOMAIN/channel/$artistId"

    fun podcast(podcastId: String): String = if (opensPage) "$PAGE?podcast=$podcastId" else "$MUSIC_DOMAIN/browse/$podcastId"

    /** The YouTube Music address behind a link to the page of VibeBox. */
    internal fun behindPage(url: Url): String? {
        if (url.host.lowercase() != PAGE_HOST || !url.encodedPath.startsWith("/VibeBox")) return null

        fun id(name: String) = url.parameters[name]?.takeIf(pageId::matches)
        id("v")?.let { return youtubeMusicSong(it, url.parameters["t"]?.removeSuffix("s")?.toLongOrNull()) }
        id("list")?.let { return "$MUSIC_DOMAIN/playlist?list=$it" }
        id("artist")?.let { return "$MUSIC_DOMAIN/channel/$it" }
        return (id("album") ?: id("podcast"))?.let { "$MUSIC_DOMAIN/browse/$it" }
    }

    private val pageId = Regex("^[A-Za-z0-9_-]{1,128}$")
}
