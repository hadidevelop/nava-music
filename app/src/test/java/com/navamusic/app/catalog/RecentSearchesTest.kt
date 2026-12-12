package com.navamusic.app.catalog

import org.junit.Assert.assertEquals
import org.junit.Test

// Recent searches: newest first, once each, at most MAX, kept as text.
class RecentSearchesTest {
    @Test fun newestFirstOnceEach() {
        var l = emptyList<String>()
        l = RecentSearches.added(l, "Morteza")
        l = RecentSearches.added(l, "  baz   mano ")
        l = RecentSearches.added(l, "morteza")
        assertEquals(listOf("morteza", "baz mano"), l)
        // Arabic and Persian spellings are the same search.
        l = RecentSearches.added(l, "مرتضي")
        l = RecentSearches.added(l, "مرتضی")
        assertEquals(listOf("مرتضی", "morteza", "baz mano"), l)
        assertEquals(l, RecentSearches.added(l, "   "))
    }

    @Test fun capped() {
        var l = emptyList<String>()
        for (i in 1..20) l = RecentSearches.added(l, "q$i")
        assertEquals(RecentSearches.MAX, l.size)
        assertEquals("q20", l.first())
    }

    @Test fun storedAsText() {
        val l = listOf("a", "باز منو")
        assertEquals(l, RecentSearches.decode(RecentSearches.encode(l)))
        assertEquals(emptyList<String>(), RecentSearches.decode(null))
    }
}
