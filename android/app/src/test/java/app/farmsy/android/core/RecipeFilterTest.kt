package app.farmsy.android.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RecipeFilterTest {
    private fun r(slug: String, kind: String, course: String? = null, veg: Boolean = false,
                  months: List<Int> = listOf(12), minutes: Int? = 45) =
        Recipe(id = slug, slug = slug, kind = kind, course = course, vegetarian = veg, months = months,
               isFree = false, title = mapOf("nl" to slug), minutes = minutes, imagePath = null)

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
}
