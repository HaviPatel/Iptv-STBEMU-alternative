package com.ipvio.stream

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Bugs found in the full code review (Dec 2026), pinned so they don't come back. */
class QaReviewTest {
    @Test fun importThatReadNothingKeepsTheStoredLists() {
        assertFalse(ListImportLogic.shouldReplace(rowsRead = 0, playlistSize = 500))
        assertFalse(ListImportLogic.shouldReplace(rowsRead = 40, playlistSize = 0))
        assertTrue(ListImportLogic.shouldReplace(rowsRead = 40, playlistSize = 500))
    }

    @Test fun phoneFormKeepsAPasswordWithAStrayPercentSign() {
        val f = PhoneImportLogic.parseForm("code=1234&pass=50%off&url=http%3A%2F%2Fa.tld")
        assertEquals("50%off", f["pass"])
        assertEquals("http://a.tld", f["url"])
        assertEquals("1234", f["code"])
    }
}
