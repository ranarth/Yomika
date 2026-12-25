package ranarth.yomika.uikit

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GlassThemeContractTest {
    private fun source(name: String): String = sequenceOf(
        File("src/main/java/ranarth/yomika/uikit/$name.kt"),
        File("ui-kit/src/main/java/ranarth/yomika/uikit/$name.kt"),
    ).first { it.isFile }.readText()

    @Test
    fun `glass surfaces have no elevation shadow and derived containers`() {
        val theme = source("MiruTheme")
        // Translucent plate: shadow would show through as a dirty frame.
        assertTrue(theme.contains("miruCardSurface().alpha < 1f -> 0.dp"))
        assertTrue(theme.contains("surfaceContainerHighest = containerHighest"))
        assertTrue(theme.contains("surfaceContainer = containerMid"))
        // Frost backing clipped to the pill radius.
        assertTrue(theme.contains(".clip(shape)\n                    .background(tone, shape)"))
        // Background independent of theme; only Custom is on-image.
        assertTrue(theme.contains("val onImage = bgBitmap != null && mode == ThemeMode.Custom"))
        val card = source("MiruCard")
        assertTrue(card.contains("Modifier.clip(shape).padding(contentPadding)"))
        assertFalse(theme.contains("LocalMiruOnImage provides (bgBitmap != null)"))
    }
}
