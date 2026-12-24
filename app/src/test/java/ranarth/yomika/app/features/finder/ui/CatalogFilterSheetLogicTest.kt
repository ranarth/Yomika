package ranarth.yomika.app.features.finder.ui

import ranarth.yomika.app.features.finder.domain.CatalogFilters
import ranarth.yomika.app.features.finder.domain.CatalogSort
import ranarth.yomika.app.features.finder.domain.PluginFilter
import ranarth.yomika.app.features.finder.domain.PluginFilterOption
import ranarth.yomika.app.features.finder.domain.PluginFilterType
import ranarth.yomika.app.features.finder.domain.PluginFilterValue
import ranarth.yomika.app.features.finder.domain.pluginFilterDefaults
import ranarth.yomika.app.features.finder.domain.withPluginDraft
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// Pure decision table of the filter sheet: opening the sheet or seeding the
// schema must never fire a catalogue request, and Reset must stay reachable
// while stale plugin values survive in the applied snapshot.
class CatalogFilterSheetLogicTest {

    private val schema = listOf(
        PluginFilter(
            key = "kind",
            type = PluginFilterType.Select,
            label = "Kind",
            options = listOf(PluginFilterOption("all", "All")),
            defaultValue = "all",
        ),
    )
    private val defaults = pluginFilterDefaults(schema)

    @Test
    fun `reset is enabled for stale plugin values under an empty schema`() {
        val applied = CatalogFilters(pluginValues = mapOf("ghost_included" to listOf("x")))

        assertTrue(
            CatalogFilterEmission.canReset(
                applied = applied,
                draft = CatalogFilters(),
                local = false,
                pluginDraft = emptyMap(),
                pluginDefaults = emptyMap(),
            ),
        )
    }

    @Test
    fun `reset is disabled when nothing differs`() {
        assertFalse(
            CatalogFilterEmission.canReset(
                applied = CatalogFilters(),
                draft = CatalogFilters(),
                local = false,
                pluginDraft = defaults,
                pluginDefaults = defaults,
            ),
        )
        assertFalse(
            CatalogFilterEmission.canReset(
                applied = CatalogFilters(),
                draft = CatalogFilters(),
                local = true,
                pluginDraft = emptyMap(),
                pluginDefaults = emptyMap(),
            ),
        )
    }

    @Test
    fun `reset is enabled for a changed plugin draft and a local draft`() {
        val changed = defaults + ("kind" to PluginFilterValue.Select("novel"))

        assertTrue(
            CatalogFilterEmission.canReset(
                applied = CatalogFilters(),
                draft = CatalogFilters(),
                local = false,
                pluginDraft = changed,
                pluginDefaults = defaults,
            ),
        )
        assertTrue(
            CatalogFilterEmission.canReset(
                applied = CatalogFilters(sort = CatalogSort.Latest),
                draft = CatalogFilters(sort = CatalogSort.Latest),
                local = true,
                pluginDraft = emptyMap(),
                pluginDefaults = emptyMap(),
            ),
        )
    }
}
