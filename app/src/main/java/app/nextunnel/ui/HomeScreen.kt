package app.nextunnel.ui

import androidx.compose.animation.AnimatedContent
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
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.nextunnel.R
import app.nextunnel.data.Settings
import app.nextunnel.model.TunnelConfig
@Composable
internal fun HomeScreen(
    connected: Boolean,
    connecting: Boolean,
    blocked: Boolean = false,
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
                HomeBrandTitle()
            }
        },
    ) {

        // Hero status card
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .cardEntrance(0)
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
                            .motionClickable(CircleShape) { onToggleConnection() },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_tabler_shield_lock),
                            contentDescription = tr("Toggle connection"),
                            tint = iconTint,
                            modifier = Modifier.size(46.dp),
                        )
                    }
                }
                Spacer(Modifier.size(18.dp))
                Column(modifier = Modifier.weight(1f)) {
                    AnimatedContent(
                        targetState = when {
                            connected -> tr("Connected")
                            blocked -> tr("Blocked — kill switch")
                            connecting -> tr("Connecting…")
                            else -> tr("Not connected")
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
                        selected?.let { when { it.locked -> tr("Locked"); it.expired -> tr("Expired"); else -> "${it.protocol.label} · ${it.detail}" } }
                            ?: tr("Add a config to get started"),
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
                        blocked -> tr("Stop")
                        connected -> tr("Disconnect")
                        connecting -> tr("Cancel")
                        selected == null -> tr("Add a config first")
                        else -> tr("Connect")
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
                    .cardEntrance(1)
                    .clip(RoundedCornerShape(24.dp))
                    .background(NexColors.Surface)
                    .motionClickable(androidx.compose.foundation.shape.RoundedCornerShape(20.dp)) { onOpenConfigs() }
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
                                painterResource(R.drawable.ic_tabler_lock), tr("Locked"),
                                tint = NexColors.TextSecondary, modifier = Modifier.size(14.dp),
                            )
                        }
                    }
                    if (selected.locked || selected.expiresAt > 0) {
                        ExpirySubtitle(selected.locked, selected.expiresAt)
                    } else {
                        Text(
                            "${selected.endpoint} · ${selected.detail}",
                            fontSize = 12.5.sp, color = NexColors.TextSecondary,
                            maxLines = 1,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                        )
                    }
                }
                if (Settings.getBool(context, "pingEnabled", true) && selected.pingMs > 0) Text(
                    "${selected.pingMs} ms",
                    fontSize = 13.sp, fontWeight = FontWeight.Bold, color = NexColors.Teal,
                )
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .cardEntrance(1)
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
                Text(tr("No configs yet"), fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(16.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(modifier = Modifier.weight(1f)) {
                        PrimaryButton(R.drawable.ic_tabler_plus, tr("New config"), onAddConfig)
                    }
                    Box(modifier = Modifier.weight(1f)) {
                        SecondaryButton(R.drawable.ic_tabler_link, tr("Import"), onOpenConfigs)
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

