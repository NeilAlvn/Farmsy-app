package app.farmsy.android.features.main

import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.ui.draw.clip
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import app.farmsy.android.R
import app.farmsy.android.features.profile.ProfileScreen
import app.farmsy.android.ui.theme.FarmsyColors
import app.farmsy.android.ui.theme.Radius
import app.farmsy.android.ui.theme.glassSurface
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** The menu: a frosted panel from the left over the current tab, holding the profile. */
@Composable
fun GlassMenu(open: Boolean, onClose: () -> Unit, onOpenPlus: () -> Unit) {
    BackHandler(enabled = open, onBack = onClose)
    AnimatedVisibility(open, enter = fadeIn(), exit = fadeOut()) {
        Box(
            Modifier.fillMaxSize().background(FarmsyColors.ink.copy(alpha = 0.2f))
                .clickable(remember { MutableInteractionSource() }, indication = null, onClickLabel = stringResource(R.string.close), onClick = onClose),
        )
    }
    val panelTitle = stringResource(R.string.profile)
    AnimatedVisibility(
        open,
        enter = slideInHorizontally(spring(dampingRatio = 0.85f)) { -it },
        exit = slideOutHorizontally(spring(dampingRatio = 0.85f)) { -it },
    ) {
        // Created per opening, so a drag that closed the panel never leaks into the next one.
        var drag by remember { mutableFloatStateOf(0f) }
        val scope = rememberCoroutineScope()
        BoxWithConstraints {
            val width = minOf(maxWidth * 0.84f, 360.dp)
            val panelShape = RoundedCornerShape(topEnd = Radius.sheet, bottomEnd = Radius.sheet)
            fun settle() = scope.launch { animate(drag, 0f, animationSpec = spring(dampingRatio = 0.85f)) { v, _ -> drag = v } }
            Box(
                Modifier.width(width).fillMaxHeight()
                    .offset { IntOffset(drag.roundToInt(), 0) }
                    .then(
                        // Blurred content sits behind on API 31+ (see MainScreen); older devices
                        // cannot blur, so the panel is solid there.
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) Modifier.glassSurface(panelShape)
                        else Modifier.clip(panelShape).background(FarmsyColors.cream),
                    )
                    .semantics { paneTitle = panelTitle }
                    // Children (the vertical scroll) see a drag first and consume it, so
                    // this only reacts when the movement is horizontal.
                    .pointerInput(Unit) {
                        detectHorizontalDragGestures(
                            onDragEnd = { if (drag < -size.width / 3f) onClose() else settle() },
                            onDragCancel = { settle() },
                        ) { change, dx -> change.consume(); drag = (drag + dx).coerceAtMost(0f) }
                    },
            ) {
                Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.systemBars)) {
                    ProfileScreen(onClose = onClose, onOpenPlus = onOpenPlus, inDrawer = true)
                }
            }
        }
    }
}
