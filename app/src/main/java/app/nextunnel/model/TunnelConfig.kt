package app.nextunnel.model

enum class Protocol(val label: String) {
    VLESS("VLESS"),
    VMESS("VMess"),
    TROJAN("Trojan"),
    SHADOWSOCKS("Shadowsocks"),
    SSH("SSH"),
    SSH_DNSTT("SSH + DNSTT"),
}

enum class Security(val label: String, val legacyCore: Boolean) {
    NONE("none", legacyCore = true),
    TLS("tls", legacyCore = false),
    REALITY("reality", legacyCore = false),
}

data class TunnelConfig(
    val id: Long,
    val name: String,
    val server: String,
    val port: Int,
    val protocol: Protocol,
    val security: Security,
    val detail: String = "",
    val pingMs: Int = 0,
    // credentials
    val uuid: String = "",
    val password: String = "",
    val username: String = "",
    val privateKey: String = "",
    // transport
    val network: String = "tcp", // tcp | ws | grpc | xhttp
    val sni: String = "",
    val host: String = "",
    val path: String = "",
    val serviceName: String = "",
    val flow: String = "",
    val fingerprint: String = "chrome",
    val publicKey: String = "",
    val shortId: String = "",
    val spiderX: String = "",
    val alterId: Int = 0,
    val method: String = "aes-256-gcm", // shadowsocks
    val encryption: String = "none", // vless/vmess
    // ssh inject
    val injectMode: String = "direct", // direct | payload | sni | payload_sni
    val payload: String = "",
    val proxyHost: String = "",
    val proxyPort: Int = 0,
    // dnstt
    val dnsttDomain: String = "",
    val dnsttPubKey: String = "",
    val dnsServer: String = "8.8.8.8:53",
    val allowInsecure: Boolean = false,
    val alpn: String = "h2,http/1.1",
    val headerType: String = "none", // tcp header camouflage: none | http
    val muxEnabled: Boolean = false,
    val bufferSize: Int = 32768, // ssh copy buffer
    val injectPort: Int = 0, // ssh: dial this port for injection instead of ssh port
    // .nex file protection
    val locked: Boolean = false,
    val expiresAt: Long = 0L, // epoch ms, 0 = never
) {
    val expired: Boolean get() = expiresAt > 0 && System.currentTimeMillis() > expiresAt
    val endpoint: String get() = "$server:$port"
    val coreLabel: String
        get() = when (protocol) {
            Protocol.SSH, Protocol.SSH_DNSTT -> "SSH core"
            else -> if (security.legacyCore) "Legacy core" else "Modern core"
        }
    val engineLib: String
        get() = when (protocol) {
            Protocol.SSH, Protocol.SSH_DNSTT -> "libnexssh.so"
            else -> if (security.legacyCore) "libnexlegacy.so" else "libnexmodern.so"
        }
}

/** Semantic validation shared by every import path. Returns an error
 *  message, or null when the config is safe for the engines to consume. */
object ConfigValidation {
    val networks = setOf("tcp", "ws", "grpc", "xhttp", "httpupgrade")
    val flows = setOf("", "xtls-rprx-vision", "xtls-rprx-vision-udp443")
    val fingerprints = setOf(
        "chrome", "firefox", "safari", "ios", "android", "edge", "360", "qq",
        "random", "randomized",
    )
    val headerTypes = setOf("none", "http")
    val vmessEncryption = setOf("auto", "aes-128-gcm", "chacha20-poly1305", "none", "zero")
    val shadowsocksMethods = setOf(
        "aes-256-gcm", "aes-128-gcm", "chacha20-poly1305", "xchacha20-poly1305",
        "2022-blake3-aes-256-gcm", "2022-blake3-aes-128-gcm",
        "2022-blake3-chacha20-poly1305", "none",
    )
    val injectModes = setOf("direct", "payload", "sni", "payload_sni")

    fun normalizeNetwork(raw: String): String? = when (raw.trim().lowercase()) {
        "tcp", "raw" -> "tcp"
        "ws", "websocket" -> "ws"
        "grpc", "gun" -> "grpc"
        "xhttp", "splithttp" -> "xhttp"
        "httpupgrade" -> "httpupgrade"
        else -> null
    }

    fun error(c: TunnelConfig): String? {
        if (c.server.isBlank() || c.server.any { it.isWhitespace() || it.isISOControl() }) {
            return "Invalid server"
        }
        if (c.port !in 1..65535) return "Invalid port"
        if (c.name.length > 256 || c.server.length > 512) return "Config field too long"
        if (listOf(c.uuid, c.password, c.username, c.sni, c.host, c.path, c.serviceName)
                .any { it.length > 4096 }
        ) return "Config field too long"
        if (c.privateKey.length > 65_536 || c.payload.length > 65_536) {
            return "Config field too long"
        }
        if (c.alterId !in 0..65535) return "Invalid alterId"
        if (c.proxyPort != 0 && c.proxyPort !in 1..65535) return "Invalid proxy port"
        if (c.injectPort != 0 && c.injectPort !in 1..65535) return "Invalid inject port"
        if (c.bufferSize !in 4096..262_144) return "Invalid buffer size"
        if (c.expiresAt < 0) return "Invalid expiry"
        if (c.allowInsecure && c.security != Security.TLS) {
            return "allowInsecure is only valid with TLS"
        }
        if (c.protocol == Protocol.SSH || c.protocol == Protocol.SSH_DNSTT) {
            if (c.injectMode !in injectModes) return "Invalid inject mode"
            return null
        }
        if (c.network !in networks) return "Unsupported network: ${c.network}"
        if (c.flow !in flows) return "Unsupported flow: ${c.flow}"
        if (c.headerType !in headerTypes) return "Unsupported header type: ${c.headerType}"
        if (c.headerType == "http" && c.network != "tcp") {
            return "HTTP header camouflage requires tcp"
        }
        if (c.security != Security.NONE && c.fingerprint !in fingerprints) {
            return "Unsupported fingerprint: ${c.fingerprint}"
        }
        // The legacy core has no xhttp/httpupgrade/http-header transports;
        // accepting them would only fail after the TUN is already up.
        if (c.security == Security.NONE &&
            (c.network == "xhttp" || c.network == "httpupgrade" || c.headerType == "http")
        ) return "Transport requires TLS/Reality (modern core)"
        when (c.protocol) {
            Protocol.VLESS -> {
                if (c.encryption != "none" &&
                    !c.encryption.startsWith("mlkem768x25519plus", ignoreCase = true)
                ) return "Unsupported VLESS encryption: ${c.encryption}"
            }
            Protocol.VMESS -> {
                if (c.encryption !in vmessEncryption) {
                    return "Unsupported VMess encryption: ${c.encryption}"
                }
                if (c.security == Security.REALITY) return "VMess does not support Reality"
            }
            Protocol.SHADOWSOCKS -> {
                if (c.method !in shadowsocksMethods) {
                    return "Unsupported Shadowsocks method: ${c.method}"
                }
            }
            else -> Unit
        }
        if (c.security == Security.REALITY) {
            val key = c.publicKey.trim()
            val decoded = runCatching {
                android.util.Base64.decode(
                    key + "=".repeat((4 - key.length % 4) % 4),
                    android.util.Base64.URL_SAFE or android.util.Base64.NO_WRAP,
                )
            }.getOrNull()
            if (decoded == null || decoded.size != 32) {
                return "Reality requires a valid public key"
            }
            if (c.shortId.isNotEmpty() &&
                (c.shortId.length > 16 || c.shortId.length % 2 != 0 ||
                    c.shortId.any { it !in '0'..'9' && it !in 'a'..'f' && it !in 'A'..'F' })
            ) return "Invalid Reality short ID"
            if (c.spiderX.isNotEmpty() && !c.spiderX.startsWith("/")) {
                return "Invalid Reality spiderX"
            }
        }
        return null
    }
}
