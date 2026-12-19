package com.metrolist.shared.api

import com.metrolist.shared.api.YouTubeResponseParser.findFirstObject
import com.metrolist.shared.api.YouTubeResponseParser.parseItem
import com.metrolist.shared.model.ArtistItem
import com.metrolist.shared.model.ArtistTiny
import com.metrolist.shared.model.SongItem
import com.metrolist.shared.model.YTItem
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

internal object YouTubeSearchParser {
    internal fun parseCardShelfItem(cardShelf: JsonObject): YTItem? =
        parseItem(
            buildJsonObject {
                cardShelf["title"]?.jsonObject?.let { put("title", it) }
                val nav =
                    cardShelf["onTap"]?.jsonObject
                        ?: cardShelf["title"]
                            ?.jsonObject
                            ?.get("runs")
                            ?.jsonArray
                            ?.getOrNull(0)
                            ?.jsonObject
                            ?.get("navigationEndpoint")
                            ?.jsonObject
                if (nav != null) put("navigationEndpoint", nav)
                cardShelf["thumbnail"]?.jsonObject?.let { put("thumbnail", it) }
                cardShelf["subtitle"]?.jsonObject?.let {
                    put("subtitle", if (nav?.findFirstObject("watchEndpoint") != null) it.withoutCardTypeLabel() else it)
                }
                cardShelf["badges"]?.let { put("badges", it) }
                cardShelf["subtitleBadges"]?.let { put("subtitleBadges", it) }
            },
        )

    /**
     * Songs under an artist card read "<localized type> • <duration>" plus a play count and name no artist.
     * Only the English type is recognised by the item parser, so drop the label here and use the card's artist.
     */
    internal fun parseCardRow(
        row: JsonObject,
        cardItem: YTItem?,
    ): YTItem? {
        val item =
            row["musicResponsiveListItemRenderer"]?.jsonObject
                ?: row["musicTwoRowItemRenderer"]?.jsonObject
                ?: row
        val parsed = parseItem(item)
        if (parsed !is SongItem || cardItem !is ArtistItem || parsed.artists.any { it.id != null }) return parsed

        val columns = item["flexColumns"]?.jsonArray.orEmpty()
        var playCount: String? = null
        val metadataColumns =
            columns.drop(1).mapIndexedNotNull { index, column ->
                val text = column.flexColumnText() ?: return@mapIndexedNotNull column
                val runs = text["runs"]?.jsonArray.orEmpty()
                val plain = runs.joinToString("") { it.runText() }.trim()
                when {
                    index == 0 -> column.withFlexColumnText(text.withoutCardTypeLabel())

                    runs.none { it.jsonObject["navigationEndpoint"] != null } && plain.firstOrNull()?.isDigit() == true -> {
                        playCount = plain
                        null
                    }

                    else -> column
                }
            }
        val song =
            if (columns.size < 2) {
                parsed
            } else {
                parseItem(JsonObject(item + ("flexColumns" to JsonArray(columns.take(1) + metadataColumns)))) as? SongItem ?: parsed
            }
        return song.copy(
            artists = song.artists.ifEmpty { listOf(ArtistTiny(cardItem.id, cardItem.title, cardItem.thumbnail)) },
            playCountText = song.playCountText ?: playCount,
        )
    }

    private fun JsonElement.runText(): String = jsonObject["text"]?.jsonPrimitive?.contentOrNull.orEmpty()

    private fun JsonElement.flexColumnText(): JsonObject? =
        jsonObject["musicResponsiveListItemFlexColumnRenderer"]?.jsonObject?.get("text")?.jsonObject

    private fun JsonElement.withFlexColumnText(text: JsonObject): JsonObject {
        val key = "musicResponsiveListItemFlexColumnRenderer"
        return JsonObject(jsonObject + (key to JsonObject(jsonObject.getValue(key).jsonObject + ("text" to text))))
    }

    private fun JsonObject.withoutCardTypeLabel(): JsonObject {
        val runs = get("runs")?.jsonArray ?: return this
        val separator =
            runs.indexOfFirst {
                it.jsonObject["text"]
                    ?.jsonPrimitive
                    ?.contentOrNull
                    ?.contains('•') == true
            }
        val typeRuns = if (separator < 0) runs else runs.take(separator + 1)
        if (typeRuns.any { it.jsonObject["navigationEndpoint"] != null }) return this
        if (separator < 0) return JsonObject(this + ("runs" to JsonArray(emptyList())))
        // Card subtitles start with a localized row type before the first bullet.
        val boundary = runs[separator].jsonObject
        val remainingText =
            boundary["text"]
                ?.jsonPrimitive
                ?.contentOrNull
                .orEmpty()
                .substringAfter('•')
                .trimStart()
        val metadataRuns =
            buildList {
                if (remainingText.isNotBlank()) add(JsonObject(boundary + ("text" to JsonPrimitive(remainingText))))
                addAll(runs.drop(separator + 1))
            }
        return JsonObject(this + ("runs" to JsonArray(metadataRuns)))
    }

    internal suspend fun parseSearchResponse(
        response: JsonObject,
        completeCardItem: suspend (YTItem) -> YTItem = { it },
    ): List<YTItem> {
        val items = mutableListOf<YTItem>()
        val contents =
            response["contents"]
                ?.jsonObject
                ?.get("tabbedSearchResultsRenderer")
                ?.jsonObject
                ?.get("tabs")
                ?.jsonArray
                ?.getOrNull(0)
                ?.jsonObject
                ?.get("tabRenderer")
                ?.jsonObject
                ?.get("content")
                ?.jsonObject
                ?.get("sectionListRenderer")
                ?.jsonObject
                ?.get("contents")
                ?.jsonArray
                ?: response["contents"]
                    ?.jsonObject
                    ?.get("sectionListRenderer")
                    ?.jsonObject
                    ?.get("contents")
                    ?.jsonArray

        contents?.forEach { section ->
            val sectionObj = section.jsonObject

            val cardShelf = sectionObj["musicCardShelfRenderer"]?.jsonObject
            if (cardShelf != null) {
                val cardItem = parseCardShelfItem(cardShelf)
                if (cardItem != null) items.add(completeCardItem(cardItem))

                cardShelf["contents"]?.jsonArray?.forEach { item ->
                    val ytItem = parseCardRow(item.jsonObject, cardItem)
                    if (ytItem != null) items.add(ytItem)
                }
                return@forEach
            }

            val shelf = sectionObj["musicShelfRenderer"]?.jsonObject
            if (shelf != null) {
                shelf["contents"]?.jsonArray?.forEach { item ->
                    val ytItem = parseItem(item.jsonObject)
                    if (ytItem != null) items.add(ytItem)
                }
            } else {
                val itemSection = sectionObj["itemSectionRenderer"]?.jsonObject
                itemSection?.get("contents")?.jsonArray?.forEach { item ->
                    val itemObj = item.jsonObject
                    val ytItem =
                        parseItem(
                            itemObj["musicResponsiveListItemRenderer"]?.jsonObject
                                ?: itemObj["musicTwoRowItemRenderer"]?.jsonObject
                                ?: itemObj["musicNavigationButtonRenderer"]?.jsonObject
                                ?: itemObj,
                        )
                    if (ytItem != null) items.add(ytItem)
                }
            }
        }
        return items
    }
}
