package app.nextunnel.service

import android.app.Activity
import android.app.PendingIntent
import android.content.Intent
import android.graphics.drawable.Icon
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import app.nextunnel.MainActivity
import app.nextunnel.R
import app.nextunnel.data.ConfigStore
import app.nextunnel.engine.TunnelState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch

/** Native quick settings toggle. The existing selected config is used by the VPN service. */
class NexTunnelTileService : TileService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var listening: Job? = null

    override fun onStartListening() {
        super.onStartListening()
        listening?.cancel()
        renderTile(
            TunnelState.connected.value,
            TunnelState.connecting.value,
            TunnelState.blocked.value,
        )
        listening = scope.launch {
            combine(
                TunnelState.connected,
                TunnelState.connecting,
                TunnelState.blocked,
            ) { connected, connecting, blocked ->
                Triple(connected, connecting, blocked)
            }.collect { (connected, connecting, blocked) ->
                renderTile(connected, connecting, blocked)
            }
        }
    }

    override fun onStopListening() {
        listening?.cancel()
        listening = null
        super.onStopListening()
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    override fun onClick() {
        super.onClick()
        if (isLocked) unlockAndRun { toggle() } else toggle()
    }

    private fun toggle() {
        // Blocked = kill switch holding the TUN: a tap unblocks by
        // stopping, it must not start a fresh tunnel over the held one.
        // Checked before connecting: during kill-switch reconnect both
        // are true, and the tap must still be able to unblock.
        if (TunnelState.connected.value || TunnelState.blocked.value || TunnelState.connecting.value) {
            runCatching { NexVpnService.stop(this) }
                .onFailure { openConnectActivity(stop = true) }
            return
        }
        // ConfigStore.load decrypts on disk: keep it off the main
        // thread so a tile tap never janks the shade.
        scope.launch(kotlinx.coroutines.Dispatchers.IO) {
            val empty = ConfigStore.load(this@NexTunnelTileService).isEmpty()
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                if (empty || VpnService.prepare(this@NexTunnelTileService) != null) {
                    openConnectActivity()
                } else {
                    runCatching { NexVpnService.start(this@NexTunnelTileService) }
                        .onFailure { openConnectActivity() }
                }
            }
        }
    }

    private fun renderTile(connected: Boolean, connecting: Boolean, blocked: Boolean) {
        val tile = qsTile ?: return
        tile.icon = Icon.createWithResource(
            this,
            if (connected || blocked) R.drawable.ic_nex_tile_active
            else R.drawable.ic_nex_tile_inactive,
        )
        tile.label = getString(R.string.app_name)
        tile.state = when {
            connected || blocked -> Tile.STATE_ACTIVE
            // ACTIVE while connecting so a tap can cancel the attempt.
            connecting -> Tile.STATE_ACTIVE
            else -> Tile.STATE_INACTIVE
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val ar = app.nextunnel.data.Settings.getString(this, "language", "system") == "ar" ||
                (app.nextunnel.data.Settings.getString(this, "language", "system") == "system" &&
                    java.util.Locale.getDefault().language == "ar")
            tile.subtitle = when {
                blocked -> if (ar) "محظور — الحظر عند انقطاع النفق" else "Blocked — kill switch"
                connecting -> if (ar) "جارٍ الاتصال…" else "Connecting…"
                connected -> if (ar) "متصل" else "Connected"
                else -> if (ar) "غير متصل" else "Disconnected"
            }
        }
        tile.updateTile()
    }

    @Suppress("DEPRECATION")
    @android.annotation.SuppressLint("StartActivityAndCollapseDeprecated")
    private fun openConnectActivity(stop: Boolean = false) {
        val intent = Intent(this, TileConnectActivity::class.java)
            .putExtra("stop", stop)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val pending = PendingIntent.getActivity(
                this, if (stop) 1 else 0, intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            startActivityAndCollapse(pending)
        } else {
            startActivityAndCollapse(intent)
        }
    }
}

/** Internal, non-exported bridge for first-run VPN consent and foreground-start restrictions. */
class TileConnectActivity : ComponentActivity() {
    private var requested = false
    private val permission = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK && VpnService.prepare(this) == null) connect()
        else finish()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requested = savedInstanceState?.getBoolean("requested") ?: false
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean("requested", requested)
        super.onSaveInstanceState(outState)
    }

    override fun onPostResume() {
        super.onPostResume()
        if (requested) return
        requested = true
        if (intent.getBooleanExtra("stop", false)) {
            if (TunnelState.connected.value || TunnelState.blocked.value || TunnelState.connecting.value) {
                runCatching { NexVpnService.stop(this) }.onFailure {
                    Toast.makeText(this, "Unable to stop NexTunnel", Toast.LENGTH_SHORT).show()
                }
            }
            finish()
            return
        }
        Thread {
            val empty = ConfigStore.load(this).isEmpty()
            runOnUiThread {
                if (empty) {
                    startActivity(Intent(this, MainActivity::class.java))
                    finish()
                } else if (TunnelState.connected.value || TunnelState.connecting.value ||
                    TunnelState.blocked.value
                ) {
                    finish()
                } else {
                    val consent = VpnService.prepare(this)
                    if (consent != null) permission.launch(consent) else connect()
                }
            }
        }.apply { isDaemon = true; start() }
        return
    }

    private fun connect() {
        if (!TunnelState.connected.value && !TunnelState.connecting.value &&
            !TunnelState.blocked.value
        ) {
            runCatching { NexVpnService.start(this) }.onFailure {
                Toast.makeText(this, "Unable to start NexTunnel", Toast.LENGTH_SHORT).show()
            }
        }
        finish()
    }
}
