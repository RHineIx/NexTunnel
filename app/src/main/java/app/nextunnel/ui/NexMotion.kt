package app.nextunnel.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.updateTransition
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController

internal val NexMotionEasing = CubicBezierEasing(0.2f, 0f, 0f, 1f)

internal fun pageMotion(forward: Boolean): ContentTransform {
    val direction = if (forward) 1 else -1
    return (fadeIn(tween(220, easing = NexMotionEasing)) +
        slideInHorizontally(tween(240, easing = NexMotionEasing)) { direction * it / 24 })
        .togetherWith(
            fadeOut(tween(150, easing = NexMotionEasing)) +
                slideOutHorizontally(tween(190, easing = NexMotionEasing)) { -direction * it / 32 },
        )
}

/** One touch style app-wide: soft tinted ripple + tiny press scale. */
@Composable
internal fun Modifier.softClickable(
    shape: androidx.compose.ui.graphics.Shape =
        androidx.compose.foundation.shape.RoundedCornerShape(14.dp),
    onClick: () -> Unit,
): Modifier {
    val source = remember { MutableInteractionSource() }
    return this
        .clip(shape)
        .pressFeedback(source)
        .clickable(
            interactionSource = source,
            indication = androidx.compose.material3.ripple(
                color = NexColors.AccentSoft.copy(alpha = 0.35f),
            ),
            onClick = onClick,
        )
}

/** Reuse the existing ripple; add a tiny, non-layout-changing press response. */
@Composable
internal fun Modifier.motionClickable(
    shape: androidx.compose.ui.graphics.Shape =
        androidx.compose.foundation.shape.RoundedCornerShape(14.dp),
    onClick: () -> Unit,
): Modifier {
    return softClickable(shape = shape, onClick = onClick)
}

@Composable
internal fun Modifier.pressFeedback(source: MutableInteractionSource): Modifier {
    val pressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.985f else 1f,
        animationSpec = tween(if (pressed) 90 else 180, easing = NexMotionEasing),
        label = "press",
    )
    return this.graphicsLayer {
        scaleX = scale
        scaleY = scale
    }
}

/** Keep the native modal window alive for both its short enter and exit. */
@Composable
internal fun <T : Any> NexAnimatedDialog(
    target: T?,
    content: @Composable (T, Modifier) -> Unit,
) {
    var retained by remember { mutableStateOf(target) }
    val transition = updateTransition(targetState = target != null, label = "dialog")
    val alpha by transition.animateFloat(
        transitionSpec = { tween(if (targetState) 200 else 150, easing = NexMotionEasing) },
        label = "dialogAlpha",
    ) { if (it) 1f else 0f }
    val scale by transition.animateFloat(
        transitionSpec = { tween(if (targetState) 220 else 150, easing = NexMotionEasing) },
        label = "dialogScale",
    ) { if (it) 1f else 0.96f }

    val shown = target ?: retained
    SideEffect {
        if (target != null) retained = target
        else if (!transition.currentState && !transition.isRunning) retained = null
    }
    if (shown != null && (target != null || transition.currentState || transition.isRunning)) {
        content(shown, Modifier.graphicsLayer {
            this.alpha = alpha
            scaleX = scale
            scaleY = scale
        })
    }
}

/** Track actual text-field focus, not focus on navigation or action buttons. */
internal class InputFocusState {
    private var owner by mutableStateOf<Any?>(null)
    val hasFocus: Boolean get() = owner != null
    var imeWasVisible = false

    fun update(token: Any, focused: Boolean) {
        if (focused) owner = token
        else if (owner === token) owner = null
    }
}

internal val LocalInputFocus = compositionLocalOf<InputFocusState?> { null }

@Composable
internal fun Modifier.trackInputFocus(onFocusedChanged: (Boolean) -> Unit = {}): Modifier {
    val state = LocalInputFocus.current
    val token = remember { Any() }
    DisposableEffect(state, token) {
        onDispose { state?.update(token, false) }
    }
    return this.onFocusChanged {
        state?.update(token, it.hasFocus)
        onFocusedChanged(it.hasFocus)
    }
}

/**
 * Android's IME may consume Back before the Activity receives it.
 * Observe the visible-to-hidden transition and clear the input immediately.
 * When Back does reach Compose, consume it only if an input/IME is active.
 */
@Composable
internal fun rememberDismissInput(state: InputFocusState, imeVisible: Boolean): () -> Boolean {
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(state, imeVisible) {
        val wasVisible = state.imeWasVisible
        state.imeWasVisible = imeVisible
        if (wasVisible && !imeVisible && state.hasFocus) {
            focus.clearFocus(force = true)
        }
    }
    return remember(state, imeVisible, focus, keyboard) {
        {
            val active = state.hasFocus || imeVisible
            if (active) {
                focus.clearFocus(force = true)
                keyboard?.hide()
            }
            active
        }
    }
}

/** A Dialog has its own focus manager, insets and Back dispatcher. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DialogInputScope(content: @Composable () -> Unit) {
    val state = remember { InputFocusState() }
    val imeVisible = WindowInsets.isImeVisible
    val dismiss = rememberDismissInput(state, imeVisible)
    BackHandler(enabled = state.hasFocus || imeVisible) { dismiss() }
    CompositionLocalProvider(LocalInputFocus provides state, content = content)
}


/** One clock per page entry; data updates and newly inserted rows never restart it. */
internal val LocalEntranceClock = compositionLocalOf<androidx.compose.animation.core.Animatable<Float, androidx.compose.animation.core.AnimationVector1D>?> { null }

@Composable
internal fun EntranceScope(content: @Composable () -> Unit) {
    val clock = remember { androidx.compose.animation.core.Animatable(0f) }
    LaunchedEffect(Unit) {
        clock.animateTo(1f, tween(600, easing = androidx.compose.animation.core.LinearEasing))
    }
    CompositionLocalProvider(LocalEntranceClock provides clock, content = content)
}

@Composable
internal fun Modifier.cardEntrance(index: Int = 0): Modifier {
    val clock = LocalEntranceClock.current ?: return this
    return graphicsLayer {
        val elapsed = clock.value * 600f
        val delay = index.coerceIn(0, 4) * 55f
        val progress = NexMotionEasing.transform(((elapsed - delay) / 360f).coerceIn(0f, 1f))
        alpha = progress
        translationY = 14.dp.toPx() * (1f - progress)
        scaleX = 0.985f + 0.015f * progress
        scaleY = scaleX
    }
}
