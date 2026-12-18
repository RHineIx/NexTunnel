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

val LocalHazeState = androidx.compose.runtime.compositionLocalOf<HazeState?> { null }

/** Marks scrollable content as the backdrop-blur source for the bars. */
@Composable
fun Modifier.hazeContent(): Modifier {
    val state = LocalHazeState.current
    return if (state != null) this.hazeSource(state) else this
}

private enum class Tab(val label: String, @DrawableRes val icon: Int) {
    Home("Home", R.drawable.ic_tabler_home),
    Configs("Configs", R.drawable.ic_tabler_stack_2),
    Logs("Logs", R.drawable.ic_tabler_terminal_2),
    Settings("Settings", R.drawable.ic_tabler_settings),
}

private fun screenRank(screen: String): Int = when (screen) {
    "edit", "apps" -> Tab.entries.size
    else -> Tab.entries.indexOfFirst { it.name == screen }.coerceAtLeast(0)
}

@OptIn(ExperimentalLayoutApi::class, androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun NexTunnelApp(importUri: android.net.Uri? = null, onImportUriConsumed: () -> Unit = {}) {
    val context = LocalContext.current
    var tab by remember { mutableStateOf(Tab.Home) }
    var editing by remember { mutableStateOf(false) }
    var perAppPickerOpen by remember { mutableStateOf(false) }
    var editingConfig by remember { mutableStateOf<TunnelConfig?>(null) }
    val connected by TunnelState.connected.collectAsState()
    val connecting by TunnelState.connecting.collectAsState()
    var logsEnabled by remember {
        mutableStateOf(Settings.getBool(context, "logsEnabled", false))
            .also { TunnelState.logsEnabled = it.value }
    }

    val configs = remember {
        mutableStateListOf<TunnelConfig>().apply { addAll(ConfigStore.load(context)) }
    }
    var selectedId by remember {
        mutableStateOf(Settings.getLong(context, "selectedId", configs.firstOrNull()?.id ?: 0L))
    }
    val selected = configs.firstOrNull { it.id == selectedId } ?: configs.firstOrNull()
    var updateInfo by remember { mutableStateOf<UpdateInfo?>(null) }
    var pendingImport by remember { mutableStateOf<List<TunnelConfig>?>(null) }
    val currentVersion = remember {
        runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName
        }.getOrNull() ?: "0.0.0"
    }
    LaunchedEffect(Unit) {
        if (Settings.getBool(context, "autoUpdateCheck", true)) {
            updateInfo = withContext(Dispatchers.IO) {
                runCatching { UpdateManager.check(context, currentVersion) }.getOrNull()
            }
        }
    }
    val persistScope = rememberCoroutineScope()
    var persistJob by remember { mutableStateOf<Job?>(null) }
    // Encrypted save off the main thread, debounced, latest snapshot wins.
    // pingMs is transient and never persisted.
    fun persist() {
        val snapshot = configs.map { it.copy(pingMs = 0) }
        persistJob?.cancel()
        persistJob = persistScope.launch {
            delay(300)
            withContext(Dispatchers.IO) {
                runCatching { ConfigStore.save(context, snapshot) }
                    .onFailure { TunnelState.log("ERROR", "Config save failed: ${it.message}") }
            }
        }
    }

    fun configKey(c: TunnelConfig) = listOf(
        c.protocol.name, c.server.lowercase(), c.port.toString(), c.uuid,
        c.password, c.network, c.path, c.host,
    ).joinToString("|")

    /** Adds imported configs, skipping content duplicates. Returns added count. */
    fun importConfigs(imported: List<TunnelConfig>, selectIfEmpty: Boolean = false): Int {
        val wasEmpty = configs.isEmpty()
        val seen = configs.mapTo(mutableSetOf()) { configKey(it) }
        var added = 0
        var skipped = 0
        imported.forEach { cfg ->
            if (seen.add(configKey(cfg))) { configs.add(cfg); added++ } else skipped++
        }
        if (added > 0) persist()
        if (skipped > 0) {
            TunnelState.log("INFO", "Import: skipped $skipped duplicate config(s)")
            android.widget.Toast.makeText(
                context, "Skipped $skipped duplicate config(s)",
                android.widget.Toast.LENGTH_SHORT,
            ).show()
        }
        if (selectIfEmpty && wasEmpty) configs.firstOrNull()?.let {
            selectedId = it.id
            Settings.putLong(context, "selectedId", it.id)
        }
        return added
    }

    val storeRecovered by ConfigStore.storeRecovered.collectAsState()
    var recoveryWarned by remember { mutableStateOf(false) }
    LaunchedEffect(storeRecovered) {
        if (storeRecovered && !recoveryWarned) {
            recoveryWarned = true
            android.widget.Toast.makeText(
                context,
                "Saved configs could not be read; a backup copy was kept",
                android.widget.Toast.LENGTH_LONG,
            ).show()
        }
    }

    // Import from an opened .nex file or nex:// link.
    androidx.compose.runtime.LaunchedEffect(importUri) {
        val uri = importUri ?: return@LaunchedEffect
        onImportUriConsumed()
        val imported = withContext(Dispatchers.IO) {
            runCatching {
                if (uri.scheme == "nex") {
                    listOfNotNull(app.nextunnel.engine.NexFile.fromLink(uri.toString()))
                } else {
                    val bytes = context.contentResolver.openInputStream(uri)?.use { readBounded(it) } ?: ByteArray(0)
                    if (app.nextunnel.engine.NexFile.isNexFile(bytes))
                        app.nextunnel.engine.NexFile.importAll(bytes)
                    else parseImportText(String(bytes, Charsets.UTF_8))
                }
            }.getOrDefault(emptyList())
        }
        // External links/files require explicit confirmation and are
        // never auto-selected.
        if (imported.isNotEmpty()) pendingImport = imported
    }
    NexAnimatedDialog(pendingImport) { imported, motion ->
        AlertDialog(
            modifier = motion,
            onDismissRequest = { pendingImport = null },
            containerColor = NexColors.Surface,
            title = { Text("Import config?", color = NexColors.TextPrimary) },
            text = {
                Text(
                    imported.joinToString("\n") {
                        if (it.locked) "${it.name} · Locked" else "${it.name} · ${it.protocol.label}"
                    },
                    color = NexColors.TextSecondary, fontSize = 13.sp,
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    importConfigs(imported)
                    pendingImport = null
                    tab = Tab.Configs
                }) { Text("Import", color = NexColors.AccentSoft) }
            },
            dismissButton = {
                TextButton(onClick = { pendingImport = null }) {
                    Text("Cancel", color = NexColors.TextSecondary)
                }
            },
        )
    }

    fun select(config: TunnelConfig) {
        val changed = selectedId != config.id
        selectedId = config.id
        Settings.putLong(context, "selectedId", config.id)
        // Switching config while connected restarts the tunnel on the new
        // config automatically, no manual reconnect needed.
        if (changed && (connected || connecting) && config.expired) {
            NexVpnService.stop(context)
        }
        if (changed && (connected || connecting) && !config.expired) {
            TunnelState.log("INFO", "Switching to ${config.name}, reconnecting…")
            NexVpnService.stop(context)
            android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
                NexVpnService.start(context)
            }, 700)
        }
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
        if (selected.expired) {
            TunnelState.log("ERROR", "Config expired: ${selected.name}")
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

    // Theme: persisted, controlled from Settings > Appearance.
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
    val view = androidx.compose.ui.platform.LocalView.current
    androidx.compose.runtime.SideEffect {
        val window = (view.context as? android.app.Activity)?.window
        if (window != null) {
            val controller = androidx.core.view.WindowCompat.getInsetsController(window, view)
            controller.isAppearanceLightStatusBars = !dark
            controller.isAppearanceLightNavigationBars = !dark
        }
    }
    val logs by TunnelState.logs.collectAsState()

    val inputFocus = remember { InputFocusState() }
    val imeVisible = WindowInsets.isImeVisible
    val dismissInput = rememberDismissInput(inputFocus, imeVisible)
    val screen = when {
        editing -> "edit"
        perAppPickerOpen -> "apps"
        else -> tab.name
    }
    // One stable capture graph: swapping HazeState (or the provider above
    // AnimatedContent) mid-transition resets the transition and the page
    // never changes. Outgoing headers are hidden via LocalPageActive.
    val hazeState = rememberHazeState()
    val activeScreen = screen
    // Hierarchical back: dismiss input first, then leave the topmost
    // screen back to where it was opened from (editor -> its tab,
    // per-app picker -> Settings), then any tab -> Home. Home exits.
    BackHandler(enabled = inputFocus.hasFocus || imeVisible || screen != Tab.Home.name) {
        if (!dismissInput()) {
            when {
                editing -> { clearEditorDraft(); editing = false }
                perAppPickerOpen -> perAppPickerOpen = false
                tab != Tab.Home -> tab = Tab.Home
            }
        }
    }
    var navHeightPx by remember { mutableStateOf(0) }
    val density = LocalDensity.current
    val navInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val navHeight = if (navHeightPx > 0) with(density) { navHeightPx.toDp() } else 96.dp + navInset
    NexTunnelTheme(dark = dark) {
      androidx.compose.runtime.CompositionLocalProvider(
          LocalHazeState provides hazeState,
          LocalBottomNavClearance provides (if (imeVisible) 16.dp else navHeight + 16.dp),
          LocalInputFocus provides inputFocus,
      ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(NexColors.Background)
                .imePadding()
                .pointerInput(dismissInput) {
                    detectTapGestures(onTap = { dismissInput() })
                },
        ) {
            Box(
                modifier = Modifier.fillMaxSize(),
            ) {
                AnimatedContent(
                    targetState = screen,
                    transitionSpec = {
                        pageMotion(forward = screenRank(targetState) >= screenRank(initialState))
                    },
                    label = "screen",
                ) { screen ->
                    val active = screen == activeScreen
                    androidx.compose.runtime.CompositionLocalProvider(
                        LocalPageActive provides active,
                    ) {
                    when {
                        screen == "edit" -> EditConfigScreen(
                            initial = editingConfig,
                            onBack = { if (!dismissInput()) { clearEditorDraft(); editing = false } },
                            onSave = { config ->
                                val idx = configs.indexOfFirst { it.id == config.id }
                                val wasEmpty = configs.isEmpty()
                                if (idx >= 0) configs[idx] = config else configs.add(config)
                                persist()
                                if (wasEmpty) select(config)
                                clearEditorDraft()
                                editing = false
                                tab = Tab.Configs
                            },
                        )
                        screen == Tab.Home.name -> HomeScreen(
                            connected = connected,
                            connecting = connecting,
                            selected = selected,
                            onToggleConnection = { toggleConnection() },
                            onOpenConfigs = { tab = Tab.Configs },
                            onAddConfig = { editingConfig = null; editing = true },
                        )
                        screen == Tab.Configs.name -> ConfigsScreen(
                            configs = configs,
                            connected = connected,
                            selectedId = selected?.id ?: 0L,
                            onSelect = { select(it); tab = Tab.Home },
                            onAdd = { editingConfig = null; editing = true },
                            onEdit = { editingConfig = it; editing = true },
                            onImport = { imported -> importConfigs(imported, selectIfEmpty = true) },
                            onDuplicate = { config ->
                                configs.add(config); persist()
                            },
                            onDelete = { config ->
                                configs.remove(config)
                                persist()
                                if (selectedId == config.id) {
                                    configs.firstOrNull()?.let { select(it) }
                                }
                            },
                            onPing = { id, ms ->
                                // Only pingMs on the latest copy; never persisted,
                                // so a ping cannot overwrite newer edits.
                                val idx = configs.indexOfFirst { it.id == id }
                                if (idx >= 0) configs[idx] = configs[idx].copy(pingMs = ms)
                            },
                        )
                        screen == Tab.Logs.name -> LogsScreen(
                            logs = logs,
                            onClear = { TunnelState.clearLogs() },
                        )
                        screen == "apps" -> PerAppPicker(
                            onBack = { if (!dismissInput()) perAppPickerOpen = false },
                        )
                        screen == Tab.Settings.name -> SettingsScreen(
                            onOpenApps = { dismissInput(); perAppPickerOpen = true },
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
                            updateInfo = updateInfo,
                            onUpdateFound = { updateInfo = it },
                            logsEnabled = logsEnabled,
                            onLogsEnabled = {
                                logsEnabled = it
                                Settings.putBool(context, "logsEnabled", it)
                                TunnelState.logsEnabled = it
                                if (!it) {
                                    TunnelState.clearLogs()
                                    if (tab == Tab.Logs) tab = Tab.Home
                                }
                            },
                            configs = configs,
                            onImport = { imported -> importConfigs(imported) },
                        )
                    }
                    }
                }
            }
            // Match the fade to the floating bar's measured bounds, including
            // the system inset. The fade is separate from its rounded surface.
            AnimatedVisibility(
                visible = !imeVisible,
                modifier = Modifier.align(Alignment.BottomCenter),
                enter = fadeIn(tween(180, easing = NexMotionEasing)),
                exit = fadeOut(tween(140, easing = NexMotionEasing)),
            ) {
                BottomNavFade(modifier = Modifier, height = navHeight)
            }
            AnimatedVisibility(
                visible = !imeVisible,
                modifier = Modifier.align(Alignment.BottomCenter),
                enter = fadeIn(tween(180, easing = NexMotionEasing)),
                exit = fadeOut(tween(140, easing = NexMotionEasing)),
            ) {
                Box(
                    modifier = Modifier
                        .onSizeChanged { if (it.height > 0) navHeightPx = it.height }
                        .navigationBarsPadding()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                ) {
                    BottomNav(current = tab, editing = editing, logsEnabled = logsEnabled, updateBadge = updateInfo != null) {
                        dismissInput()
                        tab = it
                        editing = false
                        perAppPickerOpen = false
                    }
                }
            }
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
    val localPort = Settings.getInt(context, "localPort", 10808)

    GlassScrollPage(
        header = {
            Box(
                modifier = Modifier.fillMaxWidth().heightIn(min = CompactHeaderHeight),
                contentAlignment = Alignment.CenterStart,
            ) {
                Text(
                    text = buildAnnotatedString {
                        append("Ne")
                        // Fixed launcher-brand mint; independent of theme accent.
                        withStyle(SpanStyle(color = NexColors.BrandMint)) { append("x") }
                        append("Tunnel")
                    },
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Black,
                    color = NexColors.TextPrimary,
                )
            }
        },
    ) {

        // Hero status card
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(28.dp))
                .background(NexColors.Surface)
                .animateContentSize(tween(300))
                .padding(22.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                val pulse = rememberInfiniteTransition(label = "pulse")
                val pulseScale by pulse.animateFloat(
                    initialValue = 1f, targetValue = 1.22f,
                    animationSpec = infiniteRepeatable(
                        tween(1100), RepeatMode.Restart,
                    ),
                    label = "pulseScale",
                )
                val pulseAlpha by pulse.animateFloat(
                    initialValue = 0.35f, targetValue = 0f,
                    animationSpec = infiniteRepeatable(
                        tween(1100), RepeatMode.Restart,
                    ),
                    label = "pulseAlpha",
                )
                val circleScale by animateFloatAsState(
                    if (connected) 1.04f else 1f,
                    spring(dampingRatio = 0.9f, stiffness = 320f),
                    label = "circleScale",
                )
                val iconTint by animateColorAsState(
                    if (connected) NexColors.Teal else NexColors.TextSecondary,
                    tween(350), label = "iconTint",
                )
                Box(contentAlignment = Alignment.Center) {
                    if (connecting) {
                        Box(
                            modifier = Modifier
                                .size(104.dp)
                                .graphicsLayer {
                                    scaleX = pulseScale; scaleY = pulseScale
                                    alpha = pulseAlpha
                                }
                                .clip(CircleShape)
                                .background(NexColors.Teal),
                        )
                    }
                    Box(
                        modifier = Modifier
                            .size(104.dp)
                            .graphicsLayer { scaleX = circleScale; scaleY = circleScale }
                            .clip(CircleShape)
                            .background(NexColors.Circle)
                            .motionClickable { onToggleConnection() },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_tabler_shield_lock),
                            contentDescription = "Toggle connection",
                            tint = iconTint,
                            modifier = Modifier.size(46.dp),
                        )
                    }
                }
                Spacer(Modifier.size(18.dp))
                Column(modifier = Modifier.weight(1f)) {
                    AnimatedContent(
                        targetState = when {
                            connected -> "Connected"
                            connecting -> "Connecting…"
                            else -> "Not connected"
                        },
                        transitionSpec = {
                            (fadeIn(tween(200, easing = NexMotionEasing)) + scaleIn(tween(200, easing = NexMotionEasing), 0.98f))
                                .togetherWith(fadeOut(tween(140, easing = NexMotionEasing)))
                        },
                        label = "status",
                    ) { status ->
                        Text(
                            status,
                            fontSize = 20.sp, fontWeight = FontWeight.SemiBold,
                            color = if (connected) NexColors.Teal else NexColors.TextPrimary,
                        )
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(
                        selected?.let { when { it.locked -> "Locked"; it.expired -> "Expired"; else -> "${it.protocol.label} · ${it.detail}" } }
                            ?: "Add a config to get started",
                        fontSize = 13.sp, color = NexColors.TextSecondary,
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        MiniTag("SOCKS :$localPort")
                        if (selected != null && !selected.locked) MiniTag(selected.coreLabel)
                    }
                }
            }
            Spacer(Modifier.height(20.dp))
            val connectPress = remember { MutableInteractionSource() }
            Button(
                onClick = onToggleConnection,
                interactionSource = connectPress,
                modifier = Modifier.fillMaxWidth().height(58.dp).pressFeedback(connectPress),
                shape = RoundedCornerShape(20.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = animateColorAsState(
                        if (connected) NexColors.SurfaceVariant else NexColors.Accent,
                        tween(350), label = "btnColor",
                    ).value,
                    contentColor = if (connected) NexColors.TextPrimary else NexColors.OnAccent,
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
                    .motionClickable { onOpenConfigs() }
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
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(selected.name, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                        if (selected.locked) {
                            Spacer(Modifier.size(6.dp))
                            Icon(
                                painterResource(R.drawable.ic_tabler_lock), "Locked",
                                tint = NexColors.TextSecondary, modifier = Modifier.size(14.dp),
                            )
                        }
                    }
                    Text(
                        when { selected.locked -> "Locked"; selected.expired -> "Expired"; else -> "${selected.endpoint} · ${selected.detail}" },
                        fontSize = 12.5.sp, color = NexColors.TextSecondary,
                    )
                }
                if (Settings.getBool(context, "pingEnabled", true)) Text(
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

/* ---------------- Configs ---------------- */

@Composable
private fun ConfigsScreen(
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
    val clipboard = LocalClipboardManager.current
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
                        "Imported $totalAdded config(s)"
                    totalAdded > 0 ->
                        "Imported $totalAdded config(s), ${failed + oldV1} file(s) failed"
                    duplicates > 0 && failed + oldV1 == 0 ->
                        "All selected configs already exist"
                    oldV1 > 0 && failed == 0 ->
                        "Old .nex v1 file: convert it to v2 first"
                    else -> "No valid config found in file"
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
                        context, "Imported $added config(s)",
                        android.widget.Toast.LENGTH_SHORT,
                    ).show()
                } else {
                    TunnelState.log("ERROR", "QR import: no valid config in image")
                    android.widget.Toast.makeText(
                        context, "No valid config found in QR image",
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
            title = { Text("Import link(s)") },
            text = {
                DialogInputScope {
                Column {
                    Text(
                        "Paste one or more nex:// vless:// vmess:// trojan:// ss:// ssh:// links, one per line.",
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
                        Text(importError, color = Color(0xFFF87171), fontSize = 12.sp)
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
                        } else importError = "Could not parse any link."
                    }
                }) { Text("Import", color = NexColors.AccentSoft) }
            },
            dismissButton = {
                TextButton(enabled = importOpen, onClick = { importOpen = false }) {
                    Text("Cancel", color = NexColors.TextSecondary)
                }
            },
        )
    }

    NexAnimatedDialog(deleteTarget) { target, motion ->
        AlertDialog(
            modifier = motion,
            onDismissRequest = { deleteTarget = null },
            containerColor = NexColors.Surface,
            title = { Text("Delete config?") },
            text = { Text(target.name, color = NexColors.TextSecondary) },
            confirmButton = {
                TextButton(enabled = deleteTarget != null, onClick = {
                    if (deleteTarget != null) {
                        deleteTarget = null
                        onDelete(target)
                    }
                }) {
                    Text("Delete", color = Color(0xFFF87171))
                }
            },
            dismissButton = {
                TextButton(enabled = deleteTarget != null, onClick = { deleteTarget = null }) {
                    Text("Cancel", color = NexColors.TextSecondary)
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
                        context, "Imported $added config(s)",
                        android.widget.Toast.LENGTH_SHORT,
                    ).show()
                } else {
                    TunnelState.log("ERROR", "QR scan: no valid config in code")
                    android.widget.Toast.makeText(
                        context, "No valid config found in QR code",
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
                            contentDescription = "Config QR code",
                            modifier = Modifier.size(240.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .background(Color.White)
                                .padding(10.dp),
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                    Text(link.take(64) + "…", fontSize = 11.sp, color = NexColors.TextSecondary, fontFamily = FontFamily.Monospace, maxLines = 2)
                    Spacer(Modifier.height(14.dp))
                    SecondaryButton(R.drawable.ic_tabler_download, "Save image") {
                        if (qrBitmap != null && saveQrImage(context, target.name, qrBitmap)) {
                            TunnelState.log("INFO", "QR image saved to Pictures/NexTunnel")
                        } else {
                            TunnelState.log("ERROR", "QR image save failed")
                        }
                        qrTarget = null
                    }
                }
            },
            confirmButton = {
                TextButton(enabled = qrTarget != null, onClick = {
                    if (qrTarget != null) {
                        qrTarget = null
                        clipboard.setText(AnnotatedString(link))
                    }
                }) { Text("Copy link", color = NexColors.AccentSoft) }
            },
            dismissButton = {
                TextButton(enabled = qrTarget != null, onClick = { qrTarget = null }) {
                    Text("Close", color = NexColors.TextSecondary)
                }
            },
        )
    }

    GlassScrollPage(header = { ScreenTitle("Configs") }) {
        Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            ImportAction(R.drawable.ic_tabler_link, "Link", Modifier.weight(1f)) { importOpen = true }
            ImportAction(R.drawable.ic_tabler_scan, "Scan QR", Modifier.weight(1f)) {
                scanOpen = true
            }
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
                    .motionClickable { onSelect(config) }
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
                                    painterResource(R.drawable.ic_tabler_lock), "Locked",
                                    tint = NexColors.TextSecondary, modifier = Modifier.size(14.dp),
                                )
                            }
                        }
                        Text(
                            when {
                                config.expired -> "Expired"
                                config.locked && config.expiresAt > 0 ->
                                    "Locked · expires " + java.text.SimpleDateFormat(
                                        "yyyy-MM-dd", java.util.Locale.US,
                                    ).format(java.util.Date(config.expiresAt))
                                config.locked -> "Locked"
                                else -> "${config.endpoint} · ${config.detail}"
                            },
                            fontSize = 12.sp,
                            color = if (config.expired) NexColors.Amber else NexColors.TextSecondary,
                        )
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
                        ActionIcon(R.drawable.ic_tabler_gauge, "Ping") { ping(config) }
                    }
                    if (!config.locked) {
                        ActionIcon(R.drawable.ic_tabler_pencil, "Edit") { onEdit(config) }
                        ActionIcon(R.drawable.ic_tabler_copy, "Duplicate") {
                            onDuplicate(config.copy(
                                id = System.currentTimeMillis(),
                                name = config.name + " copy",
                            ))
                        }
                        ActionIcon(R.drawable.ic_tabler_share_2, "Copy link") {
                            clipboard.setText(AnnotatedString(app.nextunnel.engine.NexFile.toLink(config, config.locked, config.expiresAt)))
                            TunnelState.log("INFO", "Link copied: ${config.name}")
                        }
                        ActionIcon(R.drawable.ic_tabler_qrcode, "QR") { qrTarget = config }
                    }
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
            .motionClickable { onClick() }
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
private fun parseImportText(text: String): List<TunnelConfig> {
    val trimmed = text.trim()
    if (trimmed.isBlank()) return emptyList()
    if (trimmed.startsWith("{") || trimmed.startsWith("[")) {
        parseImportJson(trimmed)?.let { return it }
    }
    // Rejoin links wrapped across lines by chat apps: a newline that is
    // not followed by a new scheme belongs to the previous link.
    val joined = trimmed.replace(
        Regex("\\n(?!\\s*(nex|vless|vmess|trojan|ss|ssh)://)"), "",
    )
    return joined.lines().mapNotNull { line ->
        val l = line.trim()
        if (l.startsWith("nex://")) app.nextunnel.engine.NexFile.fromLink(l)
        else LinkParser.parse(l)
    }.mapIndexed { i, cfg -> cfg.copy(id = System.currentTimeMillis() + i) }
}

private fun parseImportJson(text: String): List<TunnelConfig>? = runCatching {
    val configs = mutableListOf<TunnelConfig>()
    fun addObject(o: org.json.JSONObject) {
        when {
            o.has("outbounds") -> xrayJsonToConfig(o)?.let { configs.add(it) }
            o.has("server") -> configs.add(ConfigStore.fromJson(o))
        }
    }
    if (text.startsWith("[")) {
        val arr = org.json.JSONArray(text)
        for (i in 0 until arr.length()) arr.optJSONObject(i)?.let { addObject(it) }
    } else {
        addObject(org.json.JSONObject(text))
    }
    configs.filter { it.server.isNotBlank() && it.port in 1..65535 }
        .mapIndexed { i, cfg -> cfg.copy(id = System.currentTimeMillis() + i) }
        .ifEmpty { null }
}.getOrNull()

/** First proxy outbound of a raw Xray config as a TunnelConfig. */
private fun xrayJsonToConfig(root: org.json.JSONObject): TunnelConfig? {
    val outbounds = root.optJSONArray("outbounds") ?: return null
    for (i in 0 until outbounds.length()) {
        val ob = outbounds.optJSONObject(i) ?: continue
        val protocol = when (ob.optString("protocol").lowercase()) {
            "vless" -> Protocol.VLESS
            "vmess" -> Protocol.VMESS
            "trojan" -> Protocol.TROJAN
            "shadowsocks" -> Protocol.SHADOWSOCKS
            else -> continue
        }
        val settings = ob.optJSONObject("settings") ?: continue
        val stream = ob.optJSONObject("streamSettings") ?: org.json.JSONObject()
        val security = when (stream.optString("security").lowercase()) {
            "tls" -> Security.TLS
            "reality" -> Security.REALITY
            else -> Security.NONE
        }
        val tls = stream.optJSONObject("tlsSettings") ?: org.json.JSONObject()
        val reality = stream.optJSONObject("realitySettings") ?: org.json.JSONObject()
        val ws = stream.optJSONObject("wsSettings") ?: org.json.JSONObject()
        val grpc = stream.optJSONObject("grpcSettings") ?: org.json.JSONObject()
        val xhttp = stream.optJSONObject("xhttpSettings") ?: org.json.JSONObject()
        val tcp = stream.optJSONObject("tcpSettings") ?: org.json.JSONObject()
        val base = TunnelConfig(
            id = System.currentTimeMillis(),
            name = root.optString("remarks").ifBlank {
                ob.optString("tag").ifBlank { "Imported" }
            },
            server = "", port = 443, protocol = protocol, security = security,
            network = stream.optString("network", "tcp").ifBlank { "tcp" },
            sni = tls.optString("serverName").ifBlank { reality.optString("serverName") },
            host = ws.optJSONObject("headers")?.optString("Host")
                ?.ifBlank { xhttp.optString("host") } ?: xhttp.optString("host"),
            path = ws.optString("path").ifBlank { xhttp.optString("path") },
            serviceName = grpc.optString("serviceName"),
            fingerprint = tls.optString("fingerprint")
                .ifBlank { reality.optString("fingerprint") }.ifBlank { "chrome" },
            publicKey = reality.optString("publicKey"),
            shortId = reality.optString("shortId"),
            spiderX = reality.optString("spiderX"),
            allowInsecure = tls.optBoolean("allowInsecure"),
            alpn = tls.optJSONArray("alpn")?.let { a ->
                (0 until a.length()).joinToString(",") { a.optString(it) }
            }?.ifBlank { "h2,http/1.1" } ?: "h2,http/1.1",
            headerType = tcp.optJSONObject("header")?.optString("type")
                ?.ifBlank { "none" } ?: "none",
        )
        val vnext = settings.optJSONArray("vnext")?.optJSONObject(0)
        if (vnext != null) {
            val user = vnext.optJSONArray("users")?.optJSONObject(0)
                ?: org.json.JSONObject()
            return base.copy(
                server = vnext.optString("address"),
                port = vnext.optInt("port", 443),
                uuid = user.optString("id"),
                flow = user.optString("flow"),
                alterId = user.optInt("alterId"),
                encryption = user.optString("encryption", "none").ifBlank { "none" },
            )
        }
        val server = settings.optJSONArray("servers")?.optJSONObject(0) ?: continue
        return base.copy(
            server = server.optString("address"),
            port = server.optInt("port", 443),
            password = server.optString("password"),
            method = server.optString("method", "aes-256-gcm").ifBlank { "aes-256-gcm" },
        )
    }
    return null
}

private fun readBounded(input: java.io.InputStream, limit: Int = 2_000_000): ByteArray {
    val out = java.io.ByteArrayOutputStream()
    val buf = ByteArray(8192)
    while (true) {
        val n = input.read(buf)
        if (n < 0) break
        out.write(buf, 0, n)
        if (out.size() > limit) return ByteArray(0)
    }
    return out.toByteArray()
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

/** Saves the QR as a PNG under Pictures/NexTunnel via MediaStore. */
private fun saveQrImage(context: android.content.Context, name: String, qr: Bitmap): Boolean =
    runCatching {
        val padded = Bitmap.createBitmap(1024, 1024, Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(padded)
        canvas.drawColor(android.graphics.Color.WHITE)
        canvas.drawBitmap(
            qr, null,
            android.graphics.Rect(64, 64, 960, 960),
            android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG),
        )
        val safeName = name.replace(Regex("[^A-Za-z0-9._-]"), "_").ifBlank { "config" }
        val values = android.content.ContentValues().apply {
            put(android.provider.MediaStore.Images.Media.DISPLAY_NAME, "NexTunnel-$safeName-qr.png")
            put(android.provider.MediaStore.Images.Media.MIME_TYPE, "image/png")
            if (android.os.Build.VERSION.SDK_INT >= 29) {
                put(
                    android.provider.MediaStore.Images.Media.RELATIVE_PATH,
                    android.os.Environment.DIRECTORY_PICTURES + "/NexTunnel",
                )
            }
        }
        val uri = context.contentResolver.insert(
            android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values,
        ) ?: return@runCatching false
        context.contentResolver.openOutputStream(uri)?.use { out ->
            padded.compress(Bitmap.CompressFormat.PNG, 100, out)
        } ?: return@runCatching false
        true
    }.getOrDefault(false)

/* ---------------- Logs ---------------- */

@Composable
private fun LogsScreen(logs: List<LogLine>, onClear: () -> Unit) {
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
            CompactScreenTitle(
                title = "Proxy logs",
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
                            contentDescription = if (frozen != null) "Resume" else "Pause",
                            tint = if (frozen != null) NexColors.Amber else NexColors.TextSecondary,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                    IconButton(onClick = { clipboard.setText(AnnotatedString(logsText())) }) {
                        Icon(painterResource(R.drawable.ic_tabler_copy), "Copy", tint = NexColors.TextSecondary, modifier = Modifier.size(22.dp))
                    }
                },
                trailing = {
                    IconButton(onClick = { exportLauncher.launch("nextunnel-logs.txt") }) {
                        Icon(painterResource(R.drawable.ic_tabler_download), "Export", tint = NexColors.TextSecondary, modifier = Modifier.size(22.dp))
                    }
                    IconButton(onClick = onClear) {
                        Icon(painterResource(R.drawable.ic_tabler_trash), "Clear", tint = NexColors.TextSecondary, modifier = Modifier.size(22.dp))
                    }
                },
            )
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Debug logs", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                    Text("Local time", fontSize = 12.sp, color = NexColors.TextSecondary)
                }
                NexSwitch(captureDebug) { captureDebug = it; followLatest = true }
            }
            Spacer(Modifier.height(16.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "Shown: ${visible.size} · Retained: ${source.size}",
                    fontSize = 12.5.sp, color = NexColors.TextSecondary,
                    modifier = Modifier.weight(1f),
                )
                val live = frozen == null && followLatest && !dragging && !listState.canScrollForward
                val liveColor by animateColorAsState(
                    if (live) NexColors.Teal else NexColors.TextSecondary,
                    tween(160, easing = NexMotionEasing), label = "liveColor",
                )
                Text(
                    if (frozen != null) "PAUSED" else "LIVE",
                    modifier = Modifier.motionClickable {
                        frozen = null
                        followLatest = true
                    }.padding(horizontal = 8.dp, vertical = 4.dp),
                    fontSize = 12.5.sp, fontWeight = FontWeight.Bold,
                    color = liveColor,
                )
            }
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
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
                    modifier = Modifier.fillMaxWidth().weight(1f).padding(bottom = navClearance),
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
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    state = listState,
                    contentPadding = PaddingValues(top = 10.dp, bottom = navClearance),
                ) {
                    items(visible, key = { it.id }) { entry ->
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
    }
}

/* ---------------- Settings ---------------- */

@Composable
private fun SettingsScreen(
    onOpenApps: () -> Unit,
    themeMode: ThemeMode,
    dynamicColors: Boolean,
    onThemeMode: (ThemeMode) -> Unit,
    onDynamicColors: (Boolean) -> Unit,
    updateInfo: UpdateInfo?,
    onUpdateFound: (UpdateInfo?) -> Unit,
    logsEnabled: Boolean,
    onLogsEnabled: (Boolean) -> Unit,
    configs: List<TunnelConfig>,
    onImport: (List<TunnelConfig>) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var autoReconnect by remember { mutableStateOf(Settings.getBool(context, "autoReconnect", true)) }
    var checkUdp by remember { mutableStateOf(Settings.getBool(context, "checkUdp", true)) }
    var pingEnabled by remember { mutableStateOf(Settings.getBool(context, "pingEnabled", true)) }
    var killSwitch by remember { mutableStateOf(Settings.getBool(context, "killSwitch", false)) }
    var perApp by remember { mutableStateOf(Settings.getBool(context, "perApp", false)) }
    var startOnBoot by remember { mutableStateOf(Settings.getBool(context, "startOnBoot", false)) }
    var localPort by remember { mutableStateOf(Settings.getInt(context, "localPort", 10808).toString()) }
    var dns1 by remember { mutableStateOf(Settings.getString(context, "dns1", "1.1.1.1")) }
    var dns2 by remember { mutableStateOf(Settings.getString(context, "dns2", "9.9.9.9")) }
    fun validDns(v: String): Boolean {
        val t = v.trim()
        if (t.isEmpty()) return false
        if (t.startsWith("https://")) {
            return runCatching { java.net.URI(t).host != null }.getOrDefault(false)
        }
        val parts = t.split(".")
        return parts.size == 4 && parts.all { it.toIntOrNull() in 0..255 }
    }
    val portError = if (localPort.toIntOrNull() in 1024..65535) ""
        else "Port must be 1024–65535"
    val dns1Error = if (validDns(dns1)) "" else "Enter an IPv4 address or https:// DoH URL"
    val dns2Error = if (validDns(dns2)) "" else "Enter an IPv4 address or https:// DoH URL"
    val perAppCount = remember { Settings.getStringSet(context, "perAppPackages").size }
    val currentVersion = remember {
        runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName
        }.getOrNull() ?: "0.0.0"
    }

    GlassScrollPage(header = { ScreenTitle("Settings") }) {
        SectionCard("Appearance") {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(modifier = Modifier.weight(1f)) {
                    ThemeOption(
                        R.drawable.ic_tabler_device_desktop, "System",
                        themeMode == ThemeMode.System,
                    ) { onThemeMode(ThemeMode.System) }
                }
                Box(modifier = Modifier.weight(1f)) {
                    ThemeOption(
                        R.drawable.ic_tabler_sun, "Light",
                        themeMode == ThemeMode.Light,
                    ) { onThemeMode(ThemeMode.Light) }
                }
                Box(modifier = Modifier.weight(1f)) {
                    ThemeOption(
                        R.drawable.ic_tabler_moon, "Dark",
                        themeMode == ThemeMode.Dark,
                    ) { onThemeMode(ThemeMode.Dark) }
                }
            }
            ToggleRow("Dynamic colors", dynamicColors, R.drawable.ic_tabler_palette) { onDynamicColors(it) }
        }
        Spacer(Modifier.height(14.dp))
        SectionCard("Connection") {
            NexField("LOCAL SOCKS PORT", localPort, { value ->
                localPort = value.filter(Char::isDigit).take(5)
                localPort.toIntOrNull()?.let {
                    if (it in 1024..65535) Settings.putInt(context, "localPort", it)
                }
            }, KeyboardType.Number, error = portError)
            ToggleRow("Auto reconnect", autoReconnect, R.drawable.ic_tabler_refresh) {
                autoReconnect = it; Settings.putBool(context, "autoReconnect", it)
            }
            ToggleRow("Kill switch (block traffic if tunnel drops)", killSwitch, R.drawable.ic_tabler_shield_lock) {
                killSwitch = it; Settings.putBool(context, "killSwitch", it)
            }
            ToggleRow("Ping", pingEnabled, R.drawable.ic_tabler_gauge) {
                pingEnabled = it; Settings.putBool(context, "pingEnabled", it)
            }
            ToggleRow("Check UDP after connect", checkUdp, R.drawable.ic_tabler_activity) {
                checkUdp = it; Settings.putBool(context, "checkUdp", it)
            }
            ToggleRow("Start after device reboot", startOnBoot, R.drawable.ic_tabler_power) {
                startOnBoot = it; Settings.putBool(context, "startOnBoot", it)
            }
            ToggleRow("Logs", logsEnabled, R.drawable.ic_tabler_terminal_2) { onLogsEnabled(it) }
            var batteryExempt by remember { mutableStateOf(false) }
            val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
            DisposableEffect(lifecycleOwner) {
                val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
                    if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                        val pm = context.getSystemService(android.os.PowerManager::class.java)
                        batteryExempt =
                            pm?.isIgnoringBatteryOptimizations(context.packageName) == true
                    }
                }
                lifecycleOwner.lifecycle.addObserver(observer)
                onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
            }
            ToggleRow("Ignore battery optimizations", batteryExempt, R.drawable.ic_tabler_battery_charging) {
                if (!batteryExempt) {
                    runCatching {
                        context.startActivity(
                            android.content.Intent(
                                android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                                android.net.Uri.parse("package:" + context.packageName),
                            ),
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(14.dp))
        SectionCard("DNS") {
            NexField("PRIMARY DNS", dns1, {
                dns1 = it
                if (validDns(it)) Settings.putString(context, "dns1", it.trim())
            }, error = dns1Error)
            NexField("SECONDARY DNS", dns2, {
                dns2 = it
                if (validDns(it)) Settings.putString(context, "dns2", it.trim())
            }, error = dns2Error)
        }
        Spacer(Modifier.height(14.dp))
        SectionCard("Per-app proxy") {
            ToggleRow("Only selected apps use the tunnel", perApp, R.drawable.ic_tabler_apps) {
                perApp = it; Settings.putBool(context, "perApp", it)
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(NexColors.SurfaceVariant)
                    .motionClickable { onOpenApps() }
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
        SectionCard("Updates") {
            var autoUpdate by remember {
                mutableStateOf(Settings.getBool(context, "autoUpdateCheck", true))
            }
            var updateStatus by remember { mutableStateOf("") }
            var checking by remember { mutableStateOf(false) }
            var downloadProgress by remember { mutableStateOf(-1) }
            var downloadId by remember { mutableStateOf(-1L) }
            ToggleRow("Automatic updates", autoUpdate, R.drawable.ic_tabler_refresh) {
                autoUpdate = it; Settings.putBool(context, "autoUpdateCheck", it)
            }
            AnimatedVisibility(
                visible = updateInfo != null,
                enter = expandVertically(tween(380, easing = NexMotionEasing)) +
                    fadeIn(tween(300, easing = NexMotionEasing)),
                exit = shrinkVertically(tween(280, easing = NexMotionEasing)) +
                    fadeOut(tween(200, easing = NexMotionEasing)),
            ) {
              if (updateInfo != null) {
                Column {
                Spacer(Modifier.height(6.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier.size(9.dp).clip(CircleShape)
                            .background(Color(0xFFE5484D)),
                    )
                    Spacer(Modifier.size(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            "Update available",
                            fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold,
                            color = NexColors.TextPrimary,
                        )
                        Text(
                            "v$currentVersion  →  v${updateInfo.version}",
                            fontSize = 12.5.sp, color = NexColors.Teal,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
                if (downloadProgress >= 0) {
                    Spacer(Modifier.height(12.dp))
                    val smoothProgress by animateFloatAsState(
                        targetValue = downloadProgress / 100f,
                        animationSpec = tween(650, easing = NexMotionEasing),
                        label = "updateProgress",
                    )
                    LinearProgressIndicator(
                        progress = { smoothProgress },
                        drawStopIndicator = {},
                        modifier = Modifier.fillMaxWidth()
                            .height(6.dp).clip(RoundedCornerShape(999.dp)),
                        color = NexColors.Teal,
                        trackColor = NexColors.SurfaceVariant,
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "Downloading… $downloadProgress%",
                        fontSize = 12.5.sp, color = NexColors.TextSecondary,
                    )
                }
                }
              }
            }
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(modifier = Modifier.weight(1f)) {
                    SecondaryButton(R.drawable.ic_tabler_refresh, if (checking) "Checking…" else "Check now") {
                        if (!checking) {
                            checking = true; updateStatus = ""
                            scope.launch {
                                val result = withContext(Dispatchers.IO) {
                                    runCatching { UpdateManager.check(context, currentVersion) }
                                }
                                checking = false
                                result.onSuccess { info ->
                                    // Always publish the result so a stale badge
                                    // clears when the release is gone/up to date.
                                    onUpdateFound(info)
                                    if (info == null) {
                                        updateStatus = "You are on the latest version (v$currentVersion)"
                                    }
                                }.onFailure { updateStatus = "Check failed — no connection?" }
                            }
                        }
                    }
                }
                if (updateInfo != null) {
                    Box(modifier = Modifier.weight(1f)) {
                        PrimaryButton(
                            if (downloadProgress >= 0) R.drawable.ic_tabler_x
                            else R.drawable.ic_tabler_download,
                            if (downloadProgress >= 0) "Cancel" else "Download now",
                        ) {
                            if (downloadProgress >= 0) {
                                if (downloadId >= 0) {
                                    UpdateManager.cancelDownload(downloadId)
                                    Settings.putLong(context, "updateDownloadId", -1L)
                                }
                                downloadId = -1L
                                downloadProgress = -1
                                updateStatus = "Download cancelled"
                            } else {
                                updateStatus = ""
                                if (updateInfo.apkUrl.isEmpty()) {
                                    UpdateManager.openPage(context, updateInfo.pageUrl)
                                } else {
                                    downloadProgress = 0
                                    scope.launch {
                                        val id = runCatching {
                                            UpdateManager.enqueueDownload(context, updateInfo)
                                        }.getOrNull()
                                        if (id != null) {
                                            downloadId = id
                                            Settings.putLong(context, "updateDownloadId", id)
                                        }
                                        if (id == null) {
                                            downloadProgress = -1
                                            updateStatus = "Download failed — check your connection and retry"
                                        } else {
                                            while (downloadProgress >= 0) {
                                                val pct = withContext(Dispatchers.IO) {
                                                    UpdateManager.downloadProgress(context, id)
                                                }
                                                when {
                                                    pct == 100 -> {
                                                        downloadProgress = -1
                                                        if (!UpdateManager.installDownloaded(context, id)) {
                                                            updateStatus =
                                                                UpdateManager.downloadError(id)
                                                                    ?: "Install failed — try downloading again"
                                                        }
                                                        break
                                                    }
                                                    pct == -1 -> {
                                                        downloadProgress = -1
                                                        updateStatus =
                                                            UpdateManager.downloadError(id)
                                                                ?: "Download failed — check your connection and retry"
                                                        break
                                                    }
                                                    pct >= 0 -> downloadProgress = pct
                                                }
                                                kotlinx.coroutines.delay(600)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            if (updateStatus.isNotEmpty()) {
                Spacer(Modifier.height(10.dp))
                Text(updateStatus, fontSize = 12.5.sp, color = NexColors.TextSecondary)
            }
        }
        Spacer(Modifier.height(14.dp))
        SectionCard("About") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .motionClickable {
                        runCatching {
                            context.startActivity(
                                Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://t.me/RHineIx")),
                            )
                        }
                    }
                    .padding(horizontal = 4.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    painterResource(R.drawable.ic_tabler_brand_telegram), null,
                    tint = NexColors.TextSecondary, modifier = Modifier.size(22.dp),
                )
                Spacer(Modifier.size(14.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text("Telegram", fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold)
                    Text("@RHineIx", fontSize = 12.sp, color = NexColors.TextSecondary)
                }
                Icon(
                    painterResource(R.drawable.ic_tabler_chevron_right), null,
                    tint = NexColors.TextSecondary, modifier = Modifier.size(18.dp),
                )
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .motionClickable {
                        runCatching {
                            context.startActivity(
                                Intent(
                                    Intent.ACTION_VIEW,
                                    android.net.Uri.parse("https://github.com/RHineIx/NexTunnel"),
                                ),
                            )
                        }
                    }
                    .padding(horizontal = 4.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    painterResource(R.drawable.ic_tabler_brand_github), null,
                    tint = NexColors.TextSecondary, modifier = Modifier.size(22.dp),
                )
                Spacer(Modifier.size(14.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text("GitHub", fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold)
                    Text("RHineIx/NexTunnel", fontSize = 12.sp, color = NexColors.TextSecondary)
                }
                Icon(
                    painterResource(R.drawable.ic_tabler_chevron_right), null,
                    tint = NexColors.TextSecondary, modifier = Modifier.size(18.dp),
                )
            }
        }
        Spacer(Modifier.height(20.dp))
        Text(
            "Version $currentVersion",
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
    val navClearance = LocalBottomNavClearance.current
    Box(modifier = Modifier.fillMaxSize()) {
    Column(
        modifier = Modifier.fillMaxSize().hazeContent().statusBarsPadding()
            .padding(horizontal = 18.dp),
    ) {
        CompactScreenTitle(
            title = "Select apps",
            sideWidth = 48.dp,
            leading = {
                IconButton(onClick = onBack) {
                    Icon(painterResource(R.drawable.ic_tabler_x), "Back", tint = NexColors.TextSecondary)
                }
            },
        )
        Spacer(Modifier.height(10.dp))
        Text(
            "${selected.size} selected · applied on next connect",
            fontSize = 12.sp, color = NexColors.TextSecondary,
        )
        Spacer(Modifier.height(12.dp))
        OutlinedTextField(
            value = query, onValueChange = { query = it }, singleLine = true,
            placeholder = { Text("Search apps", color = NexColors.TextSecondary) },
            leadingIcon = {
                Icon(painterResource(R.drawable.ic_tabler_search), null, tint = NexColors.TextSecondary, modifier = Modifier.size(21.dp))
            },
            modifier = Modifier.fillMaxWidth().trackInputFocus(),
            colors = nexTextFieldColors(), shape = RoundedCornerShape(16.dp),
        )
        Spacer(Modifier.height(12.dp))
        Column(
            modifier = Modifier.fillMaxWidth().weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(bottom = navClearance),
        ) {
            visible.forEach { (pkg, label) ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .motionClickable {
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
}

/* ---------------- Shared screen titles ---------------- */

@Composable
fun ScreenTitle(title: String) {
    CompactScreenTitle(title)
}

@Composable
fun NexSwitch(checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Switch(
        checked = checked,
        onCheckedChange = onCheckedChange,
        colors = SwitchDefaults.colors(
            checkedTrackColor = NexColors.SwitchTrack,
            checkedThumbColor = NexColors.SwitchThumb,
            checkedBorderColor = Color.Transparent,
            uncheckedTrackColor = NexColors.SurfaceVariant,
            uncheckedThumbColor = NexColors.TextSecondary,
            uncheckedBorderColor = NexColors.Border,
        ),
    )
}

@Composable
fun ToggleRow(
    label: String,
    checked: Boolean,
    @DrawableRes icon: Int? = null,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(
                painterResource(icon), null,
                tint = NexColors.TextSecondary, modifier = Modifier.size(21.dp),
            )
            Spacer(Modifier.size(13.dp))
        }
        Text(label, fontSize = 15.sp, modifier = Modifier.weight(1f))
        NexSwitch(checked, onCheckedChange)
    }
}

@Composable
private fun ThemeOption(
    @DrawableRes icon: Int,
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(
                animateColorAsState(
                    if (selected) NexColors.SurfaceVariant else Color.Transparent,
                    tween(250), label = "themeOpt",
                ).value,
            )
            .border(
                1.dp,
                if (selected) NexColors.AccentSoft.copy(alpha = 0.5f) else NexColors.Border,
                RoundedCornerShape(16.dp),
            )
            .motionClickable { onClick() }
            .padding(vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            painterResource(icon), label,
            tint = if (selected) NexColors.AccentSoft else NexColors.TextSecondary,
            modifier = Modifier.size(22.dp),
        )
        Spacer(Modifier.height(5.dp))
        Text(
            label, fontSize = 13.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) NexColors.TextPrimary else NexColors.TextSecondary,
        )
    }
}

private data class NavSlot(val start: Int, val end: Int) {
    val width: Int get() = end - start
}

// Logical (start-to-end) pixel bounds, shared by measurement and drawing.
// Keep all four identities stable even when Logs has zero width.
private fun bottomNavSlots(width: Int, spacing: Int, logsProgress: Float): List<NavSlot> {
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
private fun BottomNav(current: Tab, editing: Boolean, logsEnabled: Boolean, updateBadge: Boolean = false, onSelect: (Tab) -> Unit) {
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
            .motionClickable { onClick() }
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
    val press = remember { MutableInteractionSource() }
    Button(
        onClick = onClick,
        interactionSource = press,
        modifier = Modifier.fillMaxWidth().height(54.dp).pressFeedback(press),
        shape = RoundedCornerShape(20.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = NexColors.Accent, contentColor = NexColors.OnAccent,
        ),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
    ) {
        Icon(painterResource(icon), null, modifier = Modifier.size(19.dp))
        Spacer(Modifier.size(8.dp))
        Text(text, fontWeight = FontWeight.SemiBold, fontSize = 14.5.sp, maxLines = 1)
    }
}

@Composable
fun SecondaryButton(@DrawableRes icon: Int, text: String, onClick: () -> Unit) {
    val press = remember { MutableInteractionSource() }
    Button(
        onClick = onClick,
        interactionSource = press,
        modifier = Modifier.fillMaxWidth().height(54.dp).pressFeedback(press),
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
fun FieldLabel(text: String, color: Color = NexColors.TextSecondary) {
    Text(text, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = color)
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
    error: String = "",
) {
    var showPassword by remember { mutableStateOf(false) }
    var focused by remember { mutableStateOf(false) }
    val labelColor by animateColorAsState(
        if (focused) NexColors.AccentSoft else NexColors.TextSecondary,
        tween(180, easing = NexMotionEasing),
        label = "fieldFocus",
    )
    Spacer(Modifier.height(12.dp))
    FieldLabel(label, labelColor)
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        singleLine = singleLine,
        minLines = if (singleLine) 1 else 3,
        modifier = Modifier.fillMaxWidth().trackInputFocus { focused = it },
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
        isError = error.isNotBlank(),
        supportingText = if (error.isNotBlank()) {
            { Text(error, color = Color(0xFFF87171), fontSize = 12.sp) }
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
