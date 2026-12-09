package com.homebase.launcher.data

import android.content.ComponentName
import android.os.Process
import com.homebase.launcher.HomePages
import com.homebase.launcher.LayoutOps
import com.homebase.launcher.testing.Fixtures
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * "Add new apps to Home screen" after an uninstall ([NewAppsToHome.forget]): installing the app
 * again puts it on the Home screen like a new app, as on One UI, instead of it coming back as a
 * seen app (or into the place an invisible leftover kept).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class NewAppsToHomeForgetTest {

    private val context = RuntimeEnvironment.getApplication()
    private val layout = LayoutStore(context).apply { update { Fixtures.layout() } }
    private val rings = RingStore(context, HomePages.rings.map { it.id }).apply {
        replace(mapOf(HomePages.rings[0].id to SavedRing(Fixtures.ringA.map { it.key }, Fixtures.ringA[0].key)))
    }
    private val settings = SettingsStore(context)
    private val feature = NewAppsToHome(context, MutableStateFlow(null), layout, rings, settings)

    /** An app with a real-looking key: "com.example.<name>/.Main#<serial>". */
    private fun app(name: String, serial: Long = 0) = AppEntry(
        key = "com.example.$name/.Main#$serial",
        component = ComponentName("com.example.$name", "com.example.$name.Main"),
        user = Process.myUserHandle(),
        label = name,
        icon = Fixtures.ringA[0].icon,
    )

    private val gridRefs get() = layout.state.value.gridItems.map { it.ref }

    @Test
    fun anUninstalledAppInstalledAgain_goesOnTheHomeScreenAgain() {
        val trial = app("trial")
        feature.onApps(Fixtures.allApps)
        feature.onApps(Fixtures.allApps + trial)
        assertEquals(listOf(trial.key), gridRefs)

        // Uninstalled: its places are given up (AppRemovals) and it's forgotten.
        layout.update { l -> LayoutOps.pruneApps(l, rings.state.value, emptySet(), setOf(trial.key), emptySet()).layout }
        feature.onApps(Fixtures.allApps)
        feature.forget(setOf(trial.key))
        assertTrue(gridRefs.isEmpty())

        feature.onApps(Fixtures.allApps + trial)
        assertEquals(listOf(trial.key), gridRefs)
    }

    @Test
    fun withoutForgetting_aReinstallIsNotNew() {
        val trial = app("trial")
        feature.onApps(Fixtures.allApps)
        feature.onApps(Fixtures.allApps + trial)
        layout.update { l -> LayoutOps.pruneApps(l, rings.state.value, emptySet(), setOf(trial.key), emptySet()).layout }
        feature.onApps(Fixtures.allApps + trial)
        assertTrue(gridRefs.isEmpty())
    }

    @Test
    fun theProfileStaysKnown_whenItsOnlyAppIsForgotten() {
        // The work profile (serial 10) has one app; it's uninstalled, then another one is installed there.
        val workMail = app("mail", serial = 10)
        val workChat = app("chat", serial = 10)
        feature.onApps(Fixtures.allApps + workMail)
        feature.onApps(Fixtures.allApps)
        feature.forget(setOf(workMail.key))
        feature.onApps(Fixtures.allApps + workChat)
        assertEquals(listOf(workChat.key), gridRefs)
    }

    @Test
    fun stillSeen_namesTheAppsForgettingWouldStillChange() {
        val trial = app("trial")
        val never = app("never")
        // Before the first list nothing is remembered.
        assertTrue(feature.stillSeen(listOf(trial.key)).isEmpty())

        feature.onApps(Fixtures.allApps + trial)
        assertEquals(setOf(trial.key), feature.stillSeen(listOf(trial.key, never.key)))
        // Another launcher activity of a package still remembered in that profile counts too.
        val alias = "com.example.trial/.Alias#0"
        assertEquals(setOf(alias), feature.stillSeen(listOf(alias)))
        assertTrue(feature.stillSeen(listOf(app("trial", serial = 10).key)).isEmpty())

        feature.forget(setOf(trial.key))
        assertTrue(feature.stillSeen(listOf(trial.key, alias)).isEmpty())
        assertEquals(setOf(Fixtures.allApps[0].key), feature.stillSeen(listOf(Fixtures.allApps[0].key)))
    }

    @Test
    fun forgettingBeforeTheFirstList_changesNothing() {
        feature.forget(setOf(app("trial").key))
        // The first list is still only remembered.
        feature.onApps(Fixtures.allApps + app("trial"))
        assertTrue(gridRefs.isEmpty())
    }
}
