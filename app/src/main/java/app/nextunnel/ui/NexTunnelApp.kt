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
import app.nextunnel.data.SecureTime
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
    return if (state != null && LocalPageActive.current) this.hazeSource(state) else this
}

internal enum class Tab(@DrawableRes val icon: Int) {
    Home(R.drawable.ic_tabler_home),
    Configs(R.drawable.ic_tabler_stack_2),
    Logs(R.drawable.ic_tabler_terminal_2),
    Settings(R.drawable.ic_tabler_settings);

    val label: String get() = tr(name)
}

internal fun screenRank(screen: String): Int = when (screen) {
    "edit", "apps" -> Tab.entries.size
    else -> Tab.entries.indexOfFirst { it.name == screen }.coerceAtLeast(0)
}

@OptIn(ExperimentalLayoutApi::class, androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun NexTunnelApp(
    importUri: android.net.Uri? = null,
    importText: String? = null,
    importUris: List<android.net.Uri> = emptyList(),
    onImportUriConsumed: () -> Unit = {},
) {
    val context = LocalContext.current
    var tab by remember { mutableStateOf(Tab.Home) }
    var editing by remember { mutableStateOf(false) }
    var perAppPickerOpen by remember { mutableStateOf(false) }
    var perAppSnapshot by remember { mutableStateOf<Set<String>>(emptySet()) }
    var editingConfig by remember { mutableStateOf<TunnelConfig?>(null) }
    val connected by TunnelState.connected.collectAsState()
    val connecting by TunnelState.connecting.collectAsState()
    val blocked by TunnelState.blocked.collectAsState()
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
    // Automatic update check: once on open, and again when the tunnel
    // connects (the first attempt often runs before the tunnel is up and
    // fails silently on networks that block GitHub directly). Throttled so
    // reconnects do not spam the API.
    var lastAutoCheck by remember { mutableStateOf(0L) }
    LaunchedEffect(connected) {
        if (!Settings.getBool(context, "autoUpdateCheck", true)) return@LaunchedEffect
        val now = System.currentTimeMillis()
        if (now - lastAutoCheck < 10 * 60 * 1000L && lastAutoCheck != 0L) return@LaunchedEffect
        val result = withContext(Dispatchers.IO) {
            runCatching { UpdateManager.check(context, currentVersion) }
        }
        // Throttle only successful checks. Stamping the attempt up front
        // would block the retry when connecting cancels a still-running
        // direct check (the common open-then-connect-quickly case), and a
        // failed check must stay retryable on the next connect.
        result.onSuccess {
            lastAutoCheck = System.currentTimeMillis()
            if (it != null) updateInfo = it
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
            withContext(Dispatchers.IO) {
                runCatching { ConfigStore.save(context, snapshot) }
                    .onFailure { TunnelState.log("ERROR", "Config save failed: ${it.message}") }
            }
        }
    }

    // Full-content key: configs differing only in security/SNI/Reality/
    // flow/method/SSH/DNSTT/locked/expiry are distinct, not duplicates.
    fun configKey(c: TunnelConfig): String {
        val o = ConfigStore.toJson(c.copy(server = c.server.lowercase()))
        listOf("id", "name", "pingMs", "detail").forEach { o.remove(it) }
        return o.toString()
    }

    /** Adds imported configs, skipping content duplicates. Returns added count. */
    fun importConfigs(imported: List<TunnelConfig>, selectIfEmpty: Boolean = false): Int {
        val wasEmpty = configs.isEmpty()
        val seen = configs.mapTo(mutableSetOf()) { configKey(it) }
        val seenIds = configs.mapTo(mutableSetOf()) { it.id }
        var added = 0
        var skipped = 0
        imported.forEach { cfg ->
            if (seen.add(configKey(cfg))) {
                // Parsers stamp ids from the clock per file/text, so one
                // multi-file import can hand different configs the same id.
                var unique = cfg
                while (!seenIds.add(unique.id)) unique = unique.copy(id = unique.id + 1)
                configs.add(unique); added++
            } else skipped++
        }
        if (added > 0) persist()
        if (skipped > 0) {
            TunnelState.log("INFO", "Import: skipped $skipped duplicate config(s)")
            android.widget.Toast.makeText(
                context, trf("Skipped %s duplicate config(s)", skipped),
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
                tr("Saved configs could not be read; a backup copy was kept"),
                android.widget.Toast.LENGTH_LONG,
            ).show()
        }
    }

    // Import from an opened/shared config link or file.
    androidx.compose.runtime.LaunchedEffect(importUri, importText, importUris) {
        if (importUri == null && importText == null && importUris.isEmpty()) {
            return@LaunchedEffect
        }
        val uri = importUri
        val text = importText
        val uris = importUris
        val imported = withContext(Dispatchers.IO) {
            runCatching {
                val out = mutableListOf<TunnelConfig>()
                if (uri != null) {
                    if (uri.scheme == "content" || uri.scheme == "file") {
                        out += readImportFile(context, uri)
                    } else {
                        // nex:// vless:// vmess:// trojan:// ss:// ssh://
                        out += parseImportText(uri.toString())
                    }
                }
                if (!text.isNullOrBlank()) out += parseImportText(text)
                for (u in uris) out += readImportFile(context, u)
                out
            }.getOrDefault(emptyList())
        }
        // Consume only after the read finishes: clearing the keys above
        // first would cancel this effect mid-read and drop the import.
        onImportUriConsumed()
        // External links/files require explicit confirmation and are
        // never auto-selected.
        if (imported.isNotEmpty()) pendingImport = imported
        else android.widget.Toast.makeText(
            context, tr("No valid config found"), android.widget.Toast.LENGTH_LONG,
        ).show()
    }
    NexAnimatedDialog(pendingImport) { imported, motion ->
        AlertDialog(
            modifier = motion,
            onDismissRequest = { pendingImport = null },
            containerColor = NexColors.Surface,
            title = { Text(tr("Import config?"), color = NexColors.TextPrimary) },
            text = {
                Text(
                    imported.joinToString("\n") {
                        if (it.locked) "${it.name} · " + tr("Locked") else "${it.name} · ${it.protocol.label}"
                    },
                    color = NexColors.TextSecondary, fontSize = 13.sp,
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    importConfigs(imported)
                    pendingImport = null
                    tab = Tab.Configs
                }) { Text(tr("Import"), color = NexColors.AccentSoft) }
            },
            dismissButton = {
                TextButton(onClick = { pendingImport = null }) {
                    Text(tr("Cancel"), color = NexColors.TextSecondary)
                }
            },
        )
    }

    /** Stop, then start again on the currently selected config. */
    var restartGeneration by remember { mutableStateOf(0) }
    fun restartTunnel() {
        val generation = ++restartGeneration
        val targetId = selectedId
        NexVpnService.stop(context)
        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
            // Only the latest restart, still on the same config, and only
            // if the user has not disconnected in the meantime.
            if (generation == restartGeneration && selectedId == targetId &&
                configs.firstOrNull { it.id == targetId }?.expired != true
            ) {
                NexVpnService.start(context)
            }
        }, 700)
    }

    fun select(config: TunnelConfig) {
        val changed = selectedId != config.id
        selectedId = config.id
        Settings.putLong(context, "selectedId", config.id)
        // Switching config while connected restarts the tunnel on the new
        // config automatically, no manual reconnect needed.
        if (changed && (connected || connecting) && SecureTime.isExpired(context, config.expiresAt)) {
            NexVpnService.stop(context)
        }
        if (changed && (connected || connecting) && !SecureTime.isExpired(context, config.expiresAt)) {
            TunnelState.log("INFO", "Switching to ${config.name}, reconnecting…")
            restartTunnel()
        }
    }

    val vpnPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) NexVpnService.start(context)
        else TunnelState.log("WARN", tr("VPN permission denied"))
    }
    val notifLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { /* connect proceeds regardless */ }
    fun toggleConnection() {
        if (connected || connecting || blocked) {
            NexVpnService.stop(context)
            return
        }
        if (selected == null) {
            tab = Tab.Configs
            return
        }
        if (SecureTime.isExpired(context, selected.expiresAt)) {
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
            runCatching { ThemeMode.valueOf(Settings.getString(context, "themeMode", tr("System"))) }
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
    val headerHost = remember { HeaderHostState() }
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
          LocalHeaderHost provides headerHost,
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
                    EntranceScope {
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
                                // Editing the live config: apply the new
                                // values now instead of running stale ones.
                                if (idx >= 0 && config.id == selectedId && (connected || connecting)) {
                                    if (SecureTime.isExpired(context, config.expiresAt)) {
                                        TunnelState.log("ERROR", "Config expired: ${config.name}")
                                        NexVpnService.stop(context)
                                    } else {
                                        TunnelState.log("INFO", tr("Config updated, reconnecting…"))
                                        restartTunnel()
                                    }
                                }
                                clearEditorDraft()
                                editing = false
                                tab = Tab.Configs
                            },
                        )
                        screen == Tab.Home.name -> HomeScreen(
                            connected = connected,
                            connecting = connecting,
                            blocked = blocked,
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
                                configs.removeAll { it.id == config.id }
                                persist()
                                if (selectedId == config.id) {
                                    val next = configs.firstOrNull()
                                    if (next != null) select(next) else {
                                        selectedId = 0L
                                        Settings.putLong(context, "selectedId", 0L)
                                        // Never leave the tunnel running on
                                        // a deleted config.
                                        if (connected || connecting) NexVpnService.stop(context)
                                    }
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
                            onBack = {
                                if (!dismissInput()) {
                                    perAppPickerOpen = false
                                    if ((connected || connecting) &&
                                        Settings.getStringSet(context, "perAppPackages") != perAppSnapshot
                                    ) {
                                        TunnelState.log("INFO", "Per-app selection changed, reconnecting…")
                                        restartTunnel()
                                    }
                                }
                            },
                        )
                        screen == Tab.Settings.name -> SettingsScreen(
                            onOpenApps = {
                                dismissInput()
                                perAppSnapshot = Settings.getStringSet(context, "perAppPackages")
                                perAppPickerOpen = true
                            },
                            onPerAppChanged = {
                                if (connected || connecting) {
                                    TunnelState.log("INFO", "Per-app settings changed, reconnecting…")
                                    restartTunnel()
                                }
                            },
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
            }
            PersistentHeader(headerHost, Modifier.align(Alignment.TopCenter))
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
            EntranceScope {
            AnimatedVisibility(
                visible = !imeVisible,
                modifier = Modifier.align(Alignment.BottomCenter),
                enter = fadeIn(tween(180, easing = NexMotionEasing)),
                exit = fadeOut(tween(140, easing = NexMotionEasing)),
            ) {
                Box(
                    modifier = Modifier
                        .cardEntrance(2)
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

}


/* ---------------- Home (original layout, screenshot palette/corners) ---------------- */

