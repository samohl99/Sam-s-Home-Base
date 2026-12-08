package com.homebase.launcher.ui.drawer

import com.homebase.launcher.settings.OneUiColors
import com.homebase.launcher.ui.popup.PopupColors
import com.homebase.launcher.widgets.WidgetPalette
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * One blue per mode everywhere, like One UI: the app picker's ticks, the widget picker's "Add"
 * button, Ajustes and the Apps screen's menu use the same accent.
 */
class AccentColorsTest {

    @Test
    fun lightMode_usesOneAccentEverywhere() {
        val accent = OneUiColors.Light.accent
        assertEquals(accent, PopupColors.Light.accent)
        assertEquals(accent, WidgetPalette.Light.accent)
        assertEquals(accent, DrawerColors.AccentLight)
    }

    @Test
    fun darkMode_usesOneAccentEverywhere() {
        val accent = OneUiColors.Dark.accent
        assertEquals(accent, PopupColors.Dark.accent)
        assertEquals(accent, WidgetPalette.Dark.accent)
        assertEquals(accent, DrawerColors.AccentDark)
    }
}
