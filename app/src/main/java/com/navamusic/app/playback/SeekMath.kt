package com.navamusic.app.playback

// Plain numbers behind the seek line, kept apart so they can be tested.
object SeekMath {
    // The player's duration when it knows one (C.TIME_UNSET is negative),
    // otherwise the length the song's details carry (catalog durationSec,
    // MediaStore duration). 0 = unknown.
    fun duration(playerMs: Long, metadataMs: Long?): Long = when {
        playerMs > 0 -> playerMs
        metadataMs != null && metadataMs > 0 -> metadataMs
        else -> 0L
    }

    // Share of the song played, always a real number in 0..1 (0 while the
    // length is unknown; never NaN or infinity).
    fun fraction(positionMs: Long, durationMs: Long): Float {
        if (durationMs <= 0) return 0f
        val f = positionMs.toDouble() / durationMs.toDouble()
        if (f.isNaN()) return 0f
        return f.coerceIn(0.0, 1.0).toFloat()
    }

    // Position shown on the left: never past the end when the length is known.
    fun elapsed(positionMs: Long, durationMs: Long): Long =
        if (durationMs > 0) positionMs.coerceIn(0, durationMs) else positionMs.coerceAtLeast(0)

    // Time left, or null while the length is unknown (nothing is shown then,
    // rather than a false -0:00).
    fun remaining(positionMs: Long, durationMs: Long): Long? =
        if (durationMs > 0) (durationMs - elapsed(positionMs, durationMs)).coerceAtLeast(0) else null
}
