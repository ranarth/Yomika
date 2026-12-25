package ranarth.yomika.app.design

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ThemeIndependenceContractTest {
    private fun source(path: String): String = sequenceOf(
        File("src/main/java/ranarth/yomika/app/$path.kt"),
        File("app/src/main/java/ranarth/yomika/app/$path.kt"),
    ).first { it.isFile }.readText()

    @Test
    fun `background selection never changes theme and vice versa`() {
        val picker = source("design/components/ThemePicker")
        assertFalse(picker.contains("onSelect(ThemeMode.Custom)"))
        assertFalse(picker.contains("onSelect(ClassicThemes.first())"))
        assertFalse(picker.contains("selected == ThemeMode.Custom && source == customBg"))
        val main = source("app/MainActivity")
        assertTrue(main.contains("val bgSource = customBg"))
        assertTrue(main.contains("saveThemeMode(applicationContext, it.name)"))
        assertTrue(main.contains("saveCustomBg(applicationContext, source)"))
        assertFalse(main.contains("if (themeMode == ThemeMode.Custom) customBg else null"))
    }

    @Test
    fun `no explicit theme choice defaults to system glass pair`() {
        val main = source("app/MainActivity")
        // New installs and restores without a saved mode land on System
        // (Frosted/Dark Glass by phone mode); a saved explicit pick wins.
        assertTrue(main.contains("ThemeMode.fromSaved(savedMode) ?: ThemeMode.System"))
        assertTrue(main.contains("ThemeMode.fromSaved(mode) ?: ThemeMode.System"))
        assertFalse(main.contains("?: ThemeMode.SoftSepiaFolio"))
    }
}
