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
@Composable
internal fun LogsScreen(logs: List<LogLine>, onClear: () -> Unit) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    var captureDebug by remember { mutableStateOf(false) }
    var frozen by remember { mutableStateOf<List<LogLine>?>(null) }
    var levelFilter by remember { mutableStateOf<String?>(null) }
    var followLatest by remember { mutableStateOf(true) }
    val listState = rememberLazyListState()
    val dragging by listState.interactionSource.collectIsDraggedAsState()
    val source = frozen ?: logs
    val visible = source.filter { entry ->
        (levelFilter == null || entry.level == levelFilter) &&
            (captureDebug || entry.level != "DEBUG")
    }
    // User dragging suspends auto-follow. Returning to the last row restores it.
    LaunchedEffect(dragging) {
        if (dragging) followLatest = false
    }
    LaunchedEffect(listState) {
        snapshotFlow { Triple(listState.isScrollInProgress, listState.canScrollForward, dragging) }
            .collect { (scrolling, canScrollForward, isDragging) ->
                if (isDragging) followLatest = false
                else if (!scrolling && !canScrollForward) followLatest = true
            }
    }
    LaunchedEffect(visible.lastOrNull()?.id, visible.size, followLatest, frozen, dragging) {
        if (followLatest && frozen == null && !dragging && visible.isNotEmpty()) {
            // Use a single jump to the latest row; don't fight the reader's gesture.
            listState.scrollToItem(visible.lastIndex)
        }
    }
    fun logsText() = visible.joinToString("\n") { "${it.time} ${it.level} ${it.message}" }
    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/plain"),
    ) { uri ->
        if (uri != null) runCatching {
            context.contentResolver.openOutputStream(uri)?.use { it.write(logsText().toByteArray()) }
        }
    }

    val navClearance = LocalBottomNavClearance.current
    Box(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier.fillMaxSize().hazeContent().statusBarsPadding()
                .padding(horizontal = 18.dp),
        ) {
            RegisterPageHeader {
            CompactScreenTitle(
                title = tr("Proxy logs"),
                sideWidth = 96.dp,
                leading = {
                    IconButton(onClick = {
                        if (frozen == null) frozen = logs
                        else { frozen = null; followLatest = true }
                    }) {
                        Icon(
                            painterResource(
                                if (frozen != null) R.drawable.ic_tabler_player_play
                                else R.drawable.ic_tabler_player_pause,
                            ),
                            contentDescription = if (frozen != null) tr("Resume") else tr("Pause"),
                            tint = if (frozen != null) NexColors.Amber else NexColors.TextSecondary,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                    IconButton(onClick = { clipboard.setText(AnnotatedString(logsText())) }) {
                        Icon(painterResource(R.drawable.ic_tabler_copy), tr("Copy"), tint = NexColors.TextSecondary, modifier = Modifier.size(22.dp))
                    }
                },
                trailing = {
                    IconButton(onClick = { exportLauncher.launch("nextunnel-logs.txt") }) {
                        Icon(painterResource(R.drawable.ic_tabler_download), tr("Export"), tint = NexColors.TextSecondary, modifier = Modifier.size(22.dp))
                    }
                    IconButton(onClick = onClear) {
                        Icon(painterResource(R.drawable.ic_tabler_trash), tr("Clear"), tint = NexColors.TextSecondary, modifier = Modifier.size(22.dp))
                    }
                },
            )
            }
            Spacer(Modifier.height(CompactHeaderHeight))
            Spacer(Modifier.height(10.dp))
            Row(modifier = Modifier.cardEntrance(0), verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(tr("Debug logs"), fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                    Text(tr("Local time"), fontSize = 12.sp, color = NexColors.TextSecondary)
                }
                NexSwitch(captureDebug) { captureDebug = it; followLatest = true }
            }
            Spacer(Modifier.height(16.dp))
            Row(modifier = Modifier.cardEntrance(1), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    trf("Shown: %s · Retained: %s", visible.size, source.size),
                    fontSize = 12.5.sp, color = NexColors.TextSecondary,
                    modifier = Modifier.weight(1f),
                )
                val live = frozen == null && followLatest && !dragging && !listState.canScrollForward
                val liveColor by animateColorAsState(
                    if (live) NexColors.Teal else NexColors.TextSecondary,
                    tween(160, easing = NexMotionEasing), label = "liveColor",
                )
                Text(
                    if (frozen != null) tr("PAUSED") else tr("LIVE"),
                    modifier = Modifier.motionClickable {
                        frozen = null
                        followLatest = true
                    }.padding(horizontal = 8.dp, vertical = 4.dp),
                    fontSize = 12.5.sp, fontWeight = FontWeight.Bold,
                    color = liveColor,
                )
            }
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth().cardEntrance(1), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("DEBUG", "INFO", "WARN", "ERROR").forEach { level ->
                    val count = source.count { it.level == level }
                    val active = levelFilter == level
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(12.dp))
                            .background(animateColorAsState(if (active) NexColors.Accent else NexColors.SurfaceVariant, tween(180, easing = NexMotionEasing), label = "logFilter").value)
                            .motionClickable { levelFilter = if (active) null else level; followLatest = true }
                            .padding(horizontal = 4.dp, vertical = 10.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            "$level $count", fontSize = 11.sp, fontWeight = FontWeight.SemiBold,
                            color = if (active) NexColors.OnAccent else NexColors.TextSecondary,
                        )
                    }
                }
            }
            if (visible.isEmpty()) {
                Column(
                    modifier = Modifier.fillMaxWidth().weight(1f).cardEntrance(2).padding(bottom = navClearance),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Icon(
                        painterResource(R.drawable.ic_tabler_terminal_2), null,
                        tint = NexColors.TextSecondary, modifier = Modifier.size(52.dp),
                    )
                    Spacer(Modifier.height(18.dp))
                    Text(tr("No recorded events yet"), fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().weight(1f).cardEntrance(2),
                    state = listState,
                    contentPadding = PaddingValues(top = 10.dp, bottom = navClearance),
                ) {
                    items(visible, key = { it.id }) { entry ->
                        Row(modifier = Modifier.padding(vertical = 5.dp)) {
                            Text(
                                entry.level, fontSize = 11.sp, fontWeight = FontWeight.Bold,
                                color = when (entry.level) {
                                    "ERROR" -> NexColors.Danger
                                    "WARN" -> NexColors.Amber
                                    "DEBUG" -> NexColors.TextSecondary
                                    else -> NexColors.Teal
                                },
                                modifier = Modifier.size(width = 52.dp, height = 16.dp),
                            )
                            Text(
                                "${entry.time}  ${entry.message}",
                                fontSize = 12.5.sp, fontFamily = FontFamily.Monospace,
                                color = NexColors.TextPrimary,
                            )
                        }
                    }
                }
            }
        }
    }
}

/* ---------------- Settings ---------------- */

