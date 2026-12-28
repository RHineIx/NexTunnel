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
                    val parsed = if (app.nextunnel.engine.NexFile.isNexFile(bytes)) {
                        app.nextunnel.engine.NexFile.importAll(bytes)
                    } else parseImportText(String(bytes, Charsets.UTF_8))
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
                        "Imported $totalAdded config(s), ${failed + oldV1} file(s) failed"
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
                val parsed = text?.let { parseImportText(it) } ?: emptyList()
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
                        val parsed = parseImportText(importText)
                        if (parsed.isNotEmpty()) {
                            importOpen = false
                            onImport(parsed)
                            importText = ""
                        } else importError = tr("Could not parse any link.")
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
                val parsed = parseImportText(text)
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
            },
            onClose = { scanOpen = false },
        )
        }
    }

    NexAnimatedDialog(qrTarget) { target, motion ->
        val link = remember(target) { app.nextunnel.engine.NexFile.toLink(target, target.locked, target.expiresAt) }
        val qrBitmap = remember(link) { encodeQr(link) }
        AlertDialog(
            modifier = motion,
            onDismissRequest = { qrTarget = null },
            containerColor = NexColors.Surface,
            title = { Text(target.name) },
            text = {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    if (qrBitmap != null) {
                        Image(
                            bitmap = qrBitmap.asImageBitmap(),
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
                        if (qrBitmap != null && saveQrImage(context, target.name, qrBitmap)) {
                            TunnelState.log("INFO", tr("QR image saved to Pictures/NexTunnel"))
                        } else {
                            TunnelState.log("ERROR", tr("QR image save failed"))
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

    GlassScrollPage(header = { ScreenTitle(tr("Configs")) }) {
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
            val isSelected = config.id == selectedId
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .cardEntrance(index + 1)
                    .clip(RoundedCornerShape(24.dp))
                    .background(NexColors.Surface)
                    .border(
                        if (isSelected) 1.5.dp else 0.dp,
                        if (isSelected) NexColors.AccentSoft else Color.Transparent,
                        RoundedCornerShape(24.dp),
                    )
                    .motionClickable(androidx.compose.foundation.shape.RoundedCornerShape(20.dp)) { onSelect(config) }
                    .padding(horizontal = 18.dp, vertical = 16.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val (icon, color) = protocolIcon(config.protocol)
                    Box(
                        modifier = Modifier
                            .size(46.dp)
                            .clip(RoundedCornerShape(15.dp))
                            .background(NexColors.SurfaceVariant),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(painterResource(icon), null, tint = color, modifier = Modifier.size(23.dp))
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
                        if (!config.locked) Text(config.coreLabel, fontSize = 11.sp, color = NexColors.TextSecondary)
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
                                name = config.name + " copy",
                            ))
                        }
                        ActionIcon(R.drawable.ic_tabler_share_2, tr("Copy link")) {
                            copySensitiveLink(context, app.nextunnel.engine.NexFile.toLink(config, config.locked, config.expiresAt))
                            TunnelState.log("INFO", "Link copied: ${config.name}")
                        }
                        ActionIcon(R.drawable.ic_tabler_qrcode, "QR") { qrTarget = config }
                    }
                    Spacer(Modifier.weight(1f))
                    ActionIcon(R.drawable.ic_tabler_trash, tr("Delete")) { deleteTarget = config }
                }
            }
            Spacer(Modifier.height(12.dp))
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
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .background(NexColors.SurfaceVariant)
            .motionClickable(androidx.compose.foundation.shape.RoundedCornerShape(10.dp)) { onClick() }
            .padding(9.dp),
    ) {
        Icon(painterResource(icon), label, tint = NexColors.TextSecondary, modifier = Modifier.size(18.dp))
    }
}

/**
 * Parse imported text: nex:// links, standard share links (one per line),
 * a NexTunnel config JSON (object or array), or a raw Xray config JSON
 * whose proxy outbound becomes a config.
 */
