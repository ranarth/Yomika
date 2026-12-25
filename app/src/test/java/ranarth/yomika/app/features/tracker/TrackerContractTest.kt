package ranarth.yomika.app.features.tracker

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import ranarth.yomika.app.features.tracker.data.TrackStatus

class TrackerContractTest {

    @Test
    fun `status maps to MAL list values`() {
        assertEquals("reading", TrackStatus.Reading.malValue)
        assertEquals("plan_to_read", TrackStatus.PlanToRead.malValue)
        assertEquals("completed", TrackStatus.Complete.malValue)
        assertEquals(TrackStatus.Complete, TrackStatus.fromMal("completed"))
        assertEquals(TrackStatus.Reading, TrackStatus.fromMal("on_hold"))
    }

    @Test
    fun `tracker surfaces are wired`() {
        val root = generateSequence(File(requireNotNull(System.getProperty("user.dir")))) {
            it.parentFile
        }.first { File(it, "settings.gradle.kts").isFile }
        fun read(path: String) = File(root, path).readText()
        // Settings row under Reader + its own page.
        assertTrue(
            read(
                "app/src/main/java/ranarth/yomika/app/features/settings/ui/SettingsScreen.kt",
            ).contains("SettingsRoutes.Tracker"),
        )
        // Gear menu item directly below Edit title.
        val book = read(
            "app/src/main/java/ranarth/yomika/app/features/book/ui/BookScreen.kt",
        )
        val editTitle = book.indexOf("book_action_edit_title")
        val tracker = book.indexOf("R.string.st_tracker", editTitle)
        val changeCover = book.indexOf("book_action_change_cover", editTitle)
        assertTrue(editTitle >= 0 && tracker in (editTitle + 1) until changeCover)
        // OAuth return deep link.
        assertTrue(
            read("app/src/main/AndroidManifest.xml")
                .contains("android:host=\"myanimelist-auth\""),
        )
    }
}
