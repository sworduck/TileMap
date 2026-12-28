package dev.tilemap

import dev.tilemap.internal.http.*
import kotlin.test.*

class HttpPolicyTest {
    @Test fun optionsAndTemplateValidation() {
        assertFailsWith<IllegalArgumentException> { TileHttpOptions(timeoutMillis = 0) }
        assertFailsWith<IllegalArgumentException> { TileHttpOptions(maxResponseBytes = -1) }
        assertFailsWith<IllegalArgumentException> { TileHttpOptions(maxConcurrentRequests = 0) }
        assertFailsWith<IllegalArgumentException> { TileHttpOptions(maxRetries = -1) }
        validateTemplate("https://tiles.example.org:443/{z}/{x}?row={y}")
        for (bad in listOf("http://example.org/{z}/{x}/{y}", "/{x}/{y}/{z}", "https://a/{z}/{x}",
            "https://secret@a/{z}/{x}/{y}", "https://a/{z}/{x}#{y}", "https://{x}.a/{z}/{y}",
            "https://a:99999/{z}/{x}/{y}", "https://a/{z}/{x}/{y}/{token}")) {
            val failure = assertFailsWith<IllegalArgumentException> { validateTemplate(bad) }
            assertFalse(failure.toString().contains("secret"))
        }
    }

    @Test fun safeRetryAfter() {
        assertEquals(2000L, retryAfter(" 2 "))
        assertEquals(Long.MAX_VALUE, retryAfter("9999999999999999999999999999"))
        assertEquals(0L, retryAfter("Sun, 06 Nov 1994 08:49:37 GMT"))
        assertNull(retryAfter("-1"))
        assertNull(retryAfter("not a date"))
    }

    @Test fun malformedHeadersAreRejectedWithoutReadingBeyondBuffer() {
        val prefix = byteArrayOf(-1,-40,-1,-32,0,7,1,2,3,-1,-64,-1,-1,-62,0,11,8,1,0,1,0,1,1,1,0)
        for (end in prefix.indices) assertFalse(prefix.copyOf(end).isTileImage(256))
        assertTrue(prefix.isTileImage(256))
        assertFalse(prefix.isTileImage(128))
        assertFalse(byteArrayOf(-1,-40,-1,-32,-1,-1).isTileImage(256))
        assertFalse("not a tile".encodeToByteArray().isTileImage(256))
    }
}
