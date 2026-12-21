package app.farmsy.android.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class SeasonNoticeTest {
    private fun item(slug: String, months: List<Int> = listOf(4, 5, 6)) =
        SeasonalItem(slug, slug, slug, months = months, peak = listOf(5), terms = listOf(slug))

    private fun feed(hero: SeasonalItem?, arriving: List<SeasonalItem>) = SeasonFeed(
        week = 20, month = 5, hero = hero?.let { SeasonHero.of(it, null) }, arriving = arriving,
        trending = SeasonFeed.Trending("season"),
    )

    @Test fun heroFirst() {
        val p = SeasonNotice.pick(feed(item("asperges"), listOf(item("aardbeien"))), emptySet(), "nl") { 4 }
        assertEquals(SeasonNotice.Pick("asperges", "asperges", 4), p)
    }

    @Test fun skipsAnnouncedAndFarmlessThenFallsToArriving() {
        val f = feed(item("asperges"), listOf(item("asperges"), item("rabarber"), item("aardbeien")))
        val p = SeasonNotice.pick(f, setOf("asperges"), "nl") { if (it.slug == "rabarber") 0 else null }
        assertEquals(SeasonNotice.Pick("aardbeien", "aardbeien", null), p)   // unknown count still goes
    }

    @Test fun nothingNewMeansNoNotification() {
        assertNull(SeasonNotice.pick(feed(item("asperges"), emptyList()), setOf("asperges"), "nl") { 3 })
        assertNull(SeasonNotice.pick(feed(null, emptyList()), emptySet(), "nl") { 3 })
        assertNull(SeasonNotice.pick(feed(item("eieren", (1..12).toList()), emptyList()), emptySet(), "nl") { 3 })
    }

    @Test fun nextSaturdayMorning() {
        val ams = ZoneId.of("Europe/Amsterdam")
        fun at(s: String) = ZonedDateTime.of(java.time.LocalDateTime.parse(s), ams)
        assertEquals(at("2026-12-26T09:30"), SeasonNotice.nextFire(at("2026-12-21T13:00")))   // Monday
        assertEquals(at("2027-01-02T09:30"), SeasonNotice.nextFire(at("2026-12-26T10:00")))   // Saturday, after
        assertEquals(at("2027-01-02T09:30"), SeasonNotice.nextFire(at("2026-12-26T09:30")))   // never twice a week
        assertEquals(at("2026-12-26T09:30"), SeasonNotice.nextFire(at("2026-12-26T08:00")))   // Saturday, before
    }

    @Test fun settleCountsOnlyFiredNotifications() {
        assertNull(SeasonNotice.settle(listOf("a"), "b|2000", 1000))
        assertEquals(listOf("a", "b"), SeasonNotice.settle(listOf("a"), "b|900", 1000))
        assertNull(SeasonNotice.settle(listOf("a"), null, 1000))
        val full = (1..12).map { "$it" }
        assertEquals(full.drop(1) + "x", SeasonNotice.settle(full, "x|1", 1000))
    }
}
