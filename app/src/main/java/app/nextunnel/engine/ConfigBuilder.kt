package app.nextunnel.engine

import app.nextunnel.model.Protocol
import app.nextunnel.model.Security
import app.nextunnel.model.TunnelConfig
import org.json.JSONArray
import org.json.JSONObject

object ConfigBuilder {

    /**
     * Full Xray JSON with a local SOCKS inbound. The inbound requires
     * per-session credentials so other apps on the device cannot use
     * the tunnel (or bypass per-app proxy) through the loopback port.
     */
    fun xrayJson(
        c: TunnelConfig, socksPort: Int,
        dns1: String = "1.1.1.1", dns2: String = "9.9.9.9",
        socksUser: String = "", socksPass: String = "",
    ): String {
        val listen = "127.0.0.1"
        val root = JSONObject()
        root.put("log", JSONObject().put("loglevel", "warning").put("access", "none"))
        val socksSettings = JSONObject().put("udp", true)
        if (socksUser.isNotEmpty()) {
            socksSettings.put("auth", "password").put(
                "accounts", JSONArray().put(
                    JSONObject().put("user", socksUser).put("pass", socksPass),
                ),
            )
        } else {
            socksSettings.put("auth", "noauth")
        }
        root.put(
            "inbounds", JSONArray().put(
                JSONObject()
                    .put("tag", "socks-in").put("listen", listen).put("port", socksPort)
                    .put("protocol", "socks")
                    .put("settings", socksSettings)
                    .put("sniffing", JSONObject().put("enabled", false)),
            ),
        )
        root.put(
            "outbounds", JSONArray().put(outbound(c))
                .put(JSONObject().put("tag", "dns-out").put("protocol", "dns"))
                .put(JSONObject().put("tag", "block").put("protocol", "blackhole")),
        )
        // DNS goes through Xray's caching resolver instead of a fresh
        // tunnel connection per query; QUIC (UDP/443) is blocked so apps
        // fall back to TCP, which is far more stable over WebSocket.
        root.put(
            "routing", JSONObject().put("domainStrategy", "AsIs").put(
                "rules", JSONArray()
                    .put(
                        JSONObject().put("type", "field")
                            .put("inboundTag", JSONArray().put("socks-in"))
                            .put("port", 53).put("network", "udp,tcp")
                            .put("outboundTag", "dns-out"),
                    )
                    .put(
                        JSONObject().put("type", "field")
                            .put("inboundTag", JSONArray().put("socks-in"))
                            .put("port", 443).put("network", "udp")
                            .put("outboundTag", "block"),
                    ),
            ),
        )
        root.put(
            "policy", JSONObject().put(
                "levels", JSONObject().put(
                    "0", JSONObject()
                        .put("handshake", 8).put("connIdle", 300)
                        .put("uplinkOnly", 5).put("downlinkOnly", 5)
                        .put("bufferSize", 256),
                ),
            ).put("system", JSONObject().put("statsOutboundUplink", false)),
        )
        root.put(
            "dns", JSONObject()
                .put("servers", JSONArray().apply {
                        // Pin resolver egress to the proxy outbound so DNS
                        // never leaves through the direct connection.
                        fun server(addr: String) = JSONObject()
                            .put("address", addr).put("outboundTag", "proxy")
                        if (dns1.isNotBlank()) put(server(dns1))
                        if (dns2.isNotBlank()) put(server(dns2))
                        if (length() == 0) put(server("1.1.1.1"))
                    })
                .put("queryStrategy", "UseIPv4"),
        )
        return root.toString(2)
    }

    private fun outbound(c: TunnelConfig): JSONObject {
        val o = JSONObject().put("tag", "proxy")
        when (c.protocol) {
            Protocol.VLESS -> {
                o.put("protocol", "vless")
                val user = JSONObject().put("id", c.uuid).put("encryption", c.encryption.ifBlank { "none" })
                if (c.flow.isNotBlank()) user.put("flow", c.flow)
                o.put("settings", JSONObject().put("vnext", JSONArray().put(
                    JSONObject().put("address", c.server).put("port", c.port)
                        .put("users", JSONArray().put(user)),
                )))
            }
            Protocol.VMESS -> {
                o.put("protocol", "vmess")
                val user = JSONObject().put("id", c.uuid).put("alterId", c.alterId)
                    .put("security", c.encryption.ifBlank { "auto" })
                o.put("settings", JSONObject().put("vnext", JSONArray().put(
                    JSONObject().put("address", c.server).put("port", c.port)
                        .put("users", JSONArray().put(user)),
                )))
            }
            Protocol.TROJAN -> {
                o.put("protocol", "trojan")
                o.put("settings", JSONObject().put("servers", JSONArray().put(
                    JSONObject().put("address", c.server).put("port", c.port)
                        .put("password", c.password),
                )))
            }
            Protocol.SHADOWSOCKS -> {
                o.put("protocol", "shadowsocks")
                o.put("settings", JSONObject().put("servers", JSONArray().put(
                    JSONObject().put("address", c.server).put("port", c.port)
                        .put("method", c.method).put("password", c.password).put("uot", true),
                )))
            }
            // Never silently fall through to a direct connection:
            // SSH/DNSTT reaching the Xray builder is a bug, fail loud.
            else -> throw IllegalArgumentException("Protocol ${c.protocol} does not belong in Xray config")
        }
        o.put("streamSettings", streamSettings(c))
        // Mux follows the editor toggle (default off) so it can be
        // A/B tested on-device. Forced-on mux capped throughput at
        // ~60 Mbps vs DarkTunnel 69 on red15 (2026-12-13, hev build);
        // the earlier mux-off site failures were confounded by IPv6
        // TUN + QUIC blackhole, both since removed.
        if (c.muxEnabled && (c.protocol == Protocol.VLESS ||
                c.protocol == Protocol.VMESS || c.protocol == Protocol.TROJAN)
        ) {
            o.put("mux", JSONObject().put("enabled", true).put("concurrency", 4))
        }
        return o
    }

    private fun streamSettings(c: TunnelConfig): JSONObject {
        val s = JSONObject()
        s.put("sockopt", JSONObject().put("tcpNoDelay", true).put("tcpKeepAliveIdle", 30))
        val network = c.network.ifBlank { "tcp" }
        s.put("network", network)
        s.put("security", c.security.label)
        when (c.security) {
            Security.TLS -> s.put("tlsSettings", JSONObject().apply {
                put("serverName", c.sni.ifBlank { c.host.ifBlank { c.server } })
                put("fingerprint", c.fingerprint.ifBlank { "chrome" })
                put("allowInsecure", c.allowInsecure)
                val alpn = c.alpn.split(",").map { it.trim() }.filter { it.isNotEmpty() }
                if (alpn.isNotEmpty()) put("alpn", JSONArray().apply { alpn.forEach { put(it) } })
            })
            Security.REALITY -> s.put("realitySettings", JSONObject().apply {
                put("serverName", c.sni.ifBlank { c.server })
                put("fingerprint", c.fingerprint.ifBlank { "chrome" })
                put("publicKey", c.publicKey)
                put("shortId", c.shortId)
                if (c.spiderX.isNotBlank()) put("spiderX", c.spiderX)
            })
            Security.NONE -> Unit
        }
        when (network) {
            "ws" -> s.put("wsSettings", JSONObject().apply {
                put("path", c.path.ifBlank { "/" })
                if (c.host.isNotBlank()) put("headers", JSONObject().put("Host", c.host))
            })
            "grpc" -> s.put("grpcSettings", JSONObject().apply {
                put("serviceName", c.serviceName)
                put("multiMode", true)
            })
            "xhttp" -> s.put("xhttpSettings", JSONObject().apply {
                put("path", c.path.ifBlank { "/" })
                if (c.host.isNotBlank()) put("host", c.host)
                put("mode", "auto")
            })
            "httpupgrade" -> s.put("httpupgradeSettings", JSONObject().apply {
                put("path", c.path.ifBlank { "/" })
                if (c.host.isNotBlank()) put("host", c.host)
            })
            "tcp" -> if (c.headerType == "http") s.put("tcpSettings", JSONObject().apply {
                put("header", JSONObject().apply {
                    put("type", "http")
                    put("request", JSONObject().apply {
                        put("version", "1.1")
                        put("method", "GET")
                        put("path", JSONArray().put(c.path.ifBlank { "/" }))
                        put("headers", JSONObject().apply {
                            if (c.host.isNotBlank()) put("Host", JSONArray().put(c.host))
                            put("User-Agent", JSONArray().put("Mozilla/5.0"))
                            put("Accept-Encoding", JSONArray().put("gzip, deflate"))
                            put("Connection", JSONArray().put("keep-alive"))
                            put("Pragma", "no-cache")
                        })
                    })
                })
            })
        }
        return s
    }

    /** JSON for the SSH engine binary. */
    fun sshJson(
        c: TunnelConfig, socksPort: Int,
        socksUser: String = "", socksPass: String = "",
        knownHostsFile: String = "",
    ): String {
        val listen = "127.0.0.1"
        return JSONObject()
            .put("server", c.server).put("port", c.port)
            .put("username", c.username).put("password", c.password)
            .put("privateKey", c.privateKey)
            .put("mode", c.injectMode).put("payload", c.payload)
            .put("sni", c.sni.ifBlank { c.host })
            .put("proxyHost", c.proxyHost).put("proxyPort", c.proxyPort)
            .put("listen", "$listen:$socksPort")
            .put("socksUser", socksUser).put("socksPass", socksPass)
            .put("knownHostsFile", knownHostsFile)
            // Pinned host key only when the fingerprint field actually
            // holds one (it normally carries a TLS fingerprint name).
            .put("hostKeyFingerprint", c.fingerprint.takeIf { it.startsWith("SHA256:") } ?: "")
            .put("bufferSize", c.bufferSize.coerceIn(4096, 65536))
            .put("injectPort", c.injectPort)
            .toString(2)
    }
}
