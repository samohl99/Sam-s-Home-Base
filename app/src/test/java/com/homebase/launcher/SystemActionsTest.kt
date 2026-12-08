package com.homebase.launcher

import android.app.Application
import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.ResolveInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowToast

/** Edit mode's "Themes" and "Wallpaper and style" buttons open the right Samsung screens. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SystemActionsTest {

    private val app: Application = RuntimeEnvironment.getApplication()
    private val pm = shadowOf(app.packageManager)

    /** Installs [pkg] with one activity [cls] that has [filter] (if any). */
    private fun install(pkg: String, cls: String, exported: Boolean = true, filter: IntentFilter? = null): ComponentName {
        val appInfo = ApplicationInfo().apply { packageName = pkg }
        val activity = ActivityInfo().apply {
            packageName = pkg
            name = cls
            this.exported = exported
            enabled = true
            applicationInfo = appInfo
        }
        pm.installPackage(
            PackageInfo().apply {
                packageName = pkg
                applicationInfo = appInfo
            },
        )
        pm.addOrUpdateActivity(activity)
        val component = ComponentName(pkg, cls)
        if (filter != null) pm.addIntentFilterForActivity(component, filter)
        return component
    }

    private fun nextStarted(): Intent? = shadowOf(app).nextStartedActivity

    @Test
    fun themes_withAnAppsScreenIcon_opensItsLauncherEntry() {
        val main = install(
            THEMES,
            "$THEMES.MainActivity",
            filter = IntentFilter(Intent.ACTION_MAIN).apply { addCategory(Intent.CATEGORY_LAUNCHER) },
        )
        SystemActions.openThemes(app)
        assertEquals(main, nextStarted()?.component)
        assertNull(ShadowToast.getTextOfLatestToast())
    }

    @Test
    fun themes_withoutAnAppsScreenIcon_stillOpens_insteadOfSayingItIsMissing() {
        val main = install(THEMES, "$THEMES.MainActivity", filter = IntentFilter(Intent.ACTION_MAIN))
        SystemActions.openThemes(app)
        val started = nextStarted()
        assertEquals(main, started?.component)
        assertEquals(Intent.ACTION_MAIN, started?.action)
        assertNull(ShadowToast.getTextOfLatestToast())
    }

    @Test
    fun themes_withNothingItLetsUsOpen_saysItCouldNotOpen() {
        install(THEMES, "$THEMES.MainActivity", exported = false, filter = IntentFilter(Intent.ACTION_MAIN))
        SystemActions.openThemes(app)
        assertNull(nextStarted())
        assertEquals("Couldn't open Galaxy Themes", ShadowToast.getTextOfLatestToast())
    }

    @Test
    fun themes_notInstalled_saysItCouldNotOpen() {
        SystemActions.openThemes(app)
        assertNull(nextStarted())
        assertEquals("Couldn't open Galaxy Themes", ShadowToast.getTextOfLatestToast())
    }

    @Test
    fun wallpaper_opensOneUisWallpaperAndStyle() {
        shadowOf(app).checkActivities(true)
        val screen = install(WALLPAPER, "$WALLPAPER.presentation.settings.WallpaperSettingActivity")
        SystemActions.openWallpaperPicker(app)
        assertEquals(screen, nextStarted()?.component)
    }

    @Test
    fun wallpaper_withoutThatScreen_usesTheSamsungWallpaperPicker_beforeTheChooser() {
        shadowOf(app).checkActivities(true)
        val picker = install(WALLPAPER, "$WALLPAPER.Picker", filter = IntentFilter(Intent.ACTION_SET_WALLPAPER))
        pm.addResolveInfoForIntent(
            Intent(Intent.ACTION_SET_WALLPAPER).setPackage(WALLPAPER),
            ResolveInfo().apply { activityInfo = ActivityInfo().apply { packageName = picker.packageName; name = picker.className } },
        )
        SystemActions.openWallpaperPicker(app)
        val started = nextStarted()
        assertEquals(Intent.ACTION_SET_WALLPAPER, started?.action)
        assertEquals(WALLPAPER, started?.`package`)
    }

    @Test
    fun wallpaper_onAPhoneWithoutSamsungsApp_offersTheWallpaperPickers() {
        shadowOf(app).checkActivities(true)
        pm.addResolveInfoForIntent(
            Intent(Intent.ACTION_CHOOSER),
            ResolveInfo().apply { activityInfo = ActivityInfo().apply { packageName = "android"; name = "Chooser" } },
        )
        SystemActions.openWallpaperPicker(app)
        val started = nextStarted()
        assertEquals(Intent.ACTION_CHOOSER, started?.action)
        @Suppress("DEPRECATION")
        assertEquals(Intent.ACTION_SET_WALLPAPER, started?.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)?.action)
    }

    private companion object {
        const val THEMES = "com.samsung.android.themestore"
        const val WALLPAPER = "com.samsung.android.app.dressroom"
    }
}
