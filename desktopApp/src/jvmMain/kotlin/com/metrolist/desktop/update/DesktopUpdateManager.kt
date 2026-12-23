/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.metrolist.desktop.update

import com.metrolist.shared.BuildConfig
import com.metrolist.shared.network.sharedOkHttpClient
import com.metrolist.shared.settings.Settings
import com.metrolist.shared.update.NIGHTLY_TAG
import com.metrolist.shared.update.ReleaseVersion
import com.metrolist.shared.update.checkNightly
import com.metrolist.shared.update.followsNightlyUpdates
import com.metrolist.shared.utils.OsUtil
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.Request
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest

object DesktopUpdateManager {
    private const val API_BASE = "https://api.github.com/repos/Dadashev3d/VibeBox"
    internal const val RELEASES_URL = "$API_BASE/releases?per_page=50"

    private val client = sharedOkHttpClient
    private val json = Json { ignoreUnknownKeys = true }

    /** Only looks at the VibeBox releases. Nothing is downloaded or installed here. */
    suspend fun check(): Result<List<GitHubDesktopRelease>> =
        withContext(Dispatchers.IO) {
            runCatching { parseReleases(fetchReleases()).filterNot { it.isNightly } }
                .onFailure { if (it is CancellationException) throw it }
        }

    private fun fetchReleases(): String {
        val request =
            Request
                .Builder()
                .url(RELEASES_URL)
                .header("Accept", "application/vnd.github+json")
                .header("X-GitHub-Api-Version", "2022-11-28")
                .header("User-Agent", "VibeBox-Desktop/${BuildConfig.APP_VERSION}")
                .build()
        return client.newCall(request).execute().use { response ->
            check(response.isSuccessful) { "GitHub returned ${response.code}" }
            checkNotNull(response.body).string()
        }
    }

    internal fun parseReleases(releasesJson: String): List<GitHubDesktopRelease> =
        json
            .decodeFromString<List<GitHubDesktopRelease>>(releasesJson)
            .filter { !it.draft && (ReleaseVersion.parse(it.version) != null || it.isNightly) }
            .sortedByDescending { ReleaseVersion.parse(it.version) }

    /** The nightly when it differs from the installed package and this platform has a build. */
    internal fun newNightly(
        releases: List<GitHubDesktopRelease>,
        confirm: Boolean,
        currentVersion: String = BuildConfig.APP_VERSION,
    ): GitHubDesktopRelease? {
        val nightly = releases.firstOrNull { it.isNightly } ?: return null
        val asset = nightly.nightlyAsset ?: return null
        val result = checkNightly(currentVersion, nightly.targetCommit, asset.digest, Settings.shared.installedNightlyDigest)
        if (confirm) Settings.shared.installedNightlyDigest = result.installedDigest
        return nightly.takeIf { result.available }
    }

    internal fun availableUpdate(
        releases: List<GitHubDesktopRelease>,
        currentVersion: String = BuildConfig.APP_VERSION,
    ): GitHubDesktopRelease? =
        // A release made only for the phone has no Windows file and must not be offered here.
        releases.firstOrNull {
            !it.draft && !it.prerelease && it.windowsFile != null && isNewerDesktopVersion(it.version, currentVersion)
        }
            ?: newNightly(releases, confirm = true)
                ?.takeIf { followsNightlyUpdates(Settings.shared.updateChannel, BuildConfig.APP_VERSION) }

    internal fun findUpdate(
        releasesJson: String,
        currentVersion: String,
        includePrereleases: Boolean = true,
    ): GitHubDesktopRelease? =
        parseReleases(releasesJson)
            .firstOrNull { (includePrereleases || !it.prerelease) && isNewerDesktopVersion(it.version, currentVersion) }
}

@Serializable
data class GitHubDesktopRelease(
    @SerialName("tag_name") val tagName: String,
    val draft: Boolean,
    val prerelease: Boolean,
    val body: String? = null,
    @SerialName("published_at") val publishedAt: String? = null,
    val assets: List<GitHubDesktopAsset>,
    @SerialName("target_commitish") val targetCommit: String? = null,
) {
    val version: String get() = tagName.removePrefix("v")
    val isNightly: Boolean get() = tagName == NIGHTLY_TAG

    /** Nightlies share one tag, so their package digest tells them apart. */
    val updateKey: String get() = if (isNightly) "$NIGHTLY_TAG:${nightlyAsset?.digest}" else version

    // Nightly assets keep fixed names so their download links never change.
    val nightlyAsset: GitHubDesktopAsset?
        get() =
            assets.firstOrNull { asset ->
                asset.state == "uploaded" &&
                    when {
                        OsUtil.isWindows -> asset.name.endsWith("-windows.zip")
                        OsUtil.isMac -> asset.name.endsWith("-macos-${desktopArchitecture()}.dmg", ignoreCase = true)
                        else -> asset.name.endsWith("-linux-${desktopArchitecture()}.AppImage")
                    }
            }

    /**
     * The Windows build of VibeBox. Its address is checked, so nothing can come from another site, and a file without
     * a checksum is not offered.
     */
    val windowsFile: GitHubDesktopAsset?
        get() = vibeBoxFile(VIBEBOX_WINDOWS_FILE, MAX_WINDOWS_FILE_BYTES)

    /** What is inside [windowsFile], so that only the changed files are downloaded. Older releases have none. */
    val windowsList: GitHubDesktopAsset?
        get() = vibeBoxFile(VIBEBOX_WINDOWS_LIST, MAX_WINDOWS_LIST_BYTES)

    private fun vibeBoxFile(
        name: String,
        maxSize: Long,
    ): GitHubDesktopAsset? =
        assets.singleOrNull {
            it.name == name && it.state == "uploaded" && it.size in 1..maxSize &&
                it.downloadUrl == "$VIBEBOX_RELEASES/download/$tagName/$name" &&
                runCatching { parseGitHubSHA256(it.digest) }.isSuccess
        }
}

@Serializable
data class GitHubDesktopAsset(
    val name: String,
    val state: String,
    val size: Long,
    val digest: String? = null,
    @SerialName("browser_download_url") val downloadUrl: String,
)

internal fun parseGitHubSHA256(value: String?): ByteArray {
    val digest = value?.takeIf { it.startsWith("sha256:") }?.removePrefix("sha256:")
    require(digest != null && digest.length == 64 && digest.all { it.isDigit() || it.lowercaseChar() in 'a'..'f' }) {
        "The GitHub asset is missing a valid SHA-256 digest"
    }
    return digest.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
}

internal fun isNewerDesktopVersion(
    candidate: String,
    current: String,
): Boolean {
    val candidateVersion = ReleaseVersion.parse(candidate) ?: return false
    val currentVersion = ReleaseVersion.parse(current) ?: return false
    return candidateVersion > currentVersion
}

internal suspend fun copyVerifiedUpdate(
    input: InputStream,
    output: OutputStream,
    expectedSize: Long,
    expectedDigest: ByteArray,
    onProgress: (Int) -> Unit,
) {
    require(expectedSize > 0)
    val digest = MessageDigest.getInstance("SHA-256")
    var downloaded = 0L
    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
    onProgress(0)
    while (true) {
        currentCoroutineContext().ensureActive()
        val count = input.read(buffer)
        if (count < 0) break
        check(downloaded + count <= expectedSize) { "The download exceeded its expected size" }
        output.write(buffer, 0, count)
        digest.update(buffer, 0, count)
        downloaded += count
        onProgress(((downloaded * 100) / expectedSize).toInt())
    }
    currentCoroutineContext().ensureActive()
    check(downloaded == expectedSize) { "The download was incomplete" }
    check(MessageDigest.isEqual(digest.digest(), expectedDigest)) { "The SHA-256 verification failed" }
}

internal fun desktopUpdateCheckIsDue(
    lastAttempt: Long,
    now: Long,
): Boolean = lastAttempt !in 1..now || now - lastAttempt >= 60 * 60 * 1_000L

private const val VIBEBOX_RELEASES = "https://github.com/Dadashev3d/VibeBox/releases"
private const val VIBEBOX_WINDOWS_FILE = "VibeBox-Windows.zip"
private const val VIBEBOX_WINDOWS_LIST = "VibeBox-Windows.json"
private const val MAX_WINDOWS_LIST_BYTES = 4L * 1024 * 1024
private const val MAX_WINDOWS_FILE_BYTES = 600L * 1024 * 1024

private fun desktopArchitecture(): String =
    when (System.getProperty("os.arch").lowercase()) {
        "aarch64", "arm64" -> "arm64"
        else -> "x64"
    }
