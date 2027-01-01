package no.lionflow.app.ui

import android.view.HapticFeedbackConstants
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.snapping.SnapPosition
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import no.lionflow.app.ui.l10n.L10n
import no.lionflow.app.ui.theme.LocalLf

/** The drum's radius, in rows. */
private const val ROUND = 1.42f

/**
 * A drum to roll up and down: the row in the middle lies in the light, the others bend away into the shadow. It always
 * stops with a row in the middle. [row] draws one, and is told whether it is the one in the middle.
 *
 * A tap opens the row that is seen there, with [onOpen]; on the symbol at the end of the one in the middle it is [onEnd],
 * which [endLabel] says what does. The drum works out the row itself: the bent rows take touches far outside what is seen
 * of them, so the row in the middle would answer as one further down.
 */
@Composable
fun <T> Reel(
    items: List<T>, key: (T) -> Any, onOpen: (T) -> Unit, endLabel: String, onEnd: (T) -> Unit,
    modifier: Modifier = Modifier, row: @Composable (item: T, middle: Boolean) -> Unit,
) {
    if (items.isEmpty()) return
    val c = LocalLf.current
    val view = LocalView.current
    val density = LocalDensity.current
    // Room for the two lines when the phone's text is set larger.
    val rowH = 54.dp * density.fontScale.coerceIn(1f, 1.7f)
    // As tall as the rows are laid out: in whole pixels.
    val rowPx = with(density) { rowH.roundToPx().toFloat() }
    // With three or more, the drum starts on the second, so there is something above it too.
    val state = rememberLazyListState(if (items.size >= 3) 1 else 0)
    val middle by remember(rowPx) { derivedStateOf { state.firstVisibleItemIndex + (state.firstVisibleItemScrollOffset / rowPx).roundToInt() } }
    // A small tick for every row that passes.
    LaunchedEffect(state) {
        snapshotFlow { middle }.distinctUntilChanged().drop(1).collect { if (state.isScrollInProgress) view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK) }
    }

    val drum = RoundedCornerShape(24.dp); val lens = RoundedCornerShape(17.dp)
    val single = items.size == 1
    val high = if (single) rowH + 14.dp else rowH * (2 * ROUND)
    val dark = Color.Black.copy(alpha = if (c.isDark) 0.55f else 0.15f)
    val rim = if (c.isDark) Color.White.copy(alpha = 0.16f) else Color.White
    val endWidth = with(density) { 54.dp.toPx() }
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val tapped by rememberUpdatedState { p: Offset, width: Float, height: Float ->
        val at = state.firstVisibleItemIndex + state.firstVisibleItemScrollOffset / rowPx
        val i = if (single) 0 else reelRowAt(p.y - height / 2f, rowPx, at)
        items.getOrNull(i)?.let { if (i == middle && (if (rtl) p.x else width - p.x) < endWidth) onEnd(it) else onOpen(it) }
        Unit
    }
    Box(
        // A finger that stops the drum is not a tap: the list keeps that touch to itself.
        modifier.fillMaxWidth().height(high).pointerInput(Unit) { detectTapGestures { tapped(it, size.width.toFloat(), size.height.toFloat()) } }.shadow(if (c.isDark) 14.dp else 8.dp, drum).clip(drum)
            .background(if (single) Brush.verticalGradient(listOf(c.card, c.card)) else Brush.verticalGradient(0f to c.slot, 0.5f to c.card, 1f to c.slot))
            // The drum turns away from the light at the top and the bottom.
            .drawWithContent {
                drawContent()
                if (!single) {
                    // Two plain fades: one with many steps over the whole drum stopped the emulator's graphics.
                    val deep = size.height * 0.36f
                    drawRect(Brush.verticalGradient(listOf(dark, Color.Transparent), 0f, deep), Offset.Zero, Size(size.width, deep))
                    drawRect(Brush.verticalGradient(listOf(Color.Transparent, dark), size.height - deep, size.height), Offset(0f, size.height - deep), Size(size.width, deep))
                }
            }
            .border(1.dp, Brush.verticalGradient(listOf(c.line2, c.line)), drum),
        contentAlignment = Alignment.Center,
    ) {
        // The light on the row in the middle.
        Box(
            Modifier.padding(horizontal = 7.dp).fillMaxWidth().height(rowH).shadow(if (c.isDark) 10.dp else 5.dp, lens).clip(lens)
                .background(Brush.verticalGradient(if (c.isDark) listOf(Color(0xFF30343B), Color(0xFF1F2227)) else listOf(Color.White, c.raised)))
                .border(1.dp, Brush.verticalGradient(0f to rim, 0.5f to c.accentInk.copy(alpha = 0.28f), 1f to c.accentInk.copy(alpha = 0.10f)), lens),
        )
        // Taller than the drum: the rows are laid out flat, and then bent round it.
        LazyColumn(
            Modifier.fillMaxWidth().requiredHeight(if (single) rowH else rowH * 5), state,
            contentPadding = PaddingValues(vertical = if (single) 0.dp else rowH * 2),
            flingBehavior = rememberSnapFlingBehavior(state, SnapPosition.Center),
            userScrollEnabled = !single,
        ) {
            items(items.size, key = { key(items[it]) }) { i ->
                val item = items[i]
                Box(
                    // For the screen reader; a finger is handled by the drum.
                    Modifier.fillMaxWidth().height(rowH).semantics(mergeDescendants = true) {
                        role = Role.Button
                        onClick { onOpen(item); true }
                        customActions = listOf(CustomAccessibilityAction(L10n.tr(endLabel)) { onEnd(item); true })
                    }.padding(horizontal = 7.dp).graphicsLayer {
                        val off = (i - state.firstVisibleItemIndex) * rowPx - state.firstVisibleItemScrollOffset
                        val turn = (off / rowPx / ROUND).coerceIn(-1.55f, 1.55f)
                        translationY = rowPx * ROUND * sin(turn) - off
                        // Never quite on edge: there is nothing left to see of it by then.
                        rotationX = -Math.toDegrees(turn.coerceIn(-1.1f, 1.1f).toDouble()).toFloat()
                        cameraDistance = 40f
                        compositingStrategy = CompositingStrategy.ModulateAlpha
                        val s = 1f - 0.10f * min(1f, abs(turn))
                        scaleX = s; scaleY = s
                        alpha = if (abs(turn) > 1.45f) 0f else cos(turn).coerceAtLeast(0f).pow(0.8f)
                    },
                    contentAlignment = Alignment.CenterStart,
                ) { row(item, i == middle) }
            }
        }
    }
}

/** The row that is seen [y] below the middle of the drum (above it when negative), when [at] is in the middle. */
internal fun reelRowAt(y: Float, rowPx: Float, at: Float): Int = (at + asin((y / (rowPx * ROUND)).coerceIn(-1f, 1f)) * ROUND).roundToInt()
