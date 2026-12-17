package app.farmsy.android.features.recipes

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.outlined.WifiOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import app.farmsy.android.LocalSession
import app.farmsy.android.R
import app.farmsy.android.core.AnalyticsEvent
import app.farmsy.android.core.AnalyticsProp
import app.farmsy.android.core.AnalyticsValue
import app.farmsy.android.core.ProductInterest
import app.farmsy.android.core.Observability
import app.farmsy.android.core.Recipe
import app.farmsy.android.core.RecipeDetail
import app.farmsy.android.core.RecipesStore
import app.farmsy.android.core.detail
import app.farmsy.android.features.map.ProUpsellSheet
import app.farmsy.android.ui.theme.EmptyState
import app.farmsy.android.ui.theme.FarmsyColors
import app.farmsy.android.ui.theme.IconButton
import app.farmsy.android.ui.theme.PillButton
import app.farmsy.android.ui.theme.PillSize
import app.farmsy.android.ui.theme.Radius
import app.farmsy.android.ui.theme.Space
import app.farmsy.android.ui.theme.TextRole
import app.farmsy.android.ui.theme.glassSurface
import app.farmsy.android.ui.theme.role
import kotlinx.coroutines.CancellationException
import java.util.Locale

/**
 * A recipe's photo, meta and ingredients, then the method (member) or a Plus lock panel.
 * Server RLS decides which: `detail.body` is null when the method is hidden.
 * Sign-in from the nested Plus sheet works as from the shell: the root auth sheet is shown last, so it lands on top.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RecipeDetailSheet(recipe: Recipe, onDismiss: () -> Unit) {
    val profile by LocalSession.current.profile.collectAsState()
    val hasFullAccess = profile?.hasFullAccess == true
    var detail by remember { mutableStateOf<RecipeDetail?>(null) }
    var failed by remember { mutableStateOf(false) }
    var attempt by remember { mutableIntStateOf(0) }
    var viewed by remember { mutableStateOf(false) }
    var showPlus by remember { mutableStateOf(false) }

    // Reload when membership flips (a purchase while the sheet is open) or on retry.
    LaunchedEffect(hasFullAccess, attempt) {
        failed = false
        try {
            detail = RecipesStore.detail(recipe.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            failed = true
            return@LaunchedEffect
        }
        if (!viewed) {
            viewed = true
            Observability.capture(
                AnalyticsEvent.RECIPE_VIEWED,
                mapOf(AnalyticsProp.RECIPE to recipe.slug, AnalyticsProp.LOCKED to (detail?.body == null).toString()),
            )
            ProductInterest.bump(recipe.productIds, ProductInterest.Kind.recipe)
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = FarmsyColors.cream,
        shape = RoundedCornerShape(topStart = Radius.sheet, topEnd = Radius.sheet),
        dragHandle = null,
    ) {
        RecipeDetailContent(recipe, detail, failed, onRetry = { attempt++ }, onUnlock = { showPlus = true }, onClose = onDismiss)
    }
    if (showPlus) ProUpsellSheet(trigger = AnalyticsValue.Trigger.RECIPE, onDismiss = { showPlus = false })
}

@Composable
private fun RecipeDetailContent(
    recipe: Recipe, detail: RecipeDetail?, failed: Boolean,
    onRetry: () -> Unit, onUnlock: () -> Unit, onClose: () -> Unit,
) {
    val lang = Locale.getDefault().language
    fun text(d: Map<String, String>) = d[lang] ?: d["nl"] ?: d.values.firstOrNull().orEmpty()

    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(bottom = Space.s8),
        verticalArrangement = Arrangement.spacedBy(Space.s4)) {
        Box {
            RecipeImage(recipe.imageUrl, 0.dp)
            IconButton(Icons.Filled.Close, stringResource(R.string.close), overMedia = true, small = true,
                modifier = Modifier.align(Alignment.TopEnd).padding(Space.s3), onClick = onClose)
        }
        Column(Modifier.padding(horizontal = Space.s4), verticalArrangement = Arrangement.spacedBy(Space.s4)) {
            Text(recipe.title(lang), style = role(TextRole.HEADING), color = FarmsyColors.ink)
            val meta = listOfNotNull(
                recipe.minutes?.let { "$it min" },
                detail?.serves?.let { stringResource(R.string.n_people_arg, it) },
            )
            if (meta.isNotEmpty()) Text(meta.joinToString(" · "), style = role(TextRole.CAPTION), color = FarmsyColors.inkMuted)

            when {
                detail != null -> {
                    val body = detail.body
                    if (body != null) Text(text(detail.intro), style = role(TextRole.BODY), color = FarmsyColors.ink)
                    Section(stringResource(R.string.recipe_ingredients)) {
                        detail.ingredients.forEach { ing ->
                            Text(listOfNotNull(ing.amount, text(ing.label)).joinToString(" "), style = role(TextRole.BODY), color = FarmsyColors.ink)
                        }
                    }
                    if (body != null) {
                        Section(stringResource(R.string.recipe_method)) {
                            body.steps.forEachIndexed { i, step ->
                                Row(horizontalArrangement = Arrangement.spacedBy(Space.s3)) {
                                    Text("${i + 1}", style = role(TextRole.SUBHEADING), color = FarmsyColors.farmGreen, modifier = Modifier.width(24.dp))
                                    Text(text(step), style = role(TextRole.BODY), color = FarmsyColors.ink)
                                }
                            }
                        }
                        if (body.tips.isNotEmpty()) Section(stringResource(R.string.recipe_tips)) {
                            body.tips.forEach { Text(text(it), style = role(TextRole.BODY), color = FarmsyColors.ink) }
                        }
                        detail.atTheFarm?.let { farm ->
                            Box(Modifier.fillMaxWidth().background(FarmsyColors.creamFill, RoundedCornerShape(Radius.tile)).padding(Space.s4)) {
                                Section(stringResource(R.string.recipe_at_the_farm)) { Text(text(farm), style = role(TextRole.BODY), color = FarmsyColors.ink) }
                            }
                        }
                    } else {
                        Column(
                            Modifier.fillMaxWidth().glassSurface(RoundedCornerShape(Radius.tile)).padding(Space.s6),
                            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(Space.s3),
                        ) {
                            Icon(Icons.Filled.Lock, null, tint = FarmsyColors.ink)
                            Text(stringResource(R.string.recipe_method_locked), style = role(TextRole.SUBHEADING), color = FarmsyColors.ink)
                            PillButton(stringResource(R.string.recipe_unlock_all), size = PillSize.MEDIUM, onClick = onUnlock)
                        }
                    }
                }
                failed -> EmptyState(Icons.Outlined.WifiOff, stringResource(R.string.recipes_load_failed), "",
                    stringResource(R.string.try_again) to onRetry)
                else -> Box(Modifier.fillMaxWidth().padding(top = Space.s8), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = FarmsyColors.farmGreen)
                }
            }
        }
    }
}

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Space.s2)) {
        Text(title, style = role(TextRole.SUBHEADING), color = FarmsyColors.ink)
        content()
    }
}

private val sampleRecipe = Recipe(
    id = "1", slug = "pompoensoep", kind = "dish", months = listOf(10, 11),
    title = mapOf("nl" to "Pompoensoep met gerookte kaas"), minutes = 35,
)
private fun sampleDetail(unlocked: Boolean) = RecipeDetail(
    intro = mapOf("nl" to "Een romige soep voor de eerste koude dagen."),
    atTheFarm = mapOf("nl" to "Vraag de boer naar de oudste pompoen."), serves = 4,
    ingredients = listOf(
        RecipeDetail.Ingredient(1, "1 kg", mapOf("nl" to "pompoen")),
        RecipeDetail.Ingredient(2, "150 g", mapOf("nl" to "gerookte kaas")),
    ),
    body = if (unlocked) RecipeDetail.Body(
        steps = listOf(mapOf("nl" to "Snijd de pompoen en bak aan."), mapOf("nl" to "Voeg water toe en kook gaar.")),
        tips = listOf(mapOf("nl" to "Bewaar tot drie dagen in de koelkast.")),
    ) else null,
)

@Preview(showBackground = true, heightDp = 800)
@Composable
private fun RecipeDetailLockedPreview() = RecipeDetailContent(sampleRecipe, sampleDetail(false), false, {}, {}, {})

@Preview(showBackground = true, heightDp = 800)
@Composable
private fun RecipeDetailUnlockedPreview() = RecipeDetailContent(sampleRecipe, sampleDetail(true), false, {}, {}, {})

@Preview(showBackground = true)
@Composable
private fun RecipeCardPreview() = Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
    RecipeCard(sampleRecipe, false, Modifier.width(170.dp))
    RecipeCard(sampleRecipe, true, Modifier.width(170.dp))
}
