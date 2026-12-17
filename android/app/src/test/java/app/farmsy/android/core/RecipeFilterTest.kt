package app.farmsy.android.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RecipeFilterTest {
    private fun r(slug: String, kind: String, course: String? = null, veg: Boolean = false,
                  months: List<Int> = listOf(12), minutes: Int? = 45,
                  free: Boolean = false, products: List<String> = emptyList()) =
        Recipe(id = slug, slug = slug, kind = kind, course = course, vegetarian = veg, months = months,
               isFree = free, title = mapOf("nl" to slug), minutes = minutes, imagePath = null,
               ingredients = products.map { Recipe.Ing(it) })

    private val all = listOf(
        r("stamppot", "dish", course = "main", months = listOf(11, 12, 1)),
        r("soep", "dish", course = "soup", veg = true, minutes = 25),
        r("aardbei-salade", "dish", course = "salad_side", veg = true, months = listOf(6), minutes = 10),
        r("jam", "preserve", months = listOf(6, 7)),
        r("kool-bewaren", "storage", months = listOf(10, 11, 12)),
    )
    private fun slugs(f: RecipeFilter, month: Int = 12) = f.apply(all, month).map { it.slug }

    @Test fun `in season is dishes whose months contain the current month`() =
        assertEquals(listOf("stamppot", "soep"), slugs(RecipeFilter()))

    @Test fun `each other segment picks its kind`() {
        assertEquals(listOf("stamppot", "soep", "aardbei-salade"), slugs(RecipeFilter(RecipeSegment.DISHES)))
        assertEquals(listOf("jam"), slugs(RecipeFilter(RecipeSegment.PRESERVES)))
        assertEquals(listOf("kool-bewaren"), slugs(RecipeFilter(RecipeSegment.STORAGE)))
    }

    @Test fun `chips combine with AND and null minutes is never quick`() {
        assertEquals(listOf("soep", "aardbei-salade"), slugs(RecipeFilter(RecipeSegment.DISHES, vegetarian = true)))
        assertEquals(listOf("soep"), slugs(RecipeFilter(RecipeSegment.DISHES, vegetarian = true, quick = true, course = "soup")))
        assertTrue(RecipeFilter(RecipeSegment.DISHES, quick = true).apply(listOf(r("x", "dish", minutes = null)), 12).isEmpty())
    }

    @Test fun `course is ignored where course chips are hidden`() {
        assertFalse(RecipeFilter(RecipeSegment.PRESERVES).showsCourses)
        assertEquals(listOf("jam"), slugs(RecipeFilter(RecipeSegment.PRESERVES, course = "soup")))
    }

    @Test fun `title falls back to nl then slug`() {
        val x = r("s", "dish").copy(title = mapOf("nl" to "Soep", "en" to "Soup"))
        assertEquals("Soup", x.title("en"))
        assertEquals("Soep", x.title("de"))
    }

    @Test fun `a drag position maps to a segment clamped at both ends`() {
        assertEquals(0, SegmentMath.index(-5f, 400f, 4))
        assertEquals(1, SegmentMath.index(150f, 400f, 4))
        assertEquals(3, SegmentMath.index(399f, 400f, 4))
        assertEquals(3, SegmentMath.index(900f, 400f, 4))
    }

    @Test fun `free of month picks the free dish for that month`() {
        val a = listOf(r("a", "dish"), r("b", "dish", free = true), r("c", "dish", months = listOf(1), free = true))
        assertEquals("b", RecipePicks.freeOfMonth(a, 12)?.slug)
        assertNull(RecipePicks.freeOfMonth(a, 3))
    }

    @Test fun `cook this season puts the free one first and stops at three`() {
        val a = listOf(r("a", "dish"), r("b", "dish"), r("c", "dish"), r("d", "dish", free = true), r("e", "preserve"))
        assertEquals(listOf("d", "a", "b"), RecipePicks.cookThisSeason(a, 12).map { it.slug })
    }

    @Test fun `locked in season rotates by week and skips free`() {
        val a = listOf(r("a", "dish"), r("b", "dish", free = true), r("c", "dish"), r("d", "dish"))
        assertEquals(listOf("a", "c"), RecipePicks.lockedInSeason(a, 12, 0, 2).map { it.slug })
        assertEquals(listOf("c", "d"), RecipePicks.lockedInSeason(a, 12, 1, 2).map { it.slug })
    }

    @Test fun `count for product counts recipes not ingredients`() {
        val a = listOf(r("a", "dish", products = listOf("pompoen", "ui")), r("b", "dish", products = listOf("pompoen")),
            r("c", "dish", products = listOf("ui")))
        assertEquals(2, RecipePicks.count(a, "pompoen"))
        assertEquals(0, RecipePicks.count(a, "prei"))
    }

    @Test fun `image url handles full url and storage path`() {
        val x = r("a", "dish")
        assertEquals("https://cdn.example/x.jpg", x.copy(imagePath = "https://cdn.example/x.jpg").imageUrl)
        assertEquals("${Backend.SUPABASE_URL}/storage/v1/object/public/recipe-images/a.jpg",
            x.copy(imagePath = "recipe-images/a.jpg").imageUrl)
        assertNull(x.imageUrl)
    }

    @Test fun `search spans every segment, matches title or product, keeps the chips`() {
        val list = all + r("hutspot", "dish", months = listOf(1), products = listOf("wortel"))
        assertEquals(listOf("kool-bewaren"), RecipeFilter(RecipeSegment.STORAGE, course = "soup", query = " KOOL ").apply(list, 12).map { it.slug })
        assertEquals(listOf("hutspot"), RecipeFilter(query = "wortel").apply(list, 12).map { it.slug })
        assertEquals(listOf("aardbei-salade"), RecipeFilter(vegetarian = true, query = "a").apply(list, 12).map { it.slug })
    }

    @Test fun `thumb url swaps full for card`() {
        val x = r("x", "dish").copy(imagePath = "recipe-images/full/x.webp")
        assertTrue(x.thumbUrl!!.endsWith("/recipe-images/card/x.webp"))
        val y = r("y", "dish").copy(imagePath = "recipe-images/a.jpg")
        assertEquals(y.imageUrl, y.thumbUrl)
    }
}
