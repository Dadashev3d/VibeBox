package com.metrolist.desktop.utils

import kotlin.test.Test
import kotlin.test.assertEquals

class StartupPreloadTest {
    @Test
    fun readsTheClassListInOrderWithoutNotesAndLambdas() {
        val list =
            """
            # NOTE: Do not modify this file.
            java/lang/Object id: 0
            com/metrolist/desktop/MainKt id: 1
            @lambda-proxy com/metrolist/desktop/MainKt run
            sun/awt/X id: 2
            kotlin/Unit id: 3
            """.trimIndent()
        val found = mutableListOf<String>()
        StartupPreload.earlyClasses(list.byteInputStream(), 3, found::add)
        assertEquals(listOf("com.metrolist.desktop.MainKt", "sun.awt.X"), found)
    }
}
