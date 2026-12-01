package com.ipvio.stream

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RecoLogicTest {
    @Test fun recentWatchesWeighMore() {
        val w = RecoLogic.genreWeights(listOf(listOf(28), listOf(35), listOf(35)))
        // Comedy twice beats action once, but action (most recent) still counts the most per title
        assertEquals(listOf(35, 28), RecoLogic.topGenres(w, 2))
        assertTrue(w.getValue(28) > w.getValue(35) / 2)
    }

    @Test fun titlesInTheTasteRankFirst() {
        val w = RecoLogic.genreWeights(listOf(listOf(27), listOf(27, 53)))
        val horror = RecoLogic.Cand("h", listOf(27), 6.5, 800, 2024)
        val drama = RecoLogic.Cand("d", listOf(18), 8.0, 5000, 2024)
        assertEquals(listOf("h", "d"), RecoLogic.rank(listOf(drama, horror), w, 2026, 10).map { it.key })
    }

    @Test fun withoutHistoryQualityAndAgeDecide() {
        val old = RecoLogic.Cand("old", listOf(18), 8.0, 5000, 2015)
        val new = RecoLogic.Cand("new", listOf(18), 7.6, 3000, 2026)
        val weak = RecoLogic.Cand("weak", listOf(18), 4.5, 3000, 2026)
        assertEquals(listOf("new", "old", "weak"), RecoLogic.rank(listOf(old, weak, new), emptyMap(), 2026, 10).map { it.key })
    }

    @Test fun fewVotesArePulledToAverage() {
        assertTrue(RecoLogic.quality(9.5, 5) < RecoLogic.quality(8.0, 5000))
    }

    @Test fun eachKeyOnceAndLimit() {
        val a = RecoLogic.Cand("a", listOf(1), 7.0, 1000, 2025)
        val r = RecoLogic.rank(listOf(a, a.copy(rating = 6.0), RecoLogic.Cand("b", listOf(1), 6.0, 1000, 2025)), emptyMap(), 2026, 1)
        assertEquals(listOf("a"), r.map { it.key })
    }

    @Test fun interleaveTakesTurns() {
        assertEquals(listOf(1, 10, 2, 20, 3), RecoLogic.interleave(listOf(listOf(1, 2, 3), listOf(10, 20))))
    }
}

class ProviderSearchLogicTest {
    @Test fun allWordsMustBeInTheTitle() {
        assertTrue(ProviderSearchLogic.matches("Drishyam 2 (2022) 4K", "drishyam"))
        assertTrue(ProviderSearchLogic.matches("DRISHYAM: THE CONCLUSION", "Drishyam conclusion"))
        assertTrue(!ProviderSearchLogic.matches("Iron Coast", "drishyam"))
        assertTrue(!ProviderSearchLogic.matches("Anything", "  "))
    }
}
