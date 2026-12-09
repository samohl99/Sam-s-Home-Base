package com.homebase.launcher.ui.popup

import android.content.Intent
import android.content.pm.ShortcutInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.unit.dp
import com.homebase.launcher.HomePages
import com.homebase.launcher.LayoutMoves
import com.homebase.launcher.LayoutOps
import com.homebase.launcher.buildHomeModel
import com.homebase.launcher.data.AppEntry
import com.homebase.launcher.data.HomeLayout
import com.homebase.launcher.data.HomeSettings
import com.homebase.launcher.data.SavedRing
import com.homebase.launcher.ui.CreatedFolder
import com.homebase.launcher.ui.HomeModel
import com.homebase.launcher.ui.HomeScreenContent
import com.homebase.launcher.ui.HomeUiState
import com.homebase.launcher.ui.ItemSource
import com.homebase.launcher.ui.drawer.ProfileTabs
import com.homebase.launcher.testing.Fixtures
import com.homebase.launcher.testing.RecordingActions
import kotlinx.coroutines.CoroutineScope
import org.robolectric.RuntimeEnvironment

/**
 * [RecordingActions] that also keeps a live layout for folders: folder edits (create, rename,
 * colour, add, remove and dissolve) go through [LayoutOps], the same functions HomeViewModel
 * saves, so they show up on screen exactly as on the phone. Ring, dock and widget page edits are
 * only recorded (the rings and dock stay as given; [gridAdd] answers [gridHasRoom]).
 */
class FakeHomeActions(
    layout: HomeLayout = Fixtures.layout(),
    settings: HomeSettings = HomeSettings(),
    /** Ring 1's apps; the ring holds up to 10, so fewer leaves room for "Add next to it". */
    private val ring1: List<AppEntry> = Fixtures.ringA,
    /** Every app on the phone (work apps give the Apps screen its Personal and Work tabs). */
    private val apps: List<AppEntry> = Fixtures.allApps,
) : RecordingActions() {
    var layout by mutableStateOf(layout)
    var settings by mutableStateOf(settings)

    /** Returned for every app by [shortcutsFor]. */
    @Volatile var shortcuts: List<ShortcutInfo> = emptyList()

    /** Packages that have widgets. */
    @Volatile var widgetPackages: Set<String> = emptySet()

    @Volatile var uninstallable = true
    @Volatile var gridHasRoom = true

    /** The model as HomeViewModel would build it now (reading it in composition follows changes). */
    val model: HomeModel
        get() = buildHomeModel(
            apps = apps,
            saved = mapOf(
                HomePages.rings[0].id to SavedRing(ring1.map { it.key }, ring1.first().key),
                HomePages.rings[1].id to SavedRing(Fixtures.ringB.map { it.key }, Fixtures.ringB.first().key),
            ),
            layout = layout,
            settings = settings,
            badges = mapOf(Fixtures.ringA[0].badgeKey to 3),
        )

    override fun openAppInfo(app: AppEntry) {
        calls += "appInfo:${app.label}"
    }
    override fun uninstall(app: AppEntry) {
        calls += "uninstall:${app.label}"
    }
    override fun ringReplace(pageId: Int, oldKey: String, newKey: String) {
        calls += "ringReplace:$pageId:$oldKey:$newKey"
    }
    override fun ringAdd(pageId: Int, afterKey: String?, newKey: String) {
        calls += "ringAdd:$pageId:$afterKey:$newKey"
    }
    override fun ringRemove(pageId: Int, key: String) {
        calls += "ringRemove:$pageId:$key"
    }
    override fun dockSet(slot: Int, key: String?) {
        calls += "dock:$slot:$key"
    }
    override fun gridAdd(ref: String, spanX: Int, spanY: Int, page: Int?): Int? {
        calls += "gridAdd:$ref"
        return if (gridHasRoom) 0 else null
    }
    override fun gridRemove(itemId: String) {
        calls += "gridRemove:$itemId"
    }

    /**
     * What [LayoutOps] needs to know, as HomeViewModel works it out: the apps that show (and those
     * the Apps screen's folders don't), the grid size.
     */
    val editContext: LayoutMoves.Context
        get() = LayoutMoves.Context(
            shown = apps.map { it.key }.filterTo(HashSet()) { it !in settings.hiddenApps },
            columns = settings.gridColumns,
            rows = settings.gridRows,
            folderName = "Folder",
            notInAppsScreenFolders = ProfileTabs.notInAppsScreenFolders(apps),
        )

    override fun folderCreate(name: String, keys: List<String>, inDrawer: Boolean): String {
        calls += "folderCreate:$name:${keys.joinToString(",")}:$inDrawer"
        val created = LayoutOps.folderCreate(layout, name, keys, inDrawer, editContext, { NEW_FOLDER }, { NEW_ITEM }) ?: return ""
        layout = created.layout
        return created.folder.folderId
    }
    override fun folderCreateFromSelection(name: String, keys: List<String>, source: ItemSource): CreatedFolder? {
        calls += "folderCreateFromSelection:$name:${keys.joinToString(",")}:$source"
        val created = LayoutOps.folderCreateFromSelection(layout, name, keys, source, editContext, { NEW_FOLDER }, { NEW_ITEM }) ?: return null
        layout = created.layout
        return created.folder
    }
    override fun folderRename(folderId: String, name: String) {
        calls += "folderRename:$folderId:$name"
        layout = LayoutOps.folderRename(layout, folderId, name)
    }
    override fun folderSetColor(folderId: String, color: Int) {
        calls += "folderColor:$folderId:$color"
        layout = LayoutOps.folderSetColor(layout, folderId, color)
    }
    override fun folderAdd(folderId: String, keys: List<String>) {
        calls += "folderAdd:$folderId:${keys.joinToString(",")}"
        layout = LayoutOps.folderAdd(layout, folderId, keys)
    }
    override fun folderRemove(folderId: String, key: String) {
        calls += "folderRemove:$folderId:$key"
        layout = LayoutOps.folderRemove(layout, folderId, key)
    }
    override fun folderRemoveApps(folderId: String, keys: Set<String>) {
        calls += "folderRemoveApps:$folderId:${keys.joinToString(",")}"
        layout = LayoutOps.folderRemoveApps(layout, folderId, keys)
    }
    override fun folderDelete(folderId: String) {
        calls += "folderDelete:$folderId"
        layout = LayoutOps.folderDelete(layout, folderId)
    }

    override fun shortcutsFor(app: AppEntry): List<ShortcutInfo> = shortcuts
    override fun startShortcut(shortcut: ShortcutInfo, bounds: Rect) {
        calls += "shortcut:${shortcut.id}"
    }
    override fun shortcutIcon(shortcut: ShortcutInfo, sizePx: Int): ImageBitmap = shortcutIconBitmap(shortcut.rank, sizePx)
    override fun hasWidgets(app: AppEntry): Boolean = app.packageName in widgetPackages
    override fun canUninstall(app: AppEntry): Boolean = uninstallable

    companion object {
        /** Id of every folder the fake makes, and of the widget page item it goes in. */
        const val NEW_FOLDER = "folder:new"
        const val NEW_ITEM = "item:new"
    }
}

/** Real [ShortcutInfo]s, as an app would publish them. */
fun fakeShortcut(id: String, label: String, rank: Int, longLabel: String = label): ShortcutInfo =
    ShortcutInfo.Builder(RuntimeEnvironment.getApplication(), id)
        .setShortLabel(label)
        .setLongLabel(longLabel)
        .setRank(rank)
        .setIntent(Intent(Intent.ACTION_VIEW).setPackage("test.A0"))
        .build()

private fun shortcutIconBitmap(seed: Int, sizePx: Int): ImageBitmap {
    val size = sizePx.coerceAtLeast(8)
    val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    paint.color = android.graphics.Color.HSVToColor(floatArrayOf((seed * 70f + 200f) % 360f, 0.5f, 0.9f))
    Canvas(bitmap).drawCircle(size / 2f, size / 2f, size / 2f, paint)
    return bitmap.asImageBitmap()
}

/**
 * An app in a picker grid (not the same app's icon on the home screen behind, which has a
 * content description).
 */
fun pickerCell(label: String): SemanticsMatcher =
    hasText(label) and hasClickAction() and SemanticsMatcher.keyNotDefined(SemanticsProperties.ContentDescription)

/** The home screen with [actions]' live model, on the test wallpaper, like HomeScreenTest. */
class HomeHarness(val compose: ComposeContentTestRule, val actions: FakeHomeActions, val ui: HomeUiState = HomeUiState()) {
    lateinit var scope: CoroutineScope
    lateinit var pagerState: PagerState

    fun show() {
        compose.setContent {
            pagerState = rememberPagerState(pageCount = { HomePages.pageCount(actions.model.layout, ui) })
            scope = rememberCoroutineScope()
            HomeScreenContent(
                model = actions.model,
                ui = ui,
                pagerState = pagerState,
                actions = actions,
                modifier = Modifier
                    .fillMaxSize()
                    .background(Fixtures.Wallpaper)
                    .padding(top = 39.dp, bottom = 17.dp),
            )
        }
        compose.waitForIdle()
    }

    fun runOnUi(block: () -> Unit) {
        compose.runOnUiThread(block)
        compose.waitForIdle()
    }

    /**
     * The window bounds of the icon (60dp square at the top of the item) of the only item
     * described as [label], or null when there isn't exactly one on screen.
     */
    fun iconAnchor(label: String): Rect? {
        val nodes = compose.onAllNodesWithContentDescription(label).fetchSemanticsNodes()
        val node = nodes.singleOrNull() ?: return null
        val b = node.boundsInWindow
        val icon = with(compose.density) { 60.dp.toPx() }
        return Rect(b.center.x - icon / 2, b.top, b.center.x + icon / 2, b.top + icon)
    }

    /** Waits for background loading (shortcuts, widgets) to show [text]. */
    fun waitForText(text: String) {
        compose.waitUntil(5_000) { compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }
    }

    fun waitForDescription(text: String) {
        compose.waitUntil(5_000) { compose.onAllNodesWithContentDescription(text).fetchSemanticsNodes().isNotEmpty() }
    }
}
