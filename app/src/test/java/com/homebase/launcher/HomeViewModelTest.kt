package com.homebase.launcher

import android.content.Context
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.LauncherActivityInfo
import android.content.pm.LauncherApps
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.UserHandle
import android.os.UserManager
import android.util.Pair
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import com.homebase.launcher.data.HomeLayout
import com.homebase.launcher.data.LayoutStore
import com.homebase.launcher.data.Refs
import com.homebase.launcher.data.RingStore
import com.homebase.launcher.data.StoreWriter
import com.homebase.launcher.testing.Fixtures
import com.homebase.launcher.ui.GridContent
import com.homebase.launcher.ui.ItemSource
import com.homebase.launcher.ui.dnd.DropSpot
import com.homebase.launcher.ui.dnd.MoveResult
import com.homebase.launcher.ui.drawer.ProfileTabs
import java.time.Duration
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLauncherApps
import org.robolectric.shadows.ShadowUserManager.UserState
import org.robolectric.util.ReflectionHelpers
import org.robolectric.util.ReflectionHelpers.ClassParameter

/**
 * The real [HomeViewModel] over a real [LauncherGraph], with apps installed, changed and
 * uninstalled through Robolectric's LauncherApps: the first app list sets up the rings, dock and
 * Apps screen once; an app that switched its launcher activity keeps its places; a new app is
 * listed in the Apps screen and put on Home once; an uninstalled app gives every place up (its
 * page goes, its folder dissolves) while a hidden one keeps its cell; nothing moves while the
 * layout is locked; and edits count hidden apps as not showing, as the screen tests' fakes do
 * ([Fixtures.planMove]).
 *
 * Every store write runs at once ([StoreWriter.runOn]), so what's saved can be read back.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class HomeViewModelTest {

    private val app = RuntimeEnvironment.getApplication()
    private val launcherApps = app.getSystemService(LauncherApps::class.java)
    private val me: UserHandle = Process.myUserHandle()
    private val viewModels = ViewModelStore()

    @Before
    fun setUp() {
        // Robolectric starts the phone's user in no state at all: unlocked, the system can tell
        // whether an app is still installed (SystemAppPresence), as on the phone.
        shadowOf(app.getSystemService(UserManager::class.java)).setUserState(me, UserState.STATE_RUNNING_UNLOCKED)
        StoreWriter.runOn(Runnable::run)
    }

    @After
    fun tearDown() {
        viewModels.clear()
        StoreWriter.runOn(null)
    }

    // ---- Set-up ----

    /**
     * The home screen's view model, made the way the activity's viewModel() makes it, by a factory
     * of this test's own Application (AndroidViewModelFactory.getInstance keeps the first one it got).
     */
    private fun homeViewModel(): HomeViewModel =
        ViewModelProvider(viewModels, ViewModelProvider.AndroidViewModelFactory(app))[HomeViewModel::class.java]

    private val graph get() = LauncherGraph.get(app)
    private val layout: HomeLayout get() = graph.layout.state.value
    private fun ring(pageId: Int) = graph.rings.state.value[pageId]

    /** A launcher activity of [pkg] as LauncherApps returns it (its constructor is hidden), like AppRepositoryTest's. */
    private fun activity(pkg: String, name: String = "Main", user: UserHandle = me): LauncherActivityInfo {
        val appInfo = ApplicationInfo().apply {
            packageName = pkg
            enabled = true
        }
        val info = ActivityInfo().apply {
            packageName = pkg
            this.name = "$pkg.$name"
            nonLocalizedLabel = pkg
            applicationInfo = appInfo
            enabled = true
        }
        val states = ReflectionHelpers.callConstructor(
            Class.forName("android.content.pm.IncrementalStatesInfo"),
            ClassParameter.from(Boolean::class.javaPrimitiveType, false),
            ClassParameter.from(Float::class.javaPrimitiveType, 1f),
            ClassParameter.from(Long::class.javaPrimitiveType, 0L),
        )
        val internal = ReflectionHelpers.callConstructor(
            Class.forName("android.content.pm.LauncherActivityInfoInternal"),
            ClassParameter.from(ActivityInfo::class.java, info),
            ClassParameter.from(states.javaClass, states),
            ClassParameter.from(UserHandle::class.java, user),
            ClassParameter.from(Boolean::class.javaPrimitiveType, false),
        )
        return ReflectionHelpers.callConstructor(
            LauncherActivityInfo::class.java,
            ClassParameter.from(Context::class.java, app),
            ClassParameter.from(internal.javaClass, internal),
        )
    }

    /** [pkg]'s app key, as AppRepository saves it: "package/.Activity#serial" (the phone's user is serial 0). */
    private fun key(pkg: String, name: String = "Main") = "$pkg/.$name#0"

    /** Installs [packages] (each with one launcher activity) without telling anyone yet. */
    private fun install(vararg packages: String) = packages.forEach { shadowOf(launcherApps).addActivity(me, activity(it)) }

    /** Installs [packages] and tells the home screen, as the system does after an install. */
    private fun installNow(vararg packages: String) {
        install(*packages)
        packages.forEach { shadowOf(launcherApps).notifyPackageAdded(it) }
    }

    /** Takes [pkg]'s launcher activities out of what LauncherApps lists (the shadow has no call for it). */
    private fun removeActivities(pkg: String) {
        val list = ReflectionHelpers.getStaticField<Any>(ShadowLauncherApps::class.java, "activityList")
        val remove = Class.forName("com.google.common.collect.Multimap").getMethod("remove", Any::class.java, Any::class.java)
        launcherApps.getActivityList(pkg, me).forEach { remove.invoke(list, me, it) }
    }

    /** Calls [call] on every registered LauncherApps callback, on the main thread as the system does. */
    private fun notify(call: LauncherApps.Callback.() -> Unit) {
        val callbacks = ReflectionHelpers.getStaticField<List<Pair<LauncherApps.Callback, Handler>>>(ShadowLauncherApps::class.java, "callbacks")
        Handler(Looper.getMainLooper()).post { callbacks.forEach { it.first.call() } }
    }

    /**
     * Runs the main looper (callbacks, reload delays) and lets the background loads finish until
     * [done], or fails after 10 s.
     */
    private fun until(what: String, done: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 10_000
        while (true) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(50))
            if (done()) return
            if (System.currentTimeMillis() > deadline) {
                throw AssertionError("Timed out waiting for: $what (apps ${graph.apps.apps.value?.map { it.key }}, layout $layout)")
            }
            Thread.sleep(5)
        }
    }

    /** Whether [key] has a place in the Apps screen: in its order or in one of its folders. */
    private fun inAppsScreen(key: String): Boolean {
        val l = layout
        return key in l.drawerOrder || l.drawerFolderIds.any { id -> l.folders[id]?.keys?.contains(key) == true }
    }

    /** A view model over [packages], installed before the home screen starts, once their first-run set-up is done. */
    private fun startedWith(vararg packages: String): HomeViewModel {
        install(*packages)
        val vm = homeViewModel()
        until("the first-run set-up") { layout.initialized && packages.all { inAppsScreen(key(it)) } }
        return vm
    }

    private val ring1 = HomePages.rings[0].id
    private val ring2 = HomePages.rings[1].id

    // ---- The installed apps reaching the home screen ----

    @Test
    fun theFirstNonEmptyAppList_setsUpRingsDockAndAppsScreen_once() {
        val vm = homeViewModel()
        // Nothing installed yet: an empty list is a load that found nothing, never a first run.
        until("the first load") { graph.apps.completedLoads >= 1 }
        assertEquals(emptyList<Any>(), graph.apps.apps.value)
        assertFalse(layout.initialized)
        assertTrue(graph.rings.state.value.isEmpty())

        val others = (1..6).map { "com.example.app$it" }
        installNow(CAMERA, PLAY_STORE, GMAIL, MAPS, MESSAGES, CHROME, *others.toTypedArray())
        until("the first-run set-up") { layout.initialized && others.all { inAppsScreen(key(it)) } }

        // Rings: the stock Galaxy apps first (in DefaultRingApps' order), then the others in the
        // Apps list's order; never the dock's apps. Ten fit on page 1's ring, so page 2's is empty.
        val listed = graph.apps.apps.value.orEmpty().map { it.key }
        val stock = listOf(CAMERA, PLAY_STORE, MAPS, GMAIL).map { key(it) }
        val rest = listed.filter { it !in stock && it != key(MESSAGES) && it != key(CHROME) }
        assertEquals(stock + rest, ring(ring1)?.keys)
        assertEquals(key(CAMERA), ring(ring1)?.frontKey)
        assertEquals(emptyList<String>(), ring(ring2)?.keys)
        // Dock: Messages and Chrome in their slots (no Notes or Phone installed).
        assertEquals(listOf(key(MESSAGES), null, null, key(CHROME)), layout.dock)
        // Apps screen: the "Google" folder first, every app placed once.
        val google = layout.folders.values.single()
        assertEquals("Google", google.name)
        assertEquals(listOf(CHROME, GMAIL, MAPS).map { key(it) }, google.keys)
        assertEquals(google.id, layout.drawerOrder.first())
        val placed = layout.drawerOrder + google.keys
        assertTrue(listed.all { k -> placed.count { it == k } == 1 })

        // All of it was saved: a fresh start reads the same.
        assertEquals(layout, LayoutStore(app).state.value)
        assertEquals(graph.rings.state.value, RingStore(app, HomePages.rings.map { it.id }).state.value)

        // The owner changes things; the next list (an app installed) doesn't set anything up again.
        vm.dockSet(0, null)
        vm.ringRemove(ring1, key("com.example.app1"))
        val order = layout.drawerOrder
        val rings = graph.rings.state.value
        installNow(NEW_APP)
        until("the new app in the Apps screen") { inAppsScreen(key(NEW_APP)) }
        assertEquals(listOf(null, null, null, key(CHROME)), layout.dock)
        assertEquals(rings, graph.rings.state.value)
        assertEquals(listOf(google.id), layout.folders.keys.toList())
        // The new app goes at the end of the Apps screen's order, the rest staying as it was.
        assertEquals(order + key(NEW_APP), layout.drawerOrder)
    }

    @Test
    fun anAppThatSwitchedItsLauncherActivity_keepsItsPlaces() {
        val vm = startedWith(MAIL, NOTES, MUSIC)
        val old = key(MAIL)
        vm.dockSet(1, old)
        val page = vm.gridAdd(old)
        vm.onFrontChanged(ring1, old)
        val item = layout.gridItems.single { it.ref == old }
        val ringBefore = ring(ring1)!!.keys
        val orderBefore = layout.drawerOrder
        assertEquals(0, page)

        // An update gives the app a new launcher activity (an activity alias, a renamed main activity).
        removeActivities(MAIL)
        shadowOf(launcherApps).addActivity(me, activity(MAIL, name = "Launcher"))
        notify { onPackageChanged(MAIL, me) }
        val new = key(MAIL, name = "Launcher")
        until("the dock re-pointed") { layout.dock[1] == new }

        assertEquals(ringBefore.map { if (it == old) new else it }, ring(ring1)?.keys)
        assertEquals(new, ring(ring1)?.frontKey)
        assertEquals(item.copy(ref = new), layout.gridItems.single { it.id == item.id })
        assertEquals(orderBefore.map { if (it == old) new else it }, layout.drawerOrder)
        until("the model showing it") { vm.model.value.pages[0].apps.any { it.key == new } }
        assertEquals(new, vm.model.value.pages[0].frontKey)
        assertEquals(new, vm.model.value.dock[1]?.key)
    }

    @Test
    fun aNewlyInstalledApp_isListedInTheAppsScreen_andPutOnHomeExactlyOnce() {
        install(MAIL, NOTES, MUSIC)
        // As MainActivity does before its view model: "Add new apps to Home screen" follows the apps.
        graph.newApps.start(graph.scope)
        val vm = homeViewModel()
        until("the first-run set-up") { layout.initialized && inAppsScreen(key(MUSIC)) }
        // Apps that were there at the first start aren't new.
        assertTrue(layout.gridItems.isEmpty())

        installNow(TRIAL)
        until("the new app on Home") { layout.gridItems.any { it.ref == key(TRIAL) } && inAppsScreen(key(TRIAL)) }
        installNow(NEW_APP)
        until("the second new app on Home") { layout.gridItems.any { it.ref == key(NEW_APP) } && inAppsScreen(key(NEW_APP)) }

        // Each in the first free cell of the grid pages and at the end of the Apps screen, once.
        assertEquals(listOf(key(TRIAL), key(NEW_APP)), layout.gridItems.map { it.ref })
        assertEquals(listOf(0 to 0, 1 to 0), layout.gridItems.map { it.x to it.y })
        assertEquals(listOf(key(TRIAL), key(NEW_APP)), layout.drawerOrder.takeLast(2))
        assertEquals(1, layout.drawerOrder.count { it == key(TRIAL) })
        // Not on the rings: they were set up once, at the first start.
        assertTrue(graph.rings.state.value.values.none { key(TRIAL) in it.keys })
        until("the model showing them") { vm.model.value.grid.size == 2 }
    }

    /**
     * An app uninstalled for good, end to end: LauncherApps calls onPackageRemoved, the system
     * (SystemAppPresence through Robolectric) says it isn't installed any more, and every place it
     * had goes: its grid cell and the page it was alone on, its dock slot, its ring place, and the
     * 2-app folder it was in (dissolved, the other app taking the folder's cell).
     */
    @Test
    fun anUninstalledApp_givesUpEveryPlace_andItsPageGoes() {
        install(MAIL, NOTES, MUSIC, TRIAL)
        graph.newApps.start(graph.scope)
        val vm = homeViewModel()
        until("the first-run set-up") { layout.initialized && inAppsScreen(key(TRIAL)) }
        assertTrue(key(TRIAL) in ring(ring1)!!.keys)

        // The first grid page, full: a big widget, a folder of Mail and the trial app, Music and another widget.
        assertEquals(0, vm.gridAdd(Refs.widget(41), spanX = 4, spanY = 5))
        val folderId = vm.folderCreate("Carpeta", listOf(key(MAIL), key(TRIAL)), inDrawer = false)
        assertEquals(0, vm.gridAdd(key(MUSIC)))
        assertEquals(0, vm.gridAdd(Refs.widget(42), spanX = 2, spanY = 1))
        // The trial app alone on the second grid page, and in the dock.
        assertEquals(1, vm.gridAdd(key(TRIAL)))
        vm.dockSet(2, key(TRIAL))
        val folderCell = layout.gridItems.single { it.ref == folderId }
        assertEquals(Triple(0, 0, 5), Triple(folderCell.page, folderCell.x, folderCell.y))
        assertEquals(2, layout.gridPageCount)

        removeActivities(TRIAL)
        shadowOf(launcherApps).notifyPackageRemoved(TRIAL)
        until("the trial app off the grid pages") { layout.gridItems.none { it.ref == key(TRIAL) } }

        assertEquals(1, layout.gridPageCount)
        assertNull(layout.dock[2])
        assertTrue(graph.rings.state.value.values.none { key(TRIAL) in it.keys || it.frontKey == key(TRIAL) })
        // The folder is gone and Mail has its cell.
        assertFalse(folderId in layout.folders)
        assertEquals(folderCell.copy(ref = key(MAIL)), layout.gridItems.single { it.id == folderCell.id })
        until("the model without it") { vm.model.value.apps.none { it.key == key(TRIAL) } }
        assertEquals(1, vm.model.value.layout.gridPageCount)

        // Installed again, it's a new app (NewAppsToHome forgot it): back on Home, in the cell it freed.
        installNow(TRIAL)
        until("the trial app back on Home") { layout.gridItems.any { it.ref == key(TRIAL) } }
        val back = layout.gridItems.single { it.ref == key(TRIAL) }
        assertEquals(Triple(1, 0, 0), Triple(back.page, back.x, back.y))
        assertEquals(1, layout.drawerOrder.count { it == key(TRIAL) })
    }

    @Test
    fun aHiddenApp_keepsItsCell_andIsNeverTakenOff() {
        val vm = startedWith(MAIL, NOTES, MUSIC)
        vm.gridAdd(key(MAIL))
        val mailCell = layout.gridItems.single { it.ref == key(MAIL) }
        vm.setHidden(key(MAIL), true)
        until("the model hiding it") { vm.model.value.grid.none { (it.content as? GridContent.App)?.app?.key == key(MAIL) } }
        assertTrue(mailCell in layout.gridItems)

        // New items don't go in its cell, and a drop there is refused (no folder made with it).
        assertEquals(0, vm.gridAdd(key(NOTES)))
        val notes = layout.gridItems.single { it.ref == key(NOTES) }
        assertEquals(1 to 0, notes.x to notes.y)
        assertEquals(MoveResult.REFUSED, vm.moveItem(key(NOTES), ItemSource.Grid(notes.id), DropSpot.Cell(0, 0)))
        assertTrue(layout.folders.isEmpty())

        // Another app uninstalled: the hidden one stays where it is.
        removeActivities(MUSIC)
        shadowOf(launcherApps).notifyPackageRemoved(MUSIC)
        until("Music off the ring") { graph.rings.state.value.values.none { key(MUSIC) in it.keys } }
        assertTrue(mailCell in layout.gridItems)
        assertTrue(key(MAIL) in ring(ring1)!!.keys)

        vm.setHidden(key(MAIL), false)
        until("the model showing it again") { vm.model.value.grid.any { it.item == mailCell } }
    }

    @Test
    fun whileTheLayoutIsLocked_nothingMoves() {
        val vm = startedWith(MAIL, NOTES, MUSIC)
        vm.gridAdd(key(MAIL))
        val mail = layout.gridItems.single()
        vm.updateSettings { it.copy(lockLayout = true) }
        val before = layout
        val ringsBefore = graph.rings.state.value

        assertEquals(MoveResult.REFUSED, vm.moveItem(key(MAIL), ItemSource.Grid(mail.id), DropSpot.Cell(2, 3)))
        assertEquals(MoveResult.REFUSED, vm.moveItem(key(NOTES), ItemSource.Ring(ring1), DropSpot.Dock(0)))
        assertEquals(MoveResult.REFUSED, vm.moveItem(key(MUSIC), ItemSource.Drawer, DropSpot.Cell(0, 1)))
        assertEquals(emptyList<Int>(), vm.removeGridPage(0))
        assertEquals(before, layout)
        assertEquals(ringsBefore, graph.rings.state.value)
        // The screen tests' fakes refuse it the same way.
        val fake = Fixtures.planMove(before, ringsBefore, key(MAIL), ItemSource.Grid(mail.id), DropSpot.Cell(2, 3), graph.settings.state.value)
        assertEquals(MoveResult.REFUSED, (fake as? LayoutMoves.Result.Failed)?.reason)

        vm.updateSettings { it.copy(lockLayout = false) }
        assertEquals(MoveResult.MOVED, vm.moveItem(key(MAIL), ItemSource.Grid(mail.id), DropSpot.Cell(2, 3)))
        assertEquals(mail.copy(x = 2, y = 3), layout.gridItems.single())
    }

    /**
     * Edits count hidden apps as not showing (HomeViewModel.editContext): a full ring makes room
     * for an added app by giving up a hidden app's place, and a hidden dock app gives its slot up
     * to a dropped app instead of swapping into the ring. The screen tests' fakes
     * ([Fixtures.planMove]) work the move out the same way.
     */
    @Test
    fun edits_countHiddenAppsAsNotShowing_likeTheScreenTestsFakes() {
        val others = (0..9).map { "com.example.app$it" }
        val vm = startedWith(MESSAGES, CHROME, *others.toTypedArray())
        val full = ring(ring1)!!
        assertEquals(others.map { key(it) }, full.keys)

        // The ring shows its ten apps: there's no room for Chrome.
        vm.ringAdd(ring1, afterKey = key(others[0]), newKey = key(CHROME))
        assertEquals(full, ring(ring1))

        // One of them hidden: it gives its place up to Chrome.
        vm.setHidden(key(others[3]), true)
        vm.ringAdd(ring1, afterKey = key(others[0]), newKey = key(CHROME))
        val expected = listOf(others[0], CHROME) + others.drop(1).filter { it != others[3] }
        assertEquals(expected.map { key(it) }, ring(ring1)?.keys)

        // Messages hidden in the dock: an app dropped on its slot takes it, and Messages doesn't
        // take the dropped app's place on the ring.
        vm.setHidden(key(MESSAGES), true)
        val dragged = key(others[5])
        val from = ItemSource.Ring(ring1)
        val to = DropSpot.Dock(0)
        val fake = Fixtures.planMove(layout, graph.rings.state.value, dragged, from, to, graph.settings.state.value, graph.apps.apps.value.orEmpty())
        assertEquals(MoveResult.MOVED, vm.moveItem(dragged, from, to))
        assertEquals(dragged, layout.dock[0])
        assertTrue(key(MESSAGES) !in ring(ring1)!!.keys)
        assertTrue(dragged !in ring(ring1)!!.keys)
        val moved = fake as LayoutMoves.Result.Moved
        assertEquals(moved.layout, layout)
        assertEquals(moved.rings, graph.rings.state.value)
    }

    /** A work profile of the phone's user, as AppRepositoryTest adds one. */
    private fun workProfile(): UserHandle {
        val userManager = app.getSystemService(UserManager::class.java)
        shadowOf(userManager).addProfile(Process.myUid() / PER_USER_RANGE, WORK_USER, "Work", FLAG_PROFILE or FLAG_MANAGED_PROFILE)
        return UserHandle.getUserHandleForUid(WORK_USER * PER_USER_RANGE)
    }

    /**
     * With a work profile (the Apps screen has Personal and Work tabs), the Apps screen's folders,
     * which are on the Personal tab, take no work apps: adding only work apps to one changes
     * nothing, and of a mix only the personal apps go in. A Home folder takes a work app.
     */
    @Test
    fun appsScreenFolders_takeNoWorkApps_homeFoldersDo() {
        val work = workProfile()
        shadowOf(launcherApps).addActivity(work, activity(OFFICE, user = work))
        val vm = startedWith(CHROME, GMAIL, MAPS, MAIL, NOTES)
        until("the work app in the model") { vm.model.value.apps.any { it.isWork } }
        val office = vm.model.value.apps.single { it.isWork }.key
        val google = layout.folders.values.single { it.name == "Google" }
        assertTrue(google.id in layout.drawerFolderIds)
        until("the work app in the Apps screen") { office in layout.drawerOrder }

        val before = layout
        vm.folderAdd(google.id, listOf(office))
        assertSame(before, layout)

        vm.folderAdd(google.id, listOf(office, key(MAIL)))
        assertEquals(google.keys + key(MAIL), layout.folders.getValue(google.id).keys)
        assertTrue(key(MAIL) !in layout.drawerOrder)
        // The work app keeps its place on the Work tab.
        assertTrue(office in layout.drawerOrder)
        until("the model showing both") { vm.model.value.folders[google.id]?.apps?.any { it.key == key(MAIL) } == true }
        assertTrue(ProfileTabs.items(vm.model.value.drawer, work = true).any { it.id == office })

        // A Home folder may hold work apps (they're shortcuts there).
        val home = vm.folderCreate("Home", listOf(key(NOTES), key(CHROME)), inDrawer = false)
        assertFalse(home in layout.drawerFolderIds)
        vm.folderAdd(home, listOf(office))
        assertEquals(listOf(key(NOTES), key(CHROME), office), layout.folders.getValue(home).keys)
    }

    /**
     * An Apps screen folder that still holds a work app saved before the tabs shows only its
     * personal apps, and dragging one of them inside the open folder puts it where it was let go:
     * the places count the apps the folder shows, not the work app that shows on the Work tab.
     */
    @Test
    fun appsScreenFolder_withAWorkAppSavedInIt_rearrangesTheAppsItShows() {
        val work = workProfile()
        shadowOf(launcherApps).addActivity(work, activity(OFFICE, user = work))
        val vm = startedWith(CHROME, GMAIL, MAPS)
        until("the work app in the model") { vm.model.value.apps.any { it.isWork } }
        val office = vm.model.value.apps.single { it.isWork }.key
        val google = layout.folders.values.single { it.name == "Google" }
        val (p0, p1, p2) = google.keys
        // As saved before the tabs: the work app second in the folder, out of the Apps screen's order.
        graph.layout.update { l ->
            l.copy(
                folders = l.folders + (google.id to google.copy(keys = listOf(p0, office, p1, p2))),
                drawerOrder = l.drawerOrder - office,
            )
        }
        fun shown() = vm.model.value.folders.getValue(google.id).apps.map { it.key }
        until("the folder without the work app") { shown() == listOf(p0, p1, p2) }

        // p0 onto the 2nd place, then p1 onto the last.
        assertEquals(MoveResult.MOVED, vm.moveItem(p0, ItemSource.InFolder(google.id), DropSpot.FolderPos(google.id, 1)))
        until("p0 after p1") { shown() == listOf(p1, p0, p2) }
        assertEquals(MoveResult.MOVED, vm.moveItem(p1, ItemSource.InFolder(google.id), DropSpot.FolderPos(google.id, 2)))
        until("p1 last") { shown() == listOf(p0, p2, p1) }
        // The work app stays saved in the folder, and loose on the Work tab.
        assertEquals(listOf(office, p0, p2, p1), layout.folders.getValue(google.id).keys)
        assertTrue(ProfileTabs.items(vm.model.value.drawer, work = true).any { it.id == office })
    }

    private companion object {
        // A work profile (UserInfo's hidden flags).
        const val WORK_USER = 10
        const val PER_USER_RANGE = 100_000
        const val FLAG_MANAGED_PROFILE = 0x20
        const val FLAG_PROFILE = 0x1000

        // Stock Galaxy packages that first-run set-up knows (DefaultRingApps, DefaultLayout).
        const val CAMERA = "com.sec.android.app.camera"
        const val PLAY_STORE = "com.android.vending"
        const val GMAIL = "com.google.android.gm"
        const val MAPS = "com.google.android.apps.maps"
        const val MESSAGES = "com.samsung.android.messaging"
        const val CHROME = "com.android.chrome"

        // Other apps.
        const val MAIL = "com.example.mail"
        const val NOTES = "com.example.notes"
        const val MUSIC = "com.example.music"
        const val TRIAL = "com.example.trial"
        const val NEW_APP = "com.example.newapp"
        const val OFFICE = "com.example.office"
    }
}
