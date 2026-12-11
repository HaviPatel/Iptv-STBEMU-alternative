package com.ipvio.stream

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** B-052: the history keeps its own copy of a watched title, so it still shows after a restart. Synthetic data. */
class HistoryItemsLogicTest {
    private val stub = Item(
        "st:series:42", Kind.SERIES, "Show\tWith | odd; chars, ~ here", 2024, "", "http://img.tld/p.jpg?a=1&b=2", "HINDI DUB | SOUTH",
        listOf(Episode(1, 1, "Episode 1", "stalker://1/series/abcd", listOf(Variant("stalker://1/series/abcd", "4K", "4K", "hi")), "4K")),
        added = 1_765_000_000L, tmdb = 12
    )
    private val movie = Item("st:vod:7", Kind.MOVIE, "Movie", null, "stalker://1/vod/7", null, "MOVIES", lang = "hi", src = 1)

    @Test fun roundTripKeepsEveryField() {
        val back = HistoryItemsLogic.decode(HistoryItemsLogic.encode(listOf(stub, movie)))
        assertEquals(listOf(stub, movie), back)
    }

    @Test fun longEpisodeListsAreNotCopied() {
        val eps = (1..40).map { Episode(1, it, "E$it", "http://x/$it") }
        val back = HistoryItemsLogic.decodeItem(HistoryItemsLogic.encodeItem(movie.copy(kind = Kind.SERIES, episodes = eps)))!!
        assertEquals(0, back.episodes.size)
    }

    @Test fun brokenLinesAreSkipped() {
        assertNull(HistoryItemsLogic.decodeItem("only\tthree\tfields"))
        assertEquals(listOf(movie), HistoryItemsLogic.decode("garbage\n" + HistoryItemsLogic.encodeItem(movie) + "\n\n"))
        assertEquals(emptyList<Item>(), HistoryItemsLogic.decode(null))
    }

    @Test fun keepFollowsHistoryOrder() {
        val m = mapOf(stub.id to stub, movie.id to movie)
        assertEquals(listOf(movie, stub), HistoryItemsLogic.keep(m, listOf(movie.id, "gone", stub.id)))
    }
}
