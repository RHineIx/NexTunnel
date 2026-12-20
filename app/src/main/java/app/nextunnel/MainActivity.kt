package app.nextunnel

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.mutableStateOf
import app.nextunnel.ui.NexTunnelApp
import app.nextunnel.ui.SplashGate

class MainActivity : ComponentActivity() {
    private val importUri = mutableStateOf<Uri?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        app.nextunnel.engine.NexFile.init(this)
        importUri.value = intent?.data
        enableEdgeToEdge()
        setContent {
            SplashGate {
                NexTunnelApp(importUri.value) { importUri.value = null }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        importUri.value = intent.data
    }
}
