package app.nextunnel.ui

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.VpnService
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import app.nextunnel.R
import app.nextunnel.data.ConfigStore
import app.nextunnel.data.Settings
import app.nextunnel.engine.LinkParser
import app.nextunnel.engine.LogLine
import app.nextunnel.engine.TunnelState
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.net.InetSocketAddress
import java.net.Socket
import kotlin.math.abs
import kotlin.math.roundToInt

private enum class Tab(val label: String, @DrawableRes val icon: Int) {
    Home("Home", R.drawable.ic_tabler_home),
    Configs("Configs", R.drawable.ic_tabler_stack_2),
    Logs("Logs", R.drawable.ic_tabler_terminal_2),
    Settings("Settings", R.drawable.ic_tabler_settings),
}

@Composable
fun NexTunnelApp() {
    val context = LocalContext.current
    var tab by remember { mutableStateOf(Tab.Home) }
    var editing by remember { mutableStateOf(false) }
    var editingConfig by remember { mutableStateOf<TunnelConfig?>(null) }
    val connected by TunnelState.connected.collectAsState()
    val connecting by TunnelState.connecting.collectAsState()

    val configs = remember {
        mutableStateListOf<TunnelConfig>().apply { addAll(ConfigStore.load(context)) }
    }
    var selectedId by remember {
        mutableStateOf(Settings.getLong(context, "selectedId", configs.firstOrNull()?.id ?: 0L))
    }
    val selected = configs.firstOrNull { it.id == selectedId } ?: configs.firstOrNull()
    fun persist() = ConfigStore.save(context, configs.toList())
    fun select(config: TunnelConfig) {
        selectedId = config.id
        Settings.putLong(context, "selectedId", config.id)
    }

    val vpnPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) NexVpnService.start(context)
        else TunnelState.log("WARN", "VPN permission denied")
    }
    val notifLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { /* connect proceeds regardless */ }
    fun toggleConnection() {
        if (connected || connecting) {
            NexVpnService.stop(context)
            return
        }
        if (selected == null) {
            tab = Tab.Configs
            return
        }
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED
        ) {
            notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        val prepare = VpnService.prepare(context)
        if (prepare != null) vpnPermissionLauncher.launch(prepare)
        else NexVpnService.start(context)
    }

    // Theme: persisted, controlled only from the draggable floating button.
    var themeMode by remember {
        mutableStateOf(
            runCatching { ThemeMode.valueOf(Settings.getString(context, "themeMode", "System")) }
                .getOrDefault(ThemeMode.System),
        )
    }
    var dynamicColors by remember { mutableStateOf(Settings.getBool(context, "dynamicColors", true)) }
    val systemDark = isSystemInDarkTheme()
    val dark = when (themeMode) {
        ThemeMode.System -> systemDark
        ThemeMode.Light -> false
        ThemeMode.Dark -> true
    }
    remember(dark, dynamicColors) { NexColors.apply(dark, dynamicColors); true }
    val logs by TunnelState.logs.collectAsState()

    NexTunnelTheme(dark = dark) {
        BoxWithConstraints(
            modifier = Modifier.fillMaxSize().background(NexColors.Background),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .padding(horizontal = 18.dp),
            ) {
                Box(modifier = Modifier.weight(1f)) {
                    when {
                        editing -> EditConfigScreen(
                            initial = editingConfig,
                            onBack = { editing = false },
                            onSave = { config ->
                                val idx = configs.indexOfFirst { it.id == config.id }
                                if (idx >= 0) configs[idx] = config else configs.add(config)
                                persist()
                                select(config)
                                editing = false
                                tab = Tab.Configs
                            },
                        )
                        tab == Tab.Home -> HomeScreen(
                            connected = connected,
                            connecting = connecting,
                            selected = selected,
                            onToggleConnection = { toggleConnection() },
                            onOpenConfigs = { tab = Tab.Configs },
                            onAddConfig = { editingConfig = null; editing = true },
                        )
                        tab == Tab.Configs -> ConfigsScreen(
                            configs = configs,
                            selectedId = selected?.id ?: 0L,
                            onSelect = { select(it); tab = Tab.Home },
                            onAdd = { editingConfig = null; editing = true },
                            onEdit = { editingConfig = it; editing = true },
                            onImport = { imported ->
                                imported.forEach { cfg ->
                                    if (configs.none { it.id == cfg.id }) configs.add(cfg)
                                }
                                persist()
                                imported.firstOrNull()?.let { select(it) }
                            },
                            onDelete = { config ->
                                configs.remove(config)
                                persist()
                                if (selectedId == config.id) {
                                    configs.firstOrNull()?.let { select(it) }
                                }
                            },
                            onUpdate = { config ->
                                val idx = configs.indexOfFirst { it.id == config.id }
                                if (idx >= 0) { configs[idx] = config; persist() }
                            },
                        )
                        tab == Tab.Logs -> LogsScreen(
                            logs = logs,
                            onClear = { TunnelState.clearLogs() },
                        )
                        tab == Tab.Settings -> SettingsScreen(
                            configs = configs,
                            onImport = { imported ->
                                imported.forEach { cfg ->
                                    if (configs.none { it.id == cfg.id }) configs.add(cfg)
                                }
                                persist()
                            },
                        )
                    }
                }
                BottomNav(current = tab, editing = editing) {
                    tab = it
                    editing = false
                }
            }

            // Draggable floating theme button: isolated composable so
            // dragging never recomposes the rest of the UI.
            FloatingThemeToolbar(
                maxWidth = maxWidth,
                maxHeight = maxHeight,
                themeMode = themeMode,
                dynamicColors = dynamicColors,
                onThemeMode = {
                    themeMode = it
                    Settings.putString(context, "themeMode", it.name)
                },
                onDynamicColors = {
                    dynamicColors = it
                    Settings.putBool(context, "dynamicColors", it)
                },
            )
        }

    }
}


/**
 * Floating theme toolbar in the style of the user's UmbraProxy
 * FloatingToolbar: a draggable palette tab on the right edge; tapping
 * it opens a floating panel next to the tab (not a bottom sheet).
 */
@Composable
private fun FloatingThemeToolbar(
    maxWidth: androidx.compose.ui.unit.Dp,
    maxHeight: androidx.compose.ui.unit.Dp,
    themeMode: ThemeMode,
    dynamicColors: Boolean,
    onThemeMode: (ThemeMode) -> Unit,
    onDynamicColors: (Boolean) -> Unit,
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val tabWidthDp = 48.dp
    val tabHeightDp = 56.dp
    val panelWidthDp = 220.dp
    val maxOffsetY = with(density) { (maxHeight - tabHeightDp - 90.dp).toPx() }
        .coerceAtLeast(0f)
    var offsetY by remember(maxOffsetY) {
        mutableFloatStateOf(
            Settings.getFloat(context, "fabFraction", 0.5f).coerceIn(0f, 1f) * maxOffsetY,
        )
    }
    var expanded by remember { mutableStateOf(false) }
    val topPx = with(density) { 70.dp.toPx() }
    val tabXPx = with(density) { (maxWidth - tabWidthDp).toPx() }
    val panelXPx = with(density) { (maxWidth - tabWidthDp - panelWidthDp - 8.dp).toPx() }
    // Keep the panel on screen even when the tab is dragged to the bottom.
    val panelMaxYPx = with(density) { (maxHeight - 320.dp).toPx() }.coerceAtLeast(topPx)

    Box(modifier = Modifier.fillMaxSize()) {
        if (expanded) {
            // Tap outside the panel to close it.
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clickable(
                        interactionSource = remember {
                            androidx.compose.foundation.interaction.MutableInteractionSource()
                        },
                        indication = null,
                    ) { expanded = false },
            )
        }

        androidx.compose.animation.AnimatedVisibility(
            visible = expanded,
            enter = androidx.compose.animation.fadeIn(),
            exit = androidx.compose.animation.fadeOut(),
            modifier = Modifier.offset {
                IntOffset(
                    panelXPx.roundToInt(),
                    (topPx + offsetY).coerceAtMost(panelMaxYPx).roundToInt(),
                )
            },
        ) {
            androidx.compose.material3.Surface(
                modifier = Modifier.width(panelWidthDp),
                shape = RoundedCornerShape(28.dp),
                color = NexColors.Surface,
                shadowElevation = 8.dp,
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        "Theme",
                        fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                        color = NexColors.TextSecondary,
                        modifier = Modifier.padding(start = 8.dp, bottom = 6.dp, top = 4.dp),
                    )
                    ThemeOption(
                        R.drawable.ic_tabler_device_desktop, "System",
                        themeMode == ThemeMode.System,
                    ) { onThemeMode(ThemeMode.System); expanded = false }
                    ThemeOption(
                        R.drawable.ic_tabler_sun, "Light",
                        themeMode == ThemeMode.Light,
                    ) { onThemeMode(ThemeMode.Light); expanded = false }
                    ThemeOption(
                        R.drawable.ic_tabler_moon, "Dark",
                        themeMode == ThemeMode.Dark,
                    ) { onThemeMode(ThemeMode.Dark); expanded = false }
                    Spacer(Modifier.height(4.dp))
                    Divider()
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            "Dynamic colors",
                            fontSize = 13.sp, fontWeight = FontWeight.Medium,
                            color = NexColors.TextSecondary,
                            modifier = Modifier.weight(1f),
                        )
                        NexSwitch(dynamicColors, onDynamicColors)
                    }
                }
            }
        }

        androidx.compose.material3.Surface(
            onClick = { expanded = !expanded },
            modifier = Modifier
                .offset { IntOffset(tabXPx.roundToInt(), (topPx + offsetY).roundToInt()) }
                .pointerInput(maxOffsetY) {
                    detectDragGestures(
                        onDragEnd = {
                            if (maxOffsetY > 0f) {
                                Settings.putFloat(
                                    context, "fabFraction",
                                    (offsetY / maxOffsetY).coerceIn(0f, 1f),
                                )
                            }
                        },
                        onDrag = { change, dragAmount ->
                            change.consume()
                            offsetY = (offsetY + dragAmount.y).coerceIn(0f, maxOffsetY)
                        },
                    )
                },
            shape = RoundedCornerShape(topStart = 16.dp, bottomStart = 16.dp),
            color = NexColors.Accent,
            shadowElevation = 6.dp,
        ) {
            Box(
                modifier = Modifier.size(width = tabWidthDp, height = tabHeightDp),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_tabler_palette),
                    contentDescription = "Theme (drag to move)",
                    tint = Color.White,
                    modifier = Modifier.size(22.dp),
                )
            }
        }
    }
}

/* ---------------- Home (original layout, screenshot palette/corners) ---------------- */

@Composable
private fun HomeScreen(
    connected: Boolean,
    connecting: Boolean,
    selected: TunnelConfig?,
    onToggleConnection: () -> Unit,
    onOpenConfigs: () -> Unit,
    onAddConfig: () -> Unit,
) {
    val context = LocalContext.current
    var autoReconnect by remember { mutableStateOf(Settings.getBool(context, "autoReconnect", true)) }
    var checkUdp by remember { mutableStateOf(Settings.getBool(context, "checkUdp", true)) }
    var lanSharing by remember { mutableStateOf(Settings.getBool(context, "lanSharing", false)) }
    var startOnBoot by remember { mutableStateOf(Settings.getBool(context, "startOnBoot", false)) }
    val localPort = Settings.getInt(context, "localPort", 10808)

    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "NexTunnel", fontSize = 26.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f),
            )
        }
        Spacer(Modifier.height(20.dp))

        // Hero status card
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(28.dp))
                .background(NexColors.Surface)
                .padding(22.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(104.dp)
                        .clip(CircleShape)
                        .background(NexColors.Circle)
                        .clickable { onToggleConnection() },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_tabler_shield_lock),
                        contentDescription = "Toggle connection",
                        tint = if (connected) NexColors.Teal else NexColors.TextSecondary,
                        modifier = Modifier.size(46.dp),
                    )
                }
                Spacer(Modifier.size(18.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        when {
                            connected -> "Connected"
                            connecting -> "Connecting…"
                            else -> "Not connected"
                        },
                        fontSize = 20.sp, fontWeight = FontWeight.SemiBold,
                        color = if (connected) NexColors.Teal else NexColors.TextPrimary,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        selected?.let { "${it.protocol.label} · ${it.detail}" }
                            ?: "Add a config to get started",
                        fontSize = 13.sp, color = NexColors.TextSecondary,
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        MiniTag("SOCKS :$localPort")
                        if (selected != null) MiniTag(selected.coreLabel)
                    }
                    if (connected) {
                        val downBps by TunnelState.downBps.collectAsState()
                        val upBps by TunnelState.upBps.collectAsState()
                        Spacer(Modifier.height(8.dp))
                        Text(
                            "↓ ${formatSpeed(downBps)}   ↑ ${formatSpeed(upBps)}",
                            fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                            color = NexColors.Teal,
                        )
                    }
                }
            }
            Spacer(Modifier.height(20.dp))
            Button(
                onClick = onToggleConnection,
                modifier = Modifier.fillMaxWidth().height(58.dp),
                shape = RoundedCornerShape(20.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (connected) NexColors.SurfaceVariant else NexColors.Accent,
                    contentColor = if (connected) NexColors.TextPrimary else Color.White,
                ),
            ) {
                Icon(painterResource(R.drawable.ic_tabler_power), null, modifier = Modifier.size(20.dp))
                Spacer(Modifier.size(10.dp))
                Text(
                    when {
                        connected -> "Disconnect"
                        connecting -> "Cancel"
                        selected == null -> "Add a config first"
                        else -> "Connect"
                    },
                    fontSize = 16.sp, fontWeight = FontWeight.SemiBold,
                )
            }
        }
        Spacer(Modifier.height(16.dp))

        // Selected config card / empty state
        if (selected != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(24.dp))
                    .background(NexColors.Surface)
                    .clickable { onOpenConfigs() }
                    .padding(18.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val (icon, color) = protocolIcon(selected.protocol)
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(NexColors.SurfaceVariant),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(painterResource(icon), null, tint = color, modifier = Modifier.size(24.dp))
                }
                Spacer(Modifier.size(14.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(selected.name, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                    Text(
                        "${selected.endpoint} · ${selected.detail}",
                        fontSize = 12.5.sp, color = NexColors.TextSecondary,
                    )
                }
                Text(
                    if (selected.pingMs > 0) "${selected.pingMs} ms" else "",
                    fontSize = 13.sp, fontWeight = FontWeight.Bold, color = NexColors.Teal,
                )
                Icon(
                    painterResource(R.drawable.ic_tabler_chevron_right), null,
                    tint = NexColors.TextSecondary, modifier = Modifier.size(20.dp),
                )
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(24.dp))
                    .background(NexColors.Surface)
                    .padding(22.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(
                    painterResource(R.drawable.ic_tabler_stack_2), null,
                    tint = NexColors.TextSecondary, modifier = Modifier.size(40.dp),
                )
                Spacer(Modifier.height(12.dp))
                Text("No configs yet", fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(16.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(modifier = Modifier.weight(1f)) {
                        PrimaryButton(R.drawable.ic_tabler_plus, "New config", onAddConfig)
                    }
                    Box(modifier = Modifier.weight(1f)) {
                        SecondaryButton(R.drawable.ic_tabler_link, "Import", onOpenConfigs)
                    }
                }
            }
        }
        Spacer(Modifier.height(16.dp))

        // Quick toggles grid (2 x 2 small cards, not one giant list)
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            QuickToggle(
                "Auto reconnect", R.drawable.ic_tabler_refresh, autoReconnect, Modifier.weight(1f),
            ) { autoReconnect = it; Settings.putBool(context, "autoReconnect", it) }
            QuickToggle(
                "Check UDP", R.drawable.ic_tabler_activity, checkUdp, Modifier.weight(1f),
            ) { checkUdp = it; Settings.putBool(context, "checkUdp", it) }
        }
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            QuickToggle(
                "LAN sharing", R.drawable.ic_tabler_world_share, lanSharing, Modifier.weight(1f),
            ) { lanSharing = it; Settings.putBool(context, "lanSharing", it) }
            QuickToggle(
                "Start on boot", R.drawable.ic_tabler_power, startOnBoot, Modifier.weight(1f),
            ) { startOnBoot = it; Settings.putBool(context, "startOnBoot", it) }
        }
        Spacer(Modifier.height(18.dp))
        Text(
            "Version 1.2.5",
            fontSize = 12.sp, color = NexColors.TextSecondary,
            modifier = Modifier.align(Alignment.CenterHorizontally),
        )
        Spacer(Modifier.height(18.dp))
    }
}

@Composable
private fun MiniTag(text: String) {
    Text(
        text.uppercase(),
        color = NexColors.AccentSoft, fontSize = 10.sp, fontWeight = FontWeight.ExtraBold,
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(NexColors.Accent.copy(alpha = 0.35f))
            .padding(horizontal = 10.dp, vertical = 6.dp),
    )
}

@Composable
private fun QuickToggle(
    label: String,
    @DrawableRes icon: Int,
    checked: Boolean,
    modifier: Modifier = Modifier,
    onCheckedChange: (Boolean) -> Unit,
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(22.dp))
            .background(NexColors.Surface)
            .padding(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(painterResource(icon), null, tint = NexColors.AccentSoft, modifier = Modifier.size(20.dp))
            Spacer(Modifier.weight(1f))
            NexSwitch(checked, onCheckedChange)
        }
        Spacer(Modifier.height(10.dp))
        Text(label, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
    }
}

/* ---------------- Configs ---------------- */

@Composable
private fun ConfigsScreen(
    configs: List<TunnelConfig>,
    selectedId: Long,
    onSelect: (TunnelConfig) -> Unit,
    onAdd: () -> Unit,
    onEdit: (TunnelConfig) -> Unit,
    onImport: (List<TunnelConfig>) -> Unit,
    onDelete: (TunnelConfig) -> Unit,
    onUpdate: (TunnelConfig) -> Unit,
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    var importOpen by remember { mutableStateOf(false) }
    var importText by remember { mutableStateOf("") }
    var importError by remember { mutableStateOf("") }
    var deleteTarget by remember { mutableStateOf<TunnelConfig?>(null) }
    var qrTarget by remember { mutableStateOf<TunnelConfig?>(null) }
    var pinging by remember { mutableStateOf<Set<Long>>(emptySet()) }

    fun ping(config: TunnelConfig) {
        if (config.id in pinging) return
        pinging = pinging + config.id
        scope.launch {
            val ms = withContext(Dispatchers.IO) {
                val start = System.currentTimeMillis()
                try {
                    Socket().use {
                        it.connect(InetSocketAddress(config.server, config.port), 5000)
                    }
                    (System.currentTimeMillis() - start).toInt().coerceAtLeast(1)
                } catch (e: Exception) { -1 }
            }
            onUpdate(config.copy(pingMs = if (ms > 0) ms else 0))
            TunnelState.log(
                if (ms > 0) "INFO" else "WARN",
                "Ping ${config.name}: ${if (ms > 0) "$ms ms" else "unreachable"}",
            )
            pinging = pinging - config.id
        }
    }

    val fileLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val text = withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openInputStream(uri)?.bufferedReader()?.readText() ?: ""
                    }.getOrDefault("")
                }
                val parsed = parseImportText(text)
                if (parsed.isNotEmpty()) onImport(parsed)
                else TunnelState.log("ERROR", "File import: no valid config found")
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
                        val bmp = context.contentResolver.openInputStream(uri)?.use {
                            BitmapFactory.decodeStream(it)
                        } ?: return@runCatching null
                        decodeQr(bmp)
                    }.getOrNull()
                }
                val parsed = text?.let { parseImportText(it) } ?: emptyList()
                if (parsed.isNotEmpty()) onImport(parsed)
                else TunnelState.log("ERROR", "QR import: no valid config in image")
            }
        }
    }

    if (importOpen) {
        AlertDialog(
            onDismissRequest = { importOpen = false },
            containerColor = NexColors.Surface,
            title = { Text("Import link(s)") },
            text = {
                Column {
                    Text(
                        "Paste one or more vless:// vmess:// trojan:// ss:// ssh:// links, one per line.",
                        fontSize = 13.sp, color = NexColors.TextSecondary,
                    )
                    Spacer(Modifier.height(12.dp))
                    OutlinedTextField(
                        value = importText,
                        onValueChange = { importText = it; importError = "" },
                        placeholder = { Text("vless://…", color = NexColors.TextSecondary) },
                        isError = importError.isNotBlank(),
                        modifier = Modifier.fillMaxWidth().height(130.dp),
                        colors = nexTextFieldColors(),
                        shape = RoundedCornerShape(14.dp),
                    )
                    if (importError.isNotBlank()) {
                        Spacer(Modifier.height(8.dp))
                        Text(importError, color = Color(0xFFF87171), fontSize = 12.sp)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val parsed = parseImportText(importText)
                    if (parsed.isNotEmpty()) {
                        onImport(parsed)
                        importOpen = false
                        importText = ""
                    } else importError = "Could not parse any link."
                }) { Text("Import", color = NexColors.AccentSoft) }
            },
            dismissButton = {
                TextButton(onClick = { importOpen = false }) {
                    Text("Cancel", color = NexColors.TextSecondary)
                }
            },
        )
    }

    deleteTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            containerColor = NexColors.Surface,
            title = { Text("Delete config?") },
            text = { Text(target.name, color = NexColors.TextSecondary) },
            confirmButton = {
                TextButton(onClick = { onDelete(target); deleteTarget = null }) {
                    Text("Delete", color = Color(0xFFF87171))
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) {
                    Text("Cancel", color = NexColors.TextSecondary)
                }
            },
        )
    }

    qrTarget?.let { target ->
        val link = remember(target) { LinkParser.toLink(target) }
        val qrBitmap = remember(link) { encodeQr(link) }
        AlertDialog(
            onDismissRequest = { qrTarget = null },
            containerColor = NexColors.Surface,
            title = { Text(target.name) },
            text = {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    if (qrBitmap != null) {
                        Image(
                            bitmap = qrBitmap.asImageBitmap(),
                            contentDescription = "Config QR code",
                            modifier = Modifier.size(240.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .background(Color.White)
                                .padding(10.dp),
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                    Text(link, fontSize = 11.sp, color = NexColors.TextSecondary, fontFamily = FontFamily.Monospace)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    clipboard.setText(AnnotatedString(link))
                    qrTarget = null
                }) { Text("Copy link", color = NexColors.AccentSoft) }
            },
            dismissButton = {
                TextButton(onClick = { qrTarget = null }) {
                    Text("Close", color = NexColors.TextSecondary)
                }
            },
        )
    }

    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
    ) {
        ScreenTitle("Configs")
        Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            ImportAction(R.drawable.ic_tabler_link, "Link", Modifier.weight(1f)) { importOpen = true }
            ImportAction(R.drawable.ic_tabler_qrcode, "QR image", Modifier.weight(1f)) {
                qrImageLauncher.launch("image/*")
            }
            ImportAction(R.drawable.ic_tabler_file_import, "File", Modifier.weight(1f)) {
                fileLauncher.launch(arrayOf("*/*"))
            }
        }
        Spacer(Modifier.height(16.dp))

        if (configs.isEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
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
                Text("No configs", fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            }
            Spacer(Modifier.height(16.dp))
        }

        configs.forEach { config ->
            val isSelected = config.id == selectedId
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(24.dp))
                    .background(NexColors.Surface)
                    .border(
                        if (isSelected) 1.5.dp else 0.dp,
                        if (isSelected) NexColors.AccentSoft else Color.Transparent,
                        RoundedCornerShape(24.dp),
                    )
                    .clickable { onSelect(config) }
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
                        Text(
                            config.name, fontSize = 15.5.sp, fontWeight = FontWeight.SemiBold,
                            color = if (isSelected) NexColors.AccentSoft else NexColors.TextPrimary,
                        )
                        Text(
                            "${config.endpoint} · ${config.detail}",
                            fontSize = 12.sp, color = NexColors.TextSecondary,
                        )
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text(
                            when {
                                config.id in pinging -> "…"
                                config.pingMs > 0 -> "${config.pingMs} ms"
                                else -> "—"
                            },
                            fontSize = 13.sp, fontWeight = FontWeight.Bold, color = NexColors.Teal,
                        )
                        Text(config.coreLabel, fontSize = 11.sp, color = NexColors.TextSecondary)
                    }
                }
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    ActionIcon(R.drawable.ic_tabler_gauge, "Ping") { ping(config) }
                    ActionIcon(R.drawable.ic_tabler_pencil, "Edit") { onEdit(config) }
                    ActionIcon(R.drawable.ic_tabler_copy, "Duplicate") {
                        onImport(listOf(config.copy(
                            id = System.currentTimeMillis(),
                            name = config.name + " copy",
                        )))
                    }
                    ActionIcon(R.drawable.ic_tabler_share_2, "Copy link") {
                        clipboard.setText(AnnotatedString(LinkParser.toLink(config)))
                        TunnelState.log("INFO", "Link copied: ${config.name}")
                    }
                    ActionIcon(R.drawable.ic_tabler_qrcode, "QR") { qrTarget = config }
                    Spacer(Modifier.weight(1f))
                    ActionIcon(R.drawable.ic_tabler_trash, "Delete") { deleteTarget = config }
                }
            }
            Spacer(Modifier.height(12.dp))
        }

        PrimaryButton(R.drawable.ic_tabler_plus, "Add manually", onAdd)
        Spacer(Modifier.height(18.dp))
    }
}

@Composable
private fun ActionIcon(@DrawableRes icon: Int, label: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .background(NexColors.SurfaceVariant)
            .clickable { onClick() }
            .padding(9.dp),
    ) {
        Icon(painterResource(icon), label, tint = NexColors.TextSecondary, modifier = Modifier.size(18.dp))
    }
}

/** Parse pasted/file text: links (one per line), NexTunnel backup JSON, or raw Xray JSON. */
private fun parseImportText(text: String): List<TunnelConfig> {
    val trimmed = text.trim()
    if (trimmed.isBlank()) return emptyList()
    if (trimmed.startsWith("[")) {
        return runCatching {
            val arr = JSONArray(trimmed)
            (0 until arr.length()).mapIndexed { i, _ ->
                ConfigStore.fromJson(arr.getJSONObject(i))
                    .copy(id = System.currentTimeMillis() + i)
            }
        }.getOrDefault(emptyList())
    }
    if (trimmed.startsWith("{") && trimmed.contains("outbounds")) {
        return listOf(
            TunnelConfig(
                id = System.currentTimeMillis(),
                name = "Imported Xray JSON",
                server = "", port = 443,
                protocol = Protocol.VLESS, security = Security.TLS,
                detail = "raw json", rawJson = trimmed,
            ),
        )
    }
    return trimmed.lines().mapNotNull { LinkParser.parse(it.trim()) }
        .mapIndexed { i, cfg -> cfg.copy(id = System.currentTimeMillis() + i) }
}

private fun decodeQr(bitmap: Bitmap): String? {
    val width = bitmap.width
    val height = bitmap.height
    val pixels = IntArray(width * height)
    bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
    val source = RGBLuminanceSource(width, height, pixels)
    return runCatching {
        MultiFormatReader().decode(BinaryBitmap(HybridBinarizer(source))).text
    }.getOrNull()
}

private fun encodeQr(text: String): Bitmap? = runCatching {
    val matrix = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 512, 512)
    val bmp = Bitmap.createBitmap(512, 512, Bitmap.Config.RGB_565)
    for (x in 0 until 512) for (y in 0 until 512) {
        bmp.setPixel(x, y, if (matrix[x, y]) android.graphics.Color.BLACK else android.graphics.Color.WHITE)
    }
    bmp
}.getOrNull()

/* ---------------- Logs ---------------- */

@Composable
private fun LogsScreen(logs: List<LogLine>, onClear: () -> Unit) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    var query by remember { mutableStateOf("") }
    var captureDebug by remember { mutableStateOf(false) }
    var frozen by remember { mutableStateOf<List<LogLine>?>(null) }
    var levelFilter by remember { mutableStateOf<String?>(null) }
    val source = frozen ?: logs
    val visible = source.filter { entry ->
        (levelFilter == null || entry.level == levelFilter) &&
            (captureDebug || entry.level != "DEBUG") &&
            (query.isBlank() || entry.message.contains(query, ignoreCase = true))
    }
    fun logsText() = visible.joinToString("\n") { "${it.time} ${it.level} ${it.message}" }
    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/plain"),
    ) { uri ->
        if (uri != null) runCatching {
            context.contentResolver.openOutputStream(uri)?.use { it.write(logsText().toByteArray()) }
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Proxy logs", fontSize = 24.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                IconButton(onClick = { clipboard.setText(AnnotatedString(logsText())) }) {
                    Icon(painterResource(R.drawable.ic_tabler_copy), "Copy", tint = NexColors.TextSecondary, modifier = Modifier.size(22.dp))
                }
                IconButton(onClick = { exportLauncher.launch("nextunnel-logs.txt") }) {
                    Icon(painterResource(R.drawable.ic_tabler_download), "Export", tint = NexColors.TextSecondary, modifier = Modifier.size(22.dp))
                }
                IconButton(onClick = onClear) {
                    Icon(painterResource(R.drawable.ic_tabler_trash), "Clear", tint = NexColors.TextSecondary, modifier = Modifier.size(22.dp))
                }
            }
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                singleLine = true,
                placeholder = { Text("Search logs", color = NexColors.TextSecondary) },
                leadingIcon = {
                    Icon(painterResource(R.drawable.ic_tabler_search), null, tint = NexColors.TextSecondary, modifier = Modifier.size(22.dp))
                },
                modifier = Modifier.fillMaxWidth(),
                colors = nexTextFieldColors(),
                shape = RoundedCornerShape(18.dp),
            )
            Spacer(Modifier.height(14.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("DEBUG", "INFO", "WARN", "ERROR").forEach { level ->
                    val count = source.count { it.level == level }
                    val active = levelFilter == level
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (active) NexColors.Accent else NexColors.SurfaceVariant)
                            .clickable { levelFilter = if (active) null else level }
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                    ) {
                        Text(
                            "$level $count", fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                            color = if (active) Color.White else NexColors.TextSecondary,
                        )
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
            DiagnosticsCard()
            Spacer(Modifier.height(16.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Capture DEBUG details", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                    Text("Local time", fontSize = 12.sp, color = NexColors.TextSecondary)
                }
                NexSwitch(captureDebug) { captureDebug = it }
            }
            Spacer(Modifier.height(16.dp))
            Row {
                Text(
                    "Shown: ${visible.size} · Retained: ${source.size}",
                    fontSize = 12.5.sp, color = NexColors.TextSecondary,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    if (frozen != null) "PAUSED" else "LIVE",
                    fontSize = 12.5.sp, fontWeight = FontWeight.Bold,
                    color = if (frozen != null) NexColors.Amber else NexColors.Teal,
                )
            }
            if (visible.isEmpty()) {
                Column(
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Icon(
                        painterResource(R.drawable.ic_tabler_terminal_2), null,
                        tint = NexColors.TextSecondary, modifier = Modifier.size(52.dp),
                    )
                    Spacer(Modifier.height(18.dp))
                    Text("No recorded events yet", fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                }
            } else {
                val scroll = rememberScrollState()
                LaunchedEffect(visible.size, frozen) {
                    if (frozen == null) scroll.animateScrollTo(scroll.maxValue)
                }
                Column(
                    modifier = Modifier
                        .fillMaxWidth().weight(1f)
                        .verticalScroll(scroll)
                        .padding(top = 14.dp, bottom = 80.dp),
                ) {
                    visible.forEach { entry ->
                        Row(modifier = Modifier.padding(vertical = 5.dp)) {
                            Text(
                                entry.level, fontSize = 11.sp, fontWeight = FontWeight.Bold,
                                color = when (entry.level) {
                                    "ERROR" -> Color(0xFFF87171)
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
        Box(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(bottom = 18.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(NexColors.SurfaceVariant)
                .clickable { frozen = if (frozen == null) logs else null }
                .padding(20.dp),
        ) {
            Icon(
                painterResource(
                    if (frozen != null) R.drawable.ic_tabler_player_play
                    else R.drawable.ic_tabler_player_pause,
                ),
                contentDescription = if (frozen != null) "Resume" else "Pause",
                tint = NexColors.TextPrimary, modifier = Modifier.size(24.dp),
            )
        }
    }
}

/* ---------------- Settings (no theme here — floating button only) ---------------- */

@Composable
private fun SettingsScreen(
    configs: List<TunnelConfig>,
    onImport: (List<TunnelConfig>) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var autoReconnect by remember { mutableStateOf(Settings.getBool(context, "autoReconnect", true)) }
    var checkUdp by remember { mutableStateOf(Settings.getBool(context, "checkUdp", true)) }
    var lanSharing by remember { mutableStateOf(Settings.getBool(context, "lanSharing", false)) }
    var perApp by remember { mutableStateOf(Settings.getBool(context, "perApp", false)) }
    var startOnBoot by remember { mutableStateOf(Settings.getBool(context, "startOnBoot", false)) }
    var localPort by remember { mutableStateOf(Settings.getInt(context, "localPort", 10808).toString()) }
    var dns1 by remember { mutableStateOf(Settings.getString(context, "dns1", "1.1.1.1")) }
    var dns2 by remember { mutableStateOf(Settings.getString(context, "dns2", "9.9.9.9")) }
    var perAppPickerOpen by remember { mutableStateOf(false) }
    var perAppCount by remember { mutableStateOf(Settings.getStringSet(context, "perAppPackages").size) }

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        if (uri != null) runCatching {
            val arr = JSONArray()
            configs.forEach { arr.put(ConfigStore.toJson(it)) }
            context.contentResolver.openOutputStream(uri)?.use {
                it.write(arr.toString(2).toByteArray())
            }
        }
    }
    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) scope.launch {
            val text = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openInputStream(uri)?.bufferedReader()?.readText() ?: ""
                }.getOrDefault("")
            }
            val parsed = parseImportText(text)
            if (parsed.isNotEmpty()) onImport(parsed)
        }
    }

    if (perAppPickerOpen) {
        PerAppPicker(onBack = {
            perAppPickerOpen = false
            perAppCount = Settings.getStringSet(context, "perAppPackages").size
        })
        return
    }

    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
    ) {
        ScreenTitle("Settings")
        SectionCard("Connection") {
            NexField("LOCAL SOCKS PORT", localPort, { value ->
                localPort = value.filter(Char::isDigit)
                localPort.toIntOrNull()?.let {
                    if (it in 1024..65534) Settings.putInt(context, "localPort", it)
                }
            }, KeyboardType.Number)
            ToggleRow("Auto reconnect", autoReconnect) {
                autoReconnect = it; Settings.putBool(context, "autoReconnect", it)
            }
            ToggleRow("Check UDP after connect", checkUdp) {
                checkUdp = it; Settings.putBool(context, "checkUdp", it)
            }
            ToggleRow("LAN sharing (SOCKS/HTTP on 0.0.0.0)", lanSharing) {
                lanSharing = it; Settings.putBool(context, "lanSharing", it)
            }
            if (lanSharing) {
                Text(
                    "Warning: anyone on your Wi-Fi can use the proxy without a password.",
                    fontSize = 11.5.sp, color = NexColors.Amber,
                )
            }
            ToggleRow("Start after device reboot", startOnBoot) {
                startOnBoot = it; Settings.putBool(context, "startOnBoot", it)
            }
        }
        Spacer(Modifier.height(14.dp))
        SectionCard("DNS") {
            NexField("PRIMARY DNS", dns1, {
                dns1 = it; Settings.putString(context, "dns1", it.trim())
            })
            NexField("SECONDARY DNS", dns2, {
                dns2 = it; Settings.putString(context, "dns2", it.trim())
            })
        }
        Spacer(Modifier.height(14.dp))
        SectionCard("Per-app proxy") {
            ToggleRow("Only selected apps use the tunnel", perApp) {
                perApp = it; Settings.putBool(context, "perApp", it)
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(NexColors.SurfaceVariant)
                    .clickable { perAppPickerOpen = true }
                    .padding(horizontal = 16.dp, vertical = 15.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(painterResource(R.drawable.ic_tabler_apps), null, tint = NexColors.AccentSoft, modifier = Modifier.size(22.dp))
                Spacer(Modifier.size(13.dp))
                Text("Select apps", fontSize = 15.sp, modifier = Modifier.weight(1f))
                Text("$perAppCount selected", fontSize = 12.5.sp, color = NexColors.TextSecondary)
                Icon(painterResource(R.drawable.ic_tabler_chevron_right), null, tint = NexColors.TextSecondary, modifier = Modifier.size(19.dp))
            }
        }
        Spacer(Modifier.height(14.dp))
        SectionCard("Backup") {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(modifier = Modifier.weight(1f)) {
                    SecondaryButton(R.drawable.ic_tabler_upload, "Export configs") {
                        exportLauncher.launch("nextunnel-backup.json")
                    }
                }
                Box(modifier = Modifier.weight(1f)) {
                    SecondaryButton(R.drawable.ic_tabler_download, "Import backup") {
                        importLauncher.launch(arrayOf("*/*"))
                    }
                }
            }
        }
        Spacer(Modifier.height(20.dp))
        Text(
            "Version 1.2.5",
            fontSize = 12.sp, color = NexColors.TextSecondary,
            modifier = Modifier.align(Alignment.CenterHorizontally),
        )
        Spacer(Modifier.height(18.dp))
    }
}

@Composable
private fun PerAppPicker(onBack: () -> Unit) {
    val context = LocalContext.current
    var query by remember { mutableStateOf("") }
    var selected by remember {
        mutableStateOf(Settings.getStringSet(context, "perAppPackages"))
    }
    val apps = remember {
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        context.packageManager.queryIntentActivities(intent, 0)
            .map { it.activityInfo.packageName to it.loadLabel(context.packageManager).toString() }
            .distinctBy { it.first }
            .filter { it.first != context.packageName }
            .sortedBy { it.second.lowercase() }
    }
    val visible = apps.filter {
        query.isBlank() || it.second.contains(query, true) || it.first.contains(query, true)
    }
    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(painterResource(R.drawable.ic_tabler_x), "Back", tint = NexColors.TextSecondary)
            }
            Column(modifier = Modifier.weight(1f)) {
                Text("Select apps", fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
                Text(
                    "${selected.size} selected · applied on next connect",
                    fontSize = 12.sp, color = NexColors.TextSecondary,
                )
            }
        }
        Spacer(Modifier.height(12.dp))
        OutlinedTextField(
            value = query, onValueChange = { query = it }, singleLine = true,
            placeholder = { Text("Search apps", color = NexColors.TextSecondary) },
            leadingIcon = {
                Icon(painterResource(R.drawable.ic_tabler_search), null, tint = NexColors.TextSecondary, modifier = Modifier.size(21.dp))
            },
            modifier = Modifier.fillMaxWidth(),
            colors = nexTextFieldColors(), shape = RoundedCornerShape(16.dp),
        )
        Spacer(Modifier.height(12.dp))
        Column(
            modifier = Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()),
        ) {
            visible.forEach { (pkg, label) ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .clickable {
                            selected = if (pkg in selected) selected - pkg else selected + pkg
                            Settings.putStringSet(context, "perAppPackages", selected)
                        }
                        .padding(horizontal = 12.dp, vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(label, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold)
                        Text(pkg, fontSize = 11.sp, color = NexColors.TextSecondary)
                    }
                    NexSwitch(pkg in selected) { on ->
                        selected = if (on) selected + pkg else selected - pkg
                        Settings.putStringSet(context, "perAppPackages", selected)
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

/* ---------------- Theme sheet / nav / shared pieces ---------------- */

@Composable
private fun ThemeOption(
    @DrawableRes icon: Int,
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    androidx.compose.material3.Surface(
        onClick = onClick,
        shape = RoundedCornerShape(20.dp),
        color = if (selected) NexColors.Accent else NexColors.Surface,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                painterResource(icon), null,
                tint = if (selected) Color.White else NexColors.TextSecondary,
                modifier = Modifier.size(18.dp),
            )
            Text(
                label, fontSize = 13.sp,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                color = if (selected) Color.White else NexColors.TextPrimary,
            )
        }
    }
}

@Composable
private fun BottomNav(current: Tab, editing: Boolean, onSelect: (Tab) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp, bottom = 6.dp)
            .clip(RoundedCornerShape(24.dp))
            .background(NexColors.Surface)
            .padding(horizontal = 8.dp, vertical = 6.dp),
    ) {
        Tab.entries.forEach { tab ->
            val active = tab == current || (editing && tab == Tab.Configs)
            Column(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(17.dp))
                    .background(if (active) NexColors.SurfaceVariant else Color.Transparent)
                    .clickable { onSelect(tab) }
                    .padding(vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(
                    painterResource(tab.icon), tab.label,
                    tint = if (active) NexColors.AccentSoft else NexColors.TextSecondary,
                    modifier = Modifier.size(22.dp),
                )
                Spacer(Modifier.height(3.dp))
                Text(
                    tab.label, fontSize = 11.sp, fontWeight = FontWeight.Bold,
                    color = if (active) NexColors.TextPrimary else NexColors.TextSecondary,
                )
            }
        }
    }
}

fun formatSpeed(bps: Long): String = when {
    bps >= 1_000_000 -> String.format("%.1f MB/s", bps / 1_000_000.0)
    bps >= 1_000 -> String.format("%.0f KB/s", bps / 1_000.0)
    else -> "$bps B/s"
}

fun formatBytes(b: Long): String = when {
    b >= 1_000_000_000 -> String.format("%.2f GB", b / 1_000_000_000.0)
    b >= 1_000_000 -> String.format("%.1f MB", b / 1_000_000.0)
    b >= 1_000 -> String.format("%.0f KB", b / 1_000.0)
    else -> "$b B"
}

@Composable
private fun DiagnosticsCard() {
    val connected by TunnelState.connected.collectAsState()
    val downBps by TunnelState.downBps.collectAsState()
    val upBps by TunnelState.upBps.collectAsState()
    val downTotal by TunnelState.downTotal.collectAsState()
    val upTotal by TunnelState.upTotal.collectAsState()
    val sessionStart by TunnelState.sessionStartMs.collectAsState()
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(connected) {
        while (connected) {
            now = System.currentTimeMillis()
            kotlinx.coroutines.delay(1000)
        }
    }
    val uptimeSec = if (connected && sessionStart > 0) (now - sessionStart) / 1000 else 0
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(NexColors.Surface)
            .padding(16.dp),
    ) {
        Text("Diagnostics", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(10.dp))
        Row(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Download", fontSize = 11.sp, color = NexColors.TextSecondary)
                Text(formatSpeed(downBps), fontSize = 16.sp, fontWeight = FontWeight.Bold, color = NexColors.Teal)
                Text(formatBytes(downTotal), fontSize = 12.sp, color = NexColors.TextSecondary)
            }
            Column(modifier = Modifier.weight(1f)) {
                Text("Upload", fontSize = 11.sp, color = NexColors.TextSecondary)
                Text(formatSpeed(upBps), fontSize = 16.sp, fontWeight = FontWeight.Bold)
                Text(formatBytes(upTotal), fontSize = 12.sp, color = NexColors.TextSecondary)
            }
            Column(modifier = Modifier.weight(1f)) {
                Text("Session", fontSize = 11.sp, color = NexColors.TextSecondary)
                Text(
                    String.format("%02d:%02d:%02d", uptimeSec / 3600, uptimeSec % 3600 / 60, uptimeSec % 60),
                    fontSize = 16.sp, fontWeight = FontWeight.Bold,
                )
                Text(if (connected) "connected" else "offline", fontSize = 12.sp, color = NexColors.TextSecondary)
            }
        }
    }
}

@Composable
fun ScreenTitle(title: String) {
    Spacer(Modifier.height(14.dp))
    Text(title, fontSize = 24.sp, fontWeight = FontWeight.SemiBold)
    Spacer(Modifier.height(18.dp))
}

@Composable
fun Divider() {
    Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(NexColors.Border))
}

@Composable
fun ToggleRow(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, fontSize = 15.5.sp, modifier = Modifier.weight(1f))
        NexSwitch(checked, onCheckedChange)
    }
}

@Composable
fun NexSwitch(checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Switch(
        checked = checked,
        onCheckedChange = onCheckedChange,
        colors = SwitchDefaults.colors(
            checkedThumbColor = NexColors.SwitchThumb,
            checkedTrackColor = NexColors.SwitchTrack,
            checkedBorderColor = Color.Transparent,
            uncheckedThumbColor = NexColors.TextSecondary,
            uncheckedTrackColor = NexColors.SurfaceVariant,
            uncheckedBorderColor = NexColors.Border,
        ),
    )
}

@Composable
private fun ImportAction(
    @DrawableRes icon: Int,
    text: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit = {},
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(18.dp))
            .background(NexColors.Surface)
            .clickable { onClick() }
            .padding(vertical = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(painterResource(icon), null, tint = NexColors.AccentSoft, modifier = Modifier.size(22.dp))
        Spacer(Modifier.height(6.dp))
        Text(text, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
fun PrimaryButton(@DrawableRes icon: Int, text: String, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().height(56.dp),
        shape = RoundedCornerShape(20.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = NexColors.Accent, contentColor = Color.White,
        ),
    ) {
        Icon(painterResource(icon), null, modifier = Modifier.size(19.dp))
        Spacer(Modifier.size(8.dp))
        Text(text, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
    }
}

@Composable
fun SecondaryButton(@DrawableRes icon: Int, text: String, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().height(52.dp),
        shape = RoundedCornerShape(18.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = NexColors.SurfaceVariant,
            contentColor = NexColors.TextPrimary,
        ),
    ) {
        Icon(painterResource(icon), null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.size(8.dp))
        Text(text, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
    }
}

@Composable
fun FieldLabel(text: String) {
    Text(text, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = NexColors.TextSecondary)
    Spacer(Modifier.height(7.dp))
}

@Composable
fun NexField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    keyboardType: KeyboardType = KeyboardType.Text,
    password: Boolean = false,
    singleLine: Boolean = true,
) {
    var showPassword by remember { mutableStateOf(false) }
    Spacer(Modifier.height(12.dp))
    FieldLabel(label)
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        singleLine = singleLine,
        minLines = if (singleLine) 1 else 3,
        modifier = Modifier.fillMaxWidth(),
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
        visualTransformation = if (password && !showPassword) {
            PasswordVisualTransformation()
        } else VisualTransformation.None,
        trailingIcon = if (password) {
            {
                IconButton(onClick = { showPassword = !showPassword }) {
                    Icon(
                        painterResource(
                            if (showPassword) R.drawable.ic_tabler_eye_off
                            else R.drawable.ic_tabler_eye,
                        ),
                        contentDescription = "Show/hide",
                        tint = NexColors.TextSecondary,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        } else null,
        colors = nexTextFieldColors(),
        shape = RoundedCornerShape(14.dp),
    )
}

@Composable
fun nexTextFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = NexColors.AccentSoft,
    unfocusedBorderColor = NexColors.Border,
    focusedContainerColor = NexColors.Background,
    unfocusedContainerColor = NexColors.Background,
    focusedTextColor = NexColors.TextPrimary,
    unfocusedTextColor = NexColors.TextPrimary,
    cursorColor = NexColors.AccentSoft,
)

private fun protocolIcon(protocol: Protocol): Pair<Int, Color> = when (protocol) {
    Protocol.VLESS -> R.drawable.ic_tabler_bolt to NexColors.AccentSoft
    Protocol.VMESS -> R.drawable.ic_tabler_bolt to NexColors.Sky
    Protocol.TROJAN -> R.drawable.ic_tabler_shield to NexColors.Teal
    Protocol.SHADOWSOCKS -> R.drawable.ic_tabler_shield_lock to NexColors.Amber
    Protocol.SSH -> R.drawable.ic_tabler_terminal_2 to NexColors.Amber
    Protocol.SSH_DNSTT -> R.drawable.ic_tabler_antenna to NexColors.Sky
}
