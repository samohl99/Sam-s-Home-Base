package com.homebase.launcher

import com.homebase.launcher.testing.Fixtures
import com.homebase.launcher.testing.InstalledApps
import com.homebase.launcher.ui.ItemSource
import com.homebase.launcher.ui.dnd.DropSpot
import com.homebase.launcher.ui.dnd.MoveResult
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * "Lock Home screen layout" locks the home screen, not the Apps screen: the real [HomeViewModel]
 * still lets an app change places inside its own Apps screen folder while it's on, and refuses
 * everything else, a home screen folder's apps changing places included. The screen tests' fakes
 * ([Fixtures.planMove]) answer the same.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class LockedLayoutFolderMovesTest {

    private val installed = InstalledApps()

    @Before
    fun setUp() = installed.start()

    @After
    fun tearDown() = installed.stop()

    private fun key(pkg: String) = installed.key(pkg)

    @Test
    fun whileLocked_onlyAnAppsScreenFoldersOwnAppsChangePlaces() {
        val vm = installed.startedWith(CHROME, GMAIL, MAPS, NOTES, MUSIC, NEWS)
        // First-run set-up made the Apps screen's "Google" folder; a home screen folder of two more.
        val google = installed.layout.folders.values.single { it.name == "Google" }
        assertEquals(listOf(CHROME, GMAIL, MAPS).map(::key), google.keys)
        val home = vm.folderCreate("Home", listOf(key(NOTES), key(MUSIC)), inDrawer = false)
        vm.updateSettings { it.copy(lockLayout = true) }

        // Gmail to the front of its Apps screen folder: allowed, and saved.
        val inGoogle = ItemSource.InFolder(google.id)
        assertMoves(vm, MoveResult.MOVED, key(GMAIL), inGoogle, DropSpot.FolderPos(google.id, 0))
        assertEquals(listOf(GMAIL, CHROME, MAPS).map(::key), installed.layout.folders.getValue(google.id).keys)

        // Anything that would change the home screen is refused: out of the folder onto Home...
        val before = installed.layout
        val rings = installed.graph.rings.state.value
        assertMoves(vm, MoveResult.REFUSED, key(MAPS), inGoogle, DropSpot.Cell(3, 5))
        assertMoves(vm, MoveResult.REFUSED, key(MAPS), inGoogle, DropSpot.Dock(1))
        assertMoves(vm, MoveResult.REFUSED, key(MAPS), inGoogle, DropSpot.Ring(HomePages.rings[0].id, 0))
        // ...into another folder's places...
        assertMoves(vm, MoveResult.REFUSED, key(MAPS), inGoogle, DropSpot.FolderPos(home, 0))
        // ...and a home screen folder's own apps changing places.
        assertMoves(vm, MoveResult.REFUSED, key(MUSIC), ItemSource.InFolder(home), DropSpot.FolderPos(home, 0))
        assertEquals(before, installed.layout)
        assertEquals(rings, installed.graph.rings.state.value)

        // Unlocked, the home screen folder's apps change places again.
        vm.updateSettings { it.copy(lockLayout = false) }
        assertMoves(vm, MoveResult.MOVED, key(MUSIC), ItemSource.InFolder(home), DropSpot.FolderPos(home, 0))
        assertEquals(listOf(MUSIC, NOTES).map(::key), installed.layout.folders.getValue(home).keys)
    }

    /** [vm] moves [ref] from [from] to [to] with [result], and the screen tests' fakes would have answered the same. */
    private fun assertMoves(vm: HomeViewModel, result: MoveResult, ref: String, from: ItemSource, to: DropSpot) {
        val apps = installed.graph.apps.apps.value.orEmpty()
        val settings = installed.graph.settings.state.value
        val fake = Fixtures.planMove(installed.layout, installed.graph.rings.state.value, ref, from, to, settings, apps)
        assertEquals("$ref to $to", result, vm.moveItem(ref, from, to))
        val faked = (fake as? LayoutMoves.Result.Failed)?.reason ?: MoveResult.MOVED
        assertEquals("the fakes: $ref to $to", result, faked)
    }

    private companion object {
        // Stock packages first-run set-up puts in the Apps screen's "Google" folder (DefaultLayout).
        const val CHROME = "com.android.chrome"
        const val GMAIL = "com.google.android.gm"
        const val MAPS = "com.google.android.apps.maps"

        // Other apps.
        const val NOTES = "com.example.notes"
        const val MUSIC = "com.example.music"
        const val NEWS = "com.example.news"
    }
}
