package app.nextunnel.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.layout.Layout
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.sp
import app.nextunnel.R
import app.nextunnel.data.Settings
import kotlinx.coroutines.flow.collect
import kotlin.math.abs
import kotlin.math.roundToInt
internal data class NavSlot(val start: Int, val end: Int) {
    val width: Int get() = end - start
}

// Logical (start-to-end) pixel bounds, shared by measurement and drawing.
// Keep all four identities stable even when Logs has zero width.
internal fun bottomNavSlots(width: Int, spacing: Int, logsProgress: Float): List<NavSlot> {
    val progress = logsProgress.coerceIn(0f, 1f)
    val gap = spacing.coerceIn(0, width / 3)
    val logsGap = (gap * progress).roundToInt()
    val unit = (width - 2 * gap - logsGap) / (3f + progress)
    val homeEnd = unit.roundToInt()
    val configsEnd = (2 * unit).roundToInt() + gap
    val logsEnd = ((2 + progress) * unit).roundToInt() + gap + logsGap
    return listOf(
        NavSlot(0, homeEnd),
        NavSlot(homeEnd + gap, configsEnd),
        NavSlot(configsEnd + logsGap, logsEnd),
        NavSlot(logsEnd + gap, width),
    )
}

@Composable
internal fun BottomNav(current: Tab, editing: Boolean, logsEnabled: Boolean, updateBadge: Boolean = false, onSelect: (Tab) -> Unit) {
    val logsProgress by animateFloatAsState(
        targetValue = if (logsEnabled) 1f else 0f,
        animationSpec = tween(320, easing = NexMotionEasing),
        label = "navLogsProgress",
    )
    val spacing = 4.dp
    val capsuleColor = NexColors.SurfaceVariant.copy(alpha = 0.55f)
    val capsuleAlpha by animateFloatAsState(
        targetValue = if (editing) 0f else 1f,
        animationSpec = tween(200, easing = NexMotionEasing),
        label = "navCapsuleAlpha",
    )

    // Blend the old and new slot bounds directly, not their list indices.
    // Retarget from the current animated position on rapid taps, and do not
    // shrink the capsule as it passes an intermediate (possibly hidden) tab.
    val selectionWeights = Tab.entries.map { tab ->
        key(tab) {
            animateFloatAsState(
                targetValue = if (tab == current) 1f else 0f,
                animationSpec = tween(350, easing = NexMotionEasing),
                label = "navCapsule${tab.name}",
            )
        }
    }
    val visibleTabs = Tab.entries.filter { it != Tab.Logs || logsProgress > 0f }

    Layout(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(32.dp))
            .navigationGlass()
            .border(1.dp, NexColors.Border.copy(alpha = 0.45f), RoundedCornerShape(32.dp))
            .padding(6.dp)
            .selectableGroup()
            .drawBehind {
                if (capsuleAlpha > 0f && size.width > 0f && size.height > 0f) {
                    val slots = bottomNavSlots(size.width.roundToInt(), spacing.roundToPx(), logsProgress)
                    var start = 0f
                    var end = 0f
                    var total = 0f
                    selectionWeights.forEachIndexed { index, state ->
                        val weight = state.value.coerceIn(0f, 1f)
                        start += slots[index].start * weight
                        end += slots[index].end * weight
                        total += weight
                    }
                    if (total > 0f) {
                        val left = (start / total).coerceIn(0f, size.width)
                        val right = (end / total).coerceIn(left, size.width)
                        val capsuleWidth = right - left
                        if (capsuleWidth > 0f) {
                            val x = if (layoutDirection == LayoutDirection.Rtl) size.width - right else left
                            val radius = minOf(24.dp.toPx(), capsuleWidth / 2f, size.height / 2f)
                            drawRoundRect(
                                color = capsuleColor,
                                topLeft = Offset(x, 0f),
                                size = Size(capsuleWidth, size.height),
                                cornerRadius = CornerRadius(radius),
                                alpha = capsuleAlpha,
                            )
                        }
                    }
                }
            },
        content = {
            visibleTabs.forEach { tab ->
                key(tab) {
                    val isLogs = tab == Tab.Logs
                    val selected = tab == current && !editing
                    val interactive = !isLogs || (logsEnabled && logsProgress == 1f)
                    val interactionSource = remember { MutableInteractionSource() }
                    val focused by interactionSource.collectIsFocusedAsState()
                    Column(
                        modifier = Modifier
                            .alpha(if (isLogs) logsProgress else 1f)
                            .clip(RoundedCornerShape(24.dp))
                            .then(
                                if (interactive) {
                                    // The moving capsule is the only background indication.
                                    // Keep press feedback on the content, not on another ripple.
                                    Modifier
                                        .selectable(
                                            selected = selected,
                                            interactionSource = interactionSource,
                                            indication = null,
                                            role = Role.Tab,
                                            onClick = { onSelect(tab) },
                                        )
                                        .pressFeedback(interactionSource)
                                } else Modifier.clearAndSetSemantics {},
                            )
                            .padding(vertical = 8.dp)
                            .then(if (isLogs) Modifier.wrapContentWidth(unbounded = true) else Modifier),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Box {
                            Icon(
                                painterResource(tab.icon), null,
                            tint = animateColorAsState(
                                if (selected) NexColors.AccentSoft else NexColors.TextSecondary,
                                tween(200, easing = NexMotionEasing), label = "navIcon",
                            ).value,
                                modifier = Modifier.size(23.dp),
                            )
                            if (tab == Tab.Settings && updateBadge) {
                                Box(
                                    modifier = Modifier.align(Alignment.TopEnd)
                                        .semantics { contentDescription = tr("Update available") }
                                        .offset(x = 5.dp, y = (-3).dp)
                                        .size(9.dp)
                                        .clip(CircleShape)
                                        .background(Color(0xFFE5484D))
                                        .border(1.5.dp, NexColors.Surface, CircleShape),
                                )
                            }
                        }
                        Spacer(Modifier.height(3.dp))
                        Text(
                            tab.label, fontSize = 11.sp, maxLines = 1,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (selected) NexColors.TextPrimary else NexColors.TextSecondary,
                            textDecoration = if (interactive && focused) TextDecoration.Underline else null,
                        )
                    }
                }
            }
        },
    ) { measurables, constraints ->
        val width = if (constraints.hasBoundedWidth) constraints.maxWidth else constraints.minWidth
        val slots = bottomNavSlots(width, spacing.roundToPx(), logsProgress)
        val placeables = measurables.mapIndexed { index, measurable ->
            val slot = slots[visibleTabs[index].ordinal]
            measurable.measure(
                constraints.copy(minWidth = slot.width, maxWidth = slot.width, minHeight = 0),
            )
        }
        val height = (placeables.maxOfOrNull { it.height } ?: 0)
            .coerceIn(constraints.minHeight, constraints.maxHeight)
        layout(width, height) {
            placeables.forEachIndexed { index, placeable ->
                val slot = slots[visibleTabs[index].ordinal]
                placeable.placeRelative(slot.start, (height - placeable.height) / 2)
            }
        }
    }
}

