package app.farmsy.android.ui.theme

import android.os.Build
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.farmsy.android.core.SegmentMath

/**
 * Frosted surface. Compose cannot blur what is behind a view, so API 31+ gets a
 * translucent cream with a light rim (reads as glass over the cream canvas and
 * the map) and older devices a near-solid cream. ponytail: real backdrop blur
 * needs a library (Haze); add it if the device check shows this reads flat.
 */
fun Modifier.glassSurface(shape: Shape): Modifier {
    val alpha = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) 0.78f else 0.92f
    return this.clip(shape)
        .background(FarmsyColors.cream.copy(alpha = alpha), shape)
        .border(1.dp, Color.White.copy(alpha = 0.5f), shape)
}

/**
 * Segments with an ink highlight whose edges move on different springs: the
 * edge nearest the destination goes first, the far edge follows. Derived from
 * [selected], so changes from outside the control animate too. Dragging hops
 * segment by segment.
 */
@Composable
fun <T> StretchySegmentedControl(options: List<T>, selected: T, onSelect: (T) -> Unit, title: @Composable (T) -> String) {
    val index = options.indexOf(selected).coerceAtLeast(0)
    var last by remember { mutableIntStateOf(index) }
    var movingRight by remember { mutableStateOf(true) }
    if (index != last) { movingRight = index > last; last = index }
    val near = spring<Float>(dampingRatio = 0.9f, stiffness = Spring.StiffnessMedium)
    val far = spring<Float>(dampingRatio = 0.6f, stiffness = Spring.StiffnessLow)
    val left by animateFloatAsState(index.toFloat(), if (movingRight) far else near, label = "segLeft")
    val right by animateFloatAsState(index + 1f, if (movingRight) near else far, label = "segRight")
    val tap = rememberTapHaptic()
    val currentSelected by rememberUpdatedState(selected)
    val currentOnSelect by rememberUpdatedState(onSelect)

    BoxWithConstraints(
        Modifier.fillMaxWidth().height(44.dp).glassSurface(CircleShape)
            .pointerInput(options) {
                detectHorizontalDragGestures { change, _ ->
                    val o = options[SegmentMath.index(change.position.x, size.width.toFloat(), options.size)]
                    if (o != currentSelected) { tap(); currentOnSelect(o) }
                }
            },
    ) {
        val seg = maxWidth / options.size
        Box(
            Modifier.offset(x = seg * left + 4.dp).padding(vertical = 4.dp)
                .width(seg * (right - left) - 8.dp).fillMaxHeight()
                .background(FarmsyColors.ink, CircleShape),
        )
        Row(Modifier.fillMaxSize()) {
            options.forEach { o ->
                val on = o == selected
                Box(
                    Modifier.weight(1f).fillMaxHeight()
                        .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, role = Role.Tab) {
                            if (!on) { tap(); onSelect(o) }
                        }
                        .semantics { this.selected = on },
                    contentAlignment = Alignment.Center,
                ) {
                    // Shrink a label that doesn't fit (e.g. "Nu in seizoen") instead of clipping it.
                    var size by remember(o) { mutableStateOf(14.sp) }
                    Text(
                        title(o), fontSize = size, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false,
                        color = if (on) Color.White else FarmsyColors.inkMuted,
                        modifier = Modifier.padding(horizontal = 8.dp),
                        onTextLayout = { if (it.hasVisualOverflow && size > 10.sp) size *= 0.92f },
                    )
                }
            }
        }
    }
}
