package com.homebase.launcher

import android.content.res.Configuration
import android.os.Looper
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The home screen handles uiMode changes itself (configChanges), yet widget views keep the colours
 * they were inflated with. Turning dark mode on or off starts a new activity, whose context makes
 * the widget host inflate every widget again; other handled changes don't.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w384dp-h832dp-notnight-420dpi")
class MainActivityDarkModeTest {

    private fun Configuration.withNight(night: Int) = Configuration(this).apply {
        uiMode = (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or night
    }

    private fun ActivityController<MainActivity>.change(config: Configuration) {
        configurationChange(config)
        shadowOf(Looper.getMainLooper()).idle() // recreate() is posted
    }

    @Test
    fun darkModeSwitch_recreatesTheHomeScreen_otherChangesDont() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val light = controller.get()

        // Rotating (handled, nothing to redo) keeps the same activity.
        controller.change(Configuration(light.resources.configuration).apply { orientation = Configuration.ORIENTATION_LANDSCAPE })
        assertSame(light, controller.get())

        controller.change(light.resources.configuration.withNight(Configuration.UI_MODE_NIGHT_YES))
        val dark = controller.get()
        assertNotSame("dark mode on: a new activity", light, dark)

        controller.change(dark.resources.configuration.withNight(Configuration.UI_MODE_NIGHT_NO))
        assertNotSame("dark mode off: a new activity again", dark, controller.get())
        controller.pause().stop().destroy()
    }
}
