package com.finance.splitup.ui.components

import android.content.res.Configuration
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.finance.splitup.R
import com.finance.splitup.ui.theme.DarkSlateBackground
import com.finance.splitup.ui.theme.LogoCyan
import com.finance.splitup.ui.theme.LogoLightBlue
import com.finance.splitup.ui.theme.LogoPrimaryBlue
import com.finance.splitup.ui.theme.SplitUpTheme

enum class LogoStyle {
    REFINED_CARD_SPLITUP,    // Approved SplitUp card wordmark
    ANIMATED_LAUNCH,         // Animated entrance of the same approved mark
    MINIMAL,                 // Same approved mark
    HEADER_WITH_TEXT,        // Same approved mark
    CIRCULAR_NAVY_PLATINUM   // Circular navy platinum emblem badge
}

/**
 * SplitUp logo suite. The approved dashboard header mark is the single
 * artwork: `drawable/ic_splitup_mark.xml` is shared by the header, the
 * launcher icon and the splash icon.
 */
@Suppress("UNUSED_PARAMETER")
@Composable
fun SplitUpLogo(
    modifier: Modifier = Modifier,
    size: Dp = 64.dp,
    style: LogoStyle = LogoStyle.REFINED_CARD_SPLITUP,
    subtitle: String? = "SMART EXPENSE SPLITTING"
) {
    when (style) {
        LogoStyle.REFINED_CARD_SPLITUP, LogoStyle.MINIMAL, LogoStyle.HEADER_WITH_TEXT -> {
            RefinedCardSplitUpWordmark(modifier = modifier)
        }
        LogoStyle.ANIMATED_LAUNCH -> {
            AnimatedSplitUpLaunchLogo(modifier = modifier)
        }
        LogoStyle.CIRCULAR_NAVY_PLATINUM -> {
            CircularNavyPlatinumLogo(modifier = modifier, size = if (size == 64.dp) 256.dp else size)
        }
    }
}

/**
 * The approved SplitUp mark: cobalt "Split" card half, emerald "Up" card half,
 * gold microchip, hologram, contactless waves and cyan perforated seam.
 * The static artwork comes from one vector drawable so the header, launcher
 * icon and splash icon always match.
 */
@Composable
fun RefinedCardSplitUpWordmark(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .semantics { contentDescription = "SplitUp Logo" }
            .shadow(elevation = 6.dp, shape = RoundedCornerShape(10.dp), clip = false),
        contentAlignment = Alignment.Center
    ) {
        Image(
            painter = painterResource(R.drawable.ic_splitup_mark),
            contentDescription = null,
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .widthIn(max = 160.dp)
                .aspectRatio(160f / 52f)
        )
    }
}

/** Animated entrance of the approved mark. The resting look is the static mark. */
@Composable
fun AnimatedSplitUpLaunchLogo(
    modifier: Modifier = Modifier,
    onAnimationFinished: () -> Unit = {}
) {
    val context = LocalContext.current
    val reducedMotion = remember(context) { isReducedMotion(context) }
    var isStarted by remember { mutableStateOf(false) }

    val scale by animateFloatAsState(
        targetValue = if (isStarted || reducedMotion) 1f else 0.2f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessLow
        ),
        label = "launchLogoScale"
    )

    val alpha by animateFloatAsState(
        targetValue = if (isStarted || reducedMotion) 1f else 0f,
        animationSpec = tween(durationMillis = 300, delayMillis = 60),
        label = "launchLogoAlpha"
    )

    LaunchedEffect(Unit) {
        isStarted = true
        if (reducedMotion) {
            onAnimationFinished()
            return@LaunchedEffect
        }
        kotlinx.coroutines.delay(360L)
        onAnimationFinished()
    }

    Image(
        painter = painterResource(R.drawable.ic_splitup_mark),
        contentDescription = "SplitUp Logo",
        contentScale = ContentScale.Fit,
        modifier = modifier
            .widthIn(max = 180.dp)
            .aspectRatio(160f / 52f)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                this.alpha = alpha
            }
    )
}

@Preview(name = "Platinum Card Logo - Dark", uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
fun PreviewPlatinumCardLogoDark() {
    SplitUpTheme(dynamicColor = false) {
        Surface(color = DarkSlateBackground, modifier = Modifier.padding(24.dp)) {
            SplitUpLogo(style = LogoStyle.REFINED_CARD_SPLITUP)
        }
    }
}

@Composable
fun CircularNavyPlatinumLogo(
    modifier: Modifier = Modifier,
    size: Dp = 256.dp
) {
    Box(
        modifier = modifier
            .size(size)
            .background(DarkSlateBackground, CircleShape)
            .border(
                width = 3.dp,
                brush = Brush.linearGradient(
                    colors = listOf(LogoCyan, LogoLightBlue, LogoPrimaryBlue)
                ),
                shape = CircleShape
            )
            .padding(14.dp),
        contentAlignment = Alignment.Center
    ) {
        RefinedCardSplitUpWordmark(
            modifier = Modifier
                .height(84.dp)
                .width(160.dp)
        )
    }
}

@Preview(name = "Circular Navy Platinum Logo")
@Composable
fun PreviewCircularNavyPlatinumLogo() {
    SplitUpTheme(dynamicColor = false) {
        CircularNavyPlatinumLogo(size = 256.dp)
    }
}

@Preview(name = "Animated Card Expansion Logo", uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
fun PreviewAnimatedLaunchLogo() {
    SplitUpTheme(dynamicColor = false) {
        Surface(color = DarkSlateBackground, modifier = Modifier.padding(24.dp)) {
            SplitUpLogo(style = LogoStyle.ANIMATED_LAUNCH)
        }
    }
}
