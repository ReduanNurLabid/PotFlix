package com.potflix.util

/**
 * Removes collection numbering that folder names add in front of titles
 * ("01 - Iron Man", "097. 2001-A Space Odyssey", "01-James Bond - Dr. No") while leaving real
 * titles that start with a number alone ("1-800-Hot-Nite", "10 Cloverfield Lane", "009 Re-Cyborg", "9").
 *
 * Rules (checked against every bundled title: 62 cleaned, 555 number-led titles untouched):
 *  1. 1–3 digits, then "." or "-", then at least one space  -> "01 - Iron Man", "1 - Nenokkadine"
 *  2. zero-padded number glued to a letter with "-"          -> "01-James Bond - Dr. No"
 */
object TitleCleaner {
    private val numberedWithSpace = Regex("^\\d{1,3}\\s*[.\\-]\\s+(?=\\S)")
    private val zeroPaddedDash = Regex("^0\\d{1,2}-(?=\\p{L})")

    fun clean(title: String): String {
        var c = numberedWithSpace.replaceFirst(title, "")
        if (c == title) c = zeroPaddedDash.replaceFirst(title, "")
        return c.trim().ifEmpty { title }
    }
}
