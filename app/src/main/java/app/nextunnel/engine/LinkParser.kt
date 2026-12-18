package app.nextunnel.engine

import android.net.Uri
import android.util.Base64
import app.nextunnel.model.Protocol
import app.nextunnel.model.Security
import app.nextunnel.model.TunnelConfig
import org.json.JSONObject

object LinkParser {

    fun parse(link: String): TunnelConfig? {
        val s = link.trim()
        return try {
            when {
                s.startsWith("vless://") -> parseVlessTrojan(s, Protocol.VLESS)
                s.startsWith("trojan://") -> parseVlessTrojan(s, Protocol.TROJAN)
                s.startsWith("vmess://") -> parseVmess(s)
                s.startsWith("ss://") -> parseShadowsocks(s)
                s.startsWith("ssh://") -> parseSsh(s)
                else -> null
            }
        } catch (e: Exception) {
            null
        }
    }

    private fun q(uri: Uri, key: String) = uri.getQueryParameter(key) ?: ""

    private val uuidRegex = Regex(
        "^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$",
    )

    private fun validHostPort(host: String?, port: Int): Boolean =
        !host.isNullOrBlank() && port in 1..65535

    /** Base64 that may be URL-safe and/or missing padding. */
    private fun decodeBase64(data: String): String {
        val padded = data.trim().let {
            it + "=".repeat((4 - it.length % 4) % 4)
        }
        return try {
            String(Base64.decode(padded, Base64.DEFAULT), Charsets.UTF_8)
        } catch (e: Exception) {
            String(Base64.decode(padded, Base64.URL_SAFE), Charsets.UTF_8)
        }
    }

    private fun parseVlessTrojan(s: String, proto: Protocol): TunnelConfig? {
        val uri = Uri.parse(s)
        // Never silently downgrade an unrecognized security value to none.
        val security = when (q(uri, "security").lowercase()) {
            "", "none" -> Security.NONE
            "tls" -> Security.TLS
            "reality" -> Security.REALITY
            else -> return null
        }
        val port = if (uri.port > 0) uri.port else 443
        if (!validHostPort(uri.host, port)) return null
        // Uri.userInfo/fragment/query values are already percent-decoded;
        // decoding again would corrupt '+' and '%25' in credentials/names.
        val userInfo = uri.userInfo ?: ""
        if (proto == Protocol.VLESS && !uuidRegex.matches(userInfo)) return null
        if (proto == Protocol.TROJAN && userInfo.isBlank()) return null
        val name = uri.fragment?.ifBlank { null } ?: "${proto.label} ${uri.host}"
        return TunnelConfig(
            id = System.currentTimeMillis(),
            name = name,
            server = uri.host ?: "",
            port = port,
            protocol = proto,
            security = security,
            detail = "${q(uri, "type").ifBlank { "tcp" }} · ${security.label}",
            uuid = if (proto == Protocol.VLESS) userInfo else "",
            password = if (proto == Protocol.TROJAN) userInfo else "",
            network = q(uri, "type").ifBlank { "tcp" },
            sni = q(uri, "sni"),
            host = q(uri, "host"),
            path = q(uri, "path"),
            serviceName = q(uri, "serviceName"),
            flow = q(uri, "flow"),
            fingerprint = q(uri, "fp").ifBlank { "chrome" },
            publicKey = q(uri, "pbk"),
            shortId = q(uri, "sid"),
            spiderX = q(uri, "spx"),
            encryption = q(uri, "encryption").ifBlank { "none" },
            allowInsecure = q(uri, "allowInsecure") == "1" || q(uri, "allowInsecure") == "true",
            alpn = q(uri, "alpn").ifBlank { "h2,http/1.1" },
            headerType = q(uri, "headerType").ifBlank { "none" },
        )
    }

    private fun parseVmess(s: String): TunnelConfig? {
        val b64 = s.removePrefix("vmess://").trim()
        val o = JSONObject(decodeBase64(b64))
        val tls = o.optString("tls").lowercase()
        val security = when (tls) {
            "", "none" -> Security.NONE
            "tls" -> Security.TLS
            else -> return null
        }
        val portRaw = o.optString("port")
        val port = if (portRaw.isBlank()) 443 else portRaw.toIntOrNull() ?: return null
        if (!validHostPort(o.optString("add"), port)) return null
        if (!uuidRegex.matches(o.optString("id"))) return null
        return TunnelConfig(
            id = System.currentTimeMillis(),
            name = o.optString("ps").ifBlank { "VMess ${o.optString("add")}" },
            server = o.optString("add"),
            port = port,
            protocol = Protocol.VMESS,
            security = security,
            detail = "${o.optString("net", "tcp")} · ${if (tls == "tls") "tls" else "none"}",
            uuid = o.optString("id"),
            alterId = o.optString("aid", "0").toIntOrNull() ?: 0,
            encryption = o.optString("scy", "auto"),
            network = o.optString("net", "tcp"),
            host = o.optString("host"),
            path = o.optString("path"),
            sni = o.optString("sni"),
        )
    }

    private fun parseShadowsocks(s: String): TunnelConfig? {
        val uri = Uri.parse(s)
        // Plugins (obfs etc.) are not supported by the engine config we
        // build; reject instead of silently connecting without the plugin.
        if (uri.getQueryParameter("plugin") != null) return null
        val name = uri.fragment?.ifBlank { null }
        val userInfo = uri.userInfo ?: ""
        if (userInfo.isEmpty()) {
            // Legacy format: ss://base64(method:password@host:port)#name
            val blob = s.removePrefix("ss://")
                .substringBefore("#").substringBefore("?").trim()
            if (blob.isEmpty() || blob.contains("@")) return null
            val decoded = decodeBase64(blob)
            val at = decoded.lastIndexOf('@')
            if (at <= 0) return null
            val creds = decoded.substring(0, at)
            val hostPort = decoded.substring(at + 1)
            val method = creds.substringBefore(":")
            val password = creds.substringAfter(":", "")
            val (host, port) = splitHostPort(hostPort) ?: return null
            if (method.isBlank() || password.isBlank()) return null
            if (!validHostPort(host, port)) return null
            return TunnelConfig(
                id = System.currentTimeMillis(),
                name = name ?: "Shadowsocks $host",
                server = host,
                port = port,
                protocol = Protocol.SHADOWSOCKS,
                security = Security.NONE,
                detail = method,
                password = password,
                method = method,
            )
        }
        // SIP002: userinfo is base64(method:password), or plain
        // method:password (already percent-decoded by Uri).
        val decoded = try {
            decodeBase64(userInfo)
        } catch (e: Exception) {
            userInfo
        }
        val creds = if (decoded.contains(":")) decoded else userInfo
        val method = creds.substringBefore(":")
        val password = creds.substringAfter(":", "")
        val port = if (uri.port > 0) uri.port else 8388
        if (method.isBlank() || password.isBlank()) return null
        if (!validHostPort(uri.host, port)) return null
        return TunnelConfig(
            id = System.currentTimeMillis(),
            name = name ?: "Shadowsocks ${uri.host}",
            server = uri.host ?: "",
            port = port,
            protocol = Protocol.SHADOWSOCKS,
            security = Security.NONE,
            detail = method,
            password = password,
            method = method,
        )
    }

    /** "host:port" or "[ipv6]:port" -> pair, null if malformed. */
    private fun splitHostPort(hostPort: String): Pair<String, Int>? {
        val host: String
        val portStr: String
        if (hostPort.startsWith("[")) {
            val close = hostPort.indexOf(']')
            if (close < 0 || hostPort.getOrNull(close + 1) != ':') return null
            host = hostPort.substring(1, close)
            portStr = hostPort.substring(close + 2)
        } else {
            val colon = hostPort.lastIndexOf(':')
            if (colon <= 0) return null
            host = hostPort.substring(0, colon)
            portStr = hostPort.substring(colon + 1)
        }
        val port = portStr.toIntOrNull() ?: return null
        return host to port
    }

    private fun parseSsh(s: String): TunnelConfig? {
        val uri = Uri.parse(s)
        // userInfo/fragment are already percent-decoded by Uri.
        val userInfo = uri.userInfo ?: ""
        val username = userInfo.substringBefore(":")
        val port = if (uri.port > 0) uri.port else 22
        if (username.isBlank()) return null
        if (!validHostPort(uri.host, port)) return null
        return TunnelConfig(
            id = System.currentTimeMillis(),
            name = uri.fragment?.ifBlank { null } ?: "SSH ${uri.host}",
            server = uri.host ?: "",
            port = port,
            protocol = Protocol.SSH,
            security = Security.NONE,
            detail = "SSH",
            username = username,
            // Password may be empty for key-based configs edited later.
            password = userInfo.substringAfter(":", ""),
        )
    }

    /** Build a shareable link for a config (vless/vmess/trojan/ss/ssh). */
    fun toLink(c: TunnelConfig): String {
        fun enc(v: String) = java.net.URLEncoder.encode(v, "UTF-8").replace("+", "%20")
        return when (c.protocol) {
            Protocol.VLESS, Protocol.TROJAN -> {
                val user = if (c.protocol == Protocol.VLESS) c.uuid else enc(c.password)
                val scheme = if (c.protocol == Protocol.VLESS) "vless" else "trojan"
                val params = linkedMapOf<String, String>()
                params["type"] = c.network
                params["security"] = c.security.label
                if (c.protocol == Protocol.VLESS) params["encryption"] = c.encryption.ifBlank { "none" }
                if (c.flow.isNotBlank()) params["flow"] = c.flow
                if (c.sni.isNotBlank()) params["sni"] = c.sni
                if (c.host.isNotBlank()) params["host"] = c.host
                if (c.path.isNotBlank()) params["path"] = c.path
                if (c.serviceName.isNotBlank()) params["serviceName"] = c.serviceName
                if (c.headerType != "none") params["headerType"] = c.headerType
                if (c.security != Security.NONE) {
                    params["fp"] = c.fingerprint.ifBlank { "chrome" }
                    if (c.alpn.isNotBlank()) params["alpn"] = c.alpn
                    if (c.allowInsecure) params["allowInsecure"] = "1"
                }
                if (c.security == Security.REALITY) {
                    params["pbk"] = c.publicKey; params["sid"] = c.shortId
                    if (c.spiderX.isNotBlank()) params["spx"] = c.spiderX
                }
                val qs = params.entries.joinToString("&") { "${it.key}=${enc(it.value)}" }
                "$scheme://$user@${c.server}:${c.port}?$qs#${enc(c.name)}"
            }
            Protocol.VMESS -> {
                val o = JSONObject()
                    .put("v", "2").put("ps", c.name).put("add", c.server).put("port", c.port.toString())
                    .put("id", c.uuid).put("aid", c.alterId.toString()).put("scy", c.encryption.ifBlank { "auto" })
                    .put("net", c.network).put("type", c.headerType).put("host", c.host).put("path", c.path)
                    .put("tls", if (c.security == Security.TLS) "tls" else "")
                    .put("sni", c.sni).put("alpn", c.alpn).put("fp", c.fingerprint)
                "vmess://" + Base64.encodeToString(o.toString().toByteArray(), Base64.NO_WRAP)
            }
            Protocol.SHADOWSOCKS -> {
                val user = Base64.encodeToString("${c.method}:${c.password}".toByteArray(),
                    Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
                "ss://$user@${c.server}:${c.port}#${enc(c.name)}"
            }
            else -> "ssh://${enc(c.username)}:${enc(c.password)}@${c.server}:${c.port}#${enc(c.name)}"
        }
    }
}
