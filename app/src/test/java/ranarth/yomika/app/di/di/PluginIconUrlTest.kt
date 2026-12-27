package ranarth.yomika.app.di

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PluginIconUrlTest {
    @Test
    fun repositoryIconsUseTheThrottledLane() {
        assertTrue(
            isPluginIconUrl(
                "https://raw.githubusercontent.com/ranarth/external-sources/refs/heads/v2/icons/mgeko.png",
            ),
        )
    }

    @Test
    fun coversAndPagesStayOnTheFastLane() {
        assertFalse(isPluginIconUrl("https://cdn.example.com/covers/book.jpg"))
        assertFalse(isPluginIconUrl("https://cdn.example.com/pages/001.webp?icons=1"))
        assertFalse(isPluginIconUrl("not a url"))
    }
}
