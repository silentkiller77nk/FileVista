package com.filevista.app.security

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

class AndroidManifestSecurityTest {

    private fun findManifestFile(): File {
        val candidates = listOf(
            File("src/main/AndroidManifest.xml"),
            File("app/src/main/AndroidManifest.xml"),
            File("../app/src/main/AndroidManifest.xml")
        )
        return candidates.firstOrNull { it.isFile }
            ?: error("Could not locate app/src/main/AndroidManifest.xml from ${File(".").absolutePath}")
    }

    private fun parseManifest(): org.w3c.dom.Document {
        val factory = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = true
        }
        return factory.newDocumentBuilder().parse(findManifestFile())
    }

    @Test
    fun allowsOnlyScopedNetworkPermissionsAndForbidsStorageAndSensitivePermissions() {
        val doc = parseManifest()
        val permissions = doc.getElementsByTagName("uses-permission")
        val declaredNames = (0 until permissions.length).mapNotNull { idx ->
            val el = permissions.item(idx) as? Element
            el?.getAttributeNS(ANDROID_NS, "name")?.takeIf { it.isNotBlank() }
                ?: el?.getAttribute("android:name")
        }

        val allowlist = setOf(
            "android.permission.INTERNET",
            "android.permission.ACCESS_NETWORK_STATE"
        )
        val forbidden = setOf(
            "android.permission.READ_EXTERNAL_STORAGE",
            "android.permission.WRITE_EXTERNAL_STORAGE",
            "android.permission.MANAGE_EXTERNAL_STORAGE",
            "android.permission.READ_MEDIA_IMAGES",
            "android.permission.READ_MEDIA_VIDEO",
            "android.permission.READ_MEDIA_AUDIO",
            "android.permission.ACCESS_FINE_LOCATION",
            "android.permission.ACCESS_COARSE_LOCATION",
            "android.permission.CAMERA",
            "android.permission.READ_CONTACTS",
            "android.permission.WRITE_CONTACTS",
            "android.permission.RECORD_AUDIO"
        )
        declaredNames.forEach { name ->
            assertFalse("Forbidden permission declared: $name", name in forbidden)
            assertTrue("Unexpected permission outside scoped allowlist: $name", name in allowlist)
        }
        assertEquals(allowlist, declaredNames.toSet())
    }

    @Test
    fun disablesAllowBackupAndCleartextTrafficOnApplication() {
        val doc = parseManifest()
        val appNodes = doc.getElementsByTagName("application")
        assertEquals(1, appNodes.length)
        val appEl = appNodes.item(0) as Element
        val allowBackup = appEl.getAttributeNS(ANDROID_NS, "allowBackup")
            .ifBlank { appEl.getAttribute("android:allowBackup") }
        assertEquals("false", allowBackup)

        val cleartext = appEl.getAttributeNS(ANDROID_NS, "usesCleartextTraffic")
            .ifBlank { appEl.getAttribute("android:usesCleartextTraffic") }
        assertEquals("false", cleartext)
    }

    @Test
    fun enablesPredictiveBackAndDeclaresStrictBackupExtractionRules() {
        val doc = parseManifest()
        val appEl = doc.getElementsByTagName("application").item(0) as Element

        val predictiveBack = appEl.getAttributeNS(ANDROID_NS, "enableOnBackInvokedCallback")
            .ifBlank { appEl.getAttribute("android:enableOnBackInvokedCallback") }
        assertEquals("true", predictiveBack)

        val extractionRules = appEl.getAttributeNS(ANDROID_NS, "dataExtractionRules")
            .ifBlank { appEl.getAttribute("android:dataExtractionRules") }
        assertEquals("@xml/data_extraction_rules", extractionRules)

        val fullBackupContent = appEl.getAttributeNS(ANDROID_NS, "fullBackupContent")
            .ifBlank { appEl.getAttribute("android:fullBackupContent") }
        assertEquals("@xml/backup_rules", fullBackupContent)

        val resDir = findManifestFile().parentFile?.resolve("res/xml")
        assertNotNull(resDir)
        assertTrue(File(resDir, "data_extraction_rules.xml").isFile)
        assertTrue(File(resDir, "backup_rules.xml").isFile)
    }

    @Test
    fun viewIntentFilterUsesOnlyContentSchemeAndExcludesVideoAndAudio() {
        val doc = parseManifest()
        val intentFilters = doc.getElementsByTagName("intent-filter")
        var foundViewFilter = false

        for (i in 0 until intentFilters.length) {
            val filter = intentFilters.item(i) as Element
            val actions = filter.getElementsByTagName("action")
            val isViewFilter = (0 until actions.length).any { j ->
                val action = actions.item(j) as Element
                val name = action.getAttributeNS(ANDROID_NS, "name")
                    .ifBlank { action.getAttribute("android:name") }
                name == "android.intent.action.VIEW"
            }
            if (!isViewFilter) continue
            foundViewFilter = true

            val dataNodes = filter.getElementsByTagName("data")
            assertTrue("ACTION_VIEW filter must declare data elements", dataNodes.length > 0)
            val schemes = mutableListOf<String>()
            val mimeTypes = mutableListOf<String>()
            for (k in 0 until dataNodes.length) {
                val data = dataNodes.item(k) as Element
                val scheme = data.getAttributeNS(ANDROID_NS, "scheme")
                    .ifBlank { data.getAttribute("android:scheme") }
                if (scheme.isNotBlank()) schemes.add(scheme)
                val mime = data.getAttributeNS(ANDROID_NS, "mimeType")
                    .ifBlank { data.getAttribute("android:mimeType") }
                if (mime.isNotBlank()) mimeTypes.add(mime)
            }

            assertEquals(listOf("content"), schemes)
            assertFalse("video/mp2t must not be declared", "video/mp2t" in mimeTypes)
            assertFalse("Overbroad application/* wildcard must not be declared", "application/*" in mimeTypes)
            mimeTypes.forEach { mime ->
                assertFalse("Video MIME must not be declared: $mime", mime.startsWith("video/"))
                assertFalse("Audio MIME must not be declared: $mime", mime.startsWith("audio/"))
            }
        }

        val activities = doc.getElementsByTagName("activity")
        assertTrue(activities.length > 0)
        val mainActivity = activities.item(0) as Element
        val launchMode = mainActivity.getAttributeNS(ANDROID_NS, "launchMode")
            .ifBlank { mainActivity.getAttribute("android:launchMode") }
        assertEquals("singleTop", launchMode)

        assertNotNull(foundViewFilter)
        assertTrue("Expected ACTION_VIEW intent-filter in AndroidManifest.xml", foundViewFilter)
    }

    private companion object {
        const val ANDROID_NS = "http://schemas.android.com/apk/res/android"
    }
}
