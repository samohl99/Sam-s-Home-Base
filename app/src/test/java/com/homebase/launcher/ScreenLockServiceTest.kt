package com.homebase.launcher

import android.accessibilityservice.AccessibilityService
import android.content.ComponentName
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.content.res.XmlResourceParser
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ServiceController
import org.robolectric.annotation.Config

/**
 * Double tap to turn off screen locks the phone through [ScreenLockService] (an accessibility
 * service that only does that), and Home Base's data stays out of backups and phone transfers.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ScreenLockServiceTest {

    private val context = RuntimeEnvironment.getApplication()
    private var controller: ServiceController<ScreenLockService>? = null

    @After
    fun stopService() {
        controller?.destroy()
    }

    /** Starts the service the way the system does once it's switched on in Settings > Accessibility. */
    private fun connect(): ScreenLockService {
        val c = Robolectric.buildService(ScreenLockService::class.java).create()
        controller = c
        val service = c.get()
        // The system calls this after binding; it's protected, so the test reaches it by reflection.
        ScreenLockService::class.java.getDeclaredMethod("onServiceConnected").apply { isAccessible = true }.invoke(service)
        return service
    }

    @Test
    fun lock_whileTheServiceIsOff_doesNothingAndSaysSo() {
        assertFalse(ScreenLockService.isRunning)
        assertFalse(ScreenLockService.lock())
    }

    @Test
    fun lock_withTheServiceOn_locksLikeThePowerKey() {
        val service = connect()
        assertTrue(ScreenLockService.isRunning)
        assertTrue(ScreenLockService.lock())
        assertEquals(listOf(AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN), shadowOf(service).globalActionsPerformed)
    }

    @Test
    fun lock_afterTheServiceIsSwitchedOff_failsAgain() {
        val service = connect()
        service.onUnbind(Intent())
        assertFalse(ScreenLockService.isRunning)
        assertFalse(ScreenLockService.lock())
        assertTrue(shadowOf(service).globalActionsPerformed.isEmpty())
    }

    @Test
    fun service_isDeclaredForTheSystemOnly_andAsksForNothingElse() {
        val found = context.packageManager.queryIntentServices(
            Intent(AccessibilityService.SERVICE_INTERFACE).setPackage(context.packageName),
            PackageManager.GET_META_DATA,
        )
        val info = found.single().serviceInfo
        assertEquals(ComponentName(context, ScreenLockService::class.java).className, info.name)
        assertEquals(android.Manifest.permission.BIND_ACCESSIBILITY_SERVICE, info.permission)
        val config = info.metaData.getInt(AccessibilityService.SERVICE_META_DATA)
        assertEquals(R.xml.screen_lock_service, config)

        // Its configuration: no accessibility events and no reading the screen.
        val attrs = context.resources.getXml(config).use { xml -> xml.firstElementAttributes("accessibility-service") }
        assertNull(attrs["accessibilityEventTypes"])
        assertEquals("false", attrs["canRetrieveWindowContent"])
        assertNotNull(attrs["description"])
    }

    @Test
    fun backup_isOff_andNothingMovesToANewPhone() {
        assertEquals(0, context.applicationInfo.flags and ApplicationInfo.FLAG_ALLOW_BACKUP)
        val excluded = HashMap<String, MutableSet<String>>()
        context.resources.getXml(R.xml.data_extraction_rules).use { xml ->
            var section: String? = null
            while (xml.next() != XmlResourceParser.END_DOCUMENT) {
                if (xml.eventType != XmlResourceParser.START_TAG) continue
                when (xml.name) {
                    "cloud-backup", "device-transfer" -> section = xml.name
                    "include" -> error("Nothing should be included: ${xml.getAttributeValue(null, "domain")}")
                    "exclude" -> {
                        assertEquals(".", xml.getAttributeValue(null, "path"))
                        excluded.getOrPut(section!!) { HashSet() } += xml.getAttributeValue(null, "domain")
                    }
                }
            }
        }
        val every = setOf(
            "root", "file", "database", "sharedpref", "external",
            "device_root", "device_file", "device_database", "device_sharedpref",
        )
        assertEquals(mapOf("cloud-backup" to every, "device-transfer" to every), excluded)
    }
}

/** The attributes of the first [tag] element, by name. */
private fun XmlResourceParser.firstElementAttributes(tag: String): Map<String, String> {
    while (next() != XmlResourceParser.END_DOCUMENT) {
        if (eventType == XmlResourceParser.START_TAG && name == tag) {
            return (0 until attributeCount).associate { getAttributeName(it) to getAttributeValue(it) }
        }
    }
    error("No <$tag>")
}
