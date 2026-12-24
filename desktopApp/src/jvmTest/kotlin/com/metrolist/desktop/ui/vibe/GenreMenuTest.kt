package com.metrolist.desktop.ui.vibe

import com.metrolist.shared.model.BrowseItem
import com.metrolist.shared.model.HomeSection
import kotlin.test.Test
import kotlin.test.assertEquals

class GenreMenuTest {
    private fun page(title: String) = BrowseItem(id = "FEmusic_moods_and_genres_category", title = title, params = title)

    @Test
    fun moodsAreLeftOut() {
        val moods = HomeSection(title = "Настроения и события", items = listOf(page("Сон")))
        val genres = HomeSection(title = "Жанры", items = listOf(page("Джаз")))
        assertEquals(listOf("Джаз"), listOf(genres, moods).genrePages().map { it.title })
        assertEquals(listOf("Джаз"), listOf(moods, genres.copy(title = "?")).genrePages().map { it.title })
        assertEquals(emptyList(), emptyList<HomeSection>().genrePages())
    }

    @Test
    fun genresAreTranslatedSortedAndNotRepeated() {
        val list =
            genreList(
                pages = listOf(page("Rock"), page("Джаз"), page("Hip-hop")),
                names = listOf("rock|Рок", "hip-hop|Хип-хоп"),
                more = listOf("Афро-хаус|afro house", "рок|rock music"),
            )
        assertEquals(listOf("Афро-хаус", "Джаз", "Рок", "Хип-хоп"), list.map { it.title })
        assertEquals("afro house", list.first().query)
        assertEquals("Rock", list[2].page?.params)
    }
}
