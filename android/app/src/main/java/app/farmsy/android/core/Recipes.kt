package app.farmsy.android.core

import io.github.jan.supabase.postgrest.from
import io.github.jan.supabase.postgrest.query.Columns
import io.github.jan.supabase.postgrest.query.Order
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** One published recipe (web migration 091), list columns only. */
@Serializable
data class Recipe(
    val id: String,
    val slug: String,
    val kind: String,            // dish | preserve | storage
    val course: String? = null,
    val vegetarian: Boolean = false,
    val months: List<Int>,
    @SerialName("is_free") val isFree: Boolean = false,
    val title: Map<String, String>,
    val minutes: Int? = null,
    @SerialName("image_path") val imagePath: String? = null,
) {
    fun title(lang: String): String = title[lang] ?: title["nl"] ?: slug
}

enum class RecipeSegment { IN_SEASON, DISHES, PRESERVES, STORAGE }

data class RecipeFilter(
    val segment: RecipeSegment = RecipeSegment.IN_SEASON,
    val vegetarian: Boolean = false,
    val quick: Boolean = false,
    val course: String? = null,
) {
    val showsCourses get() = segment == RecipeSegment.IN_SEASON || segment == RecipeSegment.DISHES

    fun apply(all: List<Recipe>, month: Int): List<Recipe> = all.filter { r ->
        val kindOk = when (segment) {
            RecipeSegment.IN_SEASON -> r.kind == "dish" && month in r.months
            RecipeSegment.DISHES -> r.kind == "dish"
            RecipeSegment.PRESERVES -> r.kind == "preserve"
            RecipeSegment.STORAGE -> r.kind == "storage"
        }
        kindOk &&
            (!vegetarian || r.vegetarian) &&
            (!quick || (r.minutes ?: Int.MAX_VALUE) < 30) &&
            (!showsCourses || course == null || r.course == course)
    }

    companion object {
        val COURSES = listOf("soup", "main", "salad_side", "breakfast_lunch", "sweet", "leftover")
    }
}

object SegmentMath {
    fun index(x: Float, width: Float, count: Int): Int {
        if (width <= 0f || count <= 0) return 0
        return (x / (width / count)).toInt().coerceIn(0, count - 1)
    }
}

/** Published recipes, read once per launch. ponytail: one query for all rows; page past a few thousand. */
object RecipesStore {
    private val _all = MutableStateFlow<List<Recipe>?>(null)   // null = not loaded yet
    val all: StateFlow<List<Recipe>?> = _all
    private val _failed = MutableStateFlow(false)
    /** True after a load attempt failed (not cancelled); reset at the start of each attempt. */
    val failed: StateFlow<Boolean> = _failed

    suspend fun loadIfNeeded() {
        if (_all.value != null) return
        _failed.value = false
        try {
            _all.value = supabase.from("recipes")
                .select(Columns.list("id", "slug", "kind", "course", "vegetarian", "months", "is_free", "title", "minutes", "image_path")) {
                    order("slug", Order.ASCENDING)
                }
                .decodeList<Recipe>()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Leave _all null so the next call retries.
            _failed.value = true
        }
    }
}
