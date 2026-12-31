package app.nextunnel.ui

import androidx.annotation.DrawableRes
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.key
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.nextunnel.R
import app.nextunnel.model.Protocol
import kotlinx.coroutines.delay
@Composable
fun NexSwitch(
    checked: Boolean,
    modifier: Modifier = Modifier,
    // Null makes the switch display-only (e.g. inside a toggleable row,
    // where the row itself is the single TalkBack toggle).
    onCheckedChange: ((Boolean) -> Unit)?,
) {
    Switch(
        checked = checked,
        onCheckedChange = onCheckedChange,
        modifier = modifier,
        colors = SwitchDefaults.colors(
            checkedTrackColor = NexColors.SwitchTrack,
            checkedThumbColor = NexColors.SwitchThumb,
            checkedBorderColor = NexColors.SwitchThumb.copy(alpha = 0.35f),
            uncheckedTrackColor = NexColors.SurfaceVariant,
            uncheckedThumbColor = NexColors.TextSecondary,
            uncheckedBorderColor = NexColors.TextSecondary.copy(alpha = 0.55f),
            disabledCheckedTrackColor = NexColors.SwitchTrack.copy(alpha = 0.4f),
            disabledCheckedThumbColor = NexColors.SwitchThumb.copy(alpha = 0.7f),
            disabledUncheckedTrackColor = NexColors.SurfaceVariant.copy(alpha = 0.5f),
            disabledUncheckedThumbColor = NexColors.TextSecondary.copy(alpha = 0.5f),
            disabledUncheckedBorderColor = NexColors.Border,
        ),
    )
}

@Composable
fun ToggleRow(
    label: String,
    checked: Boolean,
    description: String? = null,
    @DrawableRes icon: Int? = null,
    // For rows that open system settings instead of toggling in-app
    // (battery exemption): TalkBack must hear a button, not a switch.
    asButton: Boolean = false,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth()
            .heightIn(min = 48.dp)
            // One toggleable node for TalkBack (label + description merge
            // into it); the switch below is purely visual.
            .then(
                if (asButton) Modifier.softClickable { onCheckedChange(!checked) }
                else Modifier.softToggleable(checked) { onCheckedChange(it) },
            )
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(
                painterResource(icon), null,
                tint = NexColors.TextSecondary, modifier = Modifier.size(21.dp),
            )
            Spacer(Modifier.size(13.dp))
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(label, fontSize = 15.sp)
            if (description != null) {
                Text(
                    description, fontSize = 12.5.sp,
                    color = NexColors.TextSecondary,
                )
            }
        }
        Spacer(Modifier.size(10.dp))
        NexSwitch(checked, Modifier.clearAndSetSemantics {}, null)
    }
}

@Composable
internal fun ThemeOption(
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
                if (selected) NexColors.AccentSoft.copy(alpha = 0.85f) else NexColors.Border,
                RoundedCornerShape(16.dp),
            )
            .heightIn(min = 48.dp)
            // RadioButton semantics; the label text merges into this node,
            // so the icon needs no description of its own.
            .softSelectable(selected) { onClick() }
            .padding(vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            painterResource(icon), null,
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

@Composable
internal fun ImportAction(
    @DrawableRes icon: Int,
    text: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit = {},
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(18.dp))
            .background(NexColors.Surface)
            .heightIn(min = 48.dp)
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
    PrimaryButton(icon, text, Modifier, onClick)
}

@Composable
fun PrimaryButton(@DrawableRes icon: Int, text: String, modifier: Modifier, onClick: () -> Unit) {
    val press = remember { MutableInteractionSource() }
    Button(
        onClick = onClick,
        interactionSource = press,
        modifier = modifier.fillMaxWidth().height(54.dp).pressFeedback(press),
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
                        contentDescription = tr(
                            if (showPassword) "Hide password" else "Show password",
                        ),
                        tint = NexColors.TextSecondary,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        } else null,
        isError = error.isNotBlank(),
        supportingText = if (error.isNotBlank()) {
            { Text(error, color = NexColors.Danger, fontSize = 12.sp) }
        } else null,
        colors = nexTextFieldColors(),
        shape = RoundedCornerShape(14.dp),
        // Technical values (host, UUID, keys) always read left-to-right,
        // even in the Arabic RTL layout.
        textStyle = androidx.compose.ui.text.TextStyle(
            textDirection = androidx.compose.ui.text.style.TextDirection.Ltr,
        ),
    )
}

@Composable
fun nexTextFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = NexColors.AccentSoft,
    unfocusedBorderColor = NexColors.Border,
    errorBorderColor = NexColors.Danger,
    errorCursorColor = NexColors.Danger,
    errorSupportingTextColor = NexColors.Danger,
    focusedContainerColor = NexColors.Background,
    unfocusedContainerColor = NexColors.Background,
    focusedTextColor = NexColors.TextPrimary,
    unfocusedTextColor = NexColors.TextPrimary,
    cursorColor = NexColors.AccentSoft,
)

internal fun protocolIcon(protocol: Protocol): Pair<Int, Color> = when (protocol) {
    Protocol.VLESS -> R.drawable.ic_tabler_bolt to NexColors.AccentSoft
    Protocol.VMESS -> R.drawable.ic_tabler_bolt to NexColors.Sky
    Protocol.TROJAN -> R.drawable.ic_tabler_shield to NexColors.Teal
    Protocol.SHADOWSOCKS -> R.drawable.ic_tabler_shield_lock to NexColors.Amber
    Protocol.SSH -> R.drawable.ic_tabler_terminal_2 to NexColors.Amber
    Protocol.SSH_DNSTT -> R.drawable.ic_tabler_antenna to NexColors.Sky
}

/** Remaining-time label, e.g. "2h 47m", "3d 5h", "12m", "45s". */
internal fun remainingLabel(expiresAt: Long, now: Long = System.currentTimeMillis()): String {
    val leftMs = expiresAt - now
    if (leftMs <= 0) return tr("Expired")
    val totalMin = leftMs / 60_000L
    val d = totalMin / 1440; val h = (totalMin % 1440) / 60; val m = totalMin % 60
    // Templates keep the compact English units and give Arabic full words.
    return when {
        d > 0 -> trf("%sd %sh", d, h)
        h > 0 -> trf("%sh %sm", h, m)
        m > 0 -> trf("%sm", m)
        else -> trf("%ss", leftMs / 1000)
    }
}

/**
 * Inline expiry for card subtitles: "Locked · 29m left" with the
 * countdown coloured (teal, amber under an hour, red expired), ticking
 * every second under 5 minutes and every 15s otherwise. When
 * [showDateTime] is set the full expiry moment follows:
 * "Locked · 29m left · expires 2026-12-23 14:53".
 */
@Composable
internal fun ExpirySubtitle(
    locked: Boolean,
    expiresAt: Long,
    showDateTime: Boolean = false,
    fontSize: androidx.compose.ui.unit.TextUnit = 12.5.sp,
) {
    var now by remember(expiresAt) { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(expiresAt) {
        while (expiresAt > 0) {
            now = System.currentTimeMillis()
            val left = expiresAt - now
            if (left <= 0) break
            delay(if (left < 5 * 60_000L) 1_000L else 15_000L)
        }
    }
    val left = expiresAt - now
    val color = when {
        expiresAt > 0 && left <= 0 -> NexColors.Danger
        left < 60 * 60_000L -> NexColors.Amber
        else -> NexColors.Teal
    }
    Text(
        buildAnnotatedString {
            if (locked) append(tr("Locked"))
            if (expiresAt > 0) {
                if (locked) append(" · ")
                pushStyle(SpanStyle(color = color, fontWeight = FontWeight.Bold))
                append(if (left > 0) remainingLabel(expiresAt, now) + " " + tr("left") else tr("Expired"))
                pop()
                if (showDateTime) {
                    append(" · " + tr("expires") + " ")
                    append(
                        java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.US)
                            .format(java.util.Date(expiresAt)),
                    )
                }
            }
        },
        fontSize = fontSize, color = NexColors.TextSecondary,
        maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
    )
}
