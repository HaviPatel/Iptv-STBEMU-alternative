package com.ipvio.stream

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LangVersionsLogicTest {
    private fun movie(id: String, title: String, group: String, q: String? = null, year: Int? = 2024) =
        Item(id, Kind.MOVIE, title, year, "u$id", null, group, quality = q, lang = LangTagLogic.of(group, title, false))

    @Test fun languagesFromCategoryNames() {
        assertEquals("hi", LangTagLogic.detect("HINDI DUB | SOUTH MOVIES 4K"))
        assertEquals("ta", LangTagLogic.detect("TAMIL MOVIES 4K"))
        assertEquals("hi", LangTagLogic.detect("ENGLISH HINDI DUB"))
        assertEquals("te", LangTagLogic.detect("TELUGU MOVIES"))
    }

    @Test fun copiesAcrossCategoriesAndDubsAreOneMovie() {
        val te = movie("1", "Pushpa 2: The Rule", "TELUGU MOVIES 4K", "4K")
        val hi = movie("2", "Pushpa 2: The Rule (Hindi)", "HINDI DUB | SOUTH MOVIES 4K", "4K")
        val hiHd = movie("3", "Pushpa 2 The Rule", "HINDI DUB | SOUTH MOVIES", "HD", year = null)
        val other = movie("4", "Pushpa", "TELUGU MOVIES", year = 2021)
        val v = LangVersionsLogic.versions(te, listOf(te, hi, hiHd, other))
        assertEquals(setOf("1", "2", "3"), v.map { it.id }.toSet())
        val opts = LangVersionsLogic.options(v)
        assertEquals(listOf("te", "hi"), opts.map { it.lang })
        assertTrue(opts[1].dubbed)
        assertEquals("2", opts[1].best.id)
    }

    @Test fun chooseRememberedThenProfileLanguage() {
        val v = listOf(movie("1", "Kanguva", "TAMIL MOVIES"), movie("2", "Kanguva", "HINDI DUB | SOUTH MOVIES"))
        val opts = LangVersionsLogic.options(v)
        assertEquals("hi", LangVersionsLogic.choose(opts, null, listOf("hi", "en"))?.lang)
        assertEquals("ta", LangVersionsLogic.choose(opts, "ta", listOf("hi"))?.lang)
        assertEquals("ta", LangVersionsLogic.choose(opts, null, listOf("fr"))?.lang)
    }

    @Test fun rowsShowThePreferredCopyOnce() {
        val te = movie("1", "Devara", "TELUGU MOVIES")
        val hi = movie("2", "Devara (Hindi)", "HINDI DUB | SOUTH MOVIES")
        val idx = LangVersionsLogic.index(listOf(te, hi))
        assertEquals(listOf("2"), LangVersionsLogic.preferCopies(listOf(te, hi), idx, listOf("hi")).map { it.id })
    }

    @Test fun learnedLanguagesMostWatchedFirst() {
        assertEquals(listOf("hi", "en"), LangVersionsLogic.learnedPrefs(listOf("hi", "en", "hi", "?")))
    }
}

class SimilarLogicTest {
    private fun sim(key: String, lang: String, genres: List<Int>, kids: Boolean = false, title: String = key) =
        RecoLogic.Sim(key, lang, "G", genres, 2025, 7.0, 500, 0, kids, RecoLogic.franchise(title))

    @Test fun sameLanguageAndNoCartoonsForAThriller() {
        val src = sim("dhurandhar", "hi", listOf(28, 53))
        val r = RecoLogic.similarTo(src, listOf(
            sim("spongebob", "en", listOf(16, 10751), kids = true),
            sim("cartoon hi", "hi", listOf(16), kids = true),
            sim("action hi", "hi", listOf(28)),
            sim("action en", "en", listOf(28))
        ), emptySet(), 2026, 10)
        assertEquals(listOf("action hi"), r.map { it.key })
    }

    @Test fun oneFranchiseCannotFillTheRow() {
        val src = sim("x", "hi", listOf(28))
        val c = (1..5).map { sim("golmaal $it", "hi", listOf(28), title = "Golmaal Again $it") }
        assertEquals(2, RecoLogic.similarTo(src, c, emptySet(), 2026, 10).size)
    }

    @Test fun kidsDetection() {
        assertTrue(RecoLogic.isKids(emptyList(), "KIDS HINDI COLLECTION", "Chhota Bheem"))
        assertTrue(!RecoLogic.isKids(listOf(28), "HINDI MOVIES 4K", "Dhurandhar"))
    }
}
