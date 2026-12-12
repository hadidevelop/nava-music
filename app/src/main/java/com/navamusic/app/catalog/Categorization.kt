package com.navamusic.app.catalog

// Song categories: the hashtag mixes, the mood mixes (and the mood menu
// entry), the daily mix and the genre shelves and labels. The owner turned
// them off for now (1.5.2): the catalog shows as plain featured / newest /
// list sections. The bot still reads hashtags and moods and the catalog
// keeps them ("tags", "mood"), so turning this back on needs no data work:
// set DEFAULT to true in a build, or "flags": {"categories": true} in
// catalog/app-config.json to bring them back without an update.
object Categorization {
    const val DEFAULT = false
    const val FLAG = "categories"

    // Tests set this; null = follow the remote config, then DEFAULT.
    @Volatile var override: Boolean? = null

    // Read where the remote config is loaded (null in plain unit tests).
    @Volatile var remoteFlag: (() -> Boolean?)? = null

    val enabled: Boolean
        get() = override ?: runCatching { remoteFlag?.invoke() }.getOrNull() ?: DEFAULT

    // The Home section ids that are categories.
    val HOME_SECTIONS = setOf("mix")
}
