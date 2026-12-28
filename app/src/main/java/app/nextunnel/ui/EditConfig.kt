package app.nextunnel.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.nextunnel.R
import app.nextunnel.data.Settings
import app.nextunnel.engine.ConfigBuilder
import app.nextunnel.model.Protocol
import app.nextunnel.model.Security
import app.nextunnel.model.TunnelConfig
import java.util.UUID


/**
 * Editor draft held outside the composition so rotation (which
 * recreates the activity) does not lose typed input. rememberSaveable
 * on ~37 fields at once blew up the Kotlin compiler, so field state
 * lives here instead, keyed by the edited config id.
 */
private object EditorDraft {
    var ownerId: Long = Long.MIN_VALUE
    val values = mutableMapOf<String, Any?>()
}

/**
 * Drops the editor draft when the editor is left deliberately (back or
 * save), so reopening the same config — or a new one — starts from the
 * saved values, not stale unsaved input. Rotation does not call this.
 */
internal fun clearEditorDraft() {
    EditorDraft.ownerId = Long.MIN_VALUE
    EditorDraft.values.clear()
}

@Composable
private fun <T> draftState(ownerId: Long, key: String, initial: T): MutableState<T> {
    if (EditorDraft.ownerId != ownerId) {
        EditorDraft.ownerId = ownerId
        EditorDraft.values.clear()
    }
    return remember(ownerId, key) {
        val backing = mutableStateOf(
            @Suppress("UNCHECKED_CAST")
            (EditorDraft.values[key] as? T) ?: initial,
        )
        object : MutableState<T> {
            override var value: T
                get() = backing.value
                set(v) {
                    backing.value = v
                    EditorDraft.values[key] = v
                }
            override fun component1(): T = value
            override fun component2(): (T) -> Unit = { value = it }
        }
    }
}

/**
 * Full config editor (DarkTunnel-style customization):
 * every protocol field is editable, TLS can be disabled (security none ->
 * legacy core), Reality/TLS run on the modern core, SSH inject + DNSTT
 * fields included, plus .nex export (lock/expiry).
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun EditConfigScreen(
    initial: TunnelConfig?,
    onSave: (TunnelConfig) -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    var protocol by draftState(initial?.id ?: -1L, "protocol", initial?.protocol ?: Protocol.VLESS)
    var security by draftState(initial?.id ?: -1L, "security", initial?.security ?: Security.NONE)
    var name by draftState(initial?.id ?: -1L, "name", initial?.name ?: "")
    var server by draftState(initial?.id ?: -1L, "server", initial?.server ?: "")
    var port by draftState(initial?.id ?: -1L, "port", (initial?.port ?: 443).toString())
    var uuid by draftState(initial?.id ?: -1L, "uuid", initial?.uuid ?: "")
    var password by draftState(initial?.id ?: -1L, "password", initial?.password ?: "")
    var username by draftState(initial?.id ?: -1L, "username", initial?.username ?: "")
    var privateKey by draftState(initial?.id ?: -1L, "privateKey", initial?.privateKey ?: "")
    var network by draftState(initial?.id ?: -1L, "network", initial?.network ?: "tcp")
    var sni by draftState(initial?.id ?: -1L, "sni", initial?.sni ?: "")
    var host by draftState(initial?.id ?: -1L, "host", initial?.host ?: "")
    var path by draftState(initial?.id ?: -1L, "path", initial?.path ?: "")
    var serviceName by draftState(initial?.id ?: -1L, "serviceName", initial?.serviceName ?: "")
    var flow by draftState(initial?.id ?: -1L, "flow", initial?.flow ?: "")
    var fingerprint by draftState(initial?.id ?: -1L, "fingerprint", initial?.fingerprint ?: "chrome")
    var publicKey by draftState(initial?.id ?: -1L, "publicKey", initial?.publicKey ?: "")
    var shortId by draftState(initial?.id ?: -1L, "shortId", initial?.shortId ?: "")
    var spiderX by draftState(initial?.id ?: -1L, "spiderX", initial?.spiderX ?: "")
    var alterId by draftState(initial?.id ?: -1L, "alterId", (initial?.alterId ?: 0).toString())
    var method by draftState(initial?.id ?: -1L, "method", initial?.method ?: "aes-256-gcm")
    var encryption by draftState(
        initial?.id ?: -1L, "encryption",
        initial?.encryption ?: if (protocol == Protocol.VMESS) "auto" else "none",
    )
    var injectMode by draftState(initial?.id ?: -1L, "injectMode", initial?.injectMode ?: "direct")
    var payload by draftState(initial?.id ?: -1L, "payload", initial?.payload ?: "")
    var proxyHost by draftState(initial?.id ?: -1L, "proxyHost", initial?.proxyHost ?: "")
    var proxyPort by draftState(initial?.id ?: -1L, "proxyPort", if ((initial?.proxyPort ?: 0) > 0) initial!!.proxyPort.toString() else "")
    var injectPort by draftState(initial?.id ?: -1L, "injectPort", if ((initial?.injectPort ?: 0) > 0) initial!!.injectPort.toString() else "")
    var bufferSize by draftState(initial?.id ?: -1L, "bufferSize", (initial?.bufferSize ?: 32768).toString())
    var dnsttDomain by draftState(initial?.id ?: -1L, "dnsttDomain", initial?.dnsttDomain ?: "")
    var dnsttPubKey by draftState(initial?.id ?: -1L, "dnsttPubKey", initial?.dnsttPubKey ?: "")
    var dnsServer by draftState(initial?.id ?: -1L, "dnsServer", initial?.dnsServer ?: "8.8.8.8:53")
    var allowInsecure by draftState(initial?.id ?: -1L, "allowInsecure", initial?.allowInsecure ?: false)
    var alpn by draftState(initial?.id ?: -1L, "alpn", initial?.alpn ?: "h2,http/1.1")
    var headerType by draftState(initial?.id ?: -1L, "headerType", initial?.headerType ?: "none")
    var muxEnabled by draftState(initial?.id ?: -1L, "muxEnabled", initial?.muxEnabled ?: false)
    var error by draftState(initial?.id ?: -1L, "error", "")

    val isSsh = protocol == Protocol.SSH || protocol == Protocol.SSH_DNSTT

    fun build(): TunnelConfig {
        val detail = when {
            protocol == Protocol.SSH_DNSTT -> "SSH + DNSTT"
            protocol == Protocol.SSH -> "SSH · $injectMode"
            protocol == Protocol.SHADOWSOCKS -> method
            else -> "$network · ${security.label}"
        }
        return TunnelConfig(
            id = initial?.id ?: System.currentTimeMillis(),
            name = name.ifBlank { "${protocol.label} ${server.trim()}" },
            server = server.trim(),
            port = port.toIntOrNull() ?: 443,
            protocol = protocol,
            security = if (isSsh) Security.NONE else security,
            detail = detail,
            pingMs = initial?.pingMs ?: 0,
            locked = initial?.locked ?: false,
            expiresAt = initial?.expiresAt ?: 0L,
            uuid = uuid.trim(), password = password, username = username.trim(),
            privateKey = privateKey,
            network = network, sni = sni.trim(), host = host.trim(), path = path.trim(),
            serviceName = serviceName.trim(), flow = flow.trim(),
            fingerprint = fingerprint, publicKey = publicKey.trim(),
            shortId = shortId.trim(), spiderX = spiderX.trim(),
            alterId = alterId.toIntOrNull() ?: 0, method = method, encryption = encryption,
            injectMode = injectMode, payload = payload,
            proxyHost = proxyHost.trim(), proxyPort = proxyPort.toIntOrNull() ?: 0,
            dnsttDomain = dnsttDomain.trim(), dnsttPubKey = dnsttPubKey.trim(),
            dnsServer = dnsServer.trim().ifBlank { "8.8.8.8:53" },
            allowInsecure = allowInsecure, alpn = alpn.trim(), headerType = headerType,
            muxEnabled = muxEnabled, bufferSize = bufferSize.toIntOrNull() ?: 32768,
            injectPort = injectPort.toIntOrNull() ?: 0,
        )
    }

    fun validate(): String {
        if (server.isBlank()) return tr("Server is required.")
        val p = port.toIntOrNull()
        if (p == null || p !in 1..65535) return tr("Port must be 1–65535.")
        when (protocol) {
            Protocol.VLESS, Protocol.VMESS -> {
                if (uuid.isBlank()) return tr("UUID is required.")
                runCatching { UUID.fromString(uuid.trim()) }
                    .onFailure { return tr("UUID format is invalid.") }
            }
            Protocol.TROJAN, Protocol.SHADOWSOCKS ->
                if (password.isBlank()) return tr("Password is required.")
            Protocol.SSH, Protocol.SSH_DNSTT -> {
                if (username.isBlank()) return tr("SSH username is required.")
                if (password.isBlank() && privateKey.isBlank())
                    return tr("SSH password or private key is required.")
            }
        }
        if (!isSsh && security == Security.REALITY && publicKey.isBlank())
            return tr("Reality public key (pbk) is required.")
        if (protocol == Protocol.SSH_DNSTT && (dnsttDomain.isBlank() || dnsttPubKey.isBlank()))
            return tr("DNSTT domain and public key are required.")
        return ""
    }

    var nexLocked by draftState(initial?.id ?: -1L, "nexLocked", false)
    // Expiry: a duration from the moment of export (minutes/hours/days),
    // or an absolute date+time. Duration wins when set; both 0 = never.
    var nexDurationMin by draftState(initial?.id ?: -1L, "nexDurationMin", 0L)
    var nexExpiryMs by draftState(initial?.id ?: -1L, "nexExpiryMs", 0L)
    var showDatePicker by draftState(initial?.id ?: -1L, "showDatePicker", false)
    var showTimePicker by draftState(initial?.id ?: -1L, "showTimePicker", false)
    var pendingDateMs by draftState(initial?.id ?: -1L, "pendingDateMs", 0L)
    fun nexExpiresAt(): Long = when {
        nexDurationMin > 0 -> System.currentTimeMillis() + nexDurationMin * 60_000L
        else -> nexExpiryMs
    }
    fun nexExpiryLabel(): String = when {
        nexDurationMin > 0 -> trf(
            "Expires %s after export",
            when {
                nexDurationMin < 60 -> trf("%s min", nexDurationMin)
                nexDurationMin % 1440L == 0L -> trf("%s day(s)", nexDurationMin / 1440)
                nexDurationMin % 60L == 0L -> trf("%s hour(s)", nexDurationMin / 60)
                else -> "${nexDurationMin / 60}h ${nexDurationMin % 60}m"
            },
        )
        nexExpiryMs > 0 -> tr("expires") + " " + java.text.SimpleDateFormat(
            "yyyy-MM-dd HH:mm", java.util.Locale.US,
        ).format(java.util.Date(nexExpiryMs)) +
            if (nexExpiryMs > System.currentTimeMillis())
                " · " + tr("in") + " " + remainingLabel(nexExpiryMs) else " · " + tr("already passed")
        else -> tr("Never expires")
    }
    val exportNexLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream"),
    ) { uri ->
        if (uri != null) {
            val bytes = app.nextunnel.engine.NexFile.export(build(), nexLocked, nexExpiresAt())
            runCatching {
                context.contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
            }
        }
    }
    if (showDatePicker) {
        val dateState = androidx.compose.material3.rememberDatePickerState()
        androidx.compose.material3.DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                androidx.compose.material3.TextButton(onClick = {
                    dateState.selectedDateMillis?.let { ms ->
                        pendingDateMs = ms
                        showTimePicker = true
                    }
                    showDatePicker = false
                }) { Text("OK", color = NexColors.AccentSoft) }
            },
            dismissButton = {
                androidx.compose.material3.TextButton(onClick = { showDatePicker = false }) {
                    Text(tr("Cancel"), color = NexColors.TextSecondary)
                }
            },
        ) { androidx.compose.material3.DatePicker(state = dateState) }
    }
    if (showTimePicker) {
        val timeState = androidx.compose.material3.rememberTimePickerState(is24Hour = true)
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { showTimePicker = false },
            confirmButton = {
                androidx.compose.material3.TextButton(onClick = {
                    // DatePicker millis are UTC midnight; rebuild the
                    // chosen calendar date at the chosen local time.
                    val utc = java.util.Calendar.getInstance(
                        java.util.TimeZone.getTimeZone("UTC"),
                    ).apply { timeInMillis = pendingDateMs }
                    val local = java.util.Calendar.getInstance().apply {
                        set(
                            utc.get(java.util.Calendar.YEAR),
                            utc.get(java.util.Calendar.MONTH),
                            utc.get(java.util.Calendar.DAY_OF_MONTH),
                            timeState.hour, timeState.minute, 0,
                        )
                        set(java.util.Calendar.MILLISECOND, 0)
                    }
                    nexExpiryMs = local.timeInMillis
                    nexDurationMin = 0L
                    showTimePicker = false
                }) { Text("OK", color = NexColors.AccentSoft) }
            },
            dismissButton = {
                androidx.compose.material3.TextButton(onClick = { showTimePicker = false }) {
                    Text(tr("Cancel"), color = NexColors.TextSecondary)
                }
            },
            text = { androidx.compose.material3.TimePicker(state = timeState) },
        )
    }

    GlassScrollPage(
        header = {
            CompactScreenTitle(
                title = if (initial == null) tr("New config") else tr("Edit config"),
                sideWidth = 48.dp,
                leading = {
                    IconButton(onClick = onBack) {
                        Icon(painterResource(R.drawable.ic_tabler_x), tr("Back"), tint = NexColors.TextSecondary)
                    }
                },
            )
        },
    ) {

        // Protocol picker chips
        Row(modifier = Modifier.cardEntrance(0), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Protocol.entries.take(3).forEach { item ->
                Chip(item.label, protocol == item, Modifier.weight(1f)) {
                    protocol = item
                    if (item == Protocol.VMESS && encryption == "none") encryption = "auto"
                    if (item == Protocol.VLESS && encryption == "auto") encryption = "none"
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(modifier = Modifier.cardEntrance(1), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Protocol.entries.drop(3).forEach { item ->
                Chip(item.label, protocol == item, Modifier.weight(1f)) { protocol = item }
            }
        }
        Spacer(Modifier.height(16.dp))

        SectionCard(tr("Server"), entranceIndex = 0) {
            NexField(tr("NAME"), name, { name = it })
            NexField(tr("SERVER / ADDRESS"), server, { server = it })
            NexField(tr("PORT"), port, { port = it.filter(Char::isDigit) }, KeyboardType.Number)
        }
        Spacer(Modifier.height(14.dp))

        SectionCard(tr("Credentials"), entranceIndex = 1) {
            when (protocol) {
                Protocol.VLESS, Protocol.VMESS -> {
                    NexField("UUID", uuid, { uuid = it })
                    if (protocol == Protocol.VMESS) {
                        NexField("ALTER ID", alterId, { alterId = it.filter(Char::isDigit) }, KeyboardType.Number)
                        DropdownRow(
                            tr("ENCRYPTION (SCY)"), encryption,
                            listOf("auto", "aes-128-gcm", "chacha20-poly1305", "none", "zero"),
                        ) { encryption = it }
                    } else {
                        NexField(tr("ENCRYPTION"), encryption, { encryption = it })
                        DropdownRow(
                            tr("FLOW"), flow.ifBlank { "(none)" },
                            listOf("(none)", "xtls-rprx-vision", "xtls-rprx-vision-udp443"),
                        ) { flow = if (it == "(none)") "" else it }
                    }
                }
                Protocol.TROJAN -> NexField(tr("PASSWORD"), password, { password = it }, password = true)
                Protocol.SHADOWSOCKS -> {
                    DropdownRow(
                        tr("METHOD"), method,
                        listOf(
                            "aes-256-gcm", "aes-128-gcm", "chacha20-poly1305",
                            "xchacha20-poly1305", "2022-blake3-aes-256-gcm",
                            "2022-blake3-aes-128-gcm", "2022-blake3-chacha20-poly1305", "none",
                        ),
                    ) { method = it }
                    NexField(tr("PASSWORD"), password, { password = it }, password = true)
                }
                Protocol.SSH, Protocol.SSH_DNSTT -> {
                    NexField(tr("USERNAME"), username, { username = it })
                    NexField(tr("PASSWORD"), password, { password = it }, password = true)
                    NexField(tr("PRIVATE KEY (OPTIONAL, PEM)"), privateKey, { privateKey = it }, singleLine = false)
                }
            }
        }
        Spacer(Modifier.height(14.dp))

        if (!isSsh) {
            SectionCard(tr("Transport"), entranceIndex = 2) {
                DropdownRow(
                    tr("NETWORK"), network,
                    listOf("tcp", "ws", "grpc", "xhttp", "httpupgrade"),
                ) { network = it }
                when (network) {
                    "tcp" -> {
                        DropdownRow(tr("HEADER TYPE"), headerType, listOf("none", "http")) { headerType = it }
                        if (headerType == "http") {
                            NexField(tr("HOST"), host, { host = it })
                            NexField(tr("PATH"), path, { path = it })
                        }
                    }
                    "ws", "xhttp", "httpupgrade" -> {
                        NexField(tr("HOST"), host, { host = it })
                        NexField(tr("PATH"), path, { path = it })
                    }
                    "grpc" -> NexField(tr("SERVICE NAME"), serviceName, { serviceName = it })
                }
                ToggleRow(tr("Mux (multiplex)"), muxEnabled) { muxEnabled = it }
            }
            Spacer(Modifier.height(14.dp))

            SectionCard(tr("Security / TLS"), entranceIndex = 3) {
                // Explicit TLS on/off, as requested: off = security none.
                ToggleRow(
                    tr("Enable TLS"),
                    security != Security.NONE,
                ) { on -> security = if (on) Security.TLS else Security.NONE }
                Text(
                    if (security == Security.NONE)
                        tr("TLS disabled → security=none, runs on the legacy core (for no-TLS servers).")
                    else tr("TLS enabled → runs on the modern core."),
                    fontSize = 12.sp, color = NexColors.TextSecondary,
                )
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Chip("none", security == Security.NONE, Modifier.weight(1f)) { security = Security.NONE }
                    Chip("tls", security == Security.TLS, Modifier.weight(1f)) { security = Security.TLS }
                    Chip("reality", security == Security.REALITY, Modifier.weight(1f)) { security = Security.REALITY }
                }
                if (security != Security.NONE) {
                    NexField(tr("SNI / SERVER NAME"), sni, { sni = it })
                    DropdownRow(
                        tr("FINGERPRINT (uTLS)"), fingerprint,
                        listOf("chrome", "firefox", "safari", "ios", "android", "edge", "360", "qq", "random", "randomized"),
                    ) { fingerprint = it }
                    if (security == Security.TLS) {
                        NexField("ALPN", alpn, { alpn = it })
                        ToggleRow(tr("Allow insecure (skip cert verify)"), allowInsecure) { allowInsecure = it }
                    }
                    if (security == Security.REALITY) {
                        NexField(tr("REALITY PUBLIC KEY (PBK)"), publicKey, { publicKey = it })
                        NexField(tr("REALITY SHORT ID (SID)"), shortId, { shortId = it })
                        NexField(tr("SPIDER X (SPX, OPTIONAL)"), spiderX, { spiderX = it })
                    }
                }
            }
            Spacer(Modifier.height(14.dp))
        } else {
            SectionCard(tr("Inject"), entranceIndex = 4) {
                DropdownRow(
                    tr("MODE"), injectMode,
                    listOf("direct", "payload", "sni", "payload_sni"),
                ) { injectMode = it }
                if (injectMode.contains("payload")) {
                    NexField(tr("PAYLOAD"), payload, { payload = it }, singleLine = false)
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("[host]", "[port]", "[crlf]", "[ua]").forEach { token ->
                            Chip(token, false) { payload += token }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Chip("Preset: GET http://[host]/ HTTP/1.1[crlf]Host: [host][crlf][crlf]", false) {
                        payload = "GET http://[host]/ HTTP/1.1[crlf]Host: [host][crlf][crlf]"
                    }
                }
                if (injectMode.contains("sni")) {
                    NexField(tr("SNI (TLS WRAP)"), sni, { sni = it })
                }
                NexField(tr("INJECT PORT (OPTIONAL)"), injectPort, { injectPort = it.filter(Char::isDigit) }, KeyboardType.Number)
                NexField("BUFFER SIZE", bufferSize, { bufferSize = it.filter(Char::isDigit) }, KeyboardType.Number)
                NexField(tr("PROXY HOST (HTTP CONNECT, OPTIONAL)"), proxyHost, { proxyHost = it })
                NexField(tr("PROXY PORT"), proxyPort, { proxyPort = it.filter(Char::isDigit) }, KeyboardType.Number)
            }
            Spacer(Modifier.height(14.dp))
            if (protocol == Protocol.SSH_DNSTT) {
                SectionCard("DNSTT", entranceIndex = 5) {
                    NexField(tr("DNSTT DOMAIN"), dnsttDomain, { dnsttDomain = it })
                    NexField(tr("DNSTT PUBLIC KEY"), dnsttPubKey, { dnsttPubKey = it })
                    NexField(tr("DNS SERVER (HOST:PORT)"), dnsServer, { dnsServer = it })
                }
                Spacer(Modifier.height(14.dp))
            }
        }

        SectionCard(tr("Export (.nex)"), entranceIndex = 6) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    painterResource(R.drawable.ic_tabler_lock), null,
                    tint = NexColors.TextSecondary, modifier = Modifier.size(20.dp),
                )
                Spacer(Modifier.size(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(tr("Lock config"), fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold)
                    Text(
                        tr("Hide server details after import"),
                        fontSize = 12.sp, color = NexColors.TextSecondary,
                    )
                }
                NexSwitch(nexLocked) { nexLocked = it }
            }
            Spacer(Modifier.height(16.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    painterResource(R.drawable.ic_tabler_calendar), null,
                    tint = NexColors.TextSecondary, modifier = Modifier.size(20.dp),
                )
                Spacer(Modifier.size(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(tr("Expiry"), fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold)
                    Text(
                        nexExpiryLabel(),
                        fontSize = 12.sp, color = NexColors.TextSecondary,
                    )
                }
                NexSwitch(nexDurationMin > 0 || nexExpiryMs > 0) { on ->
                    if (on) nexDurationMin = 60L
                    else { nexDurationMin = 0L; nexExpiryMs = 0L }
                }
            }
            if (nexDurationMin > 0 || nexExpiryMs > 0) {
                Spacer(Modifier.height(12.dp))
                val durations = listOf(
                    "15m" to 15L, "30m" to 30L, "1h" to 60L, "3h" to 180L,
                    "6h" to 360L, "12h" to 720L, "1d" to 1440L, "7d" to 10080L,
                    "30d" to 43200L,
                )
                // Segmented bar: presets in one strip, split over two rows.
                durations.chunked(5).forEach { rowItems ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(NexColors.SurfaceVariant)
                            .padding(4.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        rowItems.forEach { (label, mins) ->
                            val selectedSeg = nexDurationMin == mins
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(
                                        if (selectedSeg) NexColors.Accent
                                        else Color.Transparent,
                                    )
                                    .motionClickable {
                                        nexDurationMin = mins
                                        nexExpiryMs = 0L
                                    }
                                    .padding(vertical = 11.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    label, fontSize = 13.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = if (selectedSeg) NexColors.OnAccent
                                    else NexColors.TextSecondary,
                                    maxLines = 1,
                                )
                            }
                        }
                        repeat(5 - rowItems.size) { Spacer(Modifier.weight(1f)) }
                    }
                    Spacer(Modifier.height(8.dp))
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(NexColors.SurfaceVariant)
                        .motionClickable { showDatePicker = true }
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            if (nexExpiryMs > 0) java.text.SimpleDateFormat(
                                "yyyy-MM-dd HH:mm", java.util.Locale.US,
                            ).format(java.util.Date(nexExpiryMs)) else tr("Custom date & time"),
                            fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                        )
                        if (nexExpiryMs > 0) Text(
                            if (nexExpiryMs > System.currentTimeMillis())
                                "in " + remainingLabel(nexExpiryMs)
                            else tr("already passed"),
                            fontSize = 12.sp, fontWeight = FontWeight.Bold,
                            color = if (nexExpiryMs > System.currentTimeMillis())
                                NexColors.Teal else NexColors.Amber,
                        )
                    }
                    Text(tr("Change"), fontSize = 13.sp, color = NexColors.AccentSoft)
                }
            }
            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(modifier = Modifier.weight(1f)) {
                    SecondaryButton(R.drawable.ic_tabler_file_export, tr("Export .nex")) {
                        error = validate()
                        if (error.isBlank())
                            exportNexLauncher.launch("${name.ifBlank { "nextunnel-config" }}.nex")
                    }
                }
                Box(modifier = Modifier.weight(1f)) {
                    SecondaryButton(R.drawable.ic_tabler_link, tr("Copy link")) {
                        error = validate()
                        if (error.isBlank()) {
                            copySensitiveLink(
                                context,
                                app.nextunnel.engine.NexFile.toLink(build(), nexLocked, nexExpiresAt()),
                            )
                        }
                    }
                }
            }
        }

        if (error.isNotBlank()) {
            Spacer(Modifier.height(14.dp))
            Text(error, color = NexColors.Danger, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        }
        Spacer(Modifier.height(16.dp))
        PrimaryButton(R.drawable.ic_tabler_device_floppy, tr("Save config"), Modifier.cardEntrance(4)) {
            error = validate()
            if (error.isBlank()) onSave(build())
        }
        Spacer(Modifier.height(22.dp))
    }
}

@Composable
fun SectionCard(title: String, entranceIndex: Int = 0, content: @Composable () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .cardEntrance(entranceIndex)
            .clip(RoundedCornerShape(24.dp))
            .background(NexColors.Surface)
            .animateContentSize(tween(220, easing = NexMotionEasing))
            .padding(horizontal = 18.dp, vertical = 14.dp),
    ) {
        Text(
            title.uppercase(), fontSize = 11.sp, fontWeight = FontWeight.ExtraBold,
            color = NexColors.AccentSoft,
        )
        Spacer(Modifier.height(6.dp))
        content()
    }
}

@Composable
fun Chip(label: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(animateColorAsState(
                if (selected) NexColors.Accent else NexColors.SurfaceVariant,
                tween(180, easing = NexMotionEasing), label = "chip",
            ).value)
            .motionClickable { onClick() }
            .padding(horizontal = 12.dp, vertical = 11.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold,
            color = if (selected) NexColors.OnAccent else NexColors.TextSecondary,
            maxLines = 1,
        )
    }
}

@Composable
fun DropdownRow(label: String, value: String, options: List<String>, onSelect: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val arrowRotation by animateFloatAsState(if (open) 180f else 0f, tween(180, easing = NexMotionEasing), label = "dropdownArrow")
    Spacer(Modifier.height(12.dp))
    FieldLabel(label)
    Box {
        // Custom field look: a readOnly OutlinedTextField swallows the
        // click, so the dropdown never opened. This row is clickable.
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(NexColors.Background)
                .border(1.dp, NexColors.Border, RoundedCornerShape(14.dp))
                .motionClickable { open = true }
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(value, fontSize = 16.sp, modifier = Modifier.weight(1f))
            Icon(
                painterResource(R.drawable.ic_tabler_chevron_down), null,
                tint = NexColors.TextSecondary,
                modifier = Modifier.graphicsLayer { rotationZ = arrowRotation },
            )
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            options.forEach { option ->
                DropdownMenuItem(
                    text = { Text(option) },
                    onClick = { onSelect(option); open = false },
                )
            }
        }
    }
}
