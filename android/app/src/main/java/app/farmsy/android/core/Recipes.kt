package app.farmsy.android.core

import io.github.jan.supabase.postgrest.from
import io.github.jan.supabase.postgrest.query.Columns
import io.github.jan.supabase.postgrest.query.Order
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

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
    @SerialName("recipe_ingredients") val ingredients: List<Ing> = emptyList(),
) {
    @Serializable
    data class Ing(@SerialName("product_id") val productId: String? = null)

    val productIds: List<String> get() = ingredients.mapNotNull { it.productId }.distinct().sorted()

    val imageUrl: String? get() = imagePath?.takeIf { it.isNotEmpty() }?.let {
        if (it.startsWith("http")) it else "${Backend.SUPABASE_URL}/storage/v1/object/public/$it"
    }

    /** Card-size photo (480×360) next to the 1200×900 one: `/full/` becomes `/card/`. */
    val thumbUrl: String? get() = imagePath?.takeIf { "/full/" in it }
        ?.let { copy(imagePath = it.replace("/full/", "/card/")).imageUrl } ?: imageUrl

    fun title(lang: String): String = title[lang] ?: title["nl"] ?: slug
}

enum class RecipeSegment { IN_SEASON, DISHES, PRESERVES, STORAGE }

data class RecipeFilter(
    val segment: RecipeSegment = RecipeSegment.IN_SEASON,
    val vegetarian: Boolean = false,
    val quick: Boolean = false,
    val course: String? = null,
    /** Free text from the search field: searches every recipe, segment and course step aside. */
    val query: String = "",
) {
    val showsCourses get() = segment == RecipeSegment.IN_SEASON || segment == RecipeSegment.DISHES

    fun apply(all: List<Recipe>, month: Int): List<Recipe> {
        val q = ProductMatch.fold(query.trim())
        if (q.isNotEmpty()) return all.filter { r ->
            (!vegetarian || r.vegetarian) &&
                (!quick || (r.minutes ?: Int.MAX_VALUE) < 30) &&
                (r.title.values.any { q in ProductMatch.fold(it) } || r.productIds.any { q in ProductMatch.fold(it) })
        }
        return all.filter { r ->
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

/** Published recipes, read once per launch (paged, see loadIfNeeded). */
object RecipesStore {
    private val _all = MutableStateFlow<List<Recipe>?>(null)   // null = not loaded yet
    val all: StateFlow<List<Recipe>?> = _all
    private val _failed = MutableStateFlow(false)
    /** True after a load attempt failed (not cancelled); reset at the start of each attempt. */
    val failed: StateFlow<Boolean> = _failed

    private const val PAGE = 1000L

    suspend fun loadIfNeeded() {
        if (_all.value != null) return
        _failed.value = false
        try {
            // Server caps a select at 1000 rows (max_rows), so page until an empty
            // page. Not a short one: a lower cap would make the first page look
            // like the last and silently cut the list.
            val rows = mutableListOf<Recipe>()
            while (true) {
                val from = rows.size.toLong()
                val page = supabase.from("recipes")
                    .select(Columns.list("id", "slug", "kind", "course", "vegetarian", "months", "is_free", "title", "minutes", "image_path", "recipe_ingredients(product_id)")) {
                        order("slug", Order.ASCENDING)
                        range(from, from + PAGE - 1)
                    }
                    .decodeList<Recipe>()
                if (page.isEmpty()) break
                rows += page
            }
            _all.value = rows
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Leave _all null so the next call retries.
            _failed.value = true
        }
    }
}

/** Home and Discover picks. Pure, so they test without a store. */
object RecipePicks {
    fun freeOfMonth(all: List<Recipe>, month: Int): Recipe? =
        all.firstOrNull { it.isFree && it.kind == "dish" && month in it.months }

    fun cookThisSeason(all: List<Recipe>, month: Int): List<Recipe> {
        val dishes = all.filter { it.kind == "dish" && month in it.months }
        return (dishes.filter { it.isFree } + dishes.filter { !it.isFree }).take(3)
    }

    fun lockedInSeason(all: List<Recipe>, month: Int, week: Int, limit: Int): List<Recipe> {
        val pool = all.filter { !it.isFree && it.kind == "dish" && month in it.months }
        if (pool.isEmpty()) return emptyList()
        return (0 until minOf(limit, pool.size)).map { pool[(week + it) % pool.size] }
    }

    fun count(all: List<Recipe>, productId: String): Int = all.count { productId in it.productIds }
}

/** The parts of a recipe the list doesn't load. `body` is null when RLS hides it (locked, non-member). */
data class RecipeDetail(
    val intro: Map<String, String>,
    val atTheFarm: Map<String, String>?,
    val serves: Int?,
    val ingredients: List<Ingredient>,
    val body: Body?,
) {
    @Serializable
    data class Ingredient(val position: Int = 0, val amount: String? = null, val label: Map<String, String> = emptyMap())
    @Serializable
    data class Body(val steps: List<Map<String, String>> = emptyList(), val tips: List<Map<String, String>> = emptyList())
}

@Serializable
private data class RecipeDetailRow(
    val intro: Map<String, String> = emptyMap(),
    @SerialName("at_the_farm") val atTheFarm: Map<String, String>? = null,
    val serves: Int? = null,
    @SerialName("recipe_ingredients") val ingredients: List<RecipeDetail.Ingredient> = emptyList(),
    @SerialName("recipe_bodies") val bodies: JsonElement? = null,
) {
    fun toDetail(): RecipeDetail {
        // PostgREST embeds a one-to-one table as an object; tolerate an array or null too.
        val one = when (bodies) {
            is JsonObject -> bodies
            is JsonArray -> bodies.firstOrNull() as? JsonObject
            else -> null
        }
        val body = one?.let { runCatching { lenientJson.decodeFromJsonElement(RecipeDetail.Body.serializer(), it) }.getOrNull() }
        return RecipeDetail(intro, atTheFarm, serves, ingredients.sortedBy { it.position }, body)
    }
}

suspend fun RecipesStore.detail(id: String): RecipeDetail =
    supabase.from("recipes")
        .select(Columns.raw("intro,at_the_farm,serves,recipe_ingredients(position,amount,label),recipe_bodies(steps,tips)")) {
            filter { eq("id", id) }
        }
        .decodeSingle<RecipeDetailRow>().toDetail()
