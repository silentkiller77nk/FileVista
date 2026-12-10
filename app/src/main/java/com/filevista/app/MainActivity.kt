package com.filevista.app

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import com.filevista.app.ui.navigation.FileVistaNavHost
import com.filevista.app.ui.theme.FileVistaTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val initialViewUri = resolveIncomingViewUriString(
            action = intent?.action,
            dataString = intent?.dataString,
            scheme = intent?.data?.scheme,
            isInitialLaunch = savedInstanceState == null
        )?.let(Uri::parse)

        setContent {
            FileVistaTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    FileVistaNavHost(initialViewUri = initialViewUri)
                }
            }
        }
    }
}

/**
 * Extracts the content URI string for an initial ACTION_VIEW launch so configuration changes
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
