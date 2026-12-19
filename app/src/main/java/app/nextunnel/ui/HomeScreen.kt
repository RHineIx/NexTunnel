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
internal fun HomeScreen(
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
internal fun MiniTag(text: String) {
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

