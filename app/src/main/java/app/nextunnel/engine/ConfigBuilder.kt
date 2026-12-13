package app.nextunnel.engine

import app.nextunnel.model.Protocol
import app.nextunnel.model.Security
import app.nextunnel.model.TunnelConfig
import org.json.JSONArray
import org.json.JSONObject

object ConfigBuilder {

    /** Full Xray JSON with local SOCKS (+HTTP) inbound. */
    fun xrayJson(c: TunnelConfig, socksPort: Int, lanSharing: Boolean, dns1: String = "1.1.1.1", dns2: String = "9.9.9.9"): String {
        if (c.rawJson.isNotBlank()) {
            // Raw JSON must not re-enable sniffing: the legacy Xray 1.8.4
            // QUIC sniffer panics on large packets (killed the engine
            // twice on-device), and no routing here needs domain sniffing.
            return runCatching {
                val raw = JSONObject(c.rawJson)
                val inbounds = raw.optJSONArray("inbounds")
                if (inbounds != null) {
                    for (i in 0 until inbounds.length()) {
                        inbounds.optJSONObject(i)
                            ?.put("sniffing", JSONObject().put("enabled", false))
                    }
                }
                raw.toString(2)
            }.getOrElse { c.rawJson }
        }
        val listen = if (lanSharing) "0.0.0.0" else "127.0.0.1"
        val root = JSONObject()
        root.put("log", JSONObject().put("loglevel", "warning").put("access", "none"))
        root.put(
            "inbounds", JSONArray()
                .put(
                    JSONObject()
                        .put("tag", "socks-in").put("listen", listen).put("port", socksPort)
                        .put("protocol", "socks")
                        .put("settings", JSONObject().put("auth", "noauth").put("udp", true))
                        .put("sniffing", JSONObject().put("enabled", false)),
                )
                .put(
                    JSONObject()
                        .put("tag", "http-in").put("listen", listen).put("port", socksPort + 1)
                        .put("protocol", "http").put("settings", JSONObject()),
                ),
        )
        root.put(
            "outbounds", JSONArray().put(outbound(c))
                .put(JSONObject().put("tag", "direct").put("protocol", "freedom"))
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

            ),
        )
        root.put(
            "policy", JSONObject().put(
                "levels", JSONObject().put(
                    "0", JSONObject()
                        .put("handshake", 4).put("connIdle", 300)
                        .put("uplinkOnly", 1).put("downlinkOnly", 1)
                        .put("bufferSize", 512),
                ),
            ).put("system", JSONObject().put("statsOutboundUplink", false)),
        )
        root.put(
            "dns", JSONObject()
                .put("servers", JSONArray().apply {
                        if (dns1.isNotBlank()) put(dns1)
                        if (dns2.isNotBlank()) put(dns2)
                        if (length() == 0) put("1.1.1.1")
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
            else -> o.put("protocol", "freedom")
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
    fun sshJson(c: TunnelConfig, socksPort: Int, lanSharing: Boolean): String {
        val listen = if (lanSharing) "0.0.0.0" else "127.0.0.1"
        return JSONObject()
            .put("server", c.server).put("port", c.port)
            .put("username", c.username).put("password", c.password)
            .put("privateKey", c.privateKey)
            .put("mode", c.injectMode).put("payload", c.payload)
            .put("sni", c.sni.ifBlank { c.host })
            .put("proxyHost", c.proxyHost).put("proxyPort", c.proxyPort)
            .put("listen", "$listen:$socksPort")
            .put("bufferSize", c.bufferSize).put("injectPort", c.injectPort)
            .toString(2)
    }
}
