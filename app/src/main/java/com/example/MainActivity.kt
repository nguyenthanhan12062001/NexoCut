package com.example

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.StrictMode
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.mutableStateOf
import com.nexo.tool.app.NexoToolApp

class MainActivity : ComponentActivity() {

    private val incomingVideoUri = mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (BuildConfig.DEBUG) {
            StrictMode.setThreadPolicy(
                StrictMode.ThreadPolicy.Builder()
                    .detectDiskReads()
                    .detectDiskWrites()
                    .detectNetwork()
                    .penaltyLog()
                    .build()
            )
        }
        incomingVideoUri.value = extractSharedVideoUri(intent)
        enableHighRefreshRateDisplay()
        enableEdgeToEdge()
        setContent {
            NexoToolApp(
                incomingVideoUri = incomingVideoUri.value,
                onIncomingVideoHandled = { incomingVideoUri.value = null }
            )
        }
    }

    private fun enableHighRefreshRateDisplay() {
        val activeDisplay = display ?: return
        val current = activeDisplay.mode
        val bestMode = activeDisplay.supportedModes
            .filter { it.physicalWidth == current.physicalWidth && it.physicalHeight == current.physicalHeight }
            .maxByOrNull { it.refreshRate }
            ?: return
        if (bestMode.modeId != current.modeId) {
            window.attributes = window.attributes.apply {
                preferredDisplayModeId = bestMode.modeId
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        extractSharedVideoUri(intent)?.let { uri ->
            incomingVideoUri.value = uri
        }
    }

    private fun extractSharedVideoUri(intent: Intent?): String? {
        if (intent?.action != Intent.ACTION_SEND) return null
        val mime = intent.type.orEmpty()
        if (!mime.startsWith("video/") && mime.isNotEmpty()) return null
        val uri: Uri? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(Intent.EXTRA_STREAM)
        }
        return uri?.toString()
    }
}
