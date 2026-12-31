package app.nextunnel.ui

import android.os.Build
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.hazeEffect

internal val LocalBottomNavClearance = compositionLocalOf { 112.dp }
internal val LocalPageActive = compositionLocalOf { true }

internal class HeaderHostState {
    var entry by mutableStateOf<HeaderEntry?>(null)
    var heightPx by mutableStateOf(0)
}

internal class HeaderEntry(val content: @Composable ColumnScope.() -> Unit)

internal val LocalHeaderHost = compositionLocalOf<HeaderHostState?> { null }

/** Register only the active page; the stable host owns the glass and title. */
@Composable
internal fun RegisterPageHeader(header: @Composable ColumnScope.() -> Unit) {
    val host = LocalHeaderHost.current ?: return
    val active = LocalPageActive.current
    val latest = rememberUpdatedState(header)
    val entry = remember { HeaderEntry { latest.value.invoke(this) } }
    DisposableEffect(host, active, entry) {
        if (active) host.entry = entry
        onDispose { if (host.entry === entry) host.entry = null }
    }
}

@Composable
internal fun PersistentHeader(host: HeaderHostState, modifier: Modifier = Modifier) {
    val density = LocalDensity.current
    val statusInset = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val height = if (host.heightPx > 0) with(density) { host.heightPx.toDp() }
        else statusInset + CompactHeaderHeight
    Box(modifier.fillMaxWidth()) {
        HeaderBackdrop(Modifier.align(Alignment.TopCenter), height + HeaderOverscan)
        // Keep a single title layer, so outgoing controls cannot receive taps.
        Column(
            Modifier.fillMaxWidth()
                .onSizeChanged { host.heightPx = it.height }
                .statusBarsPadding().padding(horizontal = 18.dp),
        ) {
            val entry = host.entry
            val opacity = androidx.compose.animation.core.animateFloatAsState(
                targetValue = if (entry == null) 0f else 1f,
                animationSpec = tween(140, easing = NexMotionEasing), label = "headerAlpha",
            )
            Column(Modifier.fillMaxWidth().heightIn(min = CompactHeaderHeight)
                .graphicsLayer { alpha = opacity.value }) {
                entry?.content?.invoke(this)
            }
        }
    }
}

private val GlassEasing = CubicBezierEasing(0.42f, 0f, 0.58f, 1f)
private val HeaderMaskFade = 32.dp
private val HeaderTintFade = 56.dp
private val HeaderFallbackFade = 48.dp
private val BottomTintFade = 60.dp
private val HeaderOverscan = 12.dp
private val HeaderContentGap = 10.dp
internal val CompactHeaderHeight = 48.dp

/**
 * A fixed header over a single scrolling Haze source. The measured header
 * height reserves room for the first row, but scrolling can pass underneath.
 * Keep the header and its blur out of the capture to avoid feedback loops.
 */
@Composable
internal fun GlassScrollPage(
    collapsingTitle: String? = null,
    header: @Composable ColumnScope.() -> Unit = {},
    contentModifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val density = LocalDensity.current
    val statusInset = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val navClearance = LocalBottomNavClearance.current
    val host = LocalHeaderHost.current
    val scrollState = androidx.compose.runtime.saveable.rememberSaveable(saver = androidx.compose.foundation.ScrollState.Saver) { androidx.compose.foundation.ScrollState(0) }
    val collapsePx = with(density) { 28.dp.toPx() }
    // Spring-driven: the title morphs at its own pace once scrolling
    // passes the threshold, independent of how fast the finger moves.
    // derivedStateOf: the page recomposes only when the threshold is
    // crossed, not on every scrolled pixel. Spring itself unchanged;
    // reduced-motion snaps it.
    val pastThreshold by androidx.compose.runtime.remember {
        androidx.compose.runtime.derivedStateOf { scrollState.value > collapsePx }
    }
    val reducedMotion = rememberReducedMotion()
    val collapseFraction by androidx.compose.animation.core.animateFloatAsState(
        targetValue = if (pastThreshold) 1f else 0f,
        animationSpec = if (reducedMotion) {
            androidx.compose.animation.core.snap()
        } else {
            androidx.compose.animation.core.spring(
                dampingRatio = 0.85f,
                stiffness = androidx.compose.animation.core.Spring.StiffnessMediumLow,
            )
        },
        label = "titleCollapse",
    )
    if (collapsingTitle != null) {
        // BiasAlignment is physical: the start edge is left in LTR and
        // right in RTL, so the sign flips with the layout direction.
        val startBias = if (LocalLayoutDirection.current == LayoutDirection.Rtl) 1f else -1f
        RegisterPageHeader {
            // One title morphs: large at the start edge, shrinking and
            // travelling to the centre as the page scrolls.
            Box(
                Modifier.fillMaxWidth()
                    .height((72 - 24 * collapseFraction).dp),
                contentAlignment = androidx.compose.ui.BiasAlignment(
                    horizontalBias = startBias * (1f - collapseFraction),
                    verticalBias = 1f - collapseFraction,
                ),
            ) {
                Text(
                    text = collapsingTitle,
                    fontSize = (32 - 12 * collapseFraction).sp,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                    color = NexColors.TextPrimary,
                )
            }
        }
    } else {
        RegisterPageHeader(header)
    }
    var headerHeightPx by remember { mutableStateOf(0) }
    val measuredHeight = host?.heightPx ?: headerHeightPx
    val headerHeight = if (measuredHeight > 0) {
        with(density) { measuredHeight.toDp() }
    } else {
        statusInset + CompactHeaderHeight
    }

    val backdropHeight = headerHeight + HeaderOverscan
    val active = LocalPageActive.current

    Box(Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .then(contentModifier)
                .hazeContent()
                .verticalScroll(scrollState)
                .padding(start = 18.dp, end = 18.dp, bottom = navClearance),
        ) {
            // Reserve the whole fade, not just the title. At rest the first
            // item is clear; after scrolling it can pass behind the glass.
            Spacer(Modifier.height(if (collapsingTitle != null) statusInset + 72.dp + HeaderContentGap + 10.dp else backdropHeight + HeaderContentGap))
            content()
        }
        if (host == null && active) {
            HeaderBackdrop(
                modifier = Modifier.align(Alignment.TopCenter),
                height = backdropHeight,
            )
        }
        if (host == null) Column(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .graphicsLayer { alpha = if (active) 1f else 0f }
                .onSizeChanged { headerHeightPx = it.height }
                .statusBarsPadding()
                .padding(horizontal = 18.dp),
            content = header,
        )
    }
}

/**
 * Compact, genuinely centered title with equal action slots on both sides.
 * A minimum height (not a fixed height) lets enlarged text wrap if necessary.
 */
@Composable
internal fun CompactScreenTitle(
    title: String,
    sideWidth: Dp = 0.dp,
    leading: @Composable RowScope.() -> Unit = {},
    trailing: @Composable RowScope.() -> Unit = {},
) {
    val active = LocalPageActive.current
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = CompactHeaderHeight)
            .graphicsLayer { alpha = if (active) 1f else 0f },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            modifier = Modifier.width(sideWidth),
            verticalAlignment = Alignment.CenterVertically,
            content = leading,
        )
        Text(
            text = title,
            modifier = Modifier.weight(1f),
            fontSize = 20.sp,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center,
            color = NexColors.TextPrimary,
        )
        Row(
            modifier = Modifier.width(sideWidth),
            verticalAlignment = Alignment.CenterVertically,
            content = trailing,
        )
    }
}

/**
 * Separate alpha ramps: the blur disappears first, while the theme tint
 * fades over a longer distance. No rectangular opaque background is drawn.
 */
@Composable
private fun HeaderBackdrop(modifier: Modifier, height: Dp) {
    val state = LocalHazeState.current
    val color = NexColors.Background
    val blurAvailable = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
        state?.blurEnabled == true
    val mask = remember(height) {
        fadeBrush(Color.White, height, HeaderMaskFade, towardsBottom = false)
    }
    val tint = remember(color, height, blurAvailable) {
        fadeBrush(
            color.copy(alpha = if (blurAvailable) 160f / 255f else 210f / 255f),
            height,
            if (blurAvailable) HeaderTintFade else HeaderFallbackFade,
            towardsBottom = false,
        )
    }

    Box(modifier.fillMaxWidth().height(height)) {
        if (blurAvailable && state != null) {
            Box(
                Modifier
                    .fillMaxSize()
                    .hazeEffect(state) {
                        backgroundColor = color
                        blurRadius = 30.dp
                        this.mask = mask
                        tints = listOf(HazeTint(Color.Transparent))
                        fallbackTint = HazeTint(Color.Transparent)
                        noiseFactor = 0f
                    },
            )
        }
        Box(Modifier.fillMaxSize().background(tint))
    }
}

/** A separate 60dp theme-colored fade behind the floating tabs, not a solid parent. */
@Composable
internal fun BottomNavFade(modifier: Modifier, height: Dp) {
    val color = NexColors.Background
    val brush = remember(color, height) {
        fadeBrush(color.copy(alpha = 0.81f), height, BottomTintFade, towardsBottom = true)
    }
    Box(modifier.fillMaxWidth().height(height).background(brush))
}

/** Only the caller's clipped rounded navigation surface receives the blur. */
@Composable
internal fun Modifier.navigationGlass(): Modifier {
    val state = LocalHazeState.current
    val background = NexColors.Background
    val surface = NexColors.Surface
    val blurAvailable = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
        state?.blurEnabled == true
    return if (blurAvailable && state != null) {
        this.hazeEffect(state) {
            blurRadius = 30.dp
            backgroundColor = background
            tints = listOf(HazeTint(Color.Transparent))
            fallbackTint = HazeTint(surface)
            noiseFactor = 0f
        }.background(surface.copy(alpha = 0.62f))
    } else {
        this.background(surface)
    }
}

/**
 * Eight eased alpha stops in a fixed dp transition. The remaining area is
 * clamped to the endpoint color; neither direction emits duplicate stops.
 */
private fun fadeBrush(
    color: Color,
    height: Dp,
    transition: Dp,
    towardsBottom: Boolean,
): Brush {
    val fraction = (transition.value / height.value.coerceAtLeast(1f)).coerceIn(0.001f, 1f)
    val stops = Array(8) { index ->
        val t = index / 7f
        val eased = GlassEasing.transform(t)
        val position = if (towardsBottom) fraction * t else 1f - fraction + fraction * t
        val opacity = if (towardsBottom) eased else 1f - eased
        position to color.copy(alpha = color.alpha * opacity)
    }
    return Brush.verticalGradient(*stops)
}
