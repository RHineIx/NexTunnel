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
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.width
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.ui.unit.dp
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
import androidx.compose.foundation.clickable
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
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
internal fun SettingsScreen(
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
    onPerAppChanged: () -> Unit = {},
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
        else tr("Port must be 1024–65535")
    val dns1Error = if (validDns(dns1)) "" else tr("Enter an IPv4 address or https:// DoH URL")
    val dns2Error = if (validDns(dns2)) "" else tr("Enter an IPv4 address or https:// DoH URL")
    val perAppCount = remember { Settings.getStringSet(context, "perAppPackages").size }
    val currentVersion = remember {
        runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName
        }.getOrNull() ?: "0.0.0"
    }

    GlassScrollPage(collapsingTitle = tr("Settings")) {
        SectionCard(tr("Appearance"), entranceIndex = 0) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(modifier = Modifier.weight(1f)) {
                    ThemeOption(
                        R.drawable.ic_tabler_device_desktop, tr("System"),
                        themeMode == ThemeMode.System,
                    ) { onThemeMode(ThemeMode.System) }
                }
                Box(modifier = Modifier.weight(1f)) {
                    ThemeOption(
                        R.drawable.ic_tabler_sun, tr("Light"),
                        themeMode == ThemeMode.Light,
                    ) { onThemeMode(ThemeMode.Light) }
                }
                Box(modifier = Modifier.weight(1f)) {
                    ThemeOption(
                        R.drawable.ic_tabler_moon, tr("Dark"),
                        themeMode == ThemeMode.Dark,
                    ) { onThemeMode(ThemeMode.Dark) }
                }
            }
            ToggleRow(tr("Dynamic colors"), dynamicColors, tr("Match colors to your wallpaper"), R.drawable.ic_tabler_palette) { onDynamicColors(it) }
            var languageMenu by remember { mutableStateOf(false) }
            Row(
                modifier = Modifier.fillMaxWidth()
                    .padding(top = 10.dp)
                    .softClickable { languageMenu = true }
                    .padding(vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    painterResource(R.drawable.ic_tabler_language), null,
                    tint = NexColors.TextSecondary, modifier = Modifier.size(21.dp),
                )
                Spacer(Modifier.width(12.dp))
                Text(
                    tr("Language"), fontSize = 15.sp, color = NexColors.TextPrimary,
                    modifier = Modifier.weight(1f),
                )
                Box {
                    Row(
                        modifier = Modifier.padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            when (I18n.choice) {
                                "ar" -> tr("Arabic")
                                "en" -> tr("English")
                                else -> tr("System")
                            },
                            fontSize = 13.5.sp, color = NexColors.TextSecondary,
                        )
                        Spacer(Modifier.width(6.dp))
                        Icon(
                            painterResource(R.drawable.ic_tabler_chevron_down), null,
                            tint = NexColors.TextSecondary, modifier = Modifier.size(18.dp),
                        )
                    }
                    DropdownMenu(
                        expanded = languageMenu,
                        onDismissRequest = { languageMenu = false },
                        shape = RoundedCornerShape(18.dp),
                        containerColor = NexColors.Surface,
                        tonalElevation = 0.dp,
                        shadowElevation = 12.dp,
                        border = androidx.compose.foundation.BorderStroke(1.dp, NexColors.Border),
                    ) {
                        listOf("system" to tr("System"), "en" to tr("English"), "ar" to tr("Arabic"))
                            .forEach { (value, label) ->
                                DropdownMenuItem(
                                    text = { Text(label, fontSize = 14.5.sp) },
                                    onClick = {
                                        I18n.set(context, value)
                                        languageMenu = false
                                    },
                                    trailingIcon = if (I18n.choice == value) {
                                        {
                                            Icon(
                                                painterResource(R.drawable.ic_tabler_check), null,
                                                tint = NexColors.Accent, modifier = Modifier.size(18.dp),
                                            )
                                        }
                                    } else null,
                                )
                            }
                    }
                }
            }
        }
        Spacer(Modifier.height(14.dp))
        SectionCard(tr("Connection"), entranceIndex = 1) {
            NexField(tr("LOCAL SOCKS PORT"), localPort, { value ->
                localPort = value.filter(Char::isDigit).take(5)
                localPort.toIntOrNull()?.let {
                    if (it in 1024..65535) Settings.putInt(context, "localPort", it)
                }
            }, KeyboardType.Number, error = portError)
            ToggleRow(tr("Auto reconnect"), autoReconnect, tr("Reconnect automatically if the tunnel drops"), R.drawable.ic_tabler_refresh) {
                autoReconnect = it; Settings.putBool(context, "autoReconnect", it)
            }
            ToggleRow(tr("Kill switch"), killSwitch, tr("Block traffic if the tunnel drops"), R.drawable.ic_tabler_shield_lock) {
                killSwitch = it; Settings.putBool(context, "killSwitch", it)
            }
            // Always-on is the system half of the kill switch: only
            // relevant while it is on. Process death / system revoke
            // cannot be covered from inside the app; Android's
            // Always-on VPN + tr("Block connections without VPN") is
            // the only full cover.
            AnimatedVisibility(visible = killSwitch) {
            Row(
                modifier = Modifier.fillMaxWidth()
                    .softClickable {
                        runCatching {
                            context.startActivity(
                                Intent("android.net.vpn.SETTINGS")
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                            )
                        }
                    }
                    .padding(vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    painterResource(R.drawable.ic_tabler_lock), null,
                    tint = NexColors.TextSecondary, modifier = Modifier.size(21.dp),
                )
                Spacer(Modifier.size(13.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(tr("Always-on VPN (system)"), fontSize = 15.sp)
                    Text(
                        tr("Also enable “Block connections without VPN” for full cover"),
                        fontSize = 12.sp, color = NexColors.TextSecondary,
                    )
                }
                Icon(
                    painterResource(R.drawable.ic_tabler_chevron_right), null,
                    tint = NexColors.TextSecondary, modifier = Modifier.size(18.dp),
                )
            }
            }
            ToggleRow(tr("Ping"), pingEnabled, tr("Show direct latency on config cards"), R.drawable.ic_tabler_gauge) {
                pingEnabled = it; Settings.putBool(context, "pingEnabled", it)
            }
            ToggleRow(tr("Check UDP after connect"), checkUdp, tr("Verify UDP works through the tunnel"), R.drawable.ic_tabler_activity) {
                checkUdp = it; Settings.putBool(context, "checkUdp", it)
            }
            ToggleRow(tr("Start after device reboot"), startOnBoot, tr("Connect automatically after restarting"), R.drawable.ic_tabler_power) {
                startOnBoot = it; Settings.putBool(context, "startOnBoot", it)
            }
            ToggleRow(tr("Logs"), logsEnabled, tr("Keep a live connection log"), R.drawable.ic_tabler_terminal_2) { onLogsEnabled(it) }
            Row(
                modifier = Modifier.fillMaxWidth()
                    .softClickable { SplashReplay.trigger++ }
                    .padding(vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    painterResource(R.drawable.ic_tabler_refresh), null,
                    tint = NexColors.TextSecondary, modifier = Modifier.size(21.dp),
                )
                Spacer(Modifier.size(13.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(tr("Replay splash & permissions"), fontSize = 15.sp)
                    Text(
                        tr("Show the welcome and permissions again"),
                        fontSize = 12.5.sp, color = NexColors.TextSecondary,
                    )
                }
                Icon(
                    painterResource(R.drawable.ic_tabler_chevron_right), null,
                    tint = NexColors.TextSecondary, modifier = Modifier.size(18.dp),
                )
            }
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
            ToggleRow(tr("Ignore battery optimizations"), batteryExempt, tr("Keep the tunnel alive in the background"), R.drawable.ic_tabler_battery_charging) {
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
        SectionCard("DNS", entranceIndex = 2) {
            NexField(tr("PRIMARY DNS"), dns1, {
                dns1 = it
                if (validDns(it)) Settings.putString(context, "dns1", it.trim())
            }, error = dns1Error)
            NexField(tr("SECONDARY DNS"), dns2, {
                dns2 = it
                if (validDns(it)) Settings.putString(context, "dns2", it.trim())
            }, error = dns2Error)
        }
        Spacer(Modifier.height(14.dp))
        SectionCard(tr("Per-app proxy"), entranceIndex = 3) {
            var perAppMode by remember {
                mutableStateOf(Settings.getString(context, "perAppMode", "only"))
            }
            ToggleRow(
                tr("Enable per-app proxy"), perApp,
                tr("Choose which apps use the tunnel"),
                R.drawable.ic_tabler_apps,
            ) {
                perApp = it; Settings.putBool(context, "perApp", it); onPerAppChanged()
            }
            AnimatedVisibility(
                visible = perApp,
                enter = expandVertically(tween(380, easing = NexMotionEasing)) + fadeIn(tween(300)),
                exit = shrinkVertically(tween(320, easing = NexMotionEasing)) + fadeOut(tween(200)),
            ) {
                Column {
                    Spacer(Modifier.height(6.dp))
                    // One sliding segmented control for the two modes.
                    BoxWithConstraints(
                        modifier = Modifier.fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(NexColors.SurfaceVariant)
                            .padding(4.dp),
                    ) {
                        val half = maxWidth / 2
                        val thumbX by animateDpAsState(
                            if (perAppMode == "exclude") half else 0.dp,
                            tween(320, easing = NexMotionEasing), label = "perAppThumb",
                        )
                        Box(
                            modifier = Modifier.offset(x = thumbX)
                                .width(half).height(42.dp)
                                .clip(RoundedCornerShape(11.dp))
                                .background(NexColors.Accent),
                        )
                        Row {
                            listOf(
                                Triple("only", R.drawable.ic_tabler_check, tr("Only selected")),
                                Triple("exclude", R.drawable.ic_tabler_ban, tr("Exclude selected")),
                            ).forEach { (mode, icon, label) ->
                                val active = perAppMode == mode
                                Row(
                                    modifier = Modifier.weight(1f).height(42.dp)
                                        .clip(RoundedCornerShape(11.dp))
                                        .softClickable {
                                            if (!active) {
                                                perAppMode = mode
                                                Settings.putString(context, "perAppMode", mode)
                                                // Only a live, enabled feature
                                                // needs a reconnect.
                                                if (perApp) onPerAppChanged()
                                            }
                                        },
                                    horizontalArrangement = Arrangement.Center,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Icon(
                                        painterResource(icon), null,
                                        tint = if (active) Color.White else NexColors.TextSecondary,
                                        modifier = Modifier.size(16.dp),
                                    )
                                    Spacer(Modifier.size(7.dp))
                                    Text(
                                        label, fontSize = 13.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = if (active) Color.White else NexColors.TextSecondary,
                                    )
                                }
                            }
                        }
                    }
                    // Fixed height: the description never resizes the card.
                    Box(modifier = Modifier.fillMaxWidth().height(46.dp).padding(top = 10.dp)) {
                        AnimatedContent(
                            targetState = perAppMode,
                            transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(140)) },
                            label = "perAppDesc",
                        ) { mode ->
                            Text(
                                if (mode == "exclude") {
                                    tr("Every app uses the tunnel except the ones you select, which connect directly.")
                                } else {
                                    tr("Only the apps you select go through the tunnel. Everything else connects directly.")
                                },
                                fontSize = 12.5.sp, color = NexColors.TextSecondary,
                                lineHeight = 17.sp,
                            )
                        }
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
                        SelectedAppIcons(perAppCount)
                        Spacer(Modifier.size(13.dp))
                        Text(tr("Select apps"), fontSize = 15.sp, modifier = Modifier.weight(1f))
                        Text(trf("%s selected", perAppCount), fontSize = 12.5.sp, color = NexColors.TextSecondary)
                        Icon(painterResource(R.drawable.ic_tabler_chevron_right), null, tint = NexColors.TextSecondary, modifier = Modifier.size(19.dp))
                    }
                }
            }
        }
        Spacer(Modifier.height(14.dp))
        SectionCard(tr("Updates"), entranceIndex = 4) {
            var autoUpdate by remember {
                mutableStateOf(Settings.getBool(context, "autoUpdateCheck", true))
            }
            var updateStatus by remember { mutableStateOf("") }
            var checking by remember { mutableStateOf(false) }
            var downloadProgress by remember { mutableStateOf(-1) }
            var downloadId by remember { mutableStateOf(-1L) }
            ToggleRow(tr("Automatic updates"), autoUpdate, icon = R.drawable.ic_tabler_refresh) {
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
                            tr("Update available"),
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
                        trf("Downloading… %s%%", downloadProgress),
                        fontSize = 12.5.sp, color = NexColors.TextSecondary,
                    )
                }
                }
              }
            }
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(modifier = Modifier.weight(1f)) {
                    SecondaryButton(R.drawable.ic_tabler_refresh, if (checking) tr("Checking…") else tr("Check now")) {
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
                                        updateStatus = trf("You are on the latest version (v%s)", currentVersion)
                                    }
                                }.onFailure { updateStatus = tr("Check failed — no connection?") }
                            }
                        }
                    }
                }
                if (updateInfo != null) {
                    Box(modifier = Modifier.weight(1f)) {
                        PrimaryButton(
                            if (downloadProgress >= 0) R.drawable.ic_tabler_x
                            else R.drawable.ic_tabler_download,
                            if (downloadProgress >= 0) tr("Cancel") else tr("Download now"),
                        ) {
                            if (downloadProgress >= 0) {
                                if (downloadId >= 0) {
                                    UpdateManager.cancelDownload(downloadId)
                                    Settings.putLong(context, "updateDownloadId", -1L)
                                }
                                downloadId = -1L
                                downloadProgress = -1
                                updateStatus = tr("Download cancelled")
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
                                            updateStatus = tr("Download failed — check your connection and retry")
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
                                                                    ?: tr("Install failed — try downloading again")
                                                        }
                                                        break
                                                    }
                                                    pct == -1 -> {
                                                        downloadProgress = -1
                                                        updateStatus =
                                                            UpdateManager.downloadError(id)
                                                                ?: tr("Download failed — check your connection and retry")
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
        SectionCard(tr("About"), entranceIndex = 5) {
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
            trf("Version %s", currentVersion),
            fontSize = 12.sp, color = NexColors.TextSecondary,
            modifier = Modifier.align(Alignment.CenterHorizontally).cardEntrance(4),
        )
        Spacer(Modifier.height(18.dp))
    }
}

/** Mini icons of the first selected apps, overlapping. */
@Composable
private fun SelectedAppIcons(count: Int) {
    val context = LocalContext.current
    val icons = remember(count) {
        Settings.getStringSet(context, "perAppPackages").take(3).mapNotNull { pkg ->
            runCatching {
                val d = context.packageManager.getApplicationIcon(pkg)
                val bmp = Bitmap.createBitmap(72, 72, Bitmap.Config.ARGB_8888)
                val canvas = android.graphics.Canvas(bmp)
                d.setBounds(0, 0, 72, 72); d.draw(canvas)
                bmp.asImageBitmap()
            }.getOrNull()
        }
    }
    if (icons.isEmpty()) {
        Icon(
            painterResource(R.drawable.ic_tabler_apps), null,
            tint = NexColors.AccentSoft, modifier = Modifier.size(22.dp),
        )
    } else {
        Row {
            icons.forEachIndexed { i, bmp ->
                Image(
                    bmp, null,
                    modifier = Modifier
                        .offset(x = if (i == 0) 0.dp else (-6 * i).dp)
                        .size(24.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .border(2.dp, NexColors.SurfaceVariant, RoundedCornerShape(8.dp)),
                )
            }
        }
    }
}
