package ranarth.yomika.app.features.library.ui

import ranarth.yomika.app.design.components.toPreset
import ranarth.yomika.app.features.library.domain.CardStyle
import ranarth.yomika.uikit.MiruCardPreset
import org.junit.Assert.assertEquals
import org.junit.Test

class CardStyleMappingTest {
    @Test
    fun `old styles map to the approved presets`() {
        assertEquals(MiruCardPreset.OnCover, CardStyle.CoverTitle.toPreset())
        assertEquals(MiruCardPreset.Mat, CardStyle.BelowCover.toPreset())
        assertEquals(MiruCardPreset.ProgressAbove, CardStyle.Stats.toPreset())
        assertEquals(MiruCardPreset.List, CardStyle.Horizontal.toPreset())
    }

    @Test
    fun `new styles map to themselves`() {
        assertEquals(MiruCardPreset.Mat, CardStyle.Mat.toPreset())
        assertEquals(MiruCardPreset.Above, CardStyle.Above.toPreset())
        assertEquals(MiruCardPreset.Mat, CardStyle.Share.toPreset())
        assertEquals(MiruCardPreset.OnCover, CardStyle.OnCover.toPreset())
        assertEquals(MiruCardPreset.OnCoverAbove, CardStyle.OnCoverAbove.toPreset())
        assertEquals(MiruCardPreset.ProgressAbove, CardStyle.ProgressAbove.toPreset())
    }
}
