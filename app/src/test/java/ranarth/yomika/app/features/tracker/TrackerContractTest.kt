package ranarth.yomika.app.features.tracker

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import ranarth.yomika.app.features.tracker.data.TrackStatus
import ranarth.yomika.app.features.tracker.data.TrackerAuthKind
import ranarth.yomika.app.features.tracker.data.TrackerService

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
        // OAuth return deep links for every browser-OAuth service.
        val manifest = read("app/src/main/AndroidManifest.xml")
        TrackerService.entries
            .filter { it.authKind == TrackerAuthKind.BrowserOAuth }
            .forEach { service ->
                val data = if (service.authPath.isNotBlank()) {
                    "android:scheme=\"${service.authScheme}\" " +
                        "android:path=\"${service.authPath}\""
                } else {
                    "android:scheme=\"${service.authScheme}\" " +
                        "android:host=\"${service.authHost}\""
                }
                assertTrue(service.displayName, manifest.contains(data))
            }
        // Android merges every <data> in one intent-filter into the
        // cross product of schemes/hosts/paths. Comick's path must
        // never share a filter with the host-only returns, or
        // yomika://<service>-auth (empty path) stops matching and
        // the browser stays on the Allow page.
        val filters = Regex("""<intent-filter(?:\s[^>]*)?>""")
            .split(manifest)
            .drop(1)
            .map { it.substringBefore("</intent-filter>") }
        filters.forEach { filter ->
            assertFalse(
                "path and host in one filter: $filter",
                filter.contains("android:path=") &&
                    filter.contains("android:host="),
            )
        }
        // Comick's host-less return (path only) trips lint's
        // AppLinkUrlError; the suppression stays scoped to that
        // one filter, never the host-based returns.
        assertEquals(
            1,
            manifest.split("""tools:ignore="AppLinkUrlError"""").size - 1,
        )
        assertTrue(
            manifest.contains(
                """<intent-filter tools:ignore="AppLinkUrlError">""",
            ),
        )
        // Comick uses a native reverse-domain scheme with the naming
        // authority omitted (single slash, path only); MyAnimeList and
        // the rest use yomika://<service>-auth. TrackerConnect shows
        // redirectUri as the registration hint.
        assertEquals(
            "ranarth.yomika.app:/comick-auth",
            TrackerService.Comick.redirectUri,
        )
        assertEquals(
            "yomika://myanimelist-auth",
            TrackerService.MyAnimeList.redirectUri,
        )
        // Reverse-domain MAL return stays handled, manifest keeps
        // its handler.
        assertTrue(
            manifest.contains(
                "android:scheme=\"ranarth.yomika.app\" " +
                    "android:host=\"myanimelist-auth\"",
            ),
        )
        assertEquals(
            TrackerService.MyAnimeList,
            TrackerService.fromAuthRedirect(
                "ranarth.yomika.app", "myanimelist-auth", null,
            ),
        )
        assertEquals(
            TrackerService.MyAnimeList,
            TrackerService.fromAuthRedirect("yomika", "myanimelist-auth", null),
        )
        assertEquals(
            null,
            TrackerService.fromAuthRedirect(
                "ranarth.yomika.app", null, "/myanimelist-auth",
            ),
        )
        TrackerService.entries
            .filter {
                it.authKind == TrackerAuthKind.BrowserOAuth &&
                    it != TrackerService.Comick
            }
            .forEach { service ->
                assertEquals(
                    service.displayName,
                    "yomika://${service.authHost}",
                    service.redirectUri,
                )
            }
        assertEquals(
            TrackerService.Comick,
            TrackerService.fromAuthRedirect(
                "ranarth.yomika.app", null, "/comick-auth",
            ),
        )
        assertEquals(
            null,
            TrackerService.fromAuthRedirect("yomika", "comick-auth", null),
        )
        assertEquals(
            null,
            TrackerService.fromAuthRedirect(
                "ranarth.yomika.app", "comick-auth", null,
            ),
        )
        // MAL authorize explicitly sends the plain PKCE method and
        // registered redirect URI, in this order: client_id,
        // code_challenge, code_challenge_method, response_type,
        // redirect_uri. No state.
        val mal = read(
            "app/src/main/java/ranarth/yomika/app/features/tracker/data/TrackerData.kt",
        )
        val clientIdx = mal.indexOf("appendQueryParameter(\"client_id\", clientId)")
        val challengeIdx =
            mal.indexOf("appendQueryParameter(\"code_challenge\", verifier)")
        val methodIdx = mal.indexOf(
            "appendQueryParameter(\"code_challenge_method\", \"plain\")",
        )
        val responseIdx =
            mal.indexOf("appendQueryParameter(\"response_type\", \"code\")")
        val redirectIdx = mal.indexOf(
            "appendQueryParameter(" +
                "\"redirect_uri\", \"yomika://myanimelist-auth\")",
        )
        assertTrue(clientIdx in 0 until challengeIdx)
        assertTrue(challengeIdx < methodIdx)
        assertTrue(methodIdx < responseIdx)
        assertTrue(responseIdx < redirectIdx)
        assertFalse(mal.contains("appendQueryParameter(\"state\""))
        // Token exchange repeats the exact same redirect_uri.
        assertTrue(
            mal.contains(
                ".add(\"redirect_uri\", \"yomika://myanimelist-auth\")",
            ),
        )
        // Tracker login opens like Mihon: ACTION_VIEW pinned to the
        // default browser package, not a Custom Tab.
        val connect = read(
            "app/src/main/java/ranarth/yomika/app/features/tracker/ui/TrackerConnect.kt",
        )
        assertTrue(connect.contains("openTrackerLoginInBrowser"))
        assertTrue(connect.contains("defaultBrowserPackageName()"))
        assertTrue(connect.contains("setPackage(it)"))
        // Book Detail shortcut opens Select tracker, not a MAL login.
        val sheet = read(
            "app/src/main/java/ranarth/yomika/app/features/tracker/ui/TrackerSheet.kt",
        )
        assertTrue(sheet.contains("trk_select_tracker"))
        assertTrue(sheet.contains("TrackerService.entries"))
    }

    @Test
    fun `all nine Mihon services are present`() {
        assertEquals(9, TrackerService.entries.size)
        assertEquals(
            setOf(
                "MangaBaka", "MyAnimeList", "AniList", "Kitsu",
                "MangaUpdates", "Shikimori", "Bangumi", "Hikka", "Comick",
            ),
            TrackerService.entries.map { it.displayName }.toSet(),
        )
        // Password services need no app registration.
        assertEquals(
            setOf("Kitsu", "MangaUpdates"),
            TrackerService.entries
                .filter { it.authKind == TrackerAuthKind.Password }
                .map { it.displayName }.toSet(),
        )
    }
}
