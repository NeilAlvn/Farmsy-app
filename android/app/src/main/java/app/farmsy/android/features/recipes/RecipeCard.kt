package app.farmsy.android.features.recipes

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.outlined.Eco
import androidx.compose.material.icons.outlined.Restaurant
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.farmsy.android.R
import app.farmsy.android.core.Recipe
import app.farmsy.android.ui.theme.FarmsyColors
import app.farmsy.android.ui.theme.Radius
import app.farmsy.android.ui.theme.Space
import app.farmsy.android.ui.theme.TextRole
import app.farmsy.android.ui.theme.glassSurface
import app.farmsy.android.ui.theme.role
import coil.compose.SubcomposeAsyncImage
import java.util.Locale

/** One recipe tile: 4:3 photo, title, minutes. Locked recipes get a glass lock badge. Tap handling is the caller's. */
@Composable
fun RecipeCard(recipe: Recipe, locked: Boolean, modifier: Modifier = Modifier) {
    val lang = Locale.getDefault().language
    Column(modifier, verticalArrangement = Arrangement.spacedBy(Space.s2)) {
        Box(Modifier.fillMaxWidth()) {
            RecipeImage(recipe.thumbUrl, Radius.tile)
            if (locked) {
                Box(Modifier.align(Alignment.TopEnd).padding(Space.s2).glassSurface(CircleShape).padding(6.dp)) {
                    Icon(Icons.Filled.Lock, stringResource(R.string.locked), tint = FarmsyColors.ink, modifier = Modifier.size(12.dp))
                }
            }
        }
        Text(recipe.title(lang), style = role(TextRole.SUBHEADING), color = FarmsyColors.ink, maxLines = 2)
        Row(horizontalArrangement = Arrangement.spacedBy(Space.s2), verticalAlignment = Alignment.CenterVertically) {
            recipe.minutes?.let { Text("$it min", style = role(TextRole.CAPTION), color = FarmsyColors.inkMuted) }
            if (recipe.vegetarian) Icon(Icons.Outlined.Eco, null, tint = FarmsyColors.inkMuted, modifier = Modifier.size(14.dp))
        }
    }
}

/** 4:3 photo; the fork-and-knife tile is both the empty and the failure state. */
@Composable
fun RecipeImage(url: String?, radius: androidx.compose.ui.unit.Dp) {
    val tile = @Composable {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Icon(Icons.Outlined.Restaurant, null, tint = FarmsyColors.inkFaint, modifier = Modifier.size(28.dp))
        }
    }
    Box(Modifier.fillMaxWidth().aspectRatio(4f / 3f).clip(RoundedCornerShape(radius)).background(FarmsyColors.creamFill)) {
        if (url == null) tile() else SubcomposeAsyncImage(
            model = url, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize(),
            loading = { tile() }, error = { tile() },
        )
    }
}
