package com.lostf1sh.pixelplayeross.presentation.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties

/** One line of a [GrowingMenu]. */
internal class GrowingMenuEntry(val label: String, val icon: ImageVector, val onClick: () -> Unit)

/**
 * Mod: a menu that grows out of the ⋮ button it belongs to, as the one in MarkMySteps (docs/STIJLGIDS.md there, Mark,
 * 2026-12-06: the stock menu popped in and out with a shadow that jumped in at the end).
 *
 * At the start the shape is exactly the round button, then it opens from the button's top right corner into the whole
 * menu: 240 ms with CubicBezier(0.2, 0, 0, 1); closing (a choice, a tap beside it, back) folds it back into the button in
 * 220 ms with FastOutSlowIn, from wherever it is. The button hands over to the menu in the first 30 percent and comes back
 * in the last 30 percent ([onShowing] gives how far it is gone); the lines fade in from 10 to 70 percent. No shadow: the
 * menu stands off the rows by its own tone and a fine edge, so nothing jumps in when it has opened.
 *
 * Place it in the same Box as the button: the popup takes that Box as the button.
 */
@Composable
internal fun GrowingMenu(
    expanded: Boolean,
    onDismiss: () -> Unit,
    entries: List<GrowingMenuEntry>,
    heading: String? = null,
    onShowing: ((Float) -> Unit)? = null,
) {
    val cs = MaterialTheme.colorScheme
    val open = remember { Animatable(0f) }
    LaunchedEffect(expanded) {
        if (expanded) open.animateTo(1f, tween(240, easing = CubicBezierEasing(0.2f, 0f, 0f, 1f)))
        else open.animateTo(0f, tween(220, easing = FastOutSlowInEasing))
    }
    val showing = expanded || open.value > 0f
    val handover = if (showing) (open.value / 0.3f).coerceIn(0f, 1f) else 0f
    SideEffect { onShowing?.invoke(handover) }
    if (!showing) return
    // The button, as the popup is placed on it, and where it sits in the menu: x from the menu's right edge, y from its
    // top (0, 0 when it opens downwards).
    var anchor by remember { mutableStateOf(IntSize.Zero) }
    var anchorAt by remember { mutableStateOf(IntOffset.Zero) }
    val margin = with(LocalDensity.current) { 12.dp.roundToPx() }
    val position = remember(margin) {
        object : PopupPositionProvider {
            override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize): IntOffset {
                if (anchor != anchorBounds.size) anchor = anchorBounds.size
                // Over the button: its right edge on the button's right edge, its top on the button's top. No room
                // below: it opens upwards with its bottom on the button's bottom, still growing out of the button.
                val x = (anchorBounds.right - popupContentSize.width).coerceIn(margin, maxOf(margin, windowSize.width - popupContentSize.width - margin))
                val fits = anchorBounds.top + popupContentSize.height <= windowSize.height - margin
                val y = (if (fits) anchorBounds.top else anchorBounds.bottom - popupContentSize.height)
                    .coerceIn(margin, maxOf(margin, windowSize.height - popupContentSize.height - margin))
                val at = IntOffset((x + popupContentSize.width) - anchorBounds.right, anchorBounds.top - y)
                if (anchorAt != at) anchorAt = at
                return IntOffset(x, y)
            }
        }
    }
    Popup(popupPositionProvider = position, onDismissRequest = onDismiss, properties = PopupProperties(focusable = true)) {
        val density = LocalDensity.current
        // The menu's outer corners: the lines' 24 dp plus the 4 dp they sit inside it, so the two run alike.
        val cornerFull = with(density) { 28.dp.toPx() }
        Box(
            Modifier.graphicsLayer {
                val k = open.value
                val aw = anchor.width.toFloat().coerceAtLeast(1f)
                val ah = anchor.height.toFloat().coerceAtLeast(1f)
                val full = size
                val r = ah / 2f + (cornerFull - ah / 2f) * k
                val bRight = full.width - anchorAt.x
                val bTop = anchorAt.y.toFloat()
                val left = (bRight - aw) * (1f - k)
                val top = bTop * (1f - k)
                val right = bRight + (full.width - bRight) * k
                val bottom = (bTop + ah) + (full.height - bTop - ah) * k
                shape = object : Shape {
                    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density) =
                        Outline.Rounded(RoundRect(left, top, right, bottom, CornerRadius(r)))
                }
                clip = true
                alpha = handover
            },
        ) {
            Box(Modifier.drawWithContent {
                drawContent()
                // It starts as one plain tone and passes into the menu, so it plainly comes out of the button.
                val tint = (1f - open.value / 0.55f).coerceIn(0f, 1f)
                if (tint > 0f) drawRect(cs.surfaceContainerHigh, alpha = tint)
            }) {
                Box(Modifier.graphicsLayer { alpha = ((open.value - 0.1f) / 0.6f).coerceIn(0f, 1f) }) {
                    MenuBody(heading, entries, onDismiss)
                }
            }
        }
    }
}

@Composable
private fun MenuBody(heading: String?, entries: List<GrowingMenuEntry>, onDismiss: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val groupShape = RoundedCornerShape(28.dp)
    Column(
        Modifier
            .width(IntrinsicSize.Max)
            .widthIn(min = 200.dp, max = 300.dp)
            .clip(groupShape)
            .background(cs.surfaceContainerHigh)
            .border(1.dp, cs.outlineVariant.copy(alpha = 0.55f), groupShape)
            .padding(4.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        if (heading != null) {
            Text(
                text = heading,
                style = MaterialTheme.typography.labelLarge,
                color = cs.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 8.dp),
            )
        }
        entries.forEachIndexed { i, entry ->
            // Concentric with the menu: 24 dp where a line meets the menu's 28 dp corner, tight between the lines.
            val edge = 24.dp
            val tight = 6.dp
            val top = if (i == 0 && heading == null) edge else tight
            val bottom = if (i == entries.lastIndex) edge else tight
            val itemShape = RoundedCornerShape(topStart = top, topEnd = top, bottomStart = bottom, bottomEnd = bottom)
            Row(
                Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .clip(itemShape)
                    .background(cs.surfaceContainerLow)
                    .clickable { onDismiss(); entry.onClick() }
                    .padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Icon(entry.icon, contentDescription = null, tint = cs.onSurfaceVariant, modifier = Modifier.size(22.dp))
                Text(entry.label, style = MaterialTheme.typography.bodyLarge, color = cs.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}
