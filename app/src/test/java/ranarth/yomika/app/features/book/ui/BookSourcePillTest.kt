package ranarth.yomika.app.features.book.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import ranarth.yomika.data.library.libraryBookKey

class BookSourcePillTest {

    @Test
    fun `plugin book in library is not local despite miru-book key`() {
        val key = libraryBookKey("shinigami", "https://s2.shinigami.mx/series/villain-to-kill")
        assertTrue(key.startsWith("miru-book:"))
        assertFalse(isLocalBookIdentity(key))
    }

    @Test
    fun `plain plugin url is not local`() {
        assertFalse(isLocalBookIdentity("https://s2.shinigami.mx/series/villain-to-kill"))
    }

    @Test
    fun `local books stay local wrapped or plain`() {
        assertTrue(isLocalBookIdentity(libraryBookKey("local-books", "local://book-1")))
        assertTrue(isLocalBookIdentity(libraryBookKey("local-manga", "local-file://abc")))
        assertTrue(isLocalBookIdentity("local://book-1"))
        assertTrue(isLocalBookIdentity("local-file://abc"))
        assertTrue(isLocalBookIdentity("https://example.com/book", installId = "local-books"))
        assertTrue(isLocalBookIdentity("local://book-1", installId = "local"))
    }
}
