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
import com.homebase.launcher.buildHomeModel
import com.homebase.launcher.data.AppEntry
import com.homebase.launcher.data.Folder
import com.homebase.launcher.data.HomeLayout
import com.homebase.launcher.data.HomeSettings
import com.homebase.launcher.data.SavedRing
import com.homebase.launcher.ui.HomeModel
import com.homebase.launcher.ui.HomeScreenContent
import com.homebase.launcher.ui.HomeUiState
import com.homebase.launcher.testing.Fixtures
import com.homebase.launcher.testing.RecordingActions
import kotlinx.coroutines.CoroutineScope
import org.robolectric.RuntimeEnvironment

/**
 * [RecordingActions] that also keeps a live layout, so folder edits (rename, colour, add, remove
 * and dissolve) show up on screen the way HomeViewModel would make them, without a view model.
 */
class FakeHomeActions(
    layout: HomeLayout = Fixtures.layout(),
    settings: HomeSettings = HomeSettings(),
    /** Ring 1's apps; the ring holds up to 10, so fewer leaves room for "Add next to it". */
    private val ring1: List<AppEntry> = Fixtures.ringA,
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
            apps = Fixtures.allApps,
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
    override fun gridAdd(ref: String, spanX: Int, spanY: Int): Boolean {
        calls += "gridAdd:$ref"
        return gridHasRoom
    }
    override fun gridRemove(itemId: String) {
        calls += "gridRemove:$itemId"
    }

    override fun folderCreate(name: String, keys: List<String>, inDrawer: Boolean): String {
        calls += "folderCreate:$name:${keys.joinToString(",")}:$inDrawer"
        val folder = Folder(NEW_FOLDER, name, 0, keys)
        layout = layout.copy(
            folders = layout.folders + (folder.id to folder),
            drawerOrder = if (inDrawer) layout.drawerOrder + folder.id else layout.drawerOrder,
        )
        return folder.id
    }
    override fun folderRename(folderId: String, name: String) {
        calls += "folderRename:$folderId:$name"
        update(folderId) { it.copy(name = name) }
    }
    override fun folderSetColor(folderId: String, color: Int) {
        calls += "folderColor:$folderId:$color"
        update(folderId) { it.copy(color = color) }
    }
    override fun folderAdd(folderId: String, keys: List<String>) {
        calls += "folderAdd:$folderId:${keys.joinToString(",")}"
        update(folderId) { it.copy(keys = (it.keys + keys).distinct()) }
    }
    override fun folderRemove(folderId: String, key: String) {
        calls += "folderRemove:$folderId:$key"
        val folder = layout.folders[folderId] ?: return
        val left = folder.keys - key
        layout = if (left.size > 1) {
            layout.copy(folders = layout.folders + (folderId to folder.copy(keys = left)))
        } else {
            // Like HomeViewModel: a folder left with one app is dissolved and the app takes its place.
            layout.copy(folders = layout.folders - folderId, drawerOrder = layout.drawerOrder.mapNotNull { if (it == folderId) left.firstOrNull() else it })
        }
    }

    override fun shortcutsFor(app: AppEntry): List<ShortcutInfo> = shortcuts
    override fun startShortcut(shortcut: ShortcutInfo, bounds: Rect) {
        calls += "shortcut:${shortcut.id}"
    }
    override fun shortcutIcon(shortcut: ShortcutInfo, sizePx: Int): ImageBitmap = shortcutIconBitmap(shortcut.rank, sizePx)
    override fun hasWidgets(app: AppEntry): Boolean = app.packageName in widgetPackages
    override fun canUninstall(app: AppEntry): Boolean = uninstallable

    private fun update(folderId: String, transform: (Folder) -> Folder) {
        val f = layout.folders[folderId] ?: return
        layout = layout.copy(folders = layout.folders + (folderId to transform(f)))
    }

    companion object {
        const val NEW_FOLDER = "folder:new"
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
            pagerState = rememberPagerState(pageCount = { HomePages.PAGE_COUNT })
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
