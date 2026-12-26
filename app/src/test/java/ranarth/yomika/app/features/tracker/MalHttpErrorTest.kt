package ranarth.yomika.app.features.tracker

import org.junit.Assert.assertEquals
import org.junit.Test
import ranarth.yomika.app.features.tracker.data.malHttpError

class MalHttpErrorTest {

    @Test
    fun `oauth error body surfaces error and description`() {
        assertEquals(
            "MyAnimeList HTTP 400: invalid_grant: " +
                "The provided authorization grant is invalid",
            malHttpError(
                400,
                """{"error":"invalid_grant",""" +
                    """"error_description":"The provided authorization grant is invalid"}""",
            ),
        )
    }

    @Test
    fun `message and hint are included, duplicates dropped`() {
        assertEquals(
            "MyAnimeList HTTP 400: invalid_request: redirect_uri mismatch",
            malHttpError(
                400,
                """{"error":"invalid_request","message":"redirect_uri mismatch",""" +
                    """"hint":"redirect_uri mismatch"}""",
            ),
        )
    }

    @Test
    fun `non-json body falls back to raw text`() {
        assertEquals(
            "MyAnimeList HTTP 400: Bad Request",
            malHttpError(400, "  Bad   Request "),
        )
        assertEquals("MyAnimeList HTTP 500", malHttpError(500, ""))
    }
}
