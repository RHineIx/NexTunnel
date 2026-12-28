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
    private val importText = mutableStateOf<String?>(null)
    private val importUris = mutableStateOf<List<Uri>>(emptyList())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        app.nextunnel.engine.NexFile.init(this)
        // Only a fresh launch carries a new import: on recreation (rotation,
        // theme change) the same intent is still attached, and handling it
        // again would re-show the import dialog the user already answered.
        if (savedInstanceState == null) handleImport(intent)
        enableEdgeToEdge()
        app.nextunnel.ui.I18n.load(this)
        setContent {
            val direction = if (app.nextunnel.ui.I18n.isArabic) {
                androidx.compose.ui.unit.LayoutDirection.Rtl
            } else {
                androidx.compose.ui.unit.LayoutDirection.Ltr
            }
            androidx.compose.runtime.CompositionLocalProvider(
                androidx.compose.ui.platform.LocalLayoutDirection provides direction,
            ) {
            SplashGate {
                NexTunnelApp(importUri.value, importText.value, importUris.value) {
                    importUri.value = null
                    importText.value = null
                    importUris.value = emptyList()
                }
            }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleImport(intent)
    }

    private fun handleImport(intent: Intent?) {
        intent ?: return
        when (intent.action) {
            Intent.ACTION_VIEW -> importUri.value = intent.data
            Intent.ACTION_SEND -> {
                @Suppress("DEPRECATION")
                val stream = intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)
                if (stream != null) importUris.value = listOf(stream)
                // A share can carry both a file and text (e.g. a caption
                // holding another link); take both, dedupe happens later.
                importText.value = intent.getStringExtra(Intent.EXTRA_TEXT)
            }
            Intent.ACTION_SEND_MULTIPLE -> {
                @Suppress("DEPRECATION")
                val streams = intent.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM)
                importUris.value = streams?.toList() ?: emptyList()
            }
        }
    }
}
