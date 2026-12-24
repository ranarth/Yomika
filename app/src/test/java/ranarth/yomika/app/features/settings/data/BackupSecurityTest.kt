package ranarth.yomika.app.features.settings.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupSecurityTest {
    private val withKeys = PersistedSettings(
        googlePaKeys = "g",
        geminiKeys = "ge",
        openAiKeys = "oa",
        openAiCompatibleKeys = "oac",
        anthropicKeys = "an",
        deeplKeys = "dl",
        yandexCloudKeys = "ya",
        yandexCloudFolderId = "folder",
        openAiModel = "gpt-x",
    )

    @Test
    fun `withoutApiKeys blanks every credential but keeps configuration`() {
        val stripped = withKeys.withoutApiKeys()
        assertTrue(
            listOf(
                stripped.googlePaKeys, stripped.geminiKeys, stripped.openAiKeys,
                stripped.openAiCompatibleKeys, stripped.anthropicKeys,
                stripped.deeplKeys, stripped.yandexCloudKeys,
                stripped.yandexCloudFolderId,
            ).all { it.isEmpty() },
        )
        assertEquals("gpt-x", stripped.openAiModel)
    }

    @Test
    fun `restore of a key-free backup keeps existing keys`() {
        val restored = withKeys.withoutApiKeys().withApiKeysFrom(withKeys)
        assertEquals(withKeys.openAiKeys, restored.openAiKeys)
        assertEquals(withKeys.yandexCloudFolderId, restored.yandexCloudFolderId)
    }

    @Test
    fun `archived keys still win over existing ones`() {
        val archived = PersistedSettings(openAiKeys = "new")
        assertEquals("new", archived.withApiKeysFrom(withKeys).openAiKeys)
        // Providers the archive left blank keep the device value.
        assertEquals(withKeys.geminiKeys, archived.withApiKeysFrom(withKeys).geminiKeys)
    }

    @Test
    fun `api keys are opt-in by default`() {
        assertFalse(BackupOptions().includeApiKeys)
        assertFalse(PersistedSettings().backupIncludeApiKeys)
    }

    @Test
    fun `plugin kv credential entries are filtered from key-free backups`() {
        val kv = PluginKvBackup(
            mapOf(
                "site:theme" to "dark",
                "site:password" to "hunter2",
                "site:api_token" to "tok",
                "other:reading_position" to "42",
            ),
        )
        assertEquals(
            mapOf("site:theme" to "dark", "other:reading_position" to "42"),
            kv.withoutCredentialEntries().entries,
        )
    }
}
