package com.homebase.launcher

import android.content.ComponentName
import android.os.Process
import androidx.compose.ui.graphics.ImageBitmap
import com.homebase.launcher.data.AppEntry
import com.homebase.launcher.data.HomeLayout
import com.homebase.launcher.data.HomeSettings
import com.homebase.launcher.data.SavedRing
import com.homebase.launcher.testing.Fixtures
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * First-run defaults ([LayoutOps.seedRings], [LayoutOps.seedLayout]) as HomeViewModel fills them
 * in, and what the rings show in front ([buildHomeModel]). Robolectric only for [AppEntry].
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36])
class LayoutSeedingTest {

    private val icon = ImageBitmap(1, 1)
    private fun app(pkg: String, label: String, serial: Int = 0) =
        AppEntry("$pkg/.Main#$serial", ComponentName(pkg, "$pkg.Main"), Process.myUserHandle(), label, icon)

    /** A fresh phone's apps, alphabetical like AppRepository lists them. */
    private val phone = listOf(
        app("com.android.chrome", "Chrome"),
        app("com.google.android.gm", "Gmail"),
        app("com.google.android.apps.maps", "Maps"),
        app("com.samsung.android.messaging", "Messages"),
        app("com.samsung.android.app.notes", "Notes"),
        app("com.samsung.android.dialer", "Phone"),
        app("com.example.alpha", "Alpha"),
        app("com.example.beta", "Beta"),
        app("com.android.settings", "Settings"),
    ).plus(List(12) { app("com.example.extra$it", "Extra $it") }).sortedBy { it.label }

    private fun key(pkg: String) = "$pkg/.Main#0"
    private var ids = 0
    private val newId = { "folder:${ids++}" }

    @Test
    fun firstRun_fillsTheDock_theFolders_andTheWholeAppsScreenOrder() {
        val seeded = LayoutOps.seedLayout(HomeLayout(), phone, newId)
        assertTrue(seeded.initialized)
        assertEquals(
            listOf("com.samsung.android.messaging", "com.samsung.android.app.notes", "com.samsung.android.dialer", "com.android.chrome").map(::key),
            seeded.dock,
        )
        val google = seeded.folders.getValue("folder:0")
        assertEquals("Google", google.name)
        assertEquals(listOf("com.android.chrome", "com.google.android.gm", "com.google.android.apps.maps").map(::key), google.keys)
        // The folder, then every other app in the order the Apps screen showed them.
        val loose = phone.map { it.key } - google.keys.toSet()
        assertEquals(listOf(google.id) + loose, seeded.drawerOrder)
    }

    @Test
    fun firstRun_happensOnce() {
        val seeded = LayoutOps.seedLayout(HomeLayout(), phone, newId)
        assertSame(seeded, LayoutOps.seedLayout(seeded, phone + app("com.example.new", "New"), newId))
        // A layout whose saved file couldn't be read is never filled in over (see LayoutStore).
        val unreadable = HomeLayout(initialized = true, loadFailed = true)
        assertSame(unreadable, LayoutOps.seedLayout(unreadable, phone, newId))
    }

    @Test
    fun aNewAppsScreenFolder_rightAfterTheFirstRun_takesItsFirstAppsPlace() {
        val seeded = LayoutOps.seedLayout(HomeLayout(), phone, newId)
        val ctx = LayoutMoves.Context(phone.map { it.key }.toSet(), 4, 6, "Folder")
        val created = LayoutOps.folderCreate(seeded, "Folder", listOf(key("com.example.beta"), key("com.example.alpha")), true, ctx, { "folder:new" })!!
        val order = created.layout.drawerOrder
        // Alpha was the first loose app: the folder is right after Google, not at the end.
        assertEquals(listOf("folder:0", "folder:new"), order.take(2))
        assertTrue(key("com.example.alpha") !in order && key("com.example.beta") !in order)
    }

    @Test
    fun ringsNeverSetUp_getDefaultApps_onlyOnce() {
        val picked = LayoutOps.seedRings(emptyMap(), phone)
        assertEquals(HomePages.rings.map { it.id }.toSet(), picked.keys)
        picked.values.forEach { ring ->
            assertTrue(ring.keys.isNotEmpty())
            assertEquals(ring.keys.first(), ring.frontKey)
        }
        // No ring shares an app, and dock apps stay off the rings.
        val all = picked.values.flatMap { it.keys }
        assertEquals(all.size, all.toSet().size)
        assertTrue(all.none { it == key("com.samsung.android.dialer") })
        assertEquals(emptyMap<Int, SavedRing>(), LayoutOps.seedRings(picked, phone))

        // Only the missing ring is filled in, with apps the other ring doesn't have.
        val first = HomePages.rings[0].id
        val second = HomePages.rings[1].id
        val onlyFirst = mapOf(first to SavedRing(listOf(key("com.example.alpha")), null))
        val filled = LayoutOps.seedRings(onlyFirst, phone)
        assertEquals(setOf(second), filled.keys)
        assertTrue(key("com.example.alpha") !in filled.getValue(second).keys)
    }

    @Test
    fun aRingWhoseFrontAppDoesntShow_hasTheAppThatSlidIntoItsPlaceInFront() {
        val ring = Fixtures.ringA.map { it.key }
        val saved = mapOf(HomePages.rings[0].id to SavedRing(ring, ring[3]))
        val hidden = HomeSettings(hiddenApps = setOf(ring[3]))
        val model = buildHomeModel(Fixtures.allApps, saved, Fixtures.layout(), hidden, emptyMap())
        assertEquals(ring[4], model.pages[0].frontKey)
        // Uninstalled works the same, going round from the last app.
        val last = mapOf(HomePages.rings[0].id to SavedRing(ring, ring[9]))
        assertEquals(ring[0], buildHomeModel(Fixtures.allApps - Fixtures.ringA[9], last, Fixtures.layout(), HomeSettings(), emptyMap()).pages[0].frontKey)
        // When it shows again it's back in front.
        assertEquals(ring[3], buildHomeModel(Fixtures.allApps, saved, Fixtures.layout(), HomeSettings(), emptyMap()).pages[0].frontKey)
    }
}
