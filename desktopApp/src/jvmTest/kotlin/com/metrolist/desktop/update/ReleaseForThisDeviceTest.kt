package com.metrolist.desktop.update

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ReleaseForThisDeviceTest {
    private fun release(
        tag: String,
        vararg files: String,
    ) = GitHubDesktopRelease(
        tagName = tag,
        draft = false,
        prerelease = false,
        assets =
            files.map {
                val url = "https://github.com/Dadashev3d/VibeBox/releases/download/$tag/$it"
                GitHubDesktopAsset(it, "uploaded", 1, "sha256:" + "0".repeat(64), url)
            },
    )

    @Test
    fun releaseMadeOnlyForThePhoneIsPassedBy() {
        val releases = listOf(release("v14.2.20", "VibeBox.apk"), release("v14.2.19", "VibeBox.apk", "VibeBox-Windows.zip"))
        assertEquals("14.2.19", DesktopUpdateManager.availableUpdate(releases, "14.2.18")?.version)
        assertNull(DesktopUpdateManager.availableUpdate(releases, "14.2.19"))
    }
}
