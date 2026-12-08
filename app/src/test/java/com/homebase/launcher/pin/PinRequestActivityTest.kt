package com.homebase.launcher.pin

import android.app.Activity
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.ComponentName
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.LauncherApps
import android.content.pm.ShortcutInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.drawable.Icon
import android.os.Bundle
import android.os.Process
import android.os.UserManager
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import com.homebase.launcher.LauncherGraph
import com.homebase.launcher.data.GridItem
import com.homebase.launcher.data.HomeLayout
import com.homebase.launcher.data.Refs
import com.homebase.launcher.testing.saveAs
import com.homebase.launcher.widgets.WidgetSystem
import java.lang.reflect.Proxy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Other apps' "Add to Home screen" requests end to end: the system's request (played by
 * [FakePinRequest]) reaches [PinRequestActivity], its card shows the item, and "Add" saves it in
 * the layout before accepting; "Cancel", a withdrawn request or a refused bind leave nothing behind.
 * Widgets are hosted by the real WidgetHostManager over [WidgetSystem]'s fake system side.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w384dp-h832dp-420dpi", shadows = [WidgetSystem.Host::class, WidgetSystem.Manager::class])
class PinRequestActivityTest {

    @get:Rule
    val compose = createEmptyComposeRule()

    private val app = RuntimeEnvironment.getApplication()
    private val graph get() = LauncherGraph.get(app)
    private val appWidgetManager = AppWidgetManager.getInstance(app)
    private val serial = app.getSystemService(UserManager::class.java).getSerialNumberForUser(Process.myUserHandle())
    private val existing = GridItem("item:a", "com.example/.Main#$serial", 0, 0)

    @Before
    fun setUp() {
        WidgetSystem.reset()
        graph.layout.update { HomeLayout(initialized = true, gridItems = listOf(existing)) }
    }

    private fun launch(request: FakePinRequest, action: String): ActivityController<PinRequestActivity> =
        Robolectric.buildActivity(PinRequestActivity::class.java, request.intent(action)).setup()

    private fun waitForText(text: String) {
        compose.waitUntil(5_000) { compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }
    }

    // ---- The manifest ----

    @Test
    fun bothRequests_reachThePinActivity() {
        for (action in listOf(LauncherApps.ACTION_CONFIRM_PIN_SHORTCUT, LauncherApps.ACTION_CONFIRM_PIN_APPWIDGET)) {
            val found = app.packageManager.queryIntentActivities(Intent(action).setPackage(app.packageName), 0)
            val info = found.single().activityInfo
            assertEquals(action, PinRequestActivity::class.java.name, info.name)
            assertTrue(action, info.exported)
            assertTrue("not in Recents", info.flags and ActivityInfo.FLAG_EXCLUDE_FROM_RECENTS != 0)
        }
    }

    @Test
    fun withoutARequest_orAWithdrawnOne_itFinishesAtOnce() {
        val bare = Robolectric.buildActivity(PinRequestActivity::class.java, Intent(LauncherApps.ACTION_CONFIRM_PIN_SHORTCUT)).create().get()
        assertTrue(bare.isFinishing)
        val withdrawn = FakePinRequest(shortcut = shortcutInfo("chat-1", "Ana"), valid = false)
        val activity = Robolectric.buildActivity(PinRequestActivity::class.java, withdrawn.intent(LauncherApps.ACTION_CONFIRM_PIN_SHORTCUT)).create().get()
        assertTrue(activity.isFinishing)
        assertTrue(withdrawn.accepted.isEmpty())
    }

    // ---- Shortcuts ----

    @Test
    fun shortcut_add_savesItThenAccepts() {
        val request = FakePinRequest(shortcut = shortcutInfo("chat-1", "Ana"))
        val ref = Refs.shortcut(app.packageName, "chat-1", serial)
        request.onAccept = { assertTrue("saved before accepting", graph.layout.state.value.gridItems.any { it.ref == ref }) }
        val controller = launch(request, LauncherApps.ACTION_CONFIRM_PIN_SHORTCUT)
        waitForText("Ana")
        compose.onNodeWithText("Add to Home screen").assertIsDisplayed()
        compose.onRoot().saveAs("pin_6_request_shortcut")

        compose.onNodeWithText("Add").performClick()
        compose.waitForIdle()
        assertEquals(listOf<Bundle?>(null), request.accepted)
        val items = graph.layout.state.value.gridItems
        assertEquals(listOf(existing.ref, ref), items.map { it.ref })
        // The first free cell, 1 x 1.
        assertEquals(GridItem(items[1].id, ref, 1, 0, 1, 1, 0), items[1])
        assertTrue(controller.get().isFinishing)
    }

    @Test
    fun shortcut_cancel_leavesNothing() {
        val request = FakePinRequest(shortcut = shortcutInfo("chat-1", "Ana"))
        val controller = launch(request, LauncherApps.ACTION_CONFIRM_PIN_SHORTCUT)
        waitForText("Ana")
        compose.onNodeWithText("Cancel").performClick()
        compose.waitForIdle()
        assertTrue(request.accepted.isEmpty())
        assertEquals(listOf(existing), graph.layout.state.value.gridItems)
        assertTrue(controller.get().isFinishing)
    }

    @Test
    fun shortcut_withdrawnWhileTheCardShowed_isTakenOutAgain() {
        val request = FakePinRequest(shortcut = shortcutInfo("chat-1", "Ana"))
        val controller = launch(request, LauncherApps.ACTION_CONFIRM_PIN_SHORTCUT)
        waitForText("Ana")
        request.valid = false
        compose.onNodeWithText("Add").performClick()
        compose.waitForIdle()
        assertEquals(listOf(existing), graph.layout.state.value.gridItems)
        assertTrue(controller.get().isFinishing)
    }

    // ---- Widgets ----

    @Test
    fun widget_bindingAllowed_isPlacedAtItsSize_andTheAppHearsItsId() {
        shadowOf(appWidgetManager).setAllowedToBindAppWidgets(true)
        val info = weatherWidget()
        shadowOf(appWidgetManager).addInstalledProvider(info)
        val request = FakePinRequest(widget = info)
        val controller = launch(request, LauncherApps.ACTION_CONFIRM_PIN_APPWIDGET)
        waitForText("Tiempo")
        compose.onNodeWithText("4 × 2").assertIsDisplayed()
        compose.onRoot().saveAs("pin_7_request_widget")

        compose.onNodeWithText("Add").performClick()
        compose.waitForIdle()
        val id = WidgetSystem.allocated.single()
        assertEquals(id, request.accepted.single()!!.getInt(AppWidgetManager.EXTRA_APPWIDGET_ID))
        val placed = graph.layout.state.value.gridItems.single { it.ref == Refs.widget(id) }
        // Row 0 has the app: the first 4 x 2 area free is below it.
        assertEquals(GridItem(placed.id, Refs.widget(id), 0, 1, 4, 2, 0), placed)
        assertTrue(WidgetSystem.deleted.isEmpty())
        assertNull("no bind dialog", shadowOf(controller.get()).nextStartedActivityForResult)
        assertTrue(controller.get().isFinishing)
    }

    @Test
    fun widget_bindingAsked_yesPlacesIt() {
        shadowOf(appWidgetManager).setAllowedToBindAppWidgets(false)
        val info = weatherWidget()
        shadowOf(appWidgetManager).addInstalledProvider(info)
        val request = FakePinRequest(widget = info)
        val controller = launch(request, LauncherApps.ACTION_CONFIRM_PIN_APPWIDGET)
        waitForText("Tiempo")
        compose.onNodeWithText("Add").performClick()
        compose.waitForIdle()

        val id = WidgetSystem.allocated.single()
        val asked = shadowOf(controller.get()).nextStartedActivityForResult
        assertNotNull(asked)
        assertEquals(AppWidgetManager.ACTION_APPWIDGET_BIND, asked.intent.action)
        assertEquals(id, asked.intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, -1))
        assertEquals(info.provider, asked.intent.getParcelableExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER, ComponentName::class.java))
        // While the system asks, nothing is placed or accepted, and the card is gone.
        assertTrue(request.accepted.isEmpty())
        assertTrue(graph.layout.state.value.gridItems.none { it.ref == Refs.widget(id) })
        compose.onAllNodesWithText("Add").fetchSemanticsNodes().let { assertTrue(it.isEmpty()) }

        // The user allows it: the system binds the id, then answers OK.
        shadowOf(appWidgetManager).setAllowedToBindAppWidgets(true)
        appWidgetManager.bindAppWidgetIdIfAllowed(id, info.provider)
        shadowOf(controller.get()).receiveResult(asked.intent, Activity.RESULT_OK, null)
        compose.waitForIdle()
        assertEquals(id, request.accepted.single()!!.getInt(AppWidgetManager.EXTRA_APPWIDGET_ID))
        assertTrue(graph.layout.state.value.gridItems.any { it.ref == Refs.widget(id) })
        assertTrue(WidgetSystem.deleted.isEmpty())
        assertTrue(controller.get().isFinishing)
    }

    @Test
    fun widget_bindingAsked_survivesTheActivityBeingRecreated() {
        shadowOf(appWidgetManager).setAllowedToBindAppWidgets(false)
        val info = weatherWidget()
        shadowOf(appWidgetManager).addInstalledProvider(info)
        val request = FakePinRequest(widget = info)
        val controller = launch(request, LauncherApps.ACTION_CONFIRM_PIN_APPWIDGET)
        waitForText("Tiempo")
        compose.onNodeWithText("Add").performClick()
        compose.waitForIdle()
        val id = WidgetSystem.allocated.single()
        val asked = shadowOf(controller.get()).nextStartedActivityForResult

        // Recreated behind the dialog (rotation, or the process came back): it still waits for the answer.
        controller.recreate()
        compose.waitForIdle()
        assertTrue(compose.onAllNodesWithText("Add").fetchSemanticsNodes().isEmpty())
        shadowOf(appWidgetManager).setAllowedToBindAppWidgets(true)
        appWidgetManager.bindAppWidgetIdIfAllowed(id, info.provider)
        controller.get().activityResultRegistry.dispatchResult(asked.requestCode, Activity.RESULT_OK, null)
        compose.waitForIdle()
        assertEquals(id, request.accepted.single()!!.getInt(AppWidgetManager.EXTRA_APPWIDGET_ID))
        assertTrue(graph.layout.state.value.gridItems.any { it.ref == Refs.widget(id) })
        assertTrue(controller.get().isFinishing)
    }

    @Test
    fun widget_bindingRefused_freesTheId() {
        shadowOf(appWidgetManager).setAllowedToBindAppWidgets(false)
        val info = weatherWidget()
        shadowOf(appWidgetManager).addInstalledProvider(info)
        val request = FakePinRequest(widget = info)
        val controller = launch(request, LauncherApps.ACTION_CONFIRM_PIN_APPWIDGET)
        waitForText("Tiempo")
        compose.onNodeWithText("Add").performClick()
        compose.waitForIdle()

        val id = WidgetSystem.allocated.single()
        val asked = shadowOf(controller.get()).nextStartedActivityForResult
        shadowOf(controller.get()).receiveResult(asked.intent, Activity.RESULT_CANCELED, null)
        compose.waitForIdle()
        assertTrue(request.accepted.isEmpty())
        assertEquals(listOf(id), WidgetSystem.deleted)
        assertEquals(listOf(existing), graph.layout.state.value.gridItems)
        assertTrue(controller.get().isFinishing)
    }

    @Test
    fun widget_withdrawnBeforeAccepting_isTakenOutAndItsIdFreed() {
        shadowOf(appWidgetManager).setAllowedToBindAppWidgets(true)
        val info = weatherWidget()
        shadowOf(appWidgetManager).addInstalledProvider(info)
        val request = FakePinRequest(widget = info, acceptResult = false)
        val controller = launch(request, LauncherApps.ACTION_CONFIRM_PIN_APPWIDGET)
        waitForText("Tiempo")
        compose.onNodeWithText("Add").performClick()
        compose.waitForIdle()

        val id = WidgetSystem.allocated.single()
        assertEquals(listOf(id), WidgetSystem.deleted)
        assertEquals(listOf(existing), graph.layout.state.value.gridItems)
        assertTrue(controller.get().isFinishing)
    }

    // ---- Test data ----

    private fun shortcutInfo(id: String, label: String): ShortcutInfo =
        ShortcutInfo.Builder(app, id)
            .setShortLabel(label)
            .setIcon(Icon.createWithBitmap(roundIcon(0xFF3FA66B.toInt(), label.take(1))))
            .setIntent(Intent(Intent.ACTION_VIEW).setPackage(app.packageName))
            .build()

    /** A 4 x 2 weather widget of another app, as the system describes it (sizes in px at 420 dpi). */
    private fun weatherWidget() = AppWidgetProviderInfo().apply {
        provider = ComponentName("com.example.weather", "com.example.weather.Forecast")
        // The provider's activity info (its label, profile) is a hidden field the system fills in.
        AppWidgetProviderInfo::class.java.getField("providerInfo").set(
            this,
            ActivityInfo().apply {
                packageName = "com.example.weather"
                name = "com.example.weather.Forecast"
                nonLocalizedLabel = "Tiempo"
                applicationInfo = ApplicationInfo().apply {
                    packageName = "com.example.weather"
                    uid = Process.myUid()
                }
            },
        )
        minWidth = (250 * 2.625f).toInt()
        minHeight = (110 * 2.625f).toInt()
        targetCellWidth = 4
        targetCellHeight = 2
        resizeMode = AppWidgetProviderInfo.RESIZE_BOTH
        widgetCategory = AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN
    }

    private fun roundIcon(color: Int, letter: String): Bitmap {
        val size = 192
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.color = color
        canvas.drawCircle(size / 2f, size / 2f, size / 2f - 4f, paint)
        paint.color = android.graphics.Color.WHITE
        paint.textSize = 96f
        paint.textAlign = Paint.Align.CENTER
        canvas.drawText(letter, size / 2f, size / 2f + 34f, paint)
        return bitmap
    }
}

/**
 * The system's side of a pin request (LauncherApps.PinItemRequest is backed by a hidden binder
 * interface, played here by a proxy): whether it's still valid, what accepting it says, and what
 * was accepted.
 */
class FakePinRequest(
    val shortcut: ShortcutInfo? = null,
    val widget: AppWidgetProviderInfo? = null,
    @Volatile var valid: Boolean = true,
    val acceptResult: Boolean = true,
) {
    val accepted = mutableListOf<Bundle?>()
    var onAccept: () -> Unit = {}

    fun intent(action: String): Intent {
        val type = if (shortcut != null) LauncherApps.PinItemRequest.REQUEST_TYPE_SHORTCUT else LauncherApps.PinItemRequest.REQUEST_TYPE_APPWIDGET
        return Intent(action)
            .setClassName(RuntimeEnvironment.getApplication(), PinRequestActivity::class.java.name)
            .putExtra(LauncherApps.EXTRA_PIN_ITEM_REQUEST, request(type))
    }

    private fun request(type: Int): LauncherApps.PinItemRequest {
        val inner = Class.forName("android.content.pm.IPinItemRequest")
        val proxy = Proxy.newProxyInstance(inner.classLoader, arrayOf(inner)) { self, method, args ->
            when (method.name) {
                "isValid" -> valid
                "accept" -> {
                    onAccept()
                    val ok = valid && acceptResult
                    if (ok) accepted += args?.firstOrNull() as Bundle?
                    ok
                }
                "getShortcutInfo" -> shortcut
                "getAppWidgetProviderInfo" -> widget
                "hashCode" -> System.identityHashCode(self)
                "equals" -> self === args?.firstOrNull()
                "toString" -> "FakePinRequest"
                else -> null
            }
        }
        return LauncherApps.PinItemRequest::class.java.getConstructor(inner, Int::class.javaPrimitiveType).newInstance(proxy, type)
    }
}
