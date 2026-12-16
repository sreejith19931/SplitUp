package com.finance.splitup.ui.components

import android.content.Context
import android.os.Build
import android.provider.Settings
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.finance.splitup.R
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.roundToInt

/** Bounds of the dashboard header mark, in root coordinates. */
object LaunchHandoffTarget {
    var headerBounds by mutableStateOf<Rect?>(null)
    /** Set when the system splash has left the screen. */
    var splashDismissed by mutableStateOf(false)
    /** True when the activity was recreated (rotation, restore): do not replay. */
    var skipHandoff by mutableStateOf(false)
    /** True once this process has shown the launch hand-off. */
    var handoffShown by mutableStateOf(false)
}

/** True when the system asks for no animations (animator scale is 0). */
fun isReducedMotion(context: Context): Boolean = runCatching {
    Settings.Global.getFloat(
        context.contentResolver,
        Settings.Global.ANIMATOR_DURATION_SCALE,
        1f
    ) == 0f
}.getOrDefault(false)

private fun lerpFloat(start: Float, stop: Float, fraction: Float): Float =
    start + (stop - start) * fraction

/** Suspend until the launch hand-off has finished (or was skipped). */
suspend fun awaitLaunchReady() {
    if (!LaunchHandoffTarget.handoffShown) {
        snapshotFlow { LaunchHandoffTarget.handoffShown }.first { it }
    }
}

/**
 * Launch hand-off: starts with the centre dotted seam, grows the blue and
 * green halves out from the seam, fades in the text and small objects, then
 * glides the finished mark to the dashboard header. With reduced motion the
 * finished mark is shown at once and no animation runs.
 */
@Composable
fun LaunchHandoffOverlay(onFinished: () -> Unit = {}) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val background = colorResource(R.color.splash_background)
    val reducedMotion = remember(context) { isReducedMotion(context) }

    // System splash geometry: 108dp icon canvas; the mark is 62dp wide in it.
    // Android 12+ draws the canvas at 288dp, pre-12 windowBackground at 104dp.
    val startWidthDp = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        (62f / 108f * 288f).dp
    } else {
        (62f / 108f * 104f).dp
    }
    val startHeightDp = startWidthDp * (52f / 160f)

    val blue = remember { Animatable(if (reducedMotion) 1f else 0f) }
    val green = remember { Animatable(if (reducedMotion) 1f else 0f) }
    val details = remember { Animatable(if (reducedMotion) 1f else 0f) }
    val progress = remember { Animatable(0f) }
    val reveal = remember { Animatable(0f) }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val rootW = with(density) { maxWidth.toPx() }
        val rootH = with(density) { maxHeight.toPx() }
        val startW = with(density) { startWidthDp.toPx() }
        val startH = with(density) { startHeightDp.toPx() }
        val startRect = Rect(
            left = (rootW - startW) / 2f,
            top = (rootH - startH) / 2f,
            right = (rootW + startW) / 2f,
            bottom = (rootH + startH) / 2f
        )
        var targetRect by remember { mutableStateOf<Rect?>(null) }

        LaunchedEffect(Unit) {
            // Start only after the system splash has left, so the reveal does
            // not run behind the splash window.
            withTimeoutOrNull(800L) {
                snapshotFlow { LaunchHandoffTarget.splashDismissed }.first { it }
            }
            if (reducedMotion) {
                // The finished mark is already on screen; hold it briefly and
                // go straight to the dashboard with no animation.
                delay(250L)
                onFinished()
                return@LaunchedEffect
            }
            // Blue and green grow out from the centre dotted seam.
            coroutineScope {
                launch {
                    blue.animateTo(
                        targetValue = 1f,
                        animationSpec = tween(durationMillis = 260, easing = FastOutSlowInEasing)
                    )
                }
                launch {
                    green.animateTo(
                        targetValue = 1f,
                        animationSpec = tween(durationMillis = 260, delayMillis = 60, easing = FastOutSlowInEasing)
                    )
                }
            }
            // Text and small objects fade in once both halves are in place.
            details.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = 260, easing = FastOutSlowInEasing)
            )
            val target = withTimeoutOrNull(600L) {
                snapshotFlow { LaunchHandoffTarget.headerBounds }.filterNotNull().first()
            }
            if (target == null) {
                onFinished()
                return@LaunchedEffect
            }
            targetRect = target
            progress.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = 280, easing = FastOutSlowInEasing)
            )
            // The background stays solid until the mark is on the header, so
            // the dashboard logo is never visible beside the moving mark.
            reveal.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = 180)
            )
            // Hold the final frame briefly, then remove the overlay so the
            // dashboard logo underneath is the only mark left on screen.
            delay(100L)
            onFinished()
        }

        val p = progress.value
        val target = targetRect
        val rect = if (target == null) {
            startRect
        } else {
            Rect(
                left = lerpFloat(startRect.left, target.left, p),
                top = lerpFloat(startRect.top, target.top, p),
                right = lerpFloat(startRect.right, target.right, p),
                bottom = lerpFloat(startRect.bottom, target.bottom, p)
            )
        }
        val backgroundAlpha = if (target == null) 1f else 1f - reveal.value

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(background.copy(alpha = backgroundAlpha))
        ) {
            Box(
                modifier = Modifier
                    .offset { IntOffset(rect.left.roundToInt(), rect.top.roundToInt()) }
                    .size(
                        width = with(density) { rect.width.toDp() },
                        height = with(density) { rect.height.toDp() }
                    )
            ) {
                // Blue half grows left from the centre seam.
                Image(
                    painter = painterResource(R.drawable.ic_splitup_mark_blue),
                    contentDescription = null,
                    contentScale = ContentScale.FillBounds,
                    modifier = Modifier
                        .fillMaxSize()
                        .drawWithContent {
                            val centerX = size.width * (80f / 160f)
                            clipRect(
                                left = centerX - centerX * blue.value,
                                top = 0f,
                                right = centerX,
                                bottom = size.height
                            ) {
                                this@drawWithContent.drawContent()
                            }
                        }
                )
                // Green half grows right from the centre seam.
                Image(
                    painter = painterResource(R.drawable.ic_splitup_mark_green),
                    contentDescription = null,
                    contentScale = ContentScale.FillBounds,
                    modifier = Modifier
                        .fillMaxSize()
                        .drawWithContent {
                            val centerX = size.width * (80f / 160f)
                            clipRect(
                                left = centerX,
                                top = 0f,
                                right = centerX + (size.width - centerX) * green.value,
                                bottom = size.height
                            ) {
                                this@drawWithContent.drawContent()
                            }
                        }
                )
                // The dotted seam is visible from the first frame.
                Image(
                    painter = painterResource(R.drawable.ic_splitup_mark_seam),
                    contentDescription = null,
                    contentScale = ContentScale.FillBounds,
                    modifier = Modifier.fillMaxSize()
                )
                // Text and small objects fade in after both halves are in place.
                Image(
                    painter = painterResource(R.drawable.ic_splitup_mark_details),
                    contentDescription = null,
                    contentScale = ContentScale.FillBounds,
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer { alpha = details.value }
                )
            }
        }
    }
}
