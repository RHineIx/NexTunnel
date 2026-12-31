package app.nextunnel.ui

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.TextButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.zIndex
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import app.nextunnel.R
import app.nextunnel.data.Settings
import app.nextunnel.engine.TunnelState
import app.nextunnel.model.TunnelConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.InetSocketAddress
import java.net.Socket
@Composable
internal fun ConfigsScreen(
    configs: List<TunnelConfig>,
    connected: Boolean,
    selectedId: Long,
    onSelect: (TunnelConfig) -> Unit,
    onAdd: () -> Unit,
    onEdit: (TunnelConfig) -> Unit,
    onImport: (List<TunnelConfig>) -> Int,
    onDuplicate: (TunnelConfig) -> Unit,
    onDelete: (TunnelConfig) -> Unit,
    onPing: (Long, Int) -> Unit,
    onReorder: (Int, Int) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var importOpen by remember { mutableStateOf(false) }
    var importText by remember { mutableStateOf("") }
    var importError by remember { mutableStateOf("") }
    var deleteTarget by remember { mutableStateOf<TunnelConfig?>(null) }
    var qrTarget by remember { mutableStateOf<TunnelConfig?>(null) }
    var scanOpen by remember { mutableStateOf(false) }
    var pinging by remember { mutableStateOf<Set<Long>>(emptySet()) }
    // Long-press drag reorder: the dragged card follows the finger while
    // neighbours swap live once it crosses half their height.
    var draggingId by remember { mutableStateOf<Long?>(null) }
    var dragOffsetY by remember { mutableFloatStateOf(0f) }
    // After release the card springs from its drop offset into place
    // instead of snapping; settlingId keeps it raised while it lands.
    var settlingId by remember { mutableStateOf<Long?>(null) }
    var settleOffsetY by remember { mutableFloatStateOf(0f) }
    val cardHeights = remember { mutableStateMapOf<Long, Int>() }
    val reducedMotion = rememberReducedMotion()
    val haptics = LocalHapticFeedback.current
    val density = LocalDensity.current

    fun endDrag() {
        val id = draggingId ?: return
        draggingId = null
        if (reducedMotion || dragOffsetY == 0f) {
            dragOffsetY = 0f
            return
        }
        settlingId = id
        settleOffsetY = dragOffsetY
        dragOffsetY = 0f
        scope.launch {
            animate(
                initialValue = settleOffsetY,
                targetValue = 0f,
                animationSpec = spring(
                    dampingRatio = 0.85f,
                    stiffness = Spring.StiffnessMediumLow,
                ),
            ) { value, _ -> settleOffsetY = value }
            if (settlingId == id) settlingId = null
        }
    }

    fun ping(config: TunnelConfig) {
        if (config.id in pinging) return
        pinging = pinging + config.id
        scope.launch {
            // Direct TCP connect to the config server: the real
            // device-to-server latency, as it always was.
            val ms = withContext(Dispatchers.IO) {
                val start = System.currentTimeMillis()
                try {
                    Socket().use {
                        it.connect(InetSocketAddress(config.server, config.port), 5000)
                    }
                    (System.currentTimeMillis() - start).toInt().coerceAtLeast(1)
                } catch (e: Exception) { -1 }
            }
            onPing(config.id, if (ms > 0) ms else 0)
            TunnelState.log(
                if (ms > 0) "INFO" else "WARN",
                "Ping ${config.name}: ${if (ms > 0) "$ms ms" else "unreachable"}",
            )
            pinging = pinging - config.id
        }
    }

    val fileLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments(),
    ) { uris ->
        if (uris.isNotEmpty()) {
            scope.launch {
                var totalAdded = 0
                var duplicates = 0
                var failed = 0
                var oldV1 = 0
                for (uri in uris) {
                    val bytes = withContext(Dispatchers.IO) {
                        runCatching {
                            context.contentResolver.openInputStream(uri)?.use { readBounded(it) } ?: ByteArray(0)
                        }.getOrDefault(ByteArray(0))
                    }
                    val parsed = withContext(Dispatchers.IO) {
                        if (app.nextunnel.engine.NexFile.isNexFile(bytes)) {
                            app.nextunnel.engine.NexFile.importAll(bytes)
                        } else parseImportText(String(bytes, Charsets.UTF_8))
                    }
                    if (parsed.isNotEmpty()) {
                        val added = onImport(parsed)
                        totalAdded += added
                        duplicates += parsed.size - added
                    } else if (app.nextunnel.engine.NexFile.headerVersion(bytes) == 1) {
                        oldV1++
                    } else {
                        failed++
                    }
                }
                TunnelState.log(
                    "INFO",
                    "File import: $totalAdded added from ${uris.size} file(s)" +
                        if (failed + oldV1 > 0) ", ${failed + oldV1} failed" else "",
                )
                val message = when {
                    totalAdded > 0 && failed + oldV1 == 0 ->
                        trf("Imported %s config(s)", totalAdded)
                    totalAdded > 0 ->
                        trf(
                            "Imported %s config(s), %s file(s) failed",
                            totalAdded, failed + oldV1,
                        )
                    duplicates > 0 && failed + oldV1 == 0 ->
                        tr("All selected configs already exist")
                    oldV1 > 0 && failed == 0 ->
                        tr("Old .nex v1 file: convert it to v2 first")
                    else -> tr("No valid config found in file")
                }
                android.widget.Toast.makeText(
                    context, message, android.widget.Toast.LENGTH_LONG,
                ).show()
            }
        }
    }
    val qrImageLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent(),
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val text = withContext(Dispatchers.IO) {
                    runCatching {
                        val bmp = run {
                            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                            context.contentResolver.openInputStream(uri)?.use {
                                BitmapFactory.decodeStream(it, null, bounds)
                            }
                            var sample = 1
                            while (bounds.outWidth / sample > 2048 || bounds.outHeight / sample > 2048) sample *= 2
                            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
                            context.contentResolver.openInputStream(uri)?.use {
                                BitmapFactory.decodeStream(it, null, opts)
                            }
                        } ?: return@runCatching null
                        decodeQr(bmp)
                    }.getOrNull()
                }
                val parsed = withContext(Dispatchers.IO) { text?.let { parseImportText(it) } ?: emptyList() }
                if (parsed.isNotEmpty()) {
                    val added = onImport(parsed)
                    if (added > 0) android.widget.Toast.makeText(
                        context, trf("Imported %s config(s)", added),
                        android.widget.Toast.LENGTH_SHORT,
                    ).show()
                } else {
                    TunnelState.log("ERROR", "QR import: no valid config in image")
                    android.widget.Toast.makeText(
                        context, tr("No valid config found in QR image"),
                        android.widget.Toast.LENGTH_LONG,
                    ).show()
                }
            }
        }
    }

    NexAnimatedDialog(if (importOpen) Unit else null) { _, motion ->
        AlertDialog(
            modifier = Modifier.imePadding().then(motion),
            properties = DialogProperties(decorFitsSystemWindows = false),
            onDismissRequest = { importOpen = false },
            containerColor = NexColors.Surface,
            title = { Text(tr("Import link(s)")) },
            text = {
                DialogInputScope {
                Column {
                    Text(
                        tr("Paste one or more nex:// vless:// vmess:// trojan:// ss:// ssh:// links, one per line."),
                        fontSize = 13.sp, color = NexColors.TextSecondary,
                    )
                    Spacer(Modifier.height(12.dp))
                    OutlinedTextField(
                        enabled = importOpen,
                        value = importText,
                        onValueChange = { importText = it; importError = "" },
                        placeholder = { Text("nex://…", color = NexColors.TextSecondary) },
                        isError = importError.isNotBlank(),
                        modifier = Modifier.fillMaxWidth().height(130.dp).trackInputFocus(),
                        colors = nexTextFieldColors(),
                        shape = RoundedCornerShape(14.dp),
                    )
                    if (importError.isNotBlank()) {
                        Spacer(Modifier.height(8.dp))
                        Text(importError, color = NexColors.Danger, fontSize = 12.sp)
                    }
                }
                }
            },
            confirmButton = {
                TextButton(enabled = importOpen, onClick = {
                    if (importOpen) {
                        val text = importText
                        scope.launch {
                            val parsed = withContext(Dispatchers.IO) { parseImportText(text) }
                            if (parsed.isNotEmpty()) {
                                importOpen = false
                                onImport(parsed)
                                importText = ""
                            } else importError = tr("Could not parse any link.")
                        }
                    }
                }) { Text(tr("Import"), color = NexColors.AccentSoft) }
            },
            dismissButton = {
                TextButton(enabled = importOpen, onClick = { importOpen = false }) {
                    Text(tr("Cancel"), color = NexColors.TextSecondary)
                }
            },
        )
    }

    NexAnimatedDialog(deleteTarget) { target, motion ->
        AlertDialog(
            modifier = motion,
            onDismissRequest = { deleteTarget = null },
            containerColor = NexColors.Surface,
            title = { Text(tr("Delete config?")) },
            text = { Text(target.name, color = NexColors.TextSecondary) },
            confirmButton = {
                TextButton(enabled = deleteTarget != null, onClick = {
                    if (deleteTarget != null) {
                        deleteTarget = null
                        onDelete(target)
                    }
                }) {
                    Text(tr("Delete"), color = NexColors.Danger)
                }
            },
            dismissButton = {
                TextButton(enabled = deleteTarget != null, onClick = { deleteTarget = null }) {
                    Text(tr("Cancel"), color = NexColors.TextSecondary)
                }
            },
        )
    }

    if (scanOpen) {
        androidx.compose.ui.window.Dialog(
            onDismissRequest = { scanOpen = false },
            properties = DialogProperties(usePlatformDefaultWidth = false),
        ) {
        QrScanScreen(
            onResult = { text ->
                scanOpen = false
                scope.launch {
                val parsed = withContext(Dispatchers.IO) { parseImportText(text) }
                if (parsed.isNotEmpty()) {
                    val added = onImport(parsed)
                    if (added > 0) android.widget.Toast.makeText(
                        context, trf("Imported %s config(s)", added),
                        android.widget.Toast.LENGTH_SHORT,
                    ).show()
                } else {
                    TunnelState.log("ERROR", "QR scan: no valid config in code")
                    android.widget.Toast.makeText(
                        context, tr("No valid config found in QR code"),
                        android.widget.Toast.LENGTH_LONG,
                    ).show()
                }
                }
            },
            onClose = { scanOpen = false },
        )
        }
    }

    NexAnimatedDialog(qrTarget) { target, motion ->
        val link = remember(target) { app.nextunnel.engine.NexFile.toLink(target, target.locked, target.expiresAt) }
        var qrBitmap by remember(link) { mutableStateOf<android.graphics.Bitmap?>(null) }
        LaunchedEffect(link) {
            qrBitmap = withContext(Dispatchers.IO) { encodeQr(link) }
        }
        AlertDialog(
            modifier = motion,
            onDismissRequest = { qrTarget = null },
            containerColor = NexColors.Surface,
            title = { Text(target.name) },
            text = {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    if (qrBitmap != null) {
                        Image(
                            bitmap = qrBitmap!!.asImageBitmap(),
                            contentDescription = tr("Config QR code"),
                            modifier = Modifier.size(240.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .background(Color.White)
                                .padding(10.dp),
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                    Text(link.take(64) + "…", fontSize = 11.sp, color = NexColors.TextSecondary, fontFamily = FontFamily.Monospace, maxLines = 2)
                    Spacer(Modifier.height(14.dp))
                    SecondaryButton(R.drawable.ic_tabler_download, tr("Save image")) {
                        if (qrBitmap != null && saveQrImage(context, target.name, qrBitmap!!)) {
                            TunnelState.log("INFO", tr("QR image saved to Pictures/NexTunnel"))
                            android.widget.Toast.makeText(
                                context, tr("QR image saved to Pictures/NexTunnel"),
                                android.widget.Toast.LENGTH_SHORT,
                            ).show()
                        } else {
                            TunnelState.log("ERROR", tr("QR image save failed"))
                            android.widget.Toast.makeText(
                                context, tr("QR image save failed"),
                                android.widget.Toast.LENGTH_SHORT,
                            ).show()
                        }
                        qrTarget = null
                    }
                }
            },
            confirmButton = {
                TextButton(enabled = qrTarget != null, onClick = {
                    if (qrTarget != null) {
                        qrTarget = null
                        copySensitiveLink(context, link)
                        android.widget.Toast.makeText(
                            context, trf("Link copied: %s", target.name),
                            android.widget.Toast.LENGTH_SHORT,
                        ).show()
                    }
                }) { Text(tr("Copy link"), color = NexColors.AccentSoft) }
            },
            dismissButton = {
                TextButton(enabled = qrTarget != null, onClick = { qrTarget = null }) {
                    Text(tr("Close"), color = NexColors.TextSecondary)
                }
            },
        )
    }

    GlassScrollPage(collapsingTitle = tr("Configs")) {
        Row(modifier = Modifier.cardEntrance(0), horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            ImportAction(R.drawable.ic_tabler_link, tr("Link"), Modifier.weight(1f)) { importOpen = true }
            ImportAction(R.drawable.ic_tabler_scan, tr("Scan QR"), Modifier.weight(1f)) {
                scanOpen = true
            }
            ImportAction(R.drawable.ic_tabler_qrcode, tr("QR image"), Modifier.weight(1f)) {
                qrImageLauncher.launch("image/*")
            }
            ImportAction(R.drawable.ic_tabler_file_import, tr("File"), Modifier.weight(1f)) {
                fileLauncher.launch(arrayOf("*/*"))
            }
        }
        Spacer(Modifier.height(16.dp))

        if (configs.isEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .cardEntrance(1)
                    .clip(RoundedCornerShape(24.dp))
                    .background(NexColors.Surface)
                    .padding(26.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(
                    painterResource(R.drawable.ic_tabler_stack_2), null,
                    tint = NexColors.TextSecondary, modifier = Modifier.size(44.dp),
                )
                Spacer(Modifier.height(12.dp))
                Text(tr("No configs"), fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            }
            Spacer(Modifier.height(16.dp))
        }

        configs.forEachIndexed { index, config ->
          key(config.id) {
            val isSelected = config.id == selectedId
            val cardBorder by animateColorAsState(
                if (isSelected) NexColors.AccentSoft else Color.Transparent,
                tween(220, easing = NexMotionEasing), label = "configBorder",
            )
            val isDragging = draggingId == config.id
            val isSettling = settlingId == config.id
            // Neighbour slide (FLIP): when a swap moves this card to a new
            // index, start it visually where it was and spring to place,
            // so neighbours glide instead of jumping.
            val flip = remember { Animatable(0f) }
            var prevIndex by remember { mutableIntStateOf(index) }
            LaunchedEffect(index) {
                if (prevIndex != index) {
                    val delta = prevIndex - index
                    prevIndex = index
                    if (!isDragging && !reducedMotion) {
                        val step = (cardHeights[draggingId ?: config.id] ?: cardHeights[config.id] ?: 0) +
                            with(density) { 12.dp.toPx() }
                        flip.snapTo(flip.value + delta * step)
                        flip.animateTo(
                            0f,
                            spring(
                                dampingRatio = 0.85f,
                                stiffness = Spring.StiffnessMediumLow,
                            ),
                        )
                    }
                }
            }
            val liftScale by animateFloatAsState(
                targetValue = if (isDragging && !reducedMotion) 1.03f else 1f,
                animationSpec = if (reducedMotion) snap() else spring(
                    dampingRatio = 0.8f, stiffness = Spring.StiffnessMedium,
                ),
                label = "dragScale",
            )
            val liftShadow by animateDpAsState(
                targetValue = if (isDragging) 16.dp else 0.dp,
                animationSpec = if (reducedMotion) snap() else spring(
                    dampingRatio = 0.85f, stiffness = Spring.StiffnessMedium,
                ),
                label = "dragShadow",
            )
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .zIndex(if (isDragging || isSettling) 1f else 0f)
                    .graphicsLayer {
                        translationY = when {
                            isDragging -> dragOffsetY
                            isSettling -> settleOffsetY
                            else -> flip.value
                        }
                        scaleX = liftScale
                        scaleY = liftScale
                    }
                    .shadow(liftShadow, RoundedCornerShape(24.dp))
                    .onGloballyPositioned { cardHeights[config.id] = it.size.height }
                    .cardEntrance(index + 1)
                    .clip(RoundedCornerShape(24.dp))
                    .background(NexColors.Surface)
                    .border(1.5.dp, cardBorder, RoundedCornerShape(24.dp))
                    .padding(horizontal = 18.dp, vertical = 16.dp),
            ) {
                // Selectable header only: selectable merges descendant
                // semantics, so the action row below must stay outside it
                // for its buttons to remain individually reachable.
                val cardPress = remember(config.id) { MutableInteractionSource() }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .pressFeedback(cardPress)
                        .pointerInput(config.id) {
                            detectDragGesturesAfterLongPress(
                                onDragStart = {
                                    draggingId = config.id
                                    dragOffsetY = 0f
                                    settlingId = null
                                    haptics.performHapticFeedback(
                                        HapticFeedbackType.LongPress,
                                    )
                                },
                                onDragEnd = { endDrag() },
                                onDragCancel = { endDrag() },
                            ) { change, dragAmount ->
                                change.consume()
                                dragOffsetY += dragAmount.y
                                val from = configs.indexOfFirst { it.id == config.id }
                                if (from >= 0) {
                                    val gapPx = 12.dp.toPx()
                                    if (dragOffsetY > 0 && from < configs.lastIndex) {
                                        val nextH = (cardHeights[configs[from + 1].id] ?: 0) + gapPx
                                        if (nextH > gapPx && dragOffsetY > nextH / 2) {
                                            onReorder(from, from + 1)
                                            dragOffsetY -= nextH
                                        }
                                    } else if (dragOffsetY < 0 && from > 0) {
                                        val prevH = (cardHeights[configs[from - 1].id] ?: 0) + gapPx
                                        if (prevH > gapPx && dragOffsetY < -prevH / 2) {
                                            onReorder(from, from - 1)
                                            dragOffsetY += prevH
                                        }
                                    }
                                }
                            }
                        }
                        .selectable(
                            selected = isSelected,
                            interactionSource = cardPress,
                            indication = androidx.compose.material3.ripple(
                                color = NexColors.AccentSoft.copy(alpha = 0.35f),
                            ),
                            role = Role.RadioButton,
                        ) { onSelect(config) },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val (icon, color) = protocolIcon(config.protocol)
                    Box {
                        Box(
                            modifier = Modifier
                                .size(46.dp)
                                .clip(RoundedCornerShape(15.dp))
                                .background(NexColors.SurfaceVariant),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(painterResource(icon), null, tint = color, modifier = Modifier.size(23.dp))
                        }
                    }
                    Spacer(Modifier.size(13.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                config.name, fontSize = 15.5.sp, fontWeight = FontWeight.SemiBold,
                                color = if (isSelected) NexColors.AccentSoft else NexColors.TextPrimary,
                            )
                            if (config.locked) {
                                Spacer(Modifier.size(6.dp))
                                Icon(
                                    painterResource(R.drawable.ic_tabler_lock), tr("Locked"),
                                    tint = NexColors.TextSecondary, modifier = Modifier.size(14.dp),
                                )
                            }
                        }
                        if (config.locked || config.expiresAt > 0) {
                            ExpirySubtitle(
                                config.locked, config.expiresAt,
                                showDateTime = true, fontSize = 12.sp,
                            )
                        } else {
                            Text(
                                "${config.endpoint} · ${config.detail}",
                                fontSize = 12.sp, color = NexColors.TextSecondary,
                                maxLines = 1,
                                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                            )
                        }
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        if (Settings.getBool(context, "pingEnabled", true)) Text(
                            when {
                                config.id in pinging -> "…"
                                config.pingMs > 0 -> "${config.pingMs} ms"
                                else -> "—"
                            },
                            fontSize = 13.sp, fontWeight = FontWeight.Bold, color = NexColors.Teal,
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (Settings.getBool(context, "pingEnabled", true)) {
                        ActionIcon(R.drawable.ic_tabler_gauge, tr("Ping")) { ping(config) }
                    }
                    if (!config.locked) {
                        ActionIcon(R.drawable.ic_tabler_pencil, tr("Edit")) { onEdit(config) }
                        ActionIcon(R.drawable.ic_tabler_copy, tr("Duplicate")) {
                            onDuplicate(config.copy(
                                id = System.currentTimeMillis(),
                                name = trf("%s copy", config.name),
                            ))
                            android.widget.Toast.makeText(
                                context, tr("Config duplicated"),
                                android.widget.Toast.LENGTH_SHORT,
                            ).show()
                        }
                        ActionIcon(R.drawable.ic_tabler_share_2, tr("Copy link")) {
                            copySensitiveLink(context, app.nextunnel.engine.NexFile.toLink(config, config.locked, config.expiresAt))
                            TunnelState.log("INFO", "Link copied: ${config.name}")
                            android.widget.Toast.makeText(
                                context, trf("Link copied: %s", config.name),
                                android.widget.Toast.LENGTH_SHORT,
                            ).show()
                        }
                        ActionIcon(R.drawable.ic_tabler_qrcode, tr("Show QR code")) { qrTarget = config }
                    }
                    Spacer(Modifier.weight(1f))
                    ActionIcon(R.drawable.ic_tabler_trash, tr("Delete")) { deleteTarget = config }
                }
            }
            Spacer(Modifier.height(12.dp))
          }
        }

        PrimaryButton(R.drawable.ic_tabler_plus, tr("Add manually"), Modifier.cardEntrance(configs.size.coerceAtLeast(1) + 1), onAdd)
        Spacer(Modifier.height(18.dp))
    }
}

/**
 * Copy a credential-bearing link, marked sensitive on API 33+ so it stays
 * out of clipboard history/preview UI.
 */
internal fun copySensitiveLink(context: android.content.Context, link: String) {
    val clip = android.content.ClipData.newPlainText(tr("NexTunnel config"), link)
    if (android.os.Build.VERSION.SDK_INT >= 33) {
        clip.description.extras = android.os.PersistableBundle().apply {
            putBoolean(android.content.ClipDescription.EXTRA_IS_SENSITIVE, true)
        }
    }
    val manager = context.getSystemService(android.content.ClipboardManager::class.java)
    manager?.setPrimaryClip(clip)
}

@Composable
internal fun ActionIcon(@DrawableRes icon: Int, label: String, onClick: () -> Unit) {
    // 48dp touch target; the visible chip stays compact inside it.
    Box(
        modifier = Modifier
            .size(48.dp)
            .semantics(mergeDescendants = true) {
                contentDescription = label
                role = Role.Button
            }
            .motionClickable(RoundedCornerShape(12.dp)) { onClick() },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(NexColors.SurfaceVariant),
            contentAlignment = Alignment.Center,
        ) {
            Icon(painterResource(icon), null, tint = NexColors.TextSecondary, modifier = Modifier.size(18.dp))
        }
    }
}

/**
 * Parse imported text: nex:// links, standard share links (one per line),
 * a NexTunnel config JSON (object or array), or a raw Xray config JSON
 * whose proxy outbound becomes a config.
 */
