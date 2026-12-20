package app.nextunnel.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.VpnService
import android.os.Build
import android.os.PowerManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import app.nextunnel.R
import app.nextunnel.data.Settings
import kotlinx.coroutines.delay

/**
 * Simple splash, then a one-time permissions page on first launch.
 * Deliberately plain, in the app's own style: icon, name, done.
 */
/** Settings can replay the splash + permissions flow. */
object SplashReplay {
    var trigger by mutableIntStateOf(0)
}

@Composable
fun SplashGate(content: @Composable () -> Unit) {
    val context = LocalContext.current
    var stage by remember { mutableIntStateOf(0) } // 0 splash, 1 permissions, 2 app
    LaunchedEffect(SplashReplay.trigger) {
        stage = 0
        delay(900)
        stage = if (SplashReplay.trigger > 0 ||
            !Settings.getBool(context, "onboardingDone", false)
        ) 1 else 2
    }
    AnimatedContent(
        targetState = stage,
        transitionSpec = {
            fadeIn(tween(420)).togetherWith(fadeOut(tween(320)))
        },
        label = "splashStages",
    ) { current ->
        when (current) {
            0 -> SplashScreen()
            1 -> PermissionsScreen {
                Settings.putBool(context, "onboardingDone", true)
                stage = 2
            }
            else -> content()
        }
    }
}

@Composable
private fun SplashScreen() {
    var started by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { started = true }
    val alpha by animateFloatAsState(
        targetValue = if (started) 1f else 0f,
        animationSpec = tween(350),
        label = "splashFade",
    )
    Box(
        Modifier.fillMaxSize().background(NexColors.Background),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            Modifier.alpha(alpha)
                .offset(y = (10f * (1f - alpha)).dp)
                .graphicsLayer {
                    val scale = 0.97f + 0.03f * alpha
                    scaleX = scale
                    scaleY = scale
                },
        ) {
            Text(
                "Nex",
                color = NexColors.Teal,
                fontSize = 42.sp,
                fontWeight = FontWeight.ExtraBold,
                fontFamily = NexFont,
            )
            Text(
                "Tunnel",
                color = NexColors.TextPrimary,
                fontSize = 42.sp,
                fontWeight = FontWeight.ExtraBold,
                fontFamily = NexFont,
            )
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
            .statusBarsPadding().padding(horizontal = 20.dp, vertical = 24.dp),
    ) {
        Text(
            "Permissions",
            color = NexColors.TextPrimary,
            fontSize = 26.sp,
            fontWeight = FontWeight.Bold,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            "NexTunnel needs a few permissions to keep your tunnel running. " +
                "You can change them anytime in Settings.",
            color = NexColors.TextSecondary,
            fontSize = 14.sp,
            lineHeight = 20.sp,
        )
        Spacer(Modifier.height(24.dp))
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            PermissionRow(
                icon = R.drawable.ic_tabler_bell,
                title = "Notifications",
                desc = "Shows the connection status while the tunnel is on.",
                granted = notifGranted,
            ) {
                if (Build.VERSION.SDK_INT >= 33) {
                    notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
            }
            PermissionRow(
                icon = R.drawable.ic_tabler_battery_charging,
                title = "Battery",
                desc = "Prevents Android from stopping the tunnel to save power.",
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
                desc = "Allows NexTunnel to route your traffic through the tunnel.",
                granted = vpnGranted,
            ) {
                VpnService.prepare(context)?.let { vpnLauncher.launch(it) }
            }
        }
        Spacer(Modifier.weight(1f))
        PrimaryButton(R.drawable.ic_tabler_check, "Continue") { onDone() }
        TextButton(onClick = onDone, modifier = Modifier.fillMaxWidth()) {
            Text("Skip for now", color = NexColors.TextSecondary)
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
                contentDescription = "Granted",
                tint = NexColors.Teal,
                modifier = Modifier.size(22.dp),
            )
        } else {
            TextButton(onClick = onAllow) {
                Text("Allow", color = NexColors.AccentSoft, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}
