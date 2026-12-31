package app.nextunnel.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.VpnService
import app.nextunnel.data.Settings
import app.nextunnel.engine.TunnelState

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        if (!Settings.getBool(context, "startOnBoot", false)) return
        // Credential-encrypted storage / FGS-from-boot restrictions can
        // refuse the first attempt (device still locked); retry a few
        // times with backoff instead of silently never starting.
        val pending = goAsync()
        Thread {
            try {
                for (delayMs in longArrayOf(0, 5_000, 15_000, 30_000)) {
                    if (delayMs > 0) Thread.sleep(delayMs)
                    if (TunnelState.connected.value || TunnelState.connecting.value ||
                        TunnelState.blocked.value
                    ) return@Thread
                    if (VpnService.prepare(context) == null &&
                        runCatching { NexVpnService.start(context) }.isSuccess
                    ) return@Thread
                }
            } catch (e: InterruptedException) {
                // Process going away; nothing to retry.
            } finally {
                pending.finish()
            }
        }.apply { isDaemon = true; start() }
    }
}
