package com.homebase.launcher.data

import android.content.ComponentName
import android.os.Process
import com.homebase.launcher.HomePages
import com.homebase.launcher.testing.Fixtures
import com.homebase.launcher.widgets.WidgetFixtures
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * "Add new apps to Home screen": what counts as a newly installed app, where it goes, and when it
 * doesn't go on the Home screen. Real stores in Robolectric's SharedPreferences.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class NewAppsToHomeTest {

    private val context = RuntimeEnvironment.getApplication()
    private val apps = MutableStateFlow<List<AppEntry>?>(null)
    private val layout = LayoutStore(context).apply { update { Fixtures.layout() } }
    private val rings = RingStore(context, HomePages.rings.map { it.id }).apply {
        replace(
            mapOf(
                HomePages.rings[0].id to SavedRing(Fixtures.ringA.map { it.key }, Fixtures.ringA[0].key),
                HomePages.rings[1].id to SavedRing(Fixtures.ringB.map { it.key }, Fixtures.ringB[0].key),
            ),
        )
    }
    private val settings = SettingsStore(context)
    private val scope = CoroutineScope(Dispatchers.Unconfined)

    /** A newly installed app, in the personal profile. */
    private val newApp = Fixtures.fakeApps("N", 1).single()

    private fun feature() = NewAppsToHome(context, apps, layout, rings, settings)

    private val gridRefs get() = layout.state.value.gridItems.map { it.ref }

    @After
    fun tearDown() = scope.cancel()

    @Test
    fun firstLoad_placesNothing() {
        val feature = feature()
        feature.onApps(Fixtures.allApps)
        assertEquals(emptyList<String>(), gridRefs)
        // The same apps again: nothing is new.
        feature.onApps(Fixtures.allApps)
        assertEquals(emptyList<String>(), gridRefs)
    }

    @Test
    fun newInstall_isPlacedOnce_inTheFirstFreeCell() {
        val feature = feature()
        feature.onApps(Fixtures.allApps)
        feature.onApps(Fixtures.allApps + newApp)
        val placed = layout.state.value.gridItems.single()
        assertEquals(newApp.key, placed.ref)
        assertEquals(Triple(0, 0, 0), Triple(placed.page, placed.x, placed.y))

        // Seen again (another reload, an update): not added a second time, even after it's removed.
        feature.onApps(Fixtures.allApps + newApp)
        layout.update { it.copy(gridItems = emptyList()) }
        feature.onApps(Fixtures.allApps + newApp)
        assertEquals(emptyList<String>(), gridRefs)
    }

    @Test
    fun newInstall_withTheFirstGridPageFull_goesOnANewPage() {
        layout.update { WidgetFixtures.layout() } // every cell of the first grid page is taken
        val before = layout.state.value.gridItems
        val feature = feature()
        feature.onApps(Fixtures.allApps)
        feature.onApps(Fixtures.allApps + newApp)
        val placed = (layout.state.value.gridItems - before.toSet()).single()
        assertEquals(newApp.key, placed.ref)
        assertEquals(1, placed.page)
        assertEquals(before, layout.state.value.gridItems - placed)
    }

    @Test
    fun installedWhileTheLauncherWasNotRunning_isPlacedAtTheNextStart() {
        feature().onApps(Fixtures.allApps)
        // The process dies; the app is installed; the launcher starts again with fresh objects.
        feature().onApps(Fixtures.allApps + newApp)
        assertEquals(listOf(newApp.key), gridRefs)
    }

    @Test
    fun settingOff_lockedLayout_orHidden_skipTheApp_andItIsNotAddedLater() {
        val feature = feature()
        feature.onApps(Fixtures.allApps)

        settings.update { it.copy(addNewAppsToHome = false) }
        val first = Fixtures.fakeApps("P", 1).single()
        feature.onApps(Fixtures.allApps + first)

        settings.update { it.copy(addNewAppsToHome = true, lockLayout = true) }
        val second = Fixtures.fakeApps("Q", 1).single()
        feature.onApps(Fixtures.allApps + first + second)

        val third = Fixtures.fakeApps("R", 1).single()
        settings.update { it.copy(lockLayout = false, hiddenApps = setOf(third.key)) }
        feature.onApps(Fixtures.allApps + first + second + third)
        assertEquals(emptyList<String>(), gridRefs)

        // Turning the setting back on (and the lock off) doesn't add apps installed meanwhile.
        settings.update { it.copy(hiddenApps = emptySet()) }
        feature.onApps(Fixtures.allApps + first + second + third)
        assertEquals(emptyList<String>(), gridRefs)

        // But the next install is added.
        feature.onApps(Fixtures.allApps + first + second + third + newApp)
        assertEquals(listOf(newApp.key), gridRefs)
    }

    @Test
    fun alreadyOnTheHomeScreen_isNotAddedTwice() {
        val feature = feature()
        feature.onApps(Fixtures.allApps)
        // Put in the dock before the launcher saw it (e.g. restored there).
        layout.update { it.copy(dock = listOf(newApp.key) + it.dock.drop(1)) }
        feature.onApps(Fixtures.allApps + newApp)
        assertEquals(emptyList<String>(), gridRefs)
    }

    @Test
    fun anAppThatSwitchedLauncherActivity_isNotNew() {
        val feature = feature()
        feature.onApps(Fixtures.allApps)
        val old = Fixtures.ringA[0]
        // Same package and profile, another launcher activity (an icon alias): HomeViewModel moves
        // the app's places over to it.
        val renamed = old.copy(key = "A0alias#0", component = ComponentName(old.packageName, "${old.packageName}.Alias"))
        feature.onApps(Fixtures.allApps - old + renamed)
        assertEquals(emptyList<String>(), gridRefs)
    }

    @Test
    fun appsOfAProfileSeenForTheFirstTime_areNotAdded() {
        val feature = feature()
        feature.onApps(Fixtures.allApps)
        // A work profile was just set up (user serial 10): its apps aren't new installs.
        val work = Fixtures.fakeApps("W", 3).map { it.copy(key = it.key.substringBefore('#') + "#10", user = Process.myUserHandle()) }
        feature.onApps(Fixtures.allApps + work)
        assertEquals(emptyList<String>(), gridRefs)
    }

    @Test
    fun onePackageWithTwoLauncherIcons_addsOneIcon() {
        val feature = feature()
        feature.onApps(Fixtures.allApps)
        val second = newApp.copy(key = "N0second#0", component = ComponentName(newApp.packageName, "${newApp.packageName}.Second"))
        feature.onApps(Fixtures.allApps + newApp + second)
        assertEquals(listOf(newApp.key), gridRefs)
    }

    @Test
    fun start_followsTheInstalledApps_ignoringEmptyLoads() {
        val feature = feature()
        feature.start(scope)
        feature.start(scope) // a second start (activity recreated) changes nothing
        apps.value = emptyList() // a load that found nothing yet: not the first list
        apps.value = Fixtures.allApps
        assertEquals(emptyList<String>(), gridRefs)
        apps.value = Fixtures.allApps + newApp
        assertEquals(listOf(newApp.key), gridRefs)
        assertTrue(layout.state.value.gridItems.all { it.spanX == 1 && it.spanY == 1 })
    }

    @Test
    fun homeAppKeys_coversRingsDockGridAndFoldersOnTheGrid() {
        val gridFolder = Folder("folder:grid", "Grid", 0, listOf("G1#0", "G2#0"))
        val l = Fixtures.layout().copy(
            folders = Fixtures.layout().folders + (gridFolder.id to gridFolder),
            gridItems = listOf(
                GridItem("item:1", "G0#0", 0, 0),
                GridItem("item:2", gridFolder.id, 1, 0),
                GridItem("item:3", Refs.widget(7), 0, 1, 4, 2),
            ),
        )
        val keys = NewAppsToHome.homeAppKeys(l, rings.state.value)
        assertTrue(keys.containsAll(Fixtures.ringA.map { it.key } + Fixtures.ringB.map { it.key }))
        assertTrue(keys.containsAll(Fixtures.dockApps.map { it.key }))
        assertTrue(keys.containsAll(listOf("G0#0", "G1#0", "G2#0")))
        // Apps in the Apps screen's folders aren't on the Home screen.
        assertTrue(Fixtures.folder.keys.none { it in keys })
        assertTrue(keys.none { Refs.isWidget(it) || Refs.isFolder(it) })
    }
}
