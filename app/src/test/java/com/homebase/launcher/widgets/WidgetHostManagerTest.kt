package com.homebase.launcher.widgets

import android.app.Activity
import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Process
import android.os.UserHandle
import com.homebase.launcher.ui.WidgetTarget
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowAppWidgetHost
import org.robolectric.shadows.ShadowAppWidgetManager
import org.robolectric.shadows.ShadowToast

/**
 * The real widget host's add flow: bind (allowed, or the system's "allow widgets" dialog), the
 * widget's setup screen, results coming back (also to a new instance after the process died),
 * and freeing ids nobody uses at start-up. The system side is played by [WidgetSystem].
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], shadows = [WidgetSystem.Host::class, WidgetSystem.Manager::class])
class WidgetHostManagerTest {

    private val context: Context = RuntimeEnvironment.getApplication()
    private val user: UserHandle = Process.myUserHandle()
    private val activity: Activity = Robolectric.buildActivity(Activity::class.java).setup().get()
    private val appWidgetManager = AppWidgetManager.getInstance(context)

    private val clock = provider("Clock")
    private val notes = provider("Notes", configure = true)

    @Before
    fun setUp() {
        WidgetSystem.reset()
        shadowOf(appWidgetManager).addInstalledProvider(clock)
        shadowOf(appWidgetManager).addInstalledProvider(notes)
    }

    private fun provider(name: String, configure: Boolean = false, features: Int = 0) = AppWidgetProviderInfo().apply {
        provider = ComponentName("com.example.$name", "com.example.$name.Widget")
        if (configure) this.configure = ComponentName("com.example.$name", "com.example.$name.Setup")
        widgetFeatures = features
    }

    private fun allowBinding(allowed: Boolean) = shadowOf(appWidgetManager).setAllowedToBindAppWidgets(allowed)

    private fun pendingSaved(): String? = context.getSharedPreferences("widgets", Context.MODE_PRIVATE).getString("pending", null)

    private fun WidgetHostManager.result(requestCode: Int, resultCode: Int, data: Intent? = null) =
        assertTrue(onActivityResult(activity, requestCode, resultCode, data))

    @Test
    fun bindingAllowed_widgetWithoutSetup_isPlacedAtOnce() {
        allowBinding(true)
        val host = WidgetHostManager(context)
        host.startAdd(activity, clock, user, WidgetTarget.PAGE, 4, 2)

        val id = WidgetSystem.allocated.single()
        assertEquals(listOf(WidgetPlacement(id, WidgetTarget.PAGE, 4, 2)), host.placements.value)
        assertEquals(clock.provider, appWidgetManager.getAppWidgetInfo(id).provider)
        assertNull("no dialog", shadowOf(activity).nextStartedActivityForResult)
        assertNull("nothing left pending", pendingSaved())
    }

    @Test
    fun bindingNotAllowed_asksTheUser_okPlacesTheWidget() {
        allowBinding(false)
        val host = WidgetHostManager(context)
        host.startAdd(activity, clock, user, WidgetTarget.SLOT, 4, 1)

        val id = WidgetSystem.allocated.single()
        val asked = shadowOf(activity).nextStartedActivityForResult
        assertEquals(WidgetHostManager.REQUEST_BIND, asked.requestCode)
        assertEquals(AppWidgetManager.ACTION_APPWIDGET_BIND, asked.intent.action)
        assertEquals(id, asked.intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, -1))
        assertEquals(clock.provider, asked.intent.getParcelableExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER, ComponentName::class.java))
        assertEquals(user, asked.intent.getParcelableExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER_PROFILE, UserHandle::class.java))
        assertTrue("not placed before the user answers", host.placements.value.isEmpty())
        assertNotNull(pendingSaved())

        host.result(WidgetHostManager.REQUEST_BIND, Activity.RESULT_OK)
        assertEquals(listOf(WidgetPlacement(id, WidgetTarget.SLOT, 4, 1)), host.placements.value)
        assertNull(pendingSaved())
    }

    @Test
    fun bindDialogCancelled_freesTheId() {
        allowBinding(false)
        val host = WidgetHostManager(context)
        host.startAdd(activity, clock, user, WidgetTarget.PAGE, 2, 2)
        val id = WidgetSystem.allocated.single()

        host.result(WidgetHostManager.REQUEST_BIND, Activity.RESULT_CANCELED)
        assertTrue(host.placements.value.isEmpty())
        assertEquals(listOf(id), WidgetSystem.deleted)
        assertNull(pendingSaved())
    }

    @Test
    fun widgetWithSetup_opensItsSetupScreen_okPlacesIt() {
        allowBinding(true)
        val host = WidgetHostManager(context)
        host.startAdd(activity, notes, user, WidgetTarget.PAGE, 2, 2)

        val id = WidgetSystem.allocated.single()
        assertEquals(listOf(id to WidgetHostManager.REQUEST_CONFIGURE), WidgetSystem.setupScreens)
        assertTrue("placed only once set up", host.placements.value.isEmpty())

        host.result(WidgetHostManager.REQUEST_CONFIGURE, Activity.RESULT_OK, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id))
        assertEquals(listOf(WidgetPlacement(id, WidgetTarget.PAGE, 2, 2)), host.placements.value)
        assertTrue(WidgetSystem.deleted.isEmpty())
    }

    @Test
    fun setupCancelled_freesTheId() {
        allowBinding(true)
        val host = WidgetHostManager(context)
        host.startAdd(activity, notes, user, WidgetTarget.PAGE, 2, 2)
        val id = WidgetSystem.allocated.single()

        host.result(WidgetHostManager.REQUEST_CONFIGURE, Activity.RESULT_CANCELED)
        assertTrue(host.placements.value.isEmpty())
        assertEquals(listOf(id), WidgetSystem.deleted)
    }

    @Test
    fun setupResultForAnotherWidget_freesTheId() {
        allowBinding(true)
        val host = WidgetHostManager(context)
        host.startAdd(activity, notes, user, WidgetTarget.PAGE, 2, 2)
        val id = WidgetSystem.allocated.single()

        host.result(WidgetHostManager.REQUEST_CONFIGURE, Activity.RESULT_OK, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id + 1))
        assertTrue(host.placements.value.isEmpty())
        assertEquals(listOf(id), WidgetSystem.deleted)
    }

    @Test
    fun optionalSetup_isSkipped() {
        allowBinding(true)
        val optional = provider(
            "Weather",
            configure = true,
            features = AppWidgetProviderInfo.WIDGET_FEATURE_RECONFIGURABLE or AppWidgetProviderInfo.WIDGET_FEATURE_CONFIGURATION_OPTIONAL,
        )
        shadowOf(appWidgetManager).addInstalledProvider(optional)
        val host = WidgetHostManager(context)
        host.startAdd(activity, optional, user, WidgetTarget.PAGE, 2, 2)

        assertTrue(WidgetSystem.setupScreens.isEmpty())
        assertEquals(1, host.placements.value.size)
    }

    @Test
    fun aNewAdd_cancelsOneThatNeverCameBack() {
        allowBinding(false)
        val host = WidgetHostManager(context)
        host.startAdd(activity, clock, user, WidgetTarget.PAGE, 4, 2)
        val first = WidgetSystem.allocated.single()
        host.startAdd(activity, notes, user, WidgetTarget.PAGE, 2, 2)

        assertEquals(listOf(first), WidgetSystem.deleted)
    }

    @Test
    fun pendingAdd_survivesTheProcessDying_whileTheSystemAsks() {
        allowBinding(false)
        WidgetHostManager(context).startAdd(activity, clock, user, WidgetTarget.PAGE, 4, 2)
        val id = WidgetSystem.allocated.single()

        // Home Base was killed behind the dialog; a new process gets the answer.
        val restarted = WidgetHostManager(context)
        restarted.result(WidgetHostManager.REQUEST_BIND, Activity.RESULT_OK)
        assertEquals(listOf(WidgetPlacement(id, WidgetTarget.PAGE, 4, 2)), restarted.placements.value)
        assertNull(pendingSaved())
    }

    @Test
    fun setupFinishedAfterTheProcessDied_keepsTheWidget_whenTheCleanUpRunsBeforeTheModelHasIt() = runBlocking {
        allowBinding(true)
        WidgetHostManager(context).startAdd(activity, notes, user, WidgetTarget.PAGE, 2, 2)
        val id = WidgetSystem.allocated.single()
        assertEquals("the setup screen is open", listOf(id to WidgetHostManager.REQUEST_CONFIGURE), WidgetSystem.setupScreens)

        // Home Base was killed behind the setup screen; the new process gets the answer before the
        // home screen is drawn. The page places the widget (saving it in the layout), then the
        // first clean-up runs with a model that doesn't have it yet.
        val restarted = WidgetHostManager(context)
        restarted.result(WidgetHostManager.REQUEST_CONFIGURE, Activity.RESULT_OK, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id))
        restarted.placementHandled(restarted.placements.value.single())
        restarted.deleteUnused(used = emptySet())

        assertTrue("the configured widget's id isn't freed", WidgetSystem.deleted.isEmpty())
        assertTrue(id in WidgetSystem.existing)
    }

    @Test
    fun bindAllowedAfterTheProcessDied_keepsTheSlotWidget_whenTheCleanUpRunsBeforeTheModelHasIt() = runBlocking {
        WidgetSystem.existing += 11 // lost by an earlier crash
        allowBinding(false)
        WidgetHostManager(context).startAdd(activity, clock, user, WidgetTarget.SLOT, 4, 1)
        val id = WidgetSystem.allocated.single()

        // Killed behind the "allow widgets" dialog; the answer reaches a new process.
        val restarted = WidgetHostManager(context)
        restarted.result(WidgetHostManager.REQUEST_BIND, Activity.RESULT_OK)
        val placement = restarted.placements.value.single()
        assertEquals(WidgetPlacement(id, WidgetTarget.SLOT, 4, 1), placement)
        restarted.placementHandled(placement)
        restarted.deleteUnused(used = emptySet())

        assertEquals("only the id nothing uses is freed", listOf(11), WidgetSystem.deleted)
        assertEquals(setOf(id), WidgetSystem.existing)
    }

    @Test
    fun aRestoredAdd_thatIsCancelled_isStillFreed() {
        allowBinding(false)
        WidgetHostManager(context).startAdd(activity, clock, user, WidgetTarget.PAGE, 4, 2)
        val id = WidgetSystem.allocated.single()

        val restarted = WidgetHostManager(context)
        restarted.result(WidgetHostManager.REQUEST_BIND, Activity.RESULT_CANCELED)
        assertEquals(listOf(id), WidgetSystem.deleted)
        assertTrue(restarted.placements.value.isEmpty())
        assertNull(pendingSaved())
    }

    @Test
    fun setupFailingToStart_freesTheIdAndSaysSo() {
        allowBinding(true)
        WidgetSystem.setupScreenFails = true
        val host = WidgetHostManager(context)
        host.startAdd(activity, notes, user, WidgetTarget.PAGE, 2, 2)

        assertEquals(WidgetSystem.allocated, WidgetSystem.deleted)
        assertTrue(host.placements.value.isEmpty())
        assertEquals(context.getString(com.homebase.launcher.R.string.widgets_cant_add), ShadowToast.getTextOfLatestToast())
    }

    @Test
    fun unusedIds_areFreed_butNotPendingOrNewOnes() = runBlocking {
        WidgetSystem.existing += listOf(10, 11) // from before: 10 is on the home screen, 11 is lost
        allowBinding(false)
        WidgetHostManager(context).startAdd(activity, clock, user, WidgetTarget.PAGE, 4, 2) // pending: 20
        val pending = WidgetSystem.allocated.single()

        val restarted = WidgetHostManager(context)
        restarted.deleteUnused(used = setOf(10))
        assertEquals(listOf(11), WidgetSystem.deleted)
        assertEquals(setOf(10, pending), WidgetSystem.existing)
    }

    @Test
    fun unusedIds_keepPlacementsAndIdsOfThisSession() = runBlocking {
        WidgetSystem.existing += listOf(10, 11)
        allowBinding(false)
        WidgetHostManager(context).startAdd(activity, clock, user, WidgetTarget.PAGE, 4, 2)
        val fromBefore = WidgetSystem.allocated.single()

        val restarted = WidgetHostManager(context)
        // The dialog's answer arrives: placed, but the page hasn't saved it yet.
        restarted.result(WidgetHostManager.REQUEST_BIND, Activity.RESULT_OK)
        // Added in this session and already placed.
        allowBinding(true)
        restarted.startAdd(activity, clock, user, WidgetTarget.PAGE, 2, 2)
        val thisSession = WidgetSystem.allocated.last()
        restarted.placementHandled(restarted.placements.value.single { it.appWidgetId == thisSession })

        restarted.deleteUnused(used = setOf(10))
        assertEquals(listOf(11), WidgetSystem.deleted)
        assertEquals(setOf(10, fromBefore, thisSession), WidgetSystem.existing)

        // Checked once per process.
        WidgetSystem.existing += 12
        restarted.deleteUnused(used = setOf(10))
        assertEquals(listOf(11), WidgetSystem.deleted)
    }
}

/**
 * The system's side of widget hosting, for [WidgetHostManagerTest]: allocated and deleted ids,
 * setup screens started. Robolectric's own shadows don't keep ids or start setup screens, and
 * don't bind for a profile.
 */
object WidgetSystem {
    val existing = LinkedHashSet<Int>()
    val allocated = ArrayList<Int>()
    val deleted = ArrayList<Int>()

    /** (widget id, request code) of each setup screen started. */
    val setupScreens = ArrayList<Pair<Int, Int>>()
    var setupScreenFails = false
    private var nextId = 20

    fun reset() {
        existing.clear()
        allocated.clear()
        deleted.clear()
        setupScreens.clear()
        setupScreenFails = false
        nextId = 20
    }

    @Implements(AppWidgetHost::class)
    class Host : ShadowAppWidgetHost() {
        @Implementation
        override fun allocateAppWidgetId(): Int = nextId++.also {
            allocated += it
            existing += it
        }

        @Implementation
        protected fun deleteAppWidgetId(appWidgetId: Int) {
            deleted += appWidgetId
            existing -= appWidgetId
        }

        @Implementation
        protected fun getAppWidgetIds(): IntArray = existing.toIntArray()

        @Implementation
        protected fun startAppWidgetConfigureActivityForResult(
            activity: Activity,
            appWidgetId: Int,
            intentFlags: Int,
            requestCode: Int,
            options: Bundle?,
        ) {
            if (setupScreenFails) throw android.content.ActivityNotFoundException("no setup screen")
            setupScreens += appWidgetId to requestCode
        }
    }

    @Implements(AppWidgetManager::class)
    class Manager : ShadowAppWidgetManager() {
        /** Binding for a profile: like the shadow's binding without one (binds; true when allowed). */
        @Implementation
        protected fun bindAppWidgetIdIfAllowed(appWidgetId: Int, user: UserHandle, provider: ComponentName, options: Bundle?): Boolean =
            bindAppWidgetIdIfAllowed(appWidgetId, provider, options)
    }
}
