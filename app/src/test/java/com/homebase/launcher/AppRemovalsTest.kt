package com.homebase.launcher

import android.content.ComponentName
import android.os.Process
import androidx.core.content.edit
import com.homebase.launcher.data.AppEntry
import com.homebase.launcher.data.AppPresence
import com.homebase.launcher.data.AppRemoval
import com.homebase.launcher.data.Folder
import com.homebase.launcher.data.GridItem
import com.homebase.launcher.data.HomeLayout
import com.homebase.launcher.data.LayoutStore
import com.homebase.launcher.data.RingStore
import com.homebase.launcher.data.SavedRing
import com.homebase.launcher.data.SettingsStore
import com.homebase.launcher.testing.Fixtures
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * [AppRemovals] on the real stores, with the system's answers faked: an uninstall or a removed
 * profile takes the apps off the home screen (a profile the system is still removing when it says
 * so, once it's gone); an app list that is empty, partial or out of date, a locked or paused
 * profile, a hidden app and a layout that couldn't all be read take nothing off.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AppRemovalsTest {

    private val context = RuntimeEnvironment.getApplication()

    /** A real-looking app key: "com.example.<name>/.Main#<serial>". */
    private fun key(name: String, serial: Long = 0) = "com.example.$name/.Main#$serial"

    private fun entry(name: String, serial: Long = 0) = AppEntry(
        key = key(name, serial),
        component = ComponentName("com.example.$name", "com.example.$name.Main"),
        user = Process.myUserHandle(),
        label = name,
        icon = Fixtures.ringA[0].icon,
    )

    private val ring0 = HomePages.rings[0].id

    /** What the fake system says: installed packages ("package#serial"), users, and users it can't look into. */
    private class FakePresence : AppPresence {
        val installed = HashSet<String>()
        val users = hashSetOf(0L, 10L)
        val locked = HashSet<Long>()
        val asked = ArrayList<String>()
        var userLookUps = 0

        override fun userExists(userSerial: Long): Boolean {
            userLookUps++
            return userSerial in users
        }

        override fun isInstalled(packageName: String, userSerial: Long): Boolean? {
            asked += "$packageName#$userSerial"
            if (userSerial !in users || userSerial in locked) return null
            return "$packageName#$userSerial" in installed
        }
    }

    private val presence = FakePresence()
    private val forgotten = ArrayList<String>()

    /** The app keys "Add new apps to Home" still remembers as seen (see NewAppsToHome.stillSeen). */
    private val remembered = HashSet<String>()

    /** The keys AppRemovals asked about. */
    private val stillSeenAsked = ArrayList<String>()

    private val kept = listOf("mail", "camera", "notes", "music")
    private val trial = key("trial")
    private val work = key("mail", serial = 10)
    private val hidden = key("secret")

    private lateinit var layout: LayoutStore
    private lateinit var rings: RingStore
    private lateinit var settings: SettingsStore

    /** Everything installed but [trial]; [hidden] is hidden. A removed profile is followed in [scope]. */
    private fun setUp(scope: CoroutineScope, saved: HomeLayout? = null, broken: String? = null): AppRemovals {
        if (broken != null) context.getSharedPreferences(LayoutStore.PREFS, 0).edit(commit = true) { putString(LayoutStore.KEY, broken) }
        layout = LayoutStore(context)
        if (saved != null) layout.update { saved }
        rings = RingStore(context, HomePages.rings.map { it.id })
        rings.replace(mapOf(ring0 to SavedRing(listOf(key("mail"), trial, key("camera")), trial)), sync = true)
        settings = SettingsStore(context)
        settings.update { it.copy(hiddenApps = setOf(hidden)) }
        presence.installed += (kept.map { "com.example.$it#0" } + "com.example.secret#0" + "com.example.mail#10")
        return AppRemovals(
            layout = layout,
            rings = rings,
            settings = settings,
            presence = presence,
            shown = { (kept.map { key(it) } + work + trial).toSet() },
            forget = { forgotten += it },
            stillSeen = { keys ->
                stillSeenAsked += keys
                keys.filterTo(HashSet()) { it in remembered }
            },
            scope = scope,
            io = Dispatchers.Unconfined,
        )
    }

    private val homeFolder = Folder("folder:home", "Games", 0, listOf(key("music"), trial))

    private fun homeLayout() = HomeLayout(
        initialized = true,
        dock = listOf(key("mail"), trial, work, null),
        folders = mapOf(homeFolder.id to homeFolder),
        drawerOrder = listOf(key("mail"), trial, key("camera")),
        gridItems = listOf(
            GridItem("item:notes", key("notes"), 0, 0),
            GridItem("item:hidden", hidden, 1, 0),
            GridItem("item:trial", trial, 0, 0, page = 1),
            GridItem("item:folder", homeFolder.id, 0, 0, page = 2),
            GridItem("item:work", work, 1, 0, page = 2),
        ),
    )

    private val installedNow: List<AppEntry> get() = kept.map { entry(it) } + entry("secret") + entry("mail", serial = 10)

    // ---- An uninstall as it happens ----

    @Test
    fun anUninstall_takesTheAppOffEverywhere_inOneGo() = runTest {
        val removals = setUp(backgroundScope, homeLayout())
        removals.onRemoval(AppRemoval.Package("com.example.trial", 0))

        val l = layout.state.value
        assertEquals(listOf(key("mail"), null, work, null), l.dock)
        // Its page went; the folder became its other app, in its cell, now on the second page.
        assertEquals(
            listOf(
                GridItem("item:notes", key("notes"), 0, 0),
                GridItem("item:hidden", hidden, 1, 0),
                GridItem("item:folder", key("music"), 0, 0, page = 1),
                GridItem("item:work", work, 1, 0, page = 1),
            ),
            l.gridItems,
        )
        assertFalse(homeFolder.id in l.folders)
        // The ring keeps the app that had slid into its front place in front.
        assertEquals(SavedRing(listOf(key("mail"), key("camera")), key("camera")), rings.state.value.getValue(ring0))
        // The Apps screen keeps its place for a reinstall; "Add new apps to Home" forgets it.
        assertEquals(listOf(key("mail"), trial, key("camera")), l.drawerOrder)
        assertEquals(listOf(trial), forgotten)
        // Hidden apps keep their cells.
        assertEquals(setOf(hidden), settings.state.value.hiddenApps)
    }

    @Test
    fun anUninstallInTheWorkProfile_leavesThePersonalApp() = runTest {
        val removals = setUp(backgroundScope, homeLayout())
        removals.onRemoval(AppRemoval.Package("com.example.mail", 10))
        val l = layout.state.value
        assertEquals(listOf(key("mail"), trial, null, null), l.dock)
        assertTrue(l.gridItems.none { it.ref == work })
        assertEquals(key("mail"), rings.state.value.getValue(ring0).keys.first())
    }

    @Test
    fun aHiddenAppUninstalled_isNoLongerHidden_andGivesItsCellUp() = runTest {
        val removals = setUp(backgroundScope, homeLayout())
        removals.onRemoval(AppRemoval.Package("com.example.secret", 0))
        assertTrue(settings.state.value.hiddenApps.isEmpty())
        assertTrue(layout.state.value.gridItems.none { it.id == "item:hidden" })
    }

    @Test
    fun aRemovedProfile_takesItsAppsOff_andOnlyThose() = runTest {
        val removals = setUp(backgroundScope, homeLayout())
        presence.users -= 10L
        removals.onRemoval(AppRemoval.ProfileGone)
        val l = layout.state.value
        assertEquals(listOf(key("mail"), trial, null, null), l.dock)
        assertTrue(l.gridItems.none { it.ref == work })
        assertTrue(l.gridItems.any { it.ref == trial })
        assertEquals(listOf(work), forgotten)
    }

    @Test
    fun aProfileStillBeingRemovedWhenAnnounced_isTakenOff_onceTheSystemIsDone() = runTest {
        val removals = setUp(backgroundScope, homeLayout())
        // The system says the work profile is removed while its serial still finds it. (Time in
        // these tests is the test scheduler's: a delay lets that much of it pass at once.)
        removals.onRemoval(AppRemoval.ProfileGone)
        delay(20_000)
        assertEquals(homeLayout(), layout.state.value)
        assertTrue(forgotten.isEmpty())

        // 20 s in, the system has finished: the next look-up takes the work app off everywhere.
        presence.users -= 10L
        val nextLookUp = AppRemovals.PROFILE_RECHECKS_MS.runningReduce(Long::plus).first { it > 20_000 }
        delay(nextLookUp - 20_000 - 1)
        assertEquals(homeLayout(), layout.state.value)
        delay(2)
        val l = layout.state.value
        assertEquals(listOf(key("mail"), trial, null, null), l.dock)
        assertEquals(
            listOf(
                GridItem("item:notes", key("notes"), 0, 0),
                GridItem("item:hidden", hidden, 1, 0),
                GridItem("item:trial", trial, 0, 0, page = 1),
                GridItem("item:folder", homeFolder.id, 0, 0, page = 2),
            ),
            l.gridItems,
        )
        assertEquals(listOf(work), forgotten)
        // The personal apps, the ring and the hidden app are untouched.
        assertEquals(SavedRing(listOf(key("mail"), trial, key("camera")), trial), rings.state.value.getValue(ring0))
        assertEquals(setOf(hidden), settings.state.value.hiddenApps)
    }

    @Test
    fun aProfileThatIsStillThere_isNeverTakenOff_andTheLookUpsStop() = runTest {
        val removals = setUp(backgroundScope, homeLayout())
        // Another profile (one with nothing on Home) was removed; the paused work profile stays.
        presence.locked += 10L
        removals.onRemoval(AppRemoval.ProfileGone)
        delay(AppRemovals.PROFILE_RECHECKS_MS.sum() + 1)
        assertEquals(homeLayout(), layout.state.value)
        assertTrue(forgotten.isEmpty())

        // Two profiles looked up at the announcement and at each follow-up, then never again.
        val lookUps = presence.userLookUps
        assertEquals(2 * (1 + AppRemovals.PROFILE_RECHECKS_MS.size), lookUps)
        delay(24 * 60 * 60 * 1000L)
        assertEquals(lookUps, presence.userLookUps)
    }

    @Test
    fun aSecondRemoval_startsTheLookUpsOver_inPlaceOfTheFirst() = runTest {
        val removals = setUp(backgroundScope, homeLayout())
        removals.onRemoval(AppRemoval.ProfileGone)
        // Nearly to the end of the first follow-up, another profile is removed.
        delay(AppRemovals.PROFILE_RECHECKS_MS.dropLast(1).sum() + 1)
        val lookUpsBefore = presence.userLookUps
        removals.onRemoval(AppRemoval.ProfileGone)
        // Past where the first follow-up would have ended, the work profile goes; it's still followed.
        delay(AppRemovals.PROFILE_RECHECKS_MS.last() + 1)
        presence.users -= 10L
        delay(AppRemovals.PROFILE_RECHECKS_MS.sum())
        assertTrue(layout.state.value.gridItems.none { it.ref == work })
        assertEquals(listOf(work), forgotten)
        // Only the new follow-up looked: the two profiles at the second removal and at each of its
        // look-ups (the work profile, gone at the last one, isn't looked up after that).
        assertEquals(2 * (1 + AppRemovals.PROFILE_RECHECKS_MS.size), presence.userLookUps - lookUpsBefore)
    }

    @Test
    fun nothingIsTakenOff_whileTheLayoutCouldNotAllBeRead() = runTest {
        // A saved layout with one unreadable grid item: the rest is read, marked loadFailed.
        val broken = """{"version":2,"initialized":true,"dock":["$trial",null,null,null],"folders":[],"drawerOrder":[],
            |"grid":[{"id":"item:trial","ref":"$trial","x":0,"y":0,"page":0},{"id":"bad"}]}""".trimMargin()
        val removals = setUp(backgroundScope, broken = broken)
        assertTrue(layout.state.value.loadFailed)
        val before = layout.state.value
        removals.onRemoval(AppRemoval.Package("com.example.trial", 0))
        removals.sweep(installedNow)
        assertEquals(before, layout.state.value)
        assertEquals(trial, rings.state.value.getValue(ring0).frontKey)
    }

    // ---- The start-up check ----

    @Test
    fun theStartUpCheck_takesOffWhatWasUninstalledMeanwhile() = runTest {
        val removals = setUp(backgroundScope, homeLayout())
        removals.sweep(installedNow)
        val l = layout.state.value
        assertTrue(l.gridItems.none { it.ref == trial })
        assertEquals(listOf(key("mail"), null, work, null), l.dock)
        assertEquals(listOf(trial), forgotten)
        // Only apps missing from the list were looked up.
        assertEquals(listOf("com.example.trial#0"), presence.asked)
    }

    @Test
    fun anEmptyOrPartialAppList_takesNothingOff_whatTheSystemStillHas() = runTest {
        val removals = setUp(backgroundScope, homeLayout())
        presence.installed += "com.example.trial#0" // it's back (or was never gone)
        removals.sweep(emptyList())
        assertEquals(homeLayout(), layout.state.value)
        removals.sweep(listOf(entry("mail")))
        assertEquals(homeLayout(), layout.state.value)
        assertTrue(forgotten.isEmpty())
    }

    @Test
    fun aLockedOrPausedProfilesApps_stayPut() = runTest {
        val removals = setUp(backgroundScope, homeLayout())
        presence.installed -= "com.example.mail#10" // can't be seen while locked
        presence.installed += "com.example.trial#0"
        presence.locked += 10L
        removals.sweep(installedNow - entry("mail", serial = 10))
        val l = layout.state.value
        assertEquals(work, l.dock[2])
        assertTrue(l.gridItems.any { it.ref == work })
    }

    /**
     * The home screen with nothing gone (trial is installed, just not listed) and [orderOnly]
     * listed only in the Apps screen's order, as an app is that was never put on Home.
     */
    private fun appsScreenOnly(orderOnly: String): HomeLayout {
        presence.installed += "com.example.trial#0"
        return homeLayout().copy(drawerOrder = listOf(key("mail"), orderOnly, trial, key("camera")))
    }

    @Test
    fun theStartUpCheck_forgetsAnAppsScreenOnlyApp_uninstalledMeanwhile_andKeepsItsPlace() = runTest {
        val old = key("old")
        val saved = appsScreenOnly(old)
        remembered += old
        val removals = setUp(backgroundScope, saved)
        val ringsBefore = rings.state.value
        removals.sweep(installedNow)

        // Forgotten, so installing it again puts it on Home like a new app...
        assertEquals(listOf(old), forgotten)
        assertTrue("com.example.old#0" in presence.asked)
        // ...and nothing else changes: the Apps screen keeps its place for that reinstall.
        assertEquals(saved, layout.state.value)
        assertEquals(ringsBefore, rings.state.value)
        assertEquals(setOf(hidden), settings.state.value.hiddenApps)
    }

    @Test
    fun theStartUpCheck_looksUpOnlyAppsScreenOnlyApps_stillRemembered() = runTest {
        // Forgotten before (or never seen): the Apps screen's order keeps the key, but it isn't looked up again.
        val old = key("old")
        val removals = setUp(backgroundScope, appsScreenOnly(old))
        removals.sweep(installedNow)
        assertEquals(listOf(old), stillSeenAsked)
        assertTrue("com.example.old#0" !in presence.asked)
        assertTrue(forgotten.isEmpty())
    }

    @Test
    fun theStartUpCheck_keepsRemembering_anAppsScreenOnlyAppThatIsStillInstalled() = runTest {
        val old = key("old")
        remembered += old
        presence.installed += "com.example.old#0" // installed, just not in the list (a partial list)
        val removals = setUp(backgroundScope, appsScreenOnly(old))
        removals.sweep(installedNow)
        assertTrue("com.example.old#0" in presence.asked)
        assertTrue(forgotten.isEmpty())
    }

    @Test
    fun theStartUpCheck_keepsRemembering_anAppsScreenOnlyAppOfALockedProfile() = runTest {
        val workOld = key("old", serial = 10)
        remembered += workOld
        presence.locked += 10L
        val saved = appsScreenOnly(workOld)
        val removals = setUp(backgroundScope, saved)
        removals.sweep(installedNow)
        // The system can't see into the locked profile: nothing is forgotten or taken off.
        assertTrue("com.example.old#10" in presence.asked)
        assertTrue(forgotten.isEmpty())
        assertEquals(saved, layout.state.value)
    }

    @Test
    fun theStartUpCheck_alsoDropsEmptyPagesLeftBetweenOthers() = runTest {
        val gap = HomeLayout(
            initialized = true,
            gridItems = listOf(GridItem("item:a", key("notes"), 0, 0), GridItem("item:b", key("music"), 0, 0, page = 2)),
        )
        val removals = setUp(backgroundScope, gap)
        presence.installed += "com.example.trial#0"
        removals.sweep(installedNow)
        assertEquals(listOf(0, 1), layout.state.value.gridItems.map { it.page })
    }
}
