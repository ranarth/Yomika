package ranarth.yomika.app.features.updates.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class AppUpdateDialogTest {
    @Test
    fun `whats new keeps three concise lines`() {
        val body = "## What's new\n- Faster preloading\n- Better covers\n- UI polish\n- Extra line"
        assertEquals(
            listOf("Faster preloading", "Better covers", "UI polish"),
            appUpdateWhatsNew(body),
        )
        assertEquals(emptyList<String>(), appUpdateWhatsNew(null))
    }
}
