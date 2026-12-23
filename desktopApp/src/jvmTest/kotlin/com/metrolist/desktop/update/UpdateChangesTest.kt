package com.metrolist.desktop.update

import java.io.File
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class UpdateChangesTest {
    private fun file(
        name: String,
        offset: Long,
        packed: Long,
    ) = PackedFile(name, packed, "", offset, packed, false)

    @Test
    fun neighboursComeInOneRequest() {
        val near = file("b", 1_100, 50)
        val far = file("c", 10_000_000, 5)
        val first = file("a", 0, 1_000)
        assertEquals(listOf(listOf(first, near), listOf(far)), UpdateChanges.groupNeighbours(listOf(far, near, first)))
        assertEquals(emptyList(), UpdateChanges.groupNeighbours(emptyList()))
    }

    @Test
    fun filesThatOverlapAreNotJoined() {
        assertEquals(2, UpdateChanges.groupNeighbours(listOf(file("a", 0, 1_000), file("b", 500, 1_000))).size)
    }

    @Test
    fun theArchiveIsMadeWithTheOptionsOfTheProgram() {
        val options =
            listOf("-Xmx1g", "-Djava.class.path=x.jar", "-Xshare:auto", "-XX:SharedArchiveFile=C:\\a\\appcds-1.jsa", "-Dname=Моя \"музыка\"")
        val lines = FastStart.archiveArguments(options, "C:\\VibeBox\\app\\a.jar", Path.of("list.txt"), Path.of("new.jsa"))
        assertEquals("\"-Xmx1g\"", lines.first())
        assertTrue("\"-Dname=Моя \\\"музыка\\\"\"" in lines)
        assertTrue("\"-Xshare:dump\"" in lines && "\"-XX:SharedArchiveFile=new.jsa\"" in lines)
        assertTrue(lines.none { "appcds-1" in it || "-Djava.class.path" in it || "-Xshare:auto" in it })
        assertEquals(listOf("\"-cp\"", "\"C:\\\\VibeBox\\\\app\\\\a.jar\""), lines.takeLast(2))
    }

    @Test
    fun aChangedLibraryNeedsANewArchive() {
        val jar = File.createTempFile("vibebox", ".jar")
        try {
            val before = FastStart.describe(jar.path)
            jar.writeText("changed")
            assertNotEquals(before, FastStart.describe(jar.path))
        } finally {
            jar.delete()
        }
    }
}
