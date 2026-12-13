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
    // custom raw xray json (optional)
    val rawJson: String = "",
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
