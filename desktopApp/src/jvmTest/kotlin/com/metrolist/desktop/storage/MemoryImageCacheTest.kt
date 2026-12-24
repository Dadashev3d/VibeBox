package com.metrolist.desktop.storage

import coil3.disk.DiskCache
import com.metrolist.shared.storage.MemoryImageCache
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MemoryImageCacheTest {
    private val cache = MemoryImageCache(100)

    private fun DiskCache.Editor.write(
        metadata: String?,
        data: String?,
    ) = apply {
        metadata?.let { text -> cache.fileSystem.write(this.metadata) { writeUtf8(text) } }
        data?.let { text -> cache.fileSystem.write(this.data) { writeUtf8(text) } }
    }

    private fun put(
        key: String,
        metadata: String?,
        data: String?,
    ) = assertNotNull(cache.openEditor(key)).write(metadata, data).commit()

    private fun DiskCache.Snapshot.text() = cache.fileSystem.read(metadata) { readUtf8() } to cache.fileSystem.read(data) { readUtf8() }

    private fun read(key: String) = cache.openSnapshot(key)?.use { it.text() }

    @Test
    fun keepsWhatWasNotRewritten() {
        put("a", "meta", "picture")
        put("a", "new", null)
        assertEquals("new" to "picture", read("a"))
        assertEquals(10, cache.size)
    }

    @Test
    fun readerKeepsItsPictureWhileTheEntryChanges() {
        put("a", "m", "old")
        val reader = assertNotNull(cache.openSnapshot("a"))
        put("a", "m", "new")
        cache.remove("a")
        assertEquals("m" to "old", reader.text())
        reader.close()
        assertNull(read("a"))
        assertEquals(0, cache.size)
        assertTrue(cache.fileSystem.list(cache.directory).isEmpty())
    }

    @Test
    fun oneEditorPerKeyAndAbortChangesNothing() {
        put("a", "m", "old")
        val editor = assertNotNull(cache.openEditor("a"))
        assertNull(cache.openEditor("a"))
        editor.write("x", "y").abort()
        assertEquals("m" to "old", read("a"))
        assertNotNull(cache.openSnapshot("a")?.closeAndOpenEditor()).abort()
        assertTrue(cache.fileSystem.list(cache.directory).isEmpty())
    }

    @Test
    fun dropsTheLongestUnusedFirst() {
        put("a", null, "a".repeat(40))
        put("b", null, "b".repeat(40))
        assertNotNull(read("a"))
        put("c", null, "c".repeat(40))
        assertNull(read("b"))
        assertNotNull(read("a"))
        assertNotNull(read("c"))
        assertEquals(80, cache.size)
    }

    @Test
    fun tooBigPictureIsShownButNotKept() {
        put("a", null, "a")
        val editor = assertNotNull(cache.openEditor("big")).write(null, "x".repeat(200))
        assertEquals(200, assertNotNull(editor.commitAndOpenSnapshot()).use { it.text().second.length })
        assertNull(read("big"))
        assertNotNull(read("a"))
    }

    @Test
    fun writesNothingToDisk() {
        put("a", "m", "d")
        cache.openSnapshot("a")!!.use { assertFalse(File(it.data.toString()).exists()) }
        cache.shutdown()
        assertNull(cache.openEditor("a"))
        assertNull(read("a"))
    }
}
