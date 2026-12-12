package com.navamusic.app.playback

import android.graphics.Bitmap
import java.io.ByteArrayOutputStream

// The cover the notification, lock screen and Now Bar show, handed to the
// media session as bytes (artworkData). A web url (catalog covers) or a file
// in the app's private folder is not something System UI can always open
// (filtered hosts, no read permission), so those showed a plain tinted card.
// The bytes come from the same place as the covers in the app (Artwork) and
// are kept small: at most MAX px on a side, JPEG.
object NotificationArt {
    const val MAX = 512

    // The size to scale a w x h picture to so neither side is over max.
    fun target(w: Int, h: Int, max: Int = MAX): Pair<Int, Int> {
        if (w <= 0 || h <= 0) return 0 to 0
        val side = maxOf(w, h)
        if (side <= max) return w to h
        val k = max.toDouble() / side
        return maxOf(1, (w * k).toInt()) to maxOf(1, (h * k).toInt())
    }

    fun jpeg(bitmap: Bitmap): ByteArray? = runCatching {
        val soft = if (android.os.Build.VERSION.SDK_INT >= 26 && bitmap.config == Bitmap.Config.HARDWARE) bitmap.copy(Bitmap.Config.ARGB_8888, false) else bitmap
        val (w, h) = target(soft.width, soft.height)
        val scaled = if (w == soft.width && h == soft.height) soft else Bitmap.createScaledBitmap(soft, w, h, true)
        ByteArrayOutputStream().also { scaled.compress(Bitmap.CompressFormat.JPEG, 85, it) }.toByteArray()
    }.getOrNull()
}
