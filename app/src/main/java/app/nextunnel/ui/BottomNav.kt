package app.nextunnel.ui

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.VpnService
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.runtime.DisposableEffect
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.border
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.Layout
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.TextButton
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import app.nextunnel.R
import app.nextunnel.data.ConfigStore
import app.nextunnel.data.Settings
import app.nextunnel.engine.EngineManager
import app.nextunnel.engine.LinkParser
import app.nextunnel.engine.LogLine
import app.nextunnel.engine.TunnelState
import app.nextunnel.engine.UpdateInfo
import app.nextunnel.engine.UpdateManager
import app.nextunnel.model.Protocol
import app.nextunnel.model.Security
import app.nextunnel.model.TunnelConfig
import app.nextunnel.service.NexVpnService
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.MultiFormatReader
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeWriter
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.net.InetSocketAddress
import java.net.Socket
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
                                painterResource(tab.icon), tab.label,
                            tint = animateColorAsState(
                                if (selected) NexColors.AccentSoft else NexColors.TextSecondary,
                                tween(200, easing = NexMotionEasing), label = "navIcon",
                            ).value,
                                modifier = Modifier.size(23.dp),
                            )
                            if (tab == Tab.Settings && updateBadge) {
                                Box(
                                    modifier = Modifier.align(Alignment.TopEnd)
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

