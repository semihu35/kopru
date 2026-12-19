package com.semihuzunoglu.kopru

object Text {
    /** Lowercase without Turkish letters, so "Işık" and "isik" find each other. */
    fun fold(s: String): String {
        val sb = StringBuilder(s.length)
        for (ch in s) {
            sb.append(
                when (ch) {
                    'I', 'ı', 'İ', 'i' -> 'i'
                    'Ş', 'ş' -> 's'
                    'Ğ', 'ğ' -> 'g'
                    'Ü', 'ü' -> 'u'
                    'Ö', 'ö' -> 'o'
                    'Ç', 'ç' -> 'c'
                    else -> ch.lowercaseChar()
                }
            )
        }
        return sb.toString()
    }

    /** Rough token count. Good enough to decide what fits. */
    fun tokens(s: String): Int = (s.length / 3.2).toInt() + 1
}
