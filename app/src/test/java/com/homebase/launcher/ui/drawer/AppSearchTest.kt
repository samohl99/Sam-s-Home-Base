package com.homebase.launcher.ui.drawer

import com.homebase.launcher.testing.Fixtures
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AppSearchTest {

    /** Alphabetical, like HomeModel.apps. */
    private val apps = Fixtures.fakeApps("X", 7).zip(
        listOf("Ajustes", "Calculadora", "Cámara", "Galaxy Store", "Galería", "Mis Archivos", "Teléfono"),
    ) { app, label -> app.copy(label = label) }
    private val index = AppSearch.index(apps, hidden = emptySet())

    private fun labels(query: String) = AppSearch.search(index, query).map { it.label }

    @Test
    fun fold_dropsAccentsAndCase() {
        assertEquals("camara", AppSearch.fold("Cámara"))
        assertEquals("telefono", AppSearch.fold(" TELÉFONO "))
        assertEquals("pinguino", AppSearch.fold("Pingüino"))
        // ñ is an n with a tilde: "canon" finds "Cañón" (the app picker, Hidden apps and the widget picker fold the same way).
        assertEquals("canon", AppSearch.fold("Cañón"))
    }

    @Test
    fun accentsAndCaseDoNotMatter() {
        assertEquals(listOf("Cámara"), labels("camara"))
        assertEquals(listOf("Cámara"), labels("CÁMARA"))
        assertEquals(listOf("Teléfono"), labels("telefono"))
        assertEquals(listOf("Galería"), labels("galeria"))
    }

    @Test
    fun namesStartingWithQueryComeFirst_thenWords_thenAnywhere() {
        assertEquals(listOf("Galaxy Store", "Galería"), labels("ga"))
        assertEquals(listOf("Calculadora", "Cámara"), labels("ca"))
        // A word starting with it ("Archivos") beats a match inside a word ("Cámara").
        assertEquals(listOf("Mis Archivos", "Cámara"), labels("ar"))
        assertEquals(listOf("Galaxy Store"), labels("store"))
        // Start of name, then start of a word, then anywhere; alphabetical within each.
        assertEquals(listOf("Ajustes", "Mis Archivos", "Calculadora", "Cámara", "Galaxy Store", "Galería"), labels("a"))
    }

    @Test
    fun blankQuery_findsNothing_andHiddenAppsStayHidden() {
        assertTrue(labels("  ").isEmpty())
        val hidden = AppSearch.index(apps, hidden = setOf(apps[2].key))
        assertTrue(AppSearch.search(hidden, "camara").isEmpty())
    }

    @Test
    fun blurSteps_changeOnlyAFewTimes() {
        assertEquals(0, blurStep(0f))
        assertEquals(1, blurStep(0.01f))
        assertEquals(2, blurStep(0.5f))
        assertEquals(4, blurStep(1f))
        val steps = (0..100).map { blurStep(it / 100f) }.distinct()
        assertEquals(listOf(0, 1, 2, 3, 4), steps)
    }
}
