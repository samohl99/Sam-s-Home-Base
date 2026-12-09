package com.homebase.launcher.data

import android.content.ComponentName
import com.homebase.launcher.testing.Fixtures
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** First-run ring apps: stock Galaxy apps first, then the rest; never the dock's or the work profile's. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class DefaultRingAppsTest {

    /** An installed app [pkg] ("Label <pkg>") in profile [serial]. */
    private fun app(pkg: String, serial: Long = 0L): AppEntry {
        val base = Fixtures.fakeApps("P", 1).single()
        return base.copy(key = "$pkg/.Main#$serial", component = ComponentName(pkg, "$pkg.Main"), label = "Label $pkg")
    }

    private val camera = app("com.sec.android.app.camera")
    private val gallery = app("com.sec.android.gallery3d")
    private val playStore = app("com.android.vending")
    private val settings = app("com.android.settings")
    private val notes = app("com.samsung.android.app.notes") // a dock app on a fresh Galaxy
    private val messages = app("com.samsung.android.messaging") // a dock app
    private val others = (1..30).map { app("test.other%02d".format(it)) }

    /** Alphabetical, as AppRepository lists them. */
    private val installed = (others + listOf(settings, notes, messages, playStore, gallery, camera)).sortedBy { it.label }

    private val sizes = listOf(0 to 10, 1 to 12)

    @Test
    fun stockAppsComeFirst_inTheirOrder_thenTheRestAlphabetically() {
        val picks = DefaultRingApps.pick(installed, sizes, emptySet())
        val page1 = picks.getValue(0)
        assertEquals(listOf(camera, gallery, playStore, settings).map { it.key }, page1.take(4))
        // The rest of the page is filled from the alphabetical list.
        assertEquals(others.take(6).map { it.key }, page1.drop(4))
        assertEquals(others.drop(6).take(12).map { it.key }, picks.getValue(1))
    }

    @Test
    fun eachRingIsCappedAtItsSize_andNoAppIsOnTwoRings() {
        val picks = DefaultRingApps.pick(installed, sizes, emptySet())
        assertEquals(10, picks.getValue(0).size)
        assertEquals(12, picks.getValue(1).size)
        val all = picks.values.flatten()
        assertEquals(all.size, all.toSet().size)

        // Fewer apps than slots: the first ring fills up, the second takes what is left.
        val few = DefaultRingApps.pick(installed.take(13), sizes, emptySet())
        assertEquals(10, few.getValue(0).size)
        assertTrue(few.getValue(1).size < 12)
        assertTrue(few.getValue(0).intersect(few.getValue(1).toSet()).isEmpty())
    }

    @Test
    fun dockAppsAreLeftOut_evenWhenTheyAreStockApps() {
        val picks = DefaultRingApps.pick(installed, sizes, emptySet()).values.flatten()
        assertFalse(notes.key in picks)
        assertFalse(messages.key in picks)
        assertTrue(DefaultLayout.dockPackages.containsAll(listOf(notes.packageName, messages.packageName)))
    }

    @Test
    fun appsAlreadyOnARingAreNotPickedAgain() {
        val used = setOf(camera.key, others[0].key)
        val picks = DefaultRingApps.pick(installed, listOf(1 to 12), used)
        val page2 = picks.getValue(1)
        assertFalse(camera.key in page2)
        assertFalse(others[0].key in page2)
        assertEquals(listOf(gallery, playStore, settings).map { it.key }, page2.take(3))
        assertEquals(12, page2.size)
    }

    @Test
    fun workProfileAppsAreLeftOut_whenThereArePersonalApps() {
        val workCamera = app("com.sec.android.app.camera", serial = 10L)
        val workOther = app("test.work", serial = 10L)
        val picks = DefaultRingApps.pick(listOf(workCamera, workOther) + installed, sizes, emptySet()).values.flatten()
        assertFalse(workCamera.key in picks)
        assertFalse(workOther.key in picks)
        assertTrue(camera.key in picks)

        // Only work-profile apps (no personal ones yet): those are used rather than nothing.
        val workOnly = DefaultRingApps.pick(listOf(workCamera, workOther), sizes, emptySet())
        assertEquals(listOf(workCamera.key, workOther.key), workOnly.getValue(0))
    }

    @Test
    fun allStockAppsBeatOtherApps_andOnlySamsungAndGoogleAppsArePreferred() {
        // Third-party apps listed first (as if they sorted first) still come after every stock app.
        val thirdParty = listOf("com.example.chat", "com.example.music")
        val stock = listOf(
            "com.sec.android.app.camera", "com.sec.android.gallery3d", "com.android.vending", "com.google.android.youtube",
            "com.google.android.apps.maps", "com.google.android.gm", "com.samsung.android.calendar",
            "com.sec.android.app.clockpackage", "com.android.settings", "com.google.android.apps.photos",
            "com.sec.android.app.myfiles", "com.sec.android.app.popupcalculator", "com.samsung.android.app.contacts",
            "com.sec.android.app.samsungapps",
        )
        val preferred = DefaultRingApps.pick(
            (thirdParty + stock.sortedDescending()).map { app(it) },
            listOf(0 to 14),
            emptySet(),
        ).getValue(0)
        assertEquals(14, preferred.size)
        val stockPrefixes = listOf("com.sec.android.", "com.samsung.android.", "com.google.android.", "com.android.")
        assertTrue(preferred.all { key -> stockPrefixes.any { key.startsWith(it) } })
    }
}
