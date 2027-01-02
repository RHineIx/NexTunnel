package app.nextunnel.service

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import androidx.core.app.NotificationCompat
import app.nextunnel.R
import app.nextunnel.engine.UpdateManager

/**
 * Receives PackageInstaller status for an in-app update install (the APK
 * lives in app-private storage and was hash- and certificate-verified by
 * UpdateManager before the session was committed). Android requires user
 * confirmation: STATUS_PENDING_USER_ACTION carries the confirm intent,
 * which we launch directly and also expose as a tap-to-install
 * notification in case background activity start is blocked.
 */
class UpdateDownloadReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != UpdateManager.ACTION_INSTALL_STATUS) return
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, -1)
        when (status) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                @Suppress("DEPRECATION")
                val confirm = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
                    ?: return
                confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                runCatching { context.startActivity(confirm) }
                notify(
                    context, "Update ready",
                    "Tap to install the new NexTunnel version", confirm,
                )
            }
            PackageInstaller.STATUS_SUCCESS ->
                notify(context, "Update installed", "NexTunnel was updated", null)
            else -> {
                val message = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)
                notify(
                    context, "Update failed",
                    message ?: "The update could not be installed", null,
                )
            }
        }
    }

    private fun notify(context: Context, title: String, text: String, tap: Intent?) {
        val nm = context.getSystemService(NotificationManager::class.java)
        if (android.os.Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(
                NotificationChannel("updates", "Updates", NotificationManager.IMPORTANCE_HIGH),
            )
        }
        val builder = NotificationCompat.Builder(context, "updates")
            .setSmallIcon(R.drawable.ic_tabler_download)
            .setContentTitle(title)
            .setContentText(text)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
        if (tap != null) {
            builder.setContentIntent(
                PendingIntent.getActivity(
                    context, 2002, tap,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                ),
            )
        }
        nm.notify(2002, builder.build())
    }
}
