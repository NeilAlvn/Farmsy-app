package app.farmsy.android.core

import app.farmsy.android.BuildConfig
import io.github.jan.supabase.postgrest.postgrest
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.time.LocalDate
import java.time.temporal.IsoFields

// The Season tab's content, as GET /api/season-feed serves it — the Android
// twin of iOS SeasonFeed.swift. When the fetch fails the same shape is built
// from what Home and Discover already loaded, so the tab is never empty.

/** The seasonal item fields, flat, plus the slug of a recipe that uses it. */
@Serializable
data class SeasonHero(
    val slug: String,
    val nl: String,
    val en: String,
    val months: List<Int> = emptyList(),
    val peak: List<Int> = emptyList(),
    val category: String = "",
    val image: String? = null,
    val storage: String? = null,
    val note: String? = null,
    val terms: List<String> = emptyList(),
    val now: Boolean = false,
    val recipe: String? = null,
) {
    val item: SeasonalItem get() = SeasonalItem(slug, nl, en, months, peak, category, image, storage, note, terms, now)

    companion object {
        fun of(i: SeasonalItem, recipe: String?) =
            SeasonHero(i.slug, i.nl, i.en, i.months, i.peak, i.category, i.image, i.storage, i.note, i.terms, i.now, recipe)
    }
}

@Serializable
data class SeasonFeed(
    val week: Int,
    val month: Int,
    val hero: SeasonHero? = null,
    val arriving: List<SeasonalItem> = emptyList(),
    val leaving: List<SeasonalItem> = emptyList(),
    val trending: Trending,
    val recipes: List<Recipe> = emptyList(),
) {
    @Serializable
    data class Trending(val source: String, val items: List<SeasonalItem> = emptyList()) {
        val isInterest: Boolean get() = source == "interest"
    }

    companion object {
        fun fallback(seasons: List<SeasonalItem>, month: Int, recipes: List<Recipe>, week: Int): SeasonFeed {
            val news = seasons.filter { it.months.size < 12 }
            val prev = if (month == 1) 12 else month - 1
            val next = if (month == 12) 1 else month + 1
            val peak = news.filter { month in it.peak }.sortedBy { it.slug }
            val cook = recipes.filter { month in it.months }
                .sortedWith(compareByDescending<Recipe> { it.isFree }.thenBy { it.title["nl"] ?: "" })
            val hero = if (peak.isEmpty()) null else peak[week % peak.size]
            // Without the hero, or the list would open with it.
            val rest = peak.filter { it.slug != hero?.slug }
            val rotated = if (rest.isEmpty()) emptyList() else (0 until minOf(5, rest.size)).map { rest[(week + it) % rest.size] }
            return SeasonFeed(
                week = week, month = month,
                hero = hero?.let { h -> SeasonHero.of(h, cook.firstOrNull { h.slug in it.productIds }?.slug) },
                arriving = news.filter { month in it.months && prev !in it.months },
                leaving = news.filter { month in it.months && next !in it.months },
                trending = Trending("season", rotated),
                recipes = cook.take(10),
            )
        }
    }
}

object SeasonFeedStore {
    private val _feed = MutableStateFlow<SeasonFeed?>(null)
    val feed: StateFlow<SeasonFeed?> = _feed.asStateFlow()
    private val _failed = MutableStateFlow(false)
    val failed: StateFlow<Boolean> = _failed.asStateFlow()
    private var fetchedAt = 0L

    suspend fun load() {
        if (_feed.value != null && System.currentTimeMillis() - fetchedAt < 3_600_000) return
        val fetched = runCatching {
            val resp = httpClient.get("${Backend.WEB_API}/season-feed")
            if (resp.status.value != 200) null else lenientJson.decodeFromString<SeasonFeed>(resp.bodyAsText())
        }.getOrNull()
        if (fetched != null) {
            _feed.value = fetched; fetchedAt = System.currentTimeMillis(); _failed.value = false
            return
        }
        Seasons.loadIfNeeded()
        RecipesStore.loadIfNeeded()
        val items = Seasons.items.value
        if (items.isEmpty()) { _failed.value = _feed.value == null; return }
        val week = LocalDate.now().get(IsoFields.WEEK_OF_WEEK_BASED_YEAR)
        _feed.value = SeasonFeed.fallback(items, Seasons.month.value, RecipesStore.all.value ?: emptyList(), week)
        _failed.value = false
    }
}

/** The anonymous interest counter behind "Veel bekeken deze week" (web 093).
 *  Fire and forget; never in debug builds so testing does not move the ranking. */
object ProductInterest {
    @Suppress("EnumEntryName")
    enum class Kind { recipe, list }

    private val slug = Regex("^[a-z0-9]+(-[a-z0-9]+)*$")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun countable(ids: List<String>): List<String> = ids.filter { slug.matches(it) }.distinct().sorted().take(20)

    fun bump(ids: List<String>, kind: Kind) {
        if (BuildConfig.DEBUG) return
        val ok = countable(ids)
        if (ok.isEmpty()) return
        scope.launch {
            runCatching {
                supabase.postgrest.rpc("bump_product_interest", buildJsonObject {
                    put("ids", JsonArray(ok.map(::JsonPrimitive)))
                    put("kind", kind.name)
                })
            }
        }
    }
}
