package app.farmsy.android.features.recipes

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.outlined.Eco
import androidx.compose.material.icons.outlined.Restaurant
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
import androidx.compose.ui.layout.layout
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.farmsy.android.LocalSession
import app.farmsy.android.R
import app.farmsy.android.core.AnalyticsValue
import app.farmsy.android.core.Recipe
import app.farmsy.android.core.RecipeFilter
import app.farmsy.android.core.RecipeSegment
import app.farmsy.android.core.RecipesStore
import app.farmsy.android.features.main.LocalShell
import app.farmsy.android.ui.theme.Chip
import app.farmsy.android.ui.theme.EmptyState
import app.farmsy.android.ui.theme.FarmsyColors
import app.farmsy.android.ui.theme.Radius
import app.farmsy.android.ui.theme.ScreenHeader
import app.farmsy.android.ui.theme.Space
import app.farmsy.android.ui.theme.StretchySegmentedControl
import app.farmsy.android.ui.theme.TabBarInset
import app.farmsy.android.ui.theme.TextRole
import app.farmsy.android.ui.theme.glassSurface
import app.farmsy.android.ui.theme.rememberTapHaptic
import app.farmsy.android.ui.theme.role
import kotlinx.coroutines.launch
import java.util.Calendar
import java.util.Locale

/** The Recipes tab: stretchy segment filter, chips, two-column grid. Free recipes open for everyone, the rest are Plus. */
@Composable
fun RecipesScreen() {
    val shell = LocalShell.current
    val profile by LocalSession.current.profile.collectAsState()
    val hasFullAccess = profile?.hasFullAccess == true
    val all by RecipesStore.all.collectAsState()
    val failed by RecipesStore.failed.collectAsState()
    val scope = rememberCoroutineScope()
    var filter by remember { mutableStateOf(RecipeFilter()) }
    val month = remember { Calendar.getInstance().get(Calendar.MONTH) + 1 }
    val lang = remember { Locale.getDefault().language }
    val tap = rememberTapHaptic()

    LaunchedEffect(Unit) { RecipesStore.loadIfNeeded() }
    val loaded = all
    val shown = remember(loaded, filter, month) { loaded?.let { filter.apply(it, month) }.orEmpty() }
    val full = GridItemSpan(2)

    LazyVerticalGrid(
        columns = GridCells.Fixed(2),
        modifier = Modifier.fillMaxSize().background(FarmsyColors.cream).statusBarsPadding(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(start = Space.s4, end = Space.s4, bottom = TabBarInset.content),
        horizontalArrangement = Arrangement.spacedBy(Space.s3),
        verticalArrangement = Arrangement.spacedBy(Space.s3),
    ) {
        item(span = { full }) {
            Column(verticalArrangement = Arrangement.spacedBy(Space.s4)) {
                // ScreenHeader pads itself by s4; cancel the grid's own padding for this one row.
                Box(Modifier.layout { m, c ->
                    val pad = Space.s4.roundToPx()
                    val p = m.measure(c.copy(maxWidth = c.maxWidth + 2 * pad))
                    layout(c.maxWidth, p.height) { p.place(-pad, 0) }
                }) { ScreenHeader(stringResource(R.string.recipes)) }
                StretchySegmentedControl(RecipeSegment.entries, filter.segment, { filter = filter.copy(segment = it) }) { segmentTitle(it) }
                LazyRow(horizontalArrangement = Arrangement.spacedBy(Space.s2)) {
                    item { Chip(stringResource(R.string.recipes_vegetarian), selected = filter.vegetarian) { filter = filter.copy(vegetarian = !filter.vegetarian) } }
                    item { Chip(stringResource(R.string.recipes_under_30), selected = filter.quick) { filter = filter.copy(quick = !filter.quick) } }
                    if (filter.showsCourses) {
                        items(RecipeFilter.COURSES) { c ->
                            Chip(courseTitle(c), selected = filter.course == c) {
                                filter = filter.copy(course = if (filter.course == c) null else c)
                            }
                        }
                    }
                }
            }
        }
        when {
            failed -> item(span = { full }) {
                EmptyState(
                    Icons.Outlined.WifiOff, stringResource(R.string.recipes_load_failed), "",
                    stringResource(R.string.try_again) to { scope.launch { RecipesStore.loadIfNeeded() } },
                )
            }
            loaded == null -> item(span = { full }) {
                Box(Modifier.fillMaxWidth().padding(top = Space.s12), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = FarmsyColors.farmGreen) }
            }
            shown.isEmpty() -> item(span = { full }) {
                EmptyState(Icons.Outlined.Restaurant, stringResource(R.string.recipes_empty_title), stringResource(R.string.recipes_empty_text))
            }
            else -> items(shown, key = { it.id }) { r ->
                val locked = !r.isFree && !hasFullAccess
                RecipeCard(r, lang, locked) {
                    tap()
                    if (locked) shell.openPlus(AnalyticsValue.Trigger.RECIPE)
                    // Unlocked: opens the recipe detail (separate spec); nothing yet.
                }
            }
        }
    }
}

@Composable
private fun RecipeCard(r: Recipe, lang: String, locked: Boolean, onClick: () -> Unit) {
    Column(
        Modifier.clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClick),
        verticalArrangement = Arrangement.spacedBy(Space.s2),
    ) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(1f).background(FarmsyColors.creamFill, RoundedCornerShape(Radius.tile)),
            contentAlignment = Alignment.Center,
        ) {
            // ponytail: placeholder tile; wire an image loader once the image_path storage format is known.
            Icon(Icons.Outlined.Restaurant, null, tint = FarmsyColors.inkFaint, modifier = Modifier.size(28.dp))
            if (locked) {
                Box(
                    Modifier.align(Alignment.TopEnd).padding(Space.s2).glassSurface(CircleShape).padding(6.dp),
                ) {
                    Icon(Icons.Filled.Lock, stringResource(R.string.locked), tint = FarmsyColors.ink, modifier = Modifier.size(12.dp))
                }
            }
        }
        Text(r.title(lang), style = role(TextRole.SUBHEADING), color = FarmsyColors.ink, maxLines = 2)
        Row(horizontalArrangement = Arrangement.spacedBy(Space.s2), verticalAlignment = Alignment.CenterVertically) {
            r.minutes?.let { Text("$it min", style = role(TextRole.CAPTION), color = FarmsyColors.inkMuted) }
            if (r.vegetarian) Icon(Icons.Outlined.Eco, null, tint = FarmsyColors.inkMuted, modifier = Modifier.size(14.dp))
        }
    }
}

@Composable
private fun segmentTitle(s: RecipeSegment): String = stringResource(
    when (s) {
        RecipeSegment.IN_SEASON -> R.string.recipes_segment_in_season
        RecipeSegment.DISHES -> R.string.recipes_dishes
        RecipeSegment.PRESERVES -> R.string.preserving
        RecipeSegment.STORAGE -> R.string.recipes_storing
    },
)

@Composable
private fun courseTitle(c: String): String = stringResource(
    when (c) {
        "soup" -> R.string.recipes_course_soup
        "main" -> R.string.recipes_course_main
        "salad_side" -> R.string.recipes_course_salad_side
        "breakfast_lunch" -> R.string.recipes_course_breakfast_lunch
        "sweet" -> R.string.recipes_course_sweet
        else -> R.string.recipes_course_leftovers
    },
)
