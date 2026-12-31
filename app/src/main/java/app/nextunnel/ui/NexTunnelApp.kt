package app.nextunnel.ui

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.net.VpnService
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.Layout
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.TextButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import app.nextunnel.R
import app.nextunnel.data.ConfigStore
import app.nextunnel.data.SecureTime
import app.nextunnel.data.Settings
import app.nextunnel.engine.TunnelState
import app.nextunnel.engine.UpdateInfo
import app.nextunnel.engine.UpdateManager
import app.nextunnel.model.TunnelConfig
import app.nextunnel.service.NexVpnService
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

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
    fun toast(msg: String, long: Boolean = false) {
        android.widget.Toast.makeText(context, msg,
            if (long) android.widget.Toast.LENGTH_LONG else android.widget.Toast.LENGTH_SHORT).show()
    }
    var tabName by rememberSaveable { mutableStateOf(Tab.Home.name) }
    val tab = runCatching { Tab.valueOf(tabName) }.getOrDefault(Tab.Home)
    var editing by rememberSaveable { mutableStateOf(false) }
    var perAppPickerOpen by rememberSaveable { mutableStateOf(false) }
    var perAppSnapshotList by rememberSaveable { mutableStateOf<List<String>>(emptyList()) }
    val perAppSnapshot: Set<String> = perAppSnapshotList.toSet()
    // Only the id survives rotation; the config itself is re-read from the
    // store list, so a stale copy can never overwrite newer edits.
    var editingConfigId by rememberSaveable { mutableStateOf<Long?>(null) }
    var editingConfig by remember { mutableStateOf<TunnelConfig?>(null) }
    var editorExitTab by rememberSaveable { mutableStateOf<String?>(null) }
    val pendingEditorExit = remember { arrayOfNulls<() -> Unit>(1) }
    fun requestEditorExit(go: () -> Unit) {
        // Bottom-nav exit goes through the same discard confirmation as
        // Back/X instead of silently dropping edits.
        editorExitTab = "__pending__"
        pendingEditorExit[0] = go
    }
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
    // Heal a stale selectedId (deleted config, duplicate-id rewrite) so the
    // UI and the service agree on what Connect will start.
    LaunchedEffect(selected?.id) {
        val id = selected?.id ?: 0L
        if (selectedId != id) {
            selectedId = id
            Settings.putLong(context, "selectedId", id)
        }
    }
    LaunchedEffect(editing, editingConfigId) {
        if (editing && editingConfig == null && editingConfigId != null) {
            editingConfig = configs.firstOrNull { it.id == editingConfigId }
        }
    }
    var updateInfo by remember { mutableStateOf<UpdateInfo?>(null) }
    // Pending import survives rotation as JSON strings (same store format,
    // no new file format); parsed back only for the confirmation dialog.
    var pendingImportJson by rememberSaveable { mutableStateOf<List<String>>(emptyList()) }
    val pendingImport: List<TunnelConfig>? = remember(pendingImportJson) {
        pendingImportJson.takeIf { it.isNotEmpty() }?.mapNotNull {
            runCatching { ConfigStore.fromJson(org.json.JSONObject(it)) }.getOrNull()
        }?.takeIf { it.isNotEmpty() }
    }
    fun setPendingImport(list: List<TunnelConfig>?) {
        pendingImportJson = list?.map { ConfigStore.toJson(it).toString() } ?: emptyList()
    }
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
    // Application scope: a rotation must not cancel a config save.
    val persistScope = remember {
        kotlinx.coroutines.CoroutineScope(
            kotlinx.coroutines.SupervisorJob() + Dispatchers.Main,
        )
    }
    var persistJob by remember { mutableStateOf<Job?>(null) }
    // pingMs is transient and never persisted.
    fun persist() {
        val snapshot = configs.map { it.copy(pingMs = 0) }
        persistJob?.cancel()
        persistJob = persistScope.launch {
            withContext(Dispatchers.IO) {
                runCatching { ConfigStore.save(context, snapshot) }
                    .onFailure {
                        TunnelState.log("ERROR", "Config save failed: ${it.message}")
                        withContext(Dispatchers.Main) {
                            toast(tr("Could not save configs"), true)
                        }
                    }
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
        if (imported.isNotEmpty()) setPendingImport(imported)
        else android.widget.Toast.makeText(
            context, tr("No valid config found"), android.widget.Toast.LENGTH_LONG,
        ).show()
    }
    if (editorExitTab != null) {
        AlertDialog(
            onDismissRequest = { editorExitTab = null; pendingEditorExit[0] = null },
            containerColor = NexColors.Surface,
            title = { Text(tr("Discard changes?"), color = NexColors.TextPrimary) },
            confirmButton = {
                TextButton(onClick = {
                    editorExitTab = null
                    clearEditorDraft(); editing = false; editingConfigId = null
                    pendingEditorExit[0]?.invoke(); pendingEditorExit[0] = null
                }) { Text(tr("Discard"), color = NexColors.Danger) }
            },
            dismissButton = {
                TextButton(onClick = { editorExitTab = null; pendingEditorExit[0] = null }) {
                    Text(tr("Cancel"), color = NexColors.TextSecondary)
                }
            },
        )
    }
    NexAnimatedDialog(pendingImport) { imported, motion ->
        AlertDialog(
            modifier = motion,
            onDismissRequest = { setPendingImport(null) },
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
                    setPendingImport(null)
                    tabName = Tab.Configs.name
                }) { Text(tr("Import"), color = NexColors.AccentSoft) }
            },
            dismissButton = {
                TextButton(onClick = { setPendingImport(null) }) {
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
            // if the user has not disconnected in the meantime. If the old
            // tunnel is still stopping, wait instead of firing a start the
            // service would refuse and silently ending disconnected.
            fun tryStart(attempt: Int) {
                if (generation != restartGeneration || selectedId != targetId) return
                val target = configs.firstOrNull { it.id == targetId } ?: return
                if (SecureTime.isExpired(context, target.expiresAt)) return
                if ((connected || connecting || blocked) && attempt < 20) {
                    android.os.Handler(android.os.Looper.getMainLooper())
                        .postDelayed({ tryStart(attempt + 1) }, 250)
                } else if (!connected && !connecting) {
                    NexVpnService.start(context)
                }
            }
            tryStart(0)
        }, 700)
    }

    fun select(config: TunnelConfig) {
        val changed = selectedId != config.id
        selectedId = config.id
        Settings.putLong(context, "selectedId", config.id)
        // Switching config while connected restarts the tunnel on the new
        // config automatically, no manual reconnect needed.
        if (changed && (connected || connecting || blocked) && SecureTime.isExpired(context, config.expiresAt)) {
            NexVpnService.stop(context)
        }
        if (changed && (connected || connecting || blocked) && !SecureTime.isExpired(context, config.expiresAt)) {
            TunnelState.log("INFO", "Switching to ${config.name}, reconnecting…")
            restartTunnel()
        }
    }

    val vpnPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) NexVpnService.start(context)
        else { TunnelState.log("WARN", tr("VPN permission denied")); toast(tr("VPN permission denied"), true) }
    }
    val notifLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { /* connect proceeds regardless */ }
    fun toggleConnection() {
        if (connected || connecting || blocked) {
            restartGeneration++ // cancel any pending 700ms restart
            NexVpnService.stop(context)
            return
        }
        if (selected == null) {
            tabName = Tab.Configs.name
            return
        }
        if (SecureTime.isExpired(context, selected.expiresAt)) {
            TunnelState.log("ERROR", "Config expired: ${selected.name}")
            toast(tr("This config has expired"), true)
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
    val dynScheme = if (dynamicColors && android.os.Build.VERSION.SDK_INT >= 31) {
        if (dark) androidx.compose.material3.dynamicDarkColorScheme(context)
        else androidx.compose.material3.dynamicLightColorScheme(context)
    } else null
    remember(dark, dynamicColors, dynScheme) {
        NexColors.apply(dark, dynamicColors, dynScheme?.primary, dynScheme?.onPrimary, dynScheme?.primary)
        true
    }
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
    val saveableHolder = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
    val activeScreen = screen
    val headerHost = remember { HeaderHostState() }
    // Hierarchical back: dismiss input first, then leave the topmost
    // screen back to where it was opened from (editor -> its tab,
    // per-app picker -> Settings), then any tab -> Home. Home exits.
    BackHandler(enabled = inputFocus.hasFocus || imeVisible || screen != Tab.Home.name) {
        if (!dismissInput()) {
            when {
                editing -> { clearEditorDraft(); editing = false; editingConfigId = null }
                perAppPickerOpen -> perAppPickerOpen = false
                tab != Tab.Home -> tabName = Tab.Home.name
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
                    saveableHolder.SaveableStateProvider(screen) {
                    EntranceScope(key = screen) {
                    when {
                        screen == "edit" -> EditConfigScreen(
                            initial = editingConfig ?: configs.firstOrNull { it.id == editingConfigId },
                            onBack = { if (!dismissInput()) { clearEditorDraft(); editing = false; editingConfigId = null } },
                            onSave = { config ->
                                val idx = configs.indexOfFirst { it.id == config.id }
                                val wasEmpty = configs.isEmpty()
                                if (idx >= 0) configs[idx] = config else configs.add(config)
                                persist()
                                if (wasEmpty) select(config)
                                // Editing the live config: apply the new
                                // values now instead of running stale ones.
                                if (idx >= 0 && config.id == selectedId && (connected || connecting || blocked)) {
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
                                tabName = Tab.Configs.name
                            },
                        )
                        screen == Tab.Home.name -> HomeScreen(
                            connected = connected,
                            connecting = connecting,
                            blocked = blocked,
                            selected = selected,
                            onToggleConnection = { toggleConnection() },
                            onOpenConfigs = { tabName = Tab.Configs.name },
                            onAddConfig = { editingConfig = null; editingConfigId = null; editing = true },
                        )
                        screen == Tab.Configs.name -> ConfigsScreen(
                            configs = configs,
                            connected = connected,
                            selectedId = selected?.id ?: 0L,
                            onSelect = { select(it); tabName = Tab.Home.name },
                            onAdd = { editingConfig = null; editingConfigId = null; editing = true },
                            onEdit = { editingConfig = it; editingConfigId = it.id; editing = true },
                            onImport = { imported -> importConfigs(imported, selectIfEmpty = true) },
                            onDuplicate = { config ->
                                configs.add(config); persist(); toast(tr("Config duplicated"))
                            },
                            onReorder = { from, to ->
                                if (from in configs.indices && to in configs.indices) {
                                    configs.add(to, configs.removeAt(from))
                                    persist()
                                }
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
                                        if (connected || connecting || blocked) NexVpnService.stop(context)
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
                                    if ((connected || connecting || blocked) &&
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
                                perAppSnapshotList = Settings.getStringSet(context, "perAppPackages").toList()
                                perAppPickerOpen = true
                            },
                            onPerAppChanged = {
                                if (connected || connecting || blocked) {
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
                                    if (tab == Tab.Logs) tabName = Tab.Home.name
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
            EntranceScope(key = "bottomnav") {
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
                    BottomNav(current = tab, editing = editing, logsEnabled = logsEnabled, updateBadge = updateInfo != null) { target ->
                        dismissInput()
                        if (editing && target.name != tabName) {
                            // Same gate as Back/X: never drop edits silently.
                            requestEditorExit { tabName = target.name }
                        } else {
                            if (perAppPickerOpen &&
                                (connected || connecting || blocked) &&
                                Settings.getStringSet(context, "perAppPackages") != perAppSnapshot
                            ) {
                                TunnelState.log("INFO", "Per-app selection changed, reconnecting…")
                                restartTunnel()
                            }
                            perAppPickerOpen = false
                            tabName = target.name
                        }
                    }
                }
                }
            }
        }
      }
    }

}


/* ---------------- Home (original layout, screenshot palette/corners) ---------------- */

