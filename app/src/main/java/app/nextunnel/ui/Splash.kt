package app.nextunnel.ui

import android.Manifest
import android.animation.ValueAnimator
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.VpnService
import android.os.Build
import android.os.PowerManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import app.nextunnel.R
import app.nextunnel.data.Settings
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.roundToInt

/** Settings can replay the splash + permissions flow. */
object SplashReplay {
    var trigger by mutableIntStateOf(0)
    // Last trigger already played: a replay is consumed once, so
    // activity recreation (returning to the app) cannot replay it.
    var consumed = 0
}

private const val SplashHoldMillis = 850L
private const val TitleTravelMillis = 740
private const val RevealMillis = TitleTravelMillis
private const val SplashScale = 42f / 24f

/** Only the active startup overlay may claim the Home title's position. */
internal class StartupTitleState {
    var target by mutableStateOf<Offset?>(null)
}

internal val LocalStartupTitle = compositionLocalOf<StartupTitleState?> { null }

/** The overlay and Home use identical text metrics and brand styling. */
@Composable
internal fun NexBrandTitle(
    modifier: Modifier = Modifier,
    progress: Float = 1f,
) {
    val primary = NexColors.TextPrimary
    val mint = NexColors.Teal
    Text(
        text = buildAnnotatedString {
            withStyle(SpanStyle(color = lerp(mint, primary, progress))) { append("Ne") }
            withStyle(SpanStyle(color = lerp(mint, NexColors.BrandMint, progress))) { append("x") }
            append("Tunnel")
        },
        modifier = modifier,
        fontSize = 24.sp,
        fontWeight = FontWeight.Bold,
        fontFamily = NexFont,
        color = primary,
    )
}

@Composable
internal fun HomeBrandTitle() {
    val startup = LocalStartupTitle.current
    NexBrandTitle(
        modifier = if (startup == null) Modifier else Modifier
            .onGloballyPositioned { startup.target = it.positionInRoot() }
            .alpha(0f)
            .clearAndSetSemantics {},
    )
}

@Composable
fun SplashGate(content: @Composable () -> Unit) {
    val trigger = SplashReplay.trigger
    val replay = trigger > SplashReplay.consumed
    if (replay) SplashReplay.consumed = trigger
    key(trigger) {
        SplashSequence(replay = replay, content = content)
    }
}

@Composable
private fun SplashSequence(replay: Boolean, content: @Composable () -> Unit) {
    val context = LocalContext.current
    val startup = remember { StartupTitleState() }
    var stage by rememberSaveable { mutableIntStateOf(0) } // splash, permissions, app
    var overlayVisible by rememberSaveable { mutableStateOf(true) }
    var rootOrigin by remember { mutableStateOf(Offset.Zero) }
    val travel = remember { Animatable(0f) }
    val reveal = remember { Animatable(0f) }

    // Match the persisted app theme before Home is composed. Once Home is
    // active, its existing theme and system-bar handling own these values.
    val themeMode = remember {
        runCatching { ThemeMode.valueOf(Settings.getString(context, "themeMode", tr("System"))) }
            .getOrDefault(ThemeMode.System)
    }
    val dynamicColors = remember { Settings.getBool(context, "dynamicColors", true) }
    val systemDark = isSystemInDarkTheme()
    val dark = when (themeMode) {
        ThemeMode.System -> systemDark
        ThemeMode.Light -> false
        ThemeMode.Dark -> true
    }
    if (stage != 2) {
        val dynScheme = if (dynamicColors && android.os.Build.VERSION.SDK_INT >= 31) {
        if (dark) androidx.compose.material3.dynamicDarkColorScheme(context)
        else androidx.compose.material3.dynamicLightColorScheme(context)
    } else null
    remember(dark, dynamicColors, dynScheme) {
        NexColors.apply(dark, dynamicColors, dynScheme?.primary, dynScheme?.onPrimary, dynScheme?.primary)
        true
    }
        val view = LocalView.current
        SideEffect {
            val window = (view.context as? android.app.Activity)?.window
            if (window != null) {
                val controller = WindowCompat.getInsetsController(window, view)
                controller.isAppearanceLightStatusBars = !dark
                controller.isAppearanceLightNavigationBars = !dark
            }
        }
    }

    LaunchedEffect(Unit) {
        if (stage == 2) { overlayVisible = false; return@LaunchedEffect }
        val needsPermissions = replay || !Settings.getBool(context, "onboardingDone", false)
        val animationsEnabled = Build.VERSION.SDK_INT < 26 || ValueAnimator.areAnimatorsEnabled()
        if (!animationsEnabled) {
            stage = if (needsPermissions) 1 else 2
            overlayVisible = false
            return@LaunchedEffect
        }

        // Keep the splash visible for the hold, then compose the real destination
        // under its opaque cover. The Home header reports its actual position.
        delay(SplashHoldMillis)
        stage = if (needsPermissions) 1 else 2
        val target = if (needsPermissions) null else withTimeoutOrNull(1500L) {
            snapshotFlow { startup.target }.filterNotNull().first()
        }
        if (target != null) {
            coroutineScope {
                launch {
                    reveal.animateTo(1f, tween(RevealMillis, easing = NexMotionEasing))
                }
                travel.animateTo(1f, tween(TitleTravelMillis, easing = NexMotionEasing))
            }
        } else {
            // First launch/replay retains the permissions gate. If Home cannot
            // report a title, fade through instead of blocking the application.
            reveal.animateTo(1f, tween(320, easing = NexMotionEasing))
        }
        overlayVisible = false
    }

    Box(
        Modifier.fillMaxSize().onGloballyPositioned { rootOrigin = it.positionInRoot() },
    ) {
        if (stage != 0) {
            Box(
                Modifier.fillMaxSize().then(
                    if (overlayVisible) Modifier.clearAndSetSemantics {} else Modifier,
                ),
            ) {
                if (stage == 1) {
                    PermissionsScreen {
                        Settings.putBool(context, "onboardingDone", true)
                        stage = 2
                    }
                } else {
                    CompositionLocalProvider(
                        LocalStartupTitle provides if (overlayVisible) startup else null,
                        content = content,
                    )
                }
            }
        }
        if (overlayVisible) {
            NexTunnelTheme(dark = dark) {
                StartupOverlay(
                    progress = travel.value,
                    reveal = reveal.value,
                    target = if (stage == 2) startup.target?.minus(rootOrigin) else null,
                )
            }
        }
    }
}

@Composable
private fun StartupOverlay(progress: Float, reveal: Float, target: Offset?) {
    // Use the measured 24sp Home wordmark as the single moving layer.
    // Scaling its layer keeps the destination typography and position exact.
    Layout(
        content = { NexBrandTitle(progress = progress) },
        modifier = Modifier.fillMaxSize()
            .background(NexColors.Background.copy(alpha = 1f - reveal))
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
                    }
                }
            },
    ) { measurables, constraints ->
        val title = measurables.single().measure(
            constraints.copy(minWidth = 0, minHeight = 0),
        )
        val width = constraints.maxWidth
        val height = constraints.maxHeight
        val initialScale = minOf(
            SplashScale,
            width.toFloat() / title.width.coerceAtLeast(1),
            height.toFloat() / title.height.coerceAtLeast(1),
        )
        val startX = (width - title.width * initialScale) / 2f
        val startY = (height - title.height * initialScale) / 2f
        val destination = target ?: Offset(startX, startY)
        val x = startX + (destination.x - startX) * progress
        val y = startY + (destination.y - startY) * progress
        val scale = initialScale + (1f - initialScale) * progress
        layout(width, height) {
            title.placeWithLayer(x.roundToInt(), y.roundToInt()) {
                transformOrigin = TransformOrigin(0f, 0f)
                scaleX = scale
                scaleY = scale
                alpha = if (target == null) 1f - reveal else 1f
            }
        }
    }
}

@Composable
private fun PermissionsScreen(onDone: () -> Unit) {
    val context = LocalContext.current
    var refresh by remember { mutableIntStateOf(0) }
    val notifLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { refresh++ }
    val vpnLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { refresh++ }
    val batteryLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { refresh++ }

    val notifGranted = remember(refresh) {
        Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(
                context, Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
    }
    val batteryGranted = remember(refresh) {
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        pm?.isIgnoringBatteryOptimizations(context.packageName) == true
    }
    val vpnGranted = remember(refresh) { VpnService.prepare(context) == null }

    Column(
        Modifier.fillMaxSize().background(NexColors.Background)
            .statusBarsPadding().navigationBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 24.dp),
    ) {
        Text(
            tr("Permissions"),
            color = NexColors.TextPrimary,
            fontSize = 26.sp,
            fontWeight = FontWeight.Bold,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            tr("NexTunnel needs a few permissions to keep your tunnel running.") + " " +
                tr("You can change them anytime in Settings."),
            color = NexColors.TextSecondary,
            fontSize = 14.sp,
            lineHeight = 20.sp,
        )
        Spacer(Modifier.height(24.dp))
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            PermissionRow(
                icon = R.drawable.ic_tabler_bell,
                title = tr("Notifications"),
                desc = tr("Shows the connection status while the tunnel is on."),
                granted = notifGranted,
            ) {
                if (Build.VERSION.SDK_INT >= 33) {
                    notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
            }
            PermissionRow(
                icon = R.drawable.ic_tabler_battery_charging,
                title = tr("Battery"),
                desc = tr("Prevents Android from stopping the tunnel to save power."),
                granted = batteryGranted,
            ) {
                batteryLauncher.launch(
                    Intent(
                        android.provider.Settings
                            .ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                        android.net.Uri.parse("package:${context.packageName}"),
                    ),
                )
            }
            PermissionRow(
                icon = R.drawable.ic_tabler_shield,
                title = "VPN",
                desc = tr("Allows NexTunnel to route your traffic through the tunnel."),
                granted = vpnGranted,
            ) {
                VpnService.prepare(context)?.let { vpnLauncher.launch(it) }
            }
        }
        Spacer(Modifier.height(32.dp))
        // Continue is the filled primary action; Skip is a quiet text
        // action, offered only while something is still ungranted.
        // The slot keeps a fixed height so Continue does not jump
        // when the last permission is granted and Skip disappears.
        PrimaryButton(R.drawable.ic_tabler_check, tr("Continue")) { onDone() }
        Box(
            Modifier.fillMaxWidth().height(48.dp),
            contentAlignment = Alignment.Center,
        ) {
            if (!(notifGranted && batteryGranted && vpnGranted)) {
                TextButton(onClick = onDone) {
                    Text(
                        tr("Skip for now"),
                        color = NexColors.TextSecondary,
                        fontSize = 13.5.sp,
                    )
                }
            }
        }
    }
}

@Composable
private fun PermissionRow(
    icon: Int,
    title: String,
    desc: String,
    granted: Boolean,
    onAllow: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(NexColors.Surface)
            .border(1.dp, NexColors.Border, RoundedCornerShape(20.dp))
            .padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(44.dp).clip(RoundedCornerShape(14.dp))
                .background(NexColors.Circle),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painterResource(icon),
                contentDescription = null,
                tint = NexColors.Teal,
                modifier = Modifier.size(22.dp),
            )
        }
        Spacer(Modifier.size(14.dp))
        Column(Modifier.weight(1f)) {
            Text(
                title,
                color = NexColors.TextPrimary,
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(Modifier.height(3.dp))
            Text(desc, color = NexColors.TextSecondary, fontSize = 13.sp, lineHeight = 18.sp)
        }
        Spacer(Modifier.size(10.dp))
        if (granted) {
            Icon(
                painterResource(R.drawable.ic_tabler_check),
                contentDescription = tr("Granted"),
                tint = NexColors.Teal,
                modifier = Modifier.size(22.dp),
            )
        } else {
            TextButton(onClick = onAllow) {
                Text(tr("Allow"), color = NexColors.AccentSoft, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}
