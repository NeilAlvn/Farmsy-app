package app.farmsy.android.core

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class SeasonFeedTest {
    private val json = Json { ignoreUnknownKeys = true }
    private fun item(slug: String, months: List<Int>, peak: List<Int>) = json.decodeFromString<SeasonalItem>(
        """{"slug":"$slug","nl":"$slug","en":"$slug","months":$months,"peak":$peak,"category":"produce","image":null,"storage":null,"note":null,"terms":["$slug"],"now":true}""")

    @Test fun decodesFeed() {
        val f = json.decodeFromString<SeasonFeed>("""
          {"week":51,"month":12,"hero":{"slug":"boerenkool","nl":"Boerenkool","en":"Kale","months":[11,12,1,2],"peak":[12,1],
           "category":"produce","image":"boerenkool","storage":null,"note":null,"terms":["boerenkool"],"now":true,"recipe":"stamppot"},
           "arriving":[],"leaving":[],"trending":{"source":"season","items":[]},"recipes":[]}""")
        assertEquals("boerenkool", f.hero?.slug)
        assertEquals("stamppot", f.hero?.recipe)
        assertFalse(f.trending.isInterest)
    }

    @Test fun fallbackBuildsFromSeasons() {
        val items = listOf(item("a", listOf(11, 12), listOf(12)), item("b", listOf(12, 1), listOf(12)), item("c", (1..12).toList(), listOf(12)))
        val f = SeasonFeed.fallback(items, 12, emptyList(), 0)
        assertEquals("a", f.hero?.slug)
        assertEquals(listOf("b"), f.arriving.map { it.slug })
        assertEquals(listOf("a"), f.leaving.map { it.slug })
        assertEquals(listOf("b"), f.trending.items.map { it.slug })   // the hero is left out
    }

    @Test fun customListItemsAreNotCounted() {
        assertEquals(listOf("pompoen"), ProductInterest.countable(listOf("custom:zeep", "pompoen", "Bad")))
    }
}
