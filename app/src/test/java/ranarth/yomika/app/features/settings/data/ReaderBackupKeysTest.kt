package ranarth.yomika.app.features.settings.data

import ranarth.yomika.app.features.reader.data.PrefsReaderConfigStore
import java.lang.reflect.Modifier
import org.junit.Assert.assertEquals
import org.junit.Test

class ReaderBackupKeysTest {

    @Test
    fun `reader config backup keys cover every stored key`() {
        val storedKeys = PrefsReaderConfigStore::class.java.declaredFields
            .filter { Modifier.isStatic(it.modifiers) && it.name.startsWith("KEY_") }
            .map { it.get(null) as String }
            .toSet()

        assertEquals(
            storedKeys - PrefsReaderConfigStore.KEY_MANGA_MODE_EXPLICIT,
            PrefsReaderConfigStore.BackupKeys,
        )
    }
}
