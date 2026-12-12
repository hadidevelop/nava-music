package com.navamusic.app.art

// When a missing cover is looked up again. Nothing is ever given up for
// good: a miss only waits.
//  - Some sources could not be reached (filtering, no internet, a VPN that
//    went off): try again soon, sooner each time the network changes.
//  - Every source answered and none had this exact song: wait longer, since
//    sites add covers over time.
object CoverRetryPolicy {
    data class Miss(val attempts: Int, val lastTryMs: Long, val allAnswered: Boolean)

    private val unreachable = longArrayOf(30_000, 2 * 60_000, 10 * 60_000, 30 * 60_000, 2 * 3600_000L)
    private val notFound = longArrayOf(6 * 3600_000L, 24 * 3600_000L, 3 * 24 * 3600_000L, 7 * 24 * 3600_000L)

    fun delayMs(m: Miss): Long {
        val table = if (m.allAnswered) notFound else unreachable
        return table[(m.attempts - 1).coerceIn(0, table.size - 1)]
    }

    // networkChangedMs: when the phone last got a (different) connection.
    // routeChangedMs: when a VPN last came on or went off. The way out to the
    // internet changed (an exit abroad, or back to an Iranian network), so the
    // sources that answer are not the same any more: even a song that every
    // source answered "not found" for is asked once more, if that answer is at
    // least ROUTE_RETRY_MIN_MS old (a VPN that flaps does not cause a storm).
    fun shouldTry(m: Miss?, nowMs: Long, networkChangedMs: Long, routeChangedMs: Long = 0L): Boolean {
        if (m == null) return true
        if (!m.allAnswered && networkChangedMs > m.lastTryMs) return true
        if (m.allAnswered && routeChangedMs > m.lastTryMs && nowMs - m.lastTryMs >= ROUTE_RETRY_MIN_MS) return true
        return nowMs - m.lastTryMs >= delayMs(m)
    }

    const val ROUTE_RETRY_MIN_MS = 2 * 60_000L

    fun encode(m: Miss) = "${m.attempts},${if (m.allAnswered) 1 else 0},${m.lastTryMs}"

    fun decode(s: String?): Miss? {
        val p = s?.trim()?.split(',') ?: return null
        if (p.size != 3) return null
        return Miss(p[0].toIntOrNull() ?: return null, p[2].toLongOrNull() ?: return null, p[1] == "1")
    }
}
