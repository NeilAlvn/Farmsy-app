package app.farmsy.android.features.season

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.outlined.WifiOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.farmsy.android.LocalSession
import app.farmsy.android.R
import app.farmsy.android.core.AnalyticsEvent
import app.farmsy.android.core.AnalyticsProp
import app.farmsy.android.core.Observability
import app.farmsy.android.core.Recipe
import app.farmsy.android.core.RecipesStore
import app.farmsy.android.core.SeasonFeed
import app.farmsy.android.core.SeasonFeedStore
import app.farmsy.android.core.SeasonHero
import app.farmsy.android.core.SeasonalItem
import app.farmsy.android.core.ShoppingItems
import app.farmsy.android.features.discover.monthName
import app.farmsy.android.features.main.AppTab
import app.farmsy.android.features.main.LocalShell
import app.farmsy.android.features.recipes.RecipeCard
import app.farmsy.android.features.recipes.RecipeDetailSheet
import app.farmsy.android.ui.ProductImage
import app.farmsy.android.ui.theme.Badge
import app.farmsy.android.ui.theme.EmptyState
import app.farmsy.android.ui.theme.FarmsyColors
import app.farmsy.android.ui.theme.PillButton
import app.farmsy.android.ui.theme.PillSize
import app.farmsy.android.ui.theme.PillVariant
import app.farmsy.android.ui.theme.Radius
import app.farmsy.android.ui.theme.ScreenHeader
import app.farmsy.android.ui.theme.SectionHeader
import app.farmsy.android.ui.theme.Space
import app.farmsy.android.ui.theme.TabBarInset
import app.farmsy.android.ui.theme.TextRole
import app.farmsy.android.ui.theme.rememberTapHaptic
import app.farmsy.android.ui.theme.role
import app.farmsy.android.ui.theme.tapCard
import kotlinx.coroutines.launch

/// The Season tab: what is good this week, what people look at, what to cook.
/// The Android twin of iOS SeasonScreen.swift. Every product opens the one
/// product sheet; later each product gets an "order from the farmer" button.
@Composable
fun SeasonScreen() {
    val shell = LocalShell.current
    val context = LocalContext.current
    val language = remember { ShoppingItems.language(context) }
    val profile by LocalSession.current.profile.collectAsState()
    val hasFullAccess = profile?.hasFullAccess == true
    val feed by SeasonFeedStore.feed.collectAsState()
    val failed by SeasonFeedStore.failed.collectAsState()
    val scope = rememberCoroutineScope()
    val tap = rememberTapHaptic()
    var openRecipe by remember { mutableStateOf<Recipe?>(null) }

    LaunchedEffect(Unit) { SeasonFeedStore.load() }
    openRecipe?.let { RecipeDetailSheet(it, onDismiss = { openRecipe = null }) }

    fun track(slug: String, block: String) =
        Observability.capture(AnalyticsEvent.SEASON_ITEM_TAPPED, mapOf(AnalyticsProp.PRODUCT to slug, AnalyticsProp.BLOCK to block))
    fun product(slug: String, block: String) { tap(); track(slug, block); shell.openProduct(slug) }
    fun recipe(r: Recipe, block: String) { tap(); track(r.slug, block); openRecipe = r }

    LazyColumn(
        Modifier.fillMaxSize().background(FarmsyColors.cream).statusBarsPadding(),
        contentPadding = PaddingValues(bottom = TabBarInset.content),
    ) {
        item { ScreenHeader(stringResource(R.string.season)) }
        val f = feed
        when {
            f != null -> {
                item {
                    Text(
                        stringResource(R.string.season_week, f.week, monthName(f.month).let { if (language == "nl") it.lowercase() else it }),
                        style = role(TextRole.BODY_SM), color = FarmsyColors.inkMuted,
                        modifier = Modifier.padding(horizontal = Space.s4),
                    )
                }
                f.hero?.let { h -> item { HeroCard(h, f, language, onProduct = { product(it, "hero") }, onRecipe = { recipe(it, "hero") }) } }
                rail(R.string.season_just_in, f.arriving, language) { product(it, "arriving") }
                rail(R.string.season_nearly_over, f.leaving, language) { product(it, "leaving") }
                if (f.trending.items.isNotEmpty()) {
                    item {
                        Box(Modifier.padding(horizontal = Space.s4)) {
                            SectionHeader(stringResource(if (f.trending.isInterest) R.string.season_most_viewed else R.string.at_its_best_now))
                        }
                    }
                    itemsIndexed(f.trending.items, key = { _, it -> "t-" + it.slug }) { i, item ->
                        Row(
                            Modifier.fillMaxWidth().tapCard { product(item.slug, "trending") }.padding(horizontal = Space.s4, vertical = Space.s1),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(Space.s3),
                        ) {
                            Text("${i + 1}", style = role(TextRole.HEADING), color = FarmsyColors.inkMuted, modifier = Modifier.width(24.dp))
                            ProductImage(item.imageSlug, item.emoji, 48.dp, corner = Radius.thumb)
                            Text(item.label(language), style = role(TextRole.BODY), color = FarmsyColors.ink)
                            Spacer(Modifier.weight(1f))
                            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = FarmsyColors.inkMuted)
                        }
                    }
                }
                if (f.recipes.isNotEmpty()) {
                    item {
                        Box(Modifier.padding(horizontal = Space.s4)) {
                            SectionHeader(
                                stringResource(R.string.season_cook),
                                stringResource(R.string.all_recipes) to { shell.showTab(AppTab.RECIPES) },
                            )
                        }
                    }
                    item {
                        LazyRow(contentPadding = PaddingValues(horizontal = Space.s4), horizontalArrangement = Arrangement.spacedBy(Space.s3)) {
                            items(f.recipes, key = { it.id }) { r ->
                                RecipeCard(r, locked = !r.isFree && !hasFullAccess, modifier = Modifier.width(160.dp).tapCard { recipe(r, "recipes") })
                            }
                        }
                    }
                }
            }
            failed -> item {
                EmptyState(
                    Icons.Outlined.WifiOff, stringResource(R.string.season_load_failed), "",
                    stringResource(R.string.try_again) to { scope.launch { SeasonFeedStore.load() } },
                )
            }
            else -> item {
                Box(Modifier.fillMaxWidth().padding(top = Space.s12), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = FarmsyColors.farmGreen)
                }
            }
        }
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.rail(
    title: Int, items: List<SeasonalItem>, language: String, onTap: (String) -> Unit,
) {
    if (items.isEmpty()) return
    item { Box(Modifier.padding(horizontal = Space.s4)) { SectionHeader(stringResource(title)) } }
    item {
        LazyRow(contentPadding = PaddingValues(horizontal = Space.s4), horizontalArrangement = Arrangement.spacedBy(Space.s3)) {
            items(items, key = { it.slug }) { item ->
                Column(
                    Modifier.width(96.dp).tapCard { onTap(item.slug) },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(Space.s2),
                ) {
                    ProductImage(item.imageSlug, item.emoji, 96.dp, corner = Radius.tile)
                    Text(item.label(language), style = role(TextRole.CAPTION), color = FarmsyColors.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
private fun HeroCard(hero: SeasonHero, feed: SeasonFeed, language: String, onProduct: (String) -> Unit, onRecipe: (Recipe) -> Unit) {
    val item = hero.item
    val all by RecipesStore.all.collectAsState()
    val recipe = hero.recipe?.let { slug -> feed.recipes.firstOrNull { it.slug == slug } ?: all?.firstOrNull { it.slug == slug } }
    Column(
        Modifier.padding(start = Space.s4, end = Space.s4, top = Space.s4).fillMaxWidth()
            .background(FarmsyColors.surface, RoundedCornerShape(Radius.card)).padding(Space.s4),
        verticalArrangement = Arrangement.spacedBy(Space.s3),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(Space.s3)) {
            ProductImage(item.imageSlug, item.emoji, 112.dp, corner = Radius.tile)
            Column(verticalArrangement = Arrangement.spacedBy(Space.s1)) {
                Badge(stringResource(R.string.at_its_best_now), fill = FarmsyColors.vivid, ink = FarmsyColors.ink)
                Text(item.label(language), style = role(TextRole.TITLE), color = FarmsyColors.ink)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(Space.s2)) {
            PillButton(stringResource(R.string.season_at_farms), PillVariant.PRIMARY, PillSize.MEDIUM) { onProduct(item.slug) }
            recipe?.let { r -> PillButton(stringResource(R.string.season_recipe), PillVariant.SECONDARY, PillSize.MEDIUM) { onRecipe(r) } }
        }
    }
}
