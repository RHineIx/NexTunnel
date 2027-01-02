package app.nextunnel.ui

import android.app.Activity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.TextButton
import androidx.compose.material3.IconButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.nextunnel.R
import app.nextunnel.data.Settings
import app.nextunnel.engine.LogLine
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
@Composable
internal fun LogsScreen(logs: List<LogLine>, onClear: () -> Unit) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    var captureDebug by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    var clearConfirm by remember { mutableStateOf(false) }
    var frozen by remember { mutableStateOf<List<LogLine>?>(null) }
    var levelFilter by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<String?>(null) }
    var followLatest by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(true) }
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
        if (uri != null) {
            val exported = runCatching {
                val out = context.contentResolver.openOutputStream(uri)
                    ?: error("No output stream")
                out.use { it.write(logsText().toByteArray()) }
            }.isSuccess
            android.widget.Toast.makeText(
                context,
                if (exported) tr("Logs exported") else tr("Export failed"),
                android.widget.Toast.LENGTH_SHORT,
            ).show()
        }
    }

    NexAnimatedDialog(if (clearConfirm) Unit else null) { _, motion ->
        AlertDialog(
            modifier = motion,
            onDismissRequest = { clearConfirm = false },
            containerColor = NexColors.Surface,
            title = { Text(tr("Clear logs?")) },
            text = {
                Text(
                    tr("All recorded log entries will be removed."),
                    color = NexColors.TextSecondary,
                )
            },
            confirmButton = {
                TextButton(enabled = clearConfirm, onClick = {
                    if (clearConfirm) {
                        clearConfirm = false
                        onClear()
                    }
                }) {
                    Text(tr("Clear"), color = NexColors.Danger)
                }
            },
            dismissButton = {
                TextButton(enabled = clearConfirm, onClick = { clearConfirm = false }) {
                    Text(tr("Cancel"), color = NexColors.TextSecondary)
                }
            },
        )
    }

    val navClearance = LocalBottomNavClearance.current
    Box(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier.fillMaxSize().hazeContent().statusBarsPadding()
                .padding(horizontal = 18.dp),
        ) {
            RegisterPageHeader {
                Row(
                    modifier = Modifier.fillMaxWidth().height(72.dp),
                    verticalAlignment = Alignment.Bottom,
                ) {
                    Text(
                        tr("Logs"),
                        fontSize = 32.sp,
                        fontWeight = FontWeight.Bold,
                        color = NexColors.TextPrimary,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(onClick = {
                        clipboard.setText(AnnotatedString(logsText()))
                        android.widget.Toast.makeText(
                            context, tr("Logs copied"),
                            android.widget.Toast.LENGTH_SHORT,
                        ).show()
                    }) {
                        Icon(painterResource(R.drawable.ic_tabler_copy), tr("Copy"), tint = NexColors.TextSecondary, modifier = Modifier.size(22.dp))
                    }
                    IconButton(onClick = { exportLauncher.launch("nextunnel-logs.txt") }) {
                        Icon(painterResource(R.drawable.ic_tabler_download), tr("Export"), tint = NexColors.TextSecondary, modifier = Modifier.size(22.dp))
                    }
                    IconButton(onClick = { clearConfirm = true }) {
                        Icon(painterResource(R.drawable.ic_tabler_trash), tr("Clear"), tint = NexColors.TextSecondary, modifier = Modifier.size(22.dp))
                    }
                }
            }
            Spacer(Modifier.height(92.dp))
            Spacer(Modifier.height(10.dp))
            Row(modifier = Modifier.cardEntrance(0), verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(tr("Debug logs"), fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                    Text(tr("Local time"), fontSize = 12.sp, color = NexColors.TextSecondary)
                }
                Box(Modifier.semantics {
                    contentDescription = tr("Debug logs")
                }) {
                    NexSwitch(captureDebug) { captureDebug = it; followLatest = true }
                }
            }
            Spacer(Modifier.height(16.dp))
            Row(modifier = Modifier.cardEntrance(1), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    trf("Shown: %s · Retained: %s", visible.size, source.size),
                    fontSize = 12.5.sp, color = NexColors.TextSecondary,
                    modifier = Modifier.weight(1f),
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
                            .heightIn(min = 48.dp)
                            .semantics {
                                role = Role.RadioButton
                                selected = active
                                contentDescription = "$level $count"
                            }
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
                    contentPadding = PaddingValues(top = 10.dp, bottom = navClearance + 86.dp),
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
        Column(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 18.dp, bottom = navClearance + 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // LIVE: only while scrolled away from the latest line.
            AnimatedVisibility(
                visible = listState.canScrollForward,
                enter = slideInVertically(
                    spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessMediumLow),
                ) { it / 2 } + fadeIn(tween(180, easing = NexMotionEasing)) +
                    scaleIn(
                        spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessMediumLow),
                        initialScale = 0.7f,
                    ),
                exit = slideOutVertically(tween(180, easing = NexMotionEasing)) { it / 2 } +
                    fadeOut(tween(150, easing = NexMotionEasing)) +
                    scaleOut(tween(180, easing = NexMotionEasing), targetScale = 0.7f),
            ) {
                val liveBorder by animateColorAsState(
                    NexColors.Accent, tween(240, easing = NexMotionEasing), label = "liveBorder",
                )
                val liveTint by animateColorAsState(
                    NexColors.AccentSoft, tween(240, easing = NexMotionEasing), label = "liveTint",
                )
                val bob = rememberInfiniteTransition(label = "liveBob")
                val bobY by bob.animateFloat(
                    initialValue = -2f, targetValue = 2f,
                    animationSpec = infiniteRepeatable(
                        tween(650, easing = NexMotionEasing), RepeatMode.Reverse,
                    ),
                    label = "liveBobY",
                )
                Box(
                    modifier = Modifier
                        .size(46.dp)
                        .shadow(8.dp, RoundedCornerShape(16.dp))
                        .clip(RoundedCornerShape(16.dp))
                        .background(NexColors.Surface)
                        .border(1.dp, liveBorder, RoundedCornerShape(16.dp))
                        .semantics { contentDescription = tr("LIVE") }
                        .motionClickable {
                            frozen = null
                            followLatest = true
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        painterResource(R.drawable.ic_tabler_chevron_down),
                        contentDescription = null,
                        tint = liveTint,
                        modifier = Modifier.size(24.dp)
                            .graphicsLayer { translationY = bobY },
                    )
                }
            }
            val pauseBg by animateColorAsState(
                if (frozen != null) NexColors.Amber else NexColors.Accent,
                tween(180, easing = NexMotionEasing), label = "pauseBg",
            )
            Box(
                modifier = Modifier
                    .size(58.dp)
                    .shadow(12.dp, RoundedCornerShape(20.dp))
                    .clip(RoundedCornerShape(20.dp))
                    .background(pauseBg)
                    .semantics {
                        contentDescription = if (frozen != null) tr("Resume") else tr("Pause")
                    }
                    .motionClickable {
                        if (frozen == null) frozen = logs
                        else { frozen = null; followLatest = true }
                    },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painterResource(
                        if (frozen != null) R.drawable.ic_tabler_player_play
                        else R.drawable.ic_tabler_player_pause,
                    ),
                    contentDescription = null,
                    tint = if (frozen != null) Color(0xFF2A1A00) else NexColors.OnAccent,
                    modifier = Modifier.size(26.dp),
                )
            }
        }
    }
}

/* ---------------- Settings ---------------- */

