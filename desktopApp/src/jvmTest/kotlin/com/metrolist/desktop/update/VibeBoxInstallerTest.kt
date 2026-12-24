package com.metrolist.desktop.update

import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.exists
import kotlin.io.path.writeText
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

private const val WINDOWS_FILE = "VibeBox-Windows.zip"
private const val RELEASES = "https://github.com/Dadashev3d/VibeBox/releases"

class VibeBoxInstallerTest {
    private val root = Files.createTempDirectory("vibebox")
    private val app = root.resolve("app folder").createDirectories()
    private val cache = root.resolve("cache").createDirectories()
    private val stage = app.resolve(VibeBoxInstaller.STAGE_NAME)
    private var requests = 0
    private val client =
        OkHttpClient
            .Builder()
            .addInterceptor {
                requests++
                throw IOException("offline")
            }.build()

    @AfterTest
    fun clean() {
        root.toFile().deleteRecursively()
    }

    private fun digest(fill: Char) = "sha256:" + fill.toString().repeat(64)

    private fun release(digest: String) =
        GitHubDesktopRelease(
            tagName = "v99.0.0",
            draft = false,
            prerelease = false,
            assets =
                listOf(
                    GitHubDesktopAsset(
                        WINDOWS_FILE,
                        "uploaded",
                        1_000,
                        digest,
                        "$RELEASES/download/v99.0.0/$WINDOWS_FILE",
                    ),
                ),
        )

    private fun put(
        path: Path,
        text: String,
    ) {
        path.parent.createDirectories()
        path.writeText(text)
    }

    private fun prepared(digest: String) {
        put(stage.resolve("new/VibeBox.exe"), "x")
        put(stage.resolve("new/app/VibeBox.cfg"), "[JavaOptions]\njava-options=-Djpackage.app-version=99.0.0\n")
        put(stage.resolve("new/runtime/lib/modules"), "x")
        put(stage.resolve("new/runtime/bin/server/jvm.dll"), "x")
        put(stage.resolve("ready.txt"), digest)
    }

    @Test
    fun filesPreparedBeforeARestartAreNotDownloadedAgain() =
        runBlocking {
            prepared(digest('a'))
            val installer = VibeBoxInstaller(app, cache, client)
            assertFalse(installer.finishPrevious())
            installer.prepare(release(digest('a'))) {}
            assertEquals(0, requests)
            assertTrue(stage.resolve("new/VibeBox.exe").exists())
        }

    @Test
    fun anotherPackageIsDownloadedAnew() =
        runBlocking {
            prepared(digest('a'))
            val installer = VibeBoxInstaller(app, cache, client)
            assertFailsWith<UpdateException> { installer.prepare(release(digest('b'))) {} }
            assertEquals(1, requests)
            assertFalse(stage.exists())
        }

    @Test
    fun unfinishedAndFailedUpdatesAreRemoved() =
        runBlocking {
            val installer = VibeBoxInstaller(app, cache, client)
            prepared(digest('a'))
            Files.delete(stage.resolve("ready.txt"))
            assertFalse(installer.finishPrevious())
            assertFalse(stage.exists())

            prepared(digest('a'))
            put(cache.resolve("result.txt"), "failed")
            assertTrue(installer.finishPrevious())
            assertFalse(stage.exists())
        }
}
