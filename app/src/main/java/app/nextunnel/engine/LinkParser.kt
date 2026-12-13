package app.nextunnel.engine

import android.net.Uri
import android.util.Base64
import app.nextunnel.model.Protocol
import app.nextunnel.model.Security
import app.nextunnel.model.TunnelConfig
import org.json.JSONObject
import java.net.URLDecoder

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

    private fun parseVlessTrojan(s: String, proto: Protocol): TunnelConfig {
        val uri = Uri.parse(s)
        val security = when (q(uri, "security").lowercase()) {
            "tls" -> Security.TLS
            "reality" -> Security.REALITY
            else -> Security.NONE
        }
        val name = uri.fragment?.let { URLDecoder.decode(it, "UTF-8") }
            ?: "${proto.label} ${uri.host}"
        return TunnelConfig(
            id = System.currentTimeMillis(),
            name = name,
            server = uri.host ?: "",
            port = if (uri.port > 0) uri.port else 443,
            protocol = proto,
            security = security,
            detail = "${q(uri, "type").ifBlank { "tcp" }} · ${security.label}",
            uuid = if (proto == Protocol.VLESS) (uri.userInfo ?: "") else "",
            password = if (proto == Protocol.TROJAN) URLDecoder.decode(uri.userInfo ?: "", "UTF-8") else "",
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

    private fun parseVmess(s: String): TunnelConfig {
        val b64 = s.removePrefix("vmess://").trim()
        val json = String(Base64.decode(b64, Base64.DEFAULT), Charsets.UTF_8)
        val o = JSONObject(json)
        val tls = o.optString("tls")
        return TunnelConfig(
            id = System.currentTimeMillis(),
            name = o.optString("ps", "VMess ${o.optString("add")}"),
            server = o.optString("add"),
            port = o.optString("port", "443").toIntOrNull() ?: 443,
            protocol = Protocol.VMESS,
            security = if (tls == "tls") Security.TLS else Security.NONE,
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

    private fun parseShadowsocks(s: String): TunnelConfig {
        val uri = Uri.parse(s)
        var method = ""
        var password = ""
        val userInfo = uri.userInfo ?: ""
        val decoded = try {
            String(Base64.decode(userInfo, Base64.URL_SAFE or Base64.NO_PADDING), Charsets.UTF_8)
        } catch (e: Exception) {
            URLDecoder.decode(userInfo, "UTF-8")
        }
        if (decoded.contains(":")) {
            method = decoded.substringBefore(":")
            password = decoded.substringAfter(":")
        }
        return TunnelConfig(
            id = System.currentTimeMillis(),
            name = uri.fragment?.let { URLDecoder.decode(it, "UTF-8") } ?: "Shadowsocks ${uri.host}",
            server = uri.host ?: "",
            port = if (uri.port > 0) uri.port else 8388,
            protocol = Protocol.SHADOWSOCKS,
            security = Security.NONE,
            detail = method,
            password = password,
            method = method.ifBlank { "aes-256-gcm" },
        )
    }

    private fun parseSsh(s: String): TunnelConfig {
        val uri = Uri.parse(s)
        val userInfo = uri.userInfo ?: ""
        return TunnelConfig(
            id = System.currentTimeMillis(),
            name = uri.fragment?.let { URLDecoder.decode(it, "UTF-8") } ?: "SSH ${uri.host}",
            server = uri.host ?: "",
            port = if (uri.port > 0) uri.port else 22,
            protocol = Protocol.SSH,
            security = Security.NONE,
            detail = "SSH",
            username = URLDecoder.decode(userInfo.substringBefore(":"), "UTF-8"),
            password = URLDecoder.decode(userInfo.substringAfter(":", ""), "UTF-8"),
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
