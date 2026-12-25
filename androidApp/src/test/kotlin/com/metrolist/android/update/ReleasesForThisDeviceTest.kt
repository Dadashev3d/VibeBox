package com.metrolist.android.update

import org.junit.Assert.assertEquals
import org.junit.Test

class ReleasesForThisDeviceTest {
    private fun release(
        tag: String,
        vararg files: String,
        state: String = "uploaded",
    ) = GitHubRelease(
        tagName = tag,
        htmlUrl = "https://github.com/Dadashev3d/VibeBox/releases/tag/$tag",
        assets = files.map { GitHubReleaseAsset(it, state, 1, "sha256:0", "https://github.com/Dadashev3d/VibeBox/releases/download/$tag/$it") },
    )

    @Test
    fun releasesWithoutAnApkAreNotForThePhone() {
        val releases =
            listOf(
                release("v14.2.17", "VibeBox.apk", "VibeBox-Windows.zip"),
                release("v14.2.20", "VibeBox-Setup.exe", "VibeBox-Windows.zip", "VibeBox-Windows.json"),
                release("v14.2.19", "VibeBox.apk"),
                release("v14.2.21", "VibeBox.apk", state = "starter"),
                release("notes", "VibeBox.apk"),
            )
        assertEquals(listOf("14.2.19", "14.2.17"), AppUpdateManager.releasesForThisDevice(releases).map { it.version })
    }
}
