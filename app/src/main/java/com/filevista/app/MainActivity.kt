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
import com.filevista.app.ui.navigation.FileVistaNavHost
import com.filevista.app.ui.theme.FileVistaTheme

class MainActivity : ComponentActivity() {
    private var incomingViewUri by mutableStateOf<Uri?>(null)
    private var incomingViewRequestId by mutableLongStateOf(0L)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT)
        )
        super.onCreate(savedInstanceState)
        if (savedInstanceState != null) {
            incomingViewUri = savedInstanceState.getString(STATE_VIEW_URI)?.let(Uri::parse)
            incomingViewRequestId = savedInstanceState.getLong(STATE_VIEW_REQUEST_ID, 0L)
        } else {
            val initialUri = resolveIncomingViewUriString(
                action = intent?.action,
                dataString = intent?.dataString,
                scheme = intent?.data?.scheme,
                isInitialLaunch = true
            )?.let(Uri::parse)
            if (initialUri != null) {
                incomingViewUri = initialUri
                incomingViewRequestId = 1L
            }
        }

        setContent {
            FileVistaTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    FileVistaNavHost(
                        initialViewUri = incomingViewUri,
                        incomingViewRequestId = incomingViewRequestId
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val newUri = resolveIncomingViewUriString(
            action = intent.action,
            dataString = intent.dataString,
            scheme = intent.data?.scheme,
            isInitialLaunch = true
        )?.let(Uri::parse)
        if (newUri != null) {
            incomingViewUri = newUri
            incomingViewRequestId += 1L
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(STATE_VIEW_URI, incomingViewUri?.toString())
        outState.putLong(STATE_VIEW_REQUEST_ID, incomingViewRequestId)
    }

    private companion object {
        const val STATE_VIEW_URI = "incoming_view_uri"
        const val STATE_VIEW_REQUEST_ID = "incoming_view_request_id"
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
