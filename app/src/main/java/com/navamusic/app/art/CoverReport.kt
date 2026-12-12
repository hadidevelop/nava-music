package com.navamusic.app.art

// Who may see "wrong cover" (report a wrong cover). Aviko Beat catalog songs
// carry the cover the owner published with the song through the bot, so the
// action never shows for them. A phone song shows it only when the cover on
// screen came from an online lookup; a picture inside the file or one the
// user picked is not a lookup the app could have got wrong.
object CoverReport {
    enum class Origin { MANUAL, EMBEDDED, ONLINE, NONE }

    fun canReport(isCatalogSong: Boolean, origin: Origin?): Boolean =
        !isCatalogSong && origin == Origin.ONLINE
}
