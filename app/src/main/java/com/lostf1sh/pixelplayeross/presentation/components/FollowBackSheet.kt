package com.lostf1sh.pixelplayeross.presentation.components

import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheetProperties
import androidx.compose.material3.SheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.min

/**
 * Mod: a sheet whose back gesture works like the connect panel's (Mark: it follows the thumb and then slides calmly
 * away; it never snaps shut). Material's own handling shrank the whole window and on release the sheet was gone at
 * once. Here the sheet shrinks around its bottom while the gesture runs, as Material's does, keeps that while it
 * slides down, and grows back when the gesture is cancelled. The content shrinks as much each way, so nothing is
 * squashed.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun FollowBackSheet(
    onDismissRequest: () -> Unit,
    sheetState: SheetState,
    containerColor: Color = MaterialTheme.colorScheme.surfaceContainerLow,
    content: @Composable ColumnScope.() -> Unit
) {
    val scope = rememberCoroutineScope()
    val backProgress = remember { Animatable(0f) }
    var handleHeightPx by remember { mutableIntStateOf(0) }
    var contentHeightPx by remember { mutableIntStateOf(0) }
    var widthPx by remember { mutableIntStateOf(0) }
    val density = LocalDensity.current
    val shrinkXPx = with(density) { BackShrinkX.toPx() }
    val shrinkYPx = with(density) { BackShrinkY.toPx() }
    fun scaleX(): Float {
        val width = widthPx.toFloat()
        return if (width <= 0f) 1f else 1f - min(shrinkXPx, width) * backProgress.value / width
    }
    fun scaleY(): Float {
        val height = (contentHeightPx + handleHeightPx).toFloat()
        return if (height <= 0f) 1f else 1f - min(shrinkYPx, height) * backProgress.value / height
    }
    val topShape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        sheetState = sheetState,
        properties = ModalBottomSheetProperties(shouldDismissOnBackPress = false),
        shape = topShape,
        // The sheet draws itself below, so it can shrink; Material's surface stays see-through.
        containerColor = Color.Transparent,
        tonalElevation = 0.dp,
        dragHandle = {
            Box(
                Modifier
                    .fillMaxWidth()
                    .onSizeChanged { handleHeightPx = it.height }
                    // Shrinks with the sheet below it, around the bottom of the whole sheet.
                    .graphicsLayer {
                        val y = scaleY()
                        scaleX = scaleX()
                        scaleY = y
                        transformOrigin = TransformOrigin(0.5f, 1f)
                        translationY = contentHeightPx * (1f - y)
                    }
                    .background(containerColor, topShape),
                contentAlignment = Alignment.Center
            ) {
                BottomSheetDefaults.DragHandle()
            }
        }
    ) {
        PredictiveBackHandler(enabled = sheetState.isVisible) { events ->
            try {
                events.collect { event -> backProgress.snapTo(BackEasing.transform(event.progress)) }
                // Keeps its shrink while it slides away, like Material's.
                scope.launch { sheetState.hide() }.invokeOnCompletion { onDismissRequest() }
            } catch (cancelled: CancellationException) {
                scope.launch { backProgress.animateTo(0f) }
            }
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .onSizeChanged {
                    contentHeightPx = it.height
                    widthPx = it.width
                }
                .graphicsLayer {
                    scaleX = scaleX()
                    scaleY = scaleY()
                    transformOrigin = TransformOrigin(0.5f, 1f)
                }
                .background(containerColor)
                .graphicsLayer {
                    val y = scaleY()
                    scaleY = if (y != 0f) scaleX() / y else 1f
                    transformOrigin = TransformOrigin(0.5f, 0f)
                },
            content = content
        )
    }
}

// Material's predictive back for sheets: at most this much narrower and lower, with its easing (as the connect panel).
private val BackShrinkX = 48.dp
private val BackShrinkY = 24.dp
private val BackEasing = CubicBezierEasing(0.1f, 0.1f, 0f, 1f)
