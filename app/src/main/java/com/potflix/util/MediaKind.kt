package com.potflix.util

/**
 * One rule for "is this library category a TV category?". Before, only names containing
 * "Series" or "tvshows" counted, so Circle's "Hindi TV Serials", "Anime" and "Indian TV Shows"
 * were treated as movies and their shows had no playable stream.
 */
object MediaKind {
    private val TV_CATEGORY = Regex("""series|serials?|tvshows|tv shows|^anime$|indian tv""", RegexOption.IGNORE_CASE)

    fun isTvCategory(category: String?): Boolean = category != null && TV_CATEGORY.containsMatchIn(category)

    /** A stored video of quality "Folder" (or a Circle series post) is a series folder. */
    fun isSeriesQuality(quality: String?): Boolean = quality.equals("Folder", ignoreCase = true)
}
