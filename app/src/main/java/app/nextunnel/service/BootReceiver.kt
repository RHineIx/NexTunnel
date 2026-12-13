package app.nextunnel.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.VpnService
import app.nextunnel.data.Settings

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        if (!Settings.getBool(context, "startOnBoot", false)) return
        // Only auto-start if VPN permission was already granted.
        if (VpnService.prepare(context) == null) {
            NexVpnService.start(context)
        }
    }
}
