package com.filevista.app

import android.content.Intent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MainActivityIntentTest {

    @Test
    fun `returns content URI string on initial ACTION_VIEW launch`() {
        val uri = "content://com.android.providers.downloads.documents/document/42"
        val result = resolveIncomingViewUriString(
            action = Intent.ACTION_VIEW,
            dataString = uri,
            scheme = "content",
            isInitialLaunch = true
        )
        assertEquals(uri, result)
    }

    @Test
    fun `ignores ACTION_VIEW after configuration change`() {
        val result = resolveIncomingViewUriString(
            action = Intent.ACTION_VIEW,
            dataString = "content://com.example/doc/1",
            scheme = "content",
            isInitialLaunch = false
        )
        assertNull(result)
    }

    @Test
    fun `ignores non-VIEW actions and non-content schemes`() {
        assertNull(
            resolveIncomingViewUriString(
                action = Intent.ACTION_MAIN,
                dataString = "content://com.example/doc/1",
                scheme = "content",
                isInitialLaunch = true
            )
        )
        assertNull(
            resolveIncomingViewUriString(
                action = Intent.ACTION_VIEW,
                dataString = "file:///sdcard/sample.txt",
                scheme = "file",
                isInitialLaunch = true
            )
        )
        assertNull(
            resolveIncomingViewUriString(
                action = Intent.ACTION_VIEW,
                dataString = " ",
                scheme = "content",
                isInitialLaunch = true
            )
        )
    }
}
