package com.homebase.launcher.testing

import android.content.ComponentName
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.os.Process
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.captureToImage
import com.homebase.launcher.HomePages
import com.homebase.launcher.LayoutMoves
import com.homebase.launcher.LayoutOps
import com.homebase.launcher.R
import com.homebase.launcher.buildHomeModel
import com.homebase.launcher.data.AppEntry
import com.homebase.launcher.data.DrawerSort
import com.homebase.launcher.data.Folder
import com.homebase.launcher.data.GridItem
import com.homebase.launcher.data.HomeLayout
import com.homebase.launcher.data.HomeSettings
import com.homebase.launcher.data.SavedRing
import com.homebase.launcher.ui.HomeActions
import com.homebase.launcher.ui.HomeModel
import com.homebase.launcher.ui.ItemSource
import com.homebase.launcher.ui.dnd.DropSpot
import com.homebase.launcher.ui.dnd.MoveResult
import com.homebase.launcher.ui.drawer.ProfileTabs
import java.io.File
import org.robolectric.RuntimeEnvironment

/**
 * Shared test data: fake apps with generated icons, a realistic [HomeModel], a [HomeActions]
 * that records calls, layout edits the way HomeViewModel makes them (for fakes that keep a live
 * layout), a wallpaper-like background and screenshot saving.
 *
 * Robolectric tests run on an S26+-sized screen: `@Config(sdk = [36], qualifiers = "w384dp-h832dp-420dpi")`
 * with `@GraphicsMode(GraphicsMode.Mode.NATIVE)`. Screenshots go to app/build/screenshots/.
 */
object Fixtures {

    /** Fake apps "<prefix>1".."<prefix>N" with coloured rounded-square icons. Keys are "<prefix><i>". */
    fun fakeApps(prefix: String, count: Int, hueOffset: Float = 0f): List<AppEntry> = (0 until count).map { i ->
        val size = 192
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.color = android.graphics.Color.HSVToColor(floatArrayOf((hueOffset + i * 360f / count) % 360f, 0.55f, 0.95f))
        canvas.drawRoundRect(RectF(4f, 4f, size - 4f, size - 4f), 64f, 64f, paint)
        paint.color = android.graphics.Color.WHITE
        paint.textSize = 64f
        paint.textAlign = Paint.Align.CENTER
        canvas.drawText("$prefix${i + 1}", size / 2f, size / 2f + 22f, paint)
        AppEntry(
            key = "$prefix$i#0",
            component = ComponentName("test.$prefix$i", "test.$prefix$i.Main"),
            user = Process.myUserHandle(),
            label = "$prefix${i + 1}",
            icon = bitmap.asImageBitmap(),
        )
    }

    val ringA = fakeApps("A", 10)
    val ringB = fakeApps("B", 12, hueOffset = 15f)
    val dockApps = fakeApps("D", 4, hueOffset = 200f)
    val others = fakeApps("C", 24, hueOffset = 100f)
    val allApps: List<AppEntry> = (ringA + ringB + dockApps + others).sortedBy { it.label }

    /** A drawer folder holding C1..C5. */
    val folder = Folder(id = "folder:test", name = "Tools", keys = others.take(5).map { it.key })

    fun layout(
        gridItems: List<GridItem> = emptyList(),
        drawerSort: DrawerSort = DrawerSort.CUSTOM,
    ) = HomeLayout(
        initialized = true,
        dock = dockApps.map { it.key },
        folders = mapOf(folder.id to folder),
        drawerOrder = listOf(folder.id),
        drawerSort = drawerSort,
        gridItems = gridItems,
    )

    /** The home screen as a real user would have it: two full rings, a dock, a folder in the drawer. */
    fun model(
        layout: HomeLayout = layout(),
        settings: HomeSettings = HomeSettings(),
        badges: Map<String, Int> = mapOf(ringA[0].badgeKey to 3, dockApps[0].badgeKey to 12),
    ): HomeModel = buildHomeModel(
        apps = allApps,
        saved = mapOf(
            HomePages.rings[0].id to SavedRing(ringA.map { it.key }, ringA[0].key),
            HomePages.rings[1].id to SavedRing(ringB.map { it.key }, ringB[0].key),
        ),
        layout = layout,
        settings = settings,
        badges = badges,
    )

    /**
     * What layout edits need besides the saved layout, as HomeViewModel.editContext builds it: the
     * apps that show are [apps] (the installed ones) less [settings]' hidden apps, the grid pages'
     * size, the name of a folder made by dropping an app onto another, and the apps the Apps
     * screen's folders don't show (the work apps, with the Personal and Work tabs).
     */
    fun editContext(settings: HomeSettings, apps: List<AppEntry> = allApps): LayoutMoves.Context = LayoutMoves.Context(
        shown = apps.mapNotNullTo(HashSet()) { app -> app.key.takeIf { it !in settings.hiddenApps } },
        columns = settings.gridColumns,
        rows = settings.gridRows,
        folderName = RuntimeEnvironment.getApplication().getString(R.string.drawer_new_folder),
        notInAppsScreenFolders = ProfileTabs.notInAppsScreenFolders(apps),
    )

    /**
     * A drag and drop move as HomeViewModel.moveItem makes it, minus the disk: refused while the
     * home screen layout is locked (except an app changing places inside its own Apps screen
     * folder), otherwise worked out by [LayoutMoves.plan] with [editContext].
     * Fakes that keep a live layout apply a [LayoutMoves.Result.Moved] to it.
     */
    fun planMove(
        layout: HomeLayout,
        rings: Map<Int, SavedRing>,
        ref: String,
        from: ItemSource,
        to: DropSpot,
        settings: HomeSettings,
        apps: List<AppEntry> = allApps,
    ): LayoutMoves.Result = if (
        settings.lockLayout &&
        !(to is DropSpot.FolderPos && from is ItemSource.InFolder && to.folderId == from.folderId && LayoutOps.inAppsScreen(layout, from))
    ) {
        LayoutMoves.Result.Failed(MoveResult.REFUSED)
    } else {
        LayoutMoves.plan(layout, rings, ref, from, to, editContext(settings, apps))
    }

    /** A sunset-like gradient standing in for the system wallpaper. */
    val Wallpaper = Brush.verticalGradient(
        0f to Color(0xFF3B4A63),
        0.45f to Color(0xFF8A7F78),
        0.5f to Color(0xFFE0A15A),
        0.55f to Color(0xFF4F5560),
        1f to Color(0xFF1F1E1A),
    )
}

/** Records what the home screen asked for. */
open class RecordingActions : HomeActions {
    val calls = mutableListOf<String>()
    val launched = mutableListOf<String>()

    override fun launch(app: AppEntry, bounds: Rect) {
        launched += app.label
        calls += "launch:${app.label}"
    }
    override fun expandNotifications() {
        calls += "expandNotifications"
    }
    override fun openHomeSettings() {
        calls += "openHomeSettings"
    }
    override fun ringFrontChanged(pageId: Int, key: String) {
        calls += "front:$pageId:$key"
    }
}

/** Saves this node as app/build/screenshots/<name>.png. */
fun SemanticsNodeInteraction.saveAs(name: String) = captureToImage().asAndroidBitmap().saveAs(name)

/** Saves this bitmap as app/build/screenshots/<name>.png. */
fun Bitmap.saveAs(name: String) {
    val dir = File("build/screenshots").apply { mkdirs() }
    File(dir, "$name.png").outputStream().use { compress(Bitmap.CompressFormat.PNG, 100, it) }
}
