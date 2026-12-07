package com.homebase.launcher.widgets

import android.appwidget.AppWidgetProviderInfo
import android.content.ComponentName
import android.os.Process
import android.os.UserHandle
import com.homebase.launcher.data.AppEntry
import com.homebase.launcher.ui.SheetRequest
import com.homebase.launcher.ui.WidgetTarget
import java.util.Locale
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The picker's catalog: which providers show, how they're grouped, sorted, searched and scoped. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class WidgetCatalogTest {

    private val me = Process.myUserHandle()
    private val work = UserHandle.getUserHandleForUid(10 * 100_000) // user 10, like a work profile
    private val icon = WidgetFixtures.icon(0xFF888888.toInt(), "A")
    private lateinit var savedLocale: Locale

    @Before
    fun spanish() {
        savedLocale = Locale.getDefault()
        Locale.setDefault(Locale.forLanguageTag("es-ES"))
    }

    @After
    fun restore() = Locale.setDefault(savedLocale)

    private fun app(pkg: String, label: String, user: UserHandle = me) =
        AppEntry("$pkg/.Main#0", ComponentName(pkg, "$pkg.Main"), user, label, icon)

    private fun option(pkg: String, cls: String, label: String, w: Int = 110, h: Int = 110, user: UserHandle = me) =
        WidgetFixtures.option(WidgetFixtures.providerInfo(pkg, cls, w, h), label, user = user)

    @Test
    fun onlyHomeScreenWidgetsThatAreNotHiddenShowInThePicker() {
        val home = AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN
        val keyguard = AppWidgetProviderInfo.WIDGET_CATEGORY_KEYGUARD
        assertTrue(WidgetCatalog.showsInPicker(home, 0))
        assertTrue(WidgetCatalog.showsInPicker(home or keyguard, AppWidgetProviderInfo.WIDGET_FEATURE_RECONFIGURABLE))
        assertFalse(WidgetCatalog.showsInPicker(keyguard, 0))
        assertFalse(WidgetCatalog.showsInPicker(home, AppWidgetProviderInfo.WIDGET_FEATURE_HIDE_FROM_PICKER))
    }

    @Test
    fun sizesAreReadInDpFromThePxTheSystemGives() {
        val info = WidgetFixtures.providerInfo("test.a", "test.A", 250, 110, minResizeDp = 110 to 40)
        val spec = WidgetSizeSpec.from(info, TEST_DENSITY)
        assertEquals(250f, spec.minWidthDp, 0.5f)
        assertEquals(110f, spec.minHeightDp, 0.5f)
        assertEquals(110f, spec.minResizeWidthDp, 0.5f)
        assertEquals(40f, spec.minResizeHeightDp, 0.5f)
        assertEquals(WidgetSpans(3, 2, 2, 1, 4, 6), WidgetSizes.spans(spec, WidgetGrid.DefaultCells))
    }

    @Test
    fun widgetsAreGroupedByAppAndSortedTheWayTheLanguageSortsWords() {
        val apps = listOf(app("p.zeta", "Zeta"), app("p.agenda", "Ágenda"), app("p.banco", "banco"))
        val options = listOf(
            option("p.zeta", "Z1", "Uno"),
            option("p.banco", "B2", "Saldo", 250, 110),
            option("p.banco", "B1", "Saldo", 110, 110),
            option("p.banco", "B3", "Movimientos"),
            option("p.agenda", "A1", "Hoy"),
        )
        val grouped = WidgetCatalog.group(options, apps)
        // Accents and case don't push "Ágenda" or "banco" after "Zeta".
        assertEquals(listOf("Ágenda", "banco", "Zeta"), grouped.map { it.label })
        // An app's widgets by name, then smaller first.
        assertEquals(listOf("B3", "B1", "B2"), grouped[1].widgets.map { it.provider.className })
        assertEquals(icon, grouped[0].icon)
    }

    @Test
    fun appsWithoutALauncherIconGetTheirNameFromTheFallbackOrPackage() {
        val options = listOf(option("p.hidden", "H", "Oculto"), option("p.unknown", "U", "Nada"))
        val grouped = WidgetCatalog.group(options, emptyList()) { pkg, _ ->
            if (pkg == "p.hidden") AppLabel("Servicio", null) else null
        }
        assertEquals(listOf("p.unknown", "Servicio"), grouped.map { it.label })
        assertNull(grouped[1].icon)
    }

    @Test
    fun personalAndWorkWidgetsOfTheSameAppAreSeparateEntries() {
        val apps = listOf(app("p.mail", "Correo"), app("p.mail", "Correo", work))
        val options = listOf(option("p.mail", "M", "Bandeja"), option("p.mail", "M", "Bandeja", user = work))
        val grouped = WidgetCatalog.group(options, apps)
        assertEquals(2, grouped.size)
        assertEquals(setOf(me, work), grouped.map { it.user }.toSet())
        assertEquals(2, grouped.map { it.key }.toSet().size)
        assertEquals(2, grouped.flatMap { it.widgets }.map { it.key }.toSet().size)
    }

    @Test
    fun searchIgnoresCaseAndAccents() {
        val apps = WidgetFixtures.catalogApps
        // An app's name matches: all its widgets stay.
        val byApp = WidgetCatalog.filter(apps, "  CALENDARIO ")
        assertEquals(listOf("Calendario"), byApp.map { it.label })
        assertEquals(3, byApp.single().widgets.size)
        // Only a widget's name matches: just that widget.
        val byWidget = WidgetCatalog.filter(apps, "analogico")
        assertEquals(listOf("Reloj"), byWidget.map { it.label })
        assertEquals(listOf("Reloj analógico"), byWidget.single().widgets.map { it.label })
        // Nothing / everything.
        assertTrue(WidgetCatalog.filter(apps, "xyz").isEmpty())
        assertEquals(apps, WidgetCatalog.filter(apps, " "))
        assertEquals("canon", WidgetCatalog.normalize("Cañón"))
    }

    @Test
    fun theSlotListsOnlyOneRowWidgets() {
        val slot = WidgetCatalog.forTarget(WidgetFixtures.catalogApps, WidgetTarget.SLOT, WidgetGrid.DefaultCells)
        assertEquals(listOf("Reloj", "Tiempo"), slot.map { it.label })
        assertEquals(listOf("Reloj digital"), slot[0].widgets.map { it.label })
        assertEquals(listOf("Previsión"), slot[1].widgets.map { it.label })
        assertEquals(WidgetFixtures.catalogApps, WidgetCatalog.forTarget(WidgetFixtures.catalogApps, WidgetTarget.PAGE, WidgetGrid.DefaultCells))
    }

    @Test
    fun anAppsRequestShowsOnlyThatAppInThatProfile() {
        val apps = WidgetFixtures.catalogApps
        val cells = WidgetGrid.DefaultCells
        assertEquals(listOf("Tiempo"), WidgetCatalog.forRequest(apps, SheetRequest.Widgets(WidgetTarget.PAGE, "test.weather", me), cells).map { it.label })
        assertTrue(WidgetCatalog.forRequest(apps, SheetRequest.Widgets(WidgetTarget.PAGE, "test.weather", work), cells).isEmpty())
        // From the slot, an app with no one-row widgets has nothing to offer.
        assertTrue(WidgetCatalog.forRequest(apps, SheetRequest.Widgets(WidgetTarget.SLOT, "test.notes", me), cells).isEmpty())
        assertEquals(apps, WidgetCatalog.forRequest(apps, SheetRequest.Widgets(), cells))
    }

    @Test
    fun configurationRunsUnlessItIsOptionalAndCanBeDoneLater() {
        val reconfigurable = AppWidgetProviderInfo.WIDGET_FEATURE_RECONFIGURABLE
        val optional = AppWidgetProviderInfo.WIDGET_FEATURE_CONFIGURATION_OPTIONAL
        assertFalse(WidgetHostManager.needsConfigure(hasConfigure = false, widgetFeatures = 0))
        assertTrue(WidgetHostManager.needsConfigure(hasConfigure = true, widgetFeatures = 0))
        assertTrue(WidgetHostManager.needsConfigure(hasConfigure = true, widgetFeatures = reconfigurable))
        assertTrue(WidgetHostManager.needsConfigure(hasConfigure = true, widgetFeatures = optional))
        assertFalse(WidgetHostManager.needsConfigure(hasConfigure = true, widgetFeatures = reconfigurable or optional))
    }

    @Test
    fun onlyReconfigurableWidgetsOfferWidgetSettings() {
        assertTrue(WidgetHostManager.isReconfigurable(WidgetFixtures.clockInfo))
        val noFeature = WidgetFixtures.providerInfo("p", "C", 110, 110, configurable = true)
        assertFalse(WidgetHostManager.isReconfigurable(noFeature))
        val noActivity = WidgetFixtures.providerInfo("p", "C", 110, 110, features = AppWidgetProviderInfo.WIDGET_FEATURE_RECONFIGURABLE)
        assertFalse(WidgetHostManager.isReconfigurable(noActivity))
    }
}
