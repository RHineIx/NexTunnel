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
internal fun parseImportText(text: String): List<TunnelConfig> {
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
    val direct = joined.lines().mapNotNull { line ->
        val l = line.trim()
        if (l.startsWith("nex://")) app.nextunnel.engine.NexFile.fromLink(l)
        else LinkParser.parse(l)
    }
    if (direct.isNotEmpty()) {
        return direct.mapIndexed { i, cfg -> cfg.copy(id = System.currentTimeMillis() + i) }
    }
    // Shared text and .txt files often wrap links in prose (a chat message
    // shared as-is, comment lines around the links): pull the links out.
    val extracted = Regex("""(nex|vless|vmess|trojan|ss|ssh)://\S+""")
        .findAll(joined)
        .map { it.value.trimEnd(')', ']', '}', '>', '"', '\'', ',', ';') }
        .mapNotNull { l ->
            if (l.startsWith("nex://")) app.nextunnel.engine.NexFile.fromLink(l)
            else LinkParser.parse(l)
        }.toList()
    if (extracted.isNotEmpty()) {
        return extracted.mapIndexed { i, cfg -> cfg.copy(id = System.currentTimeMillis() + i) }
    }
    // A base64 subscription blob (the usual .txt config file) decodes to
    // one link per line.
    val compact = trimmed.filterNot { it.isWhitespace() }
    if (compact.length >= 40 && compact.all {
            it.isLetterOrDigit() || it in "+/=_-"
        }
    ) {
        val decoded = runCatching {
            String(
                android.util.Base64.decode(compact, android.util.Base64.DEFAULT),
                Charsets.UTF_8,
            )
        }.recoverCatching {
            String(
                android.util.Base64.decode(compact, android.util.Base64.URL_SAFE),
                Charsets.UTF_8,
            )
        }.getOrNull()
        if (decoded != null && decoded.contains("://")) {
            return parseImportText(decoded)
        }
    }
    return emptyList()
}

internal fun parseImportJson(text: String): List<TunnelConfig>? = runCatching {
    val configs = mutableListOf<TunnelConfig>()
    fun addObject(o: org.json.JSONObject) {
        // Per-object: one rejected config must not sink the whole import.
        runCatching {
            when {
                o.has("outbounds") -> xrayJsonToConfig(o)?.let { configs.add(it) }
                o.has("server") -> configs.add(ConfigStore.fromJson(o, strictSecurity = true))
            }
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
internal fun xrayJsonToConfig(root: org.json.JSONObject): TunnelConfig? {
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
        // Never silently downgrade an unrecognized security value to none
        // (mirrors LinkParser): reject this outbound instead.
        val security = when (stream.optString("security").lowercase()) {
            "", "none" -> Security.NONE
            "tls" -> Security.TLS
            "reality" -> Security.REALITY
            else -> continue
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
                ob.optString("tag").ifBlank { tr("Imported") }
            },
            server = "", port = 443, protocol = protocol, security = security,
            network = stream.optString("network", "tcp").ifBlank { "tcp" },
            sni = tls.optString("serverName").ifBlank { reality.optString("serverName") },
            host = ws.optJSONObject("headers")?.optString(tr("Host"))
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

internal fun readBounded(input: java.io.InputStream, limit: Int = 2_000_000): ByteArray {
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

internal fun decodeQr(bitmap: Bitmap): String? {
    val width = bitmap.width
    val height = bitmap.height
    val pixels = IntArray(width * height)
    bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
    val source = RGBLuminanceSource(width, height, pixels)
    return runCatching {
        MultiFormatReader().decode(BinaryBitmap(HybridBinarizer(source))).text
    }.getOrNull()
}

internal fun encodeQr(text: String): Bitmap? = runCatching {
    val matrix = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 512, 512)
    val bmp = Bitmap.createBitmap(512, 512, Bitmap.Config.RGB_565)
    for (x in 0 until 512) for (y in 0 until 512) {
        bmp.setPixel(x, y, if (matrix[x, y]) android.graphics.Color.BLACK else android.graphics.Color.WHITE)
    }
    bmp
}.getOrNull()

/** Saves the QR as a PNG under Pictures/NexTunnel via MediaStore. */
internal fun saveQrImage(context: android.content.Context, name: String, qr: Bitmap): Boolean =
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


/** Read one opened/shared config file: .nex binary or text/JSON. */
internal fun readImportFile(
    context: android.content.Context,
    uri: android.net.Uri,
): List<TunnelConfig> = runCatching {
    val bytes = context.contentResolver.openInputStream(uri)?.use { readBounded(it) }
        ?: ByteArray(0)
    if (app.nextunnel.engine.NexFile.isNexFile(bytes))
        app.nextunnel.engine.NexFile.importAll(bytes)
    else parseImportText(String(bytes, Charsets.UTF_8))
}.getOrDefault(emptyList())
