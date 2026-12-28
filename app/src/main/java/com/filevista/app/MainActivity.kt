package com.filevista.app

import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.core.content.IntentCompat
import com.filevista.app.ui.navigation.FileVistaNavHost
import com.filevista.app.ui.theme.FileVistaTheme

class MainActivity : ComponentActivity() {
    private var incomingViewUri by mutableStateOf<Uri?>(null)
    private var incomingViewRequestId by mutableLongStateOf(0L)
    private var incomingShareError by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT)
        )
        super.onCreate(savedInstanceState)
        if (savedInstanceState != null) {
            incomingViewUri = savedInstanceState.getString(STATE_VIEW_URI)?.let(Uri::parse)
            incomingViewRequestId = savedInstanceState.getLong(STATE_VIEW_REQUEST_ID, 0L)
            incomingShareError = savedInstanceState.getString(STATE_SHARE_ERROR)
        } else {
            applyIncomingIntent(intent, incrementExisting = false)
        }

        setContent {
            FileVistaTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    FileVistaNavHost(
                        initialViewUri = incomingViewUri,
                        incomingViewRequestId = incomingViewRequestId,
                        incomingErrorMessage = incomingShareError
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        applyIncomingIntent(intent, incrementExisting = true)
    }

    private fun applyIncomingIntent(intent: Intent?, incrementExisting: Boolean) {
        if (intent == null) return
        val extractedUri = extractIncomingDocumentUri(intent)
        if (extractedUri != null) {
            if (!extractedUri.scheme.equals("content", ignoreCase = true)) {
                incomingViewUri = null
                incomingShareError = SHARE_PERMISSION_DENIED_MESSAGE
                incomingViewRequestId = if (incrementExisting) incomingViewRequestId + 1L else 1L
                return
            }
            incomingViewUri = extractedUri
            incomingShareError = null
            incomingViewRequestId = if (incrementExisting) incomingViewRequestId + 1L else 1L
        } else if (intent.action == Intent.ACTION_SEND) {
            incomingViewUri = null
            incomingShareError = SHARE_UNAVAILABLE_MESSAGE
            incomingViewRequestId = if (incrementExisting) incomingViewRequestId + 1L else 1L
        }
    }

    private fun extractIncomingDocumentUri(intent: Intent): Uri? {
        return when (intent.action) {
            Intent.ACTION_VIEW -> {
                resolveIncomingViewUriString(
                    action = intent.action,
                    dataString = intent.dataString,
                    scheme = intent.data?.scheme,
                    isInitialLaunch = true
                )?.let(Uri::parse)
            }
            Intent.ACTION_SEND -> {
                val streamUri = IntentCompat.getParcelableExtra(
                    intent,
                    Intent.EXTRA_STREAM,
                    Uri::class.java
                )
                streamUri ?: extractFirstClipDataUri(intent)
            }
            else -> null
        }
    }

    private fun extractFirstClipDataUri(intent: Intent): Uri? {
        val clipData = intent.clipData ?: return null
        for (i in 0 until clipData.itemCount) {
            val uri = clipData.getItemAt(i)?.uri
            if (uri != null) return uri
        }
        return null
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(STATE_VIEW_URI, incomingViewUri?.toString())
        outState.putLong(STATE_VIEW_REQUEST_ID, incomingViewRequestId)
        outState.putString(STATE_SHARE_ERROR, incomingShareError)
    }

    private companion object {
        const val STATE_VIEW_URI = "incoming_view_uri"
        const val STATE_VIEW_REQUEST_ID = "incoming_view_request_id"
        const val STATE_SHARE_ERROR = "incoming_share_error"
        const val SHARE_PERMISSION_DENIED_MESSAGE =
            "Unable to open this file because the source app did not grant content access."
        const val SHARE_UNAVAILABLE_MESSAGE =
            "No readable file was provided by the source app. Try sharing the file again."
    }
}

/**
 * Extracts the content URI string for an incoming ACTION_VIEW launch so configuration changes
 * do not re-process the same incoming intent.
 */
internal fun resolveIncomingViewUriString(
    action: String?,
    dataString: String?,
    scheme: String?,
    isInitialLaunch: Boolean
): String? {
    if (!isInitialLaunch) return null
    if (action != Intent.ACTION_VIEW) return null
    if (!scheme.equals("content", ignoreCase = true)) return null
    return dataString?.takeIf { it.isNotBlank() }
}
