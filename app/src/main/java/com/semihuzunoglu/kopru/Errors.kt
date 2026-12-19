package com.semihuzunoglu.kopru

/** Turns provider errors into plain sentences in the app's language. */
object Errors {
    fun message(e: ApiException, noModel: Boolean = false): String {
        if (noModel || (e.kind == ErrKind.NO_ADDRESS && e.code == -1)) return Strings.get(R.string.err_no_model)
        return Strings.get(
            when (e.kind) {
                ErrKind.NO_INTERNET -> R.string.err_no_internet
                ErrKind.NO_ADDRESS -> R.string.err_no_address
                ErrKind.INSECURE -> R.string.err_insecure
                ErrKind.KEY -> R.string.err_key
                ErrKind.BALANCE -> R.string.err_balance
                ErrKind.NOT_FOUND -> R.string.err_not_found
                ErrKind.LIMIT -> R.string.err_limit
                ErrKind.BUSY -> R.string.err_busy
                ErrKind.TOO_LONG -> R.string.err_too_long
                ErrKind.IMAGE -> R.string.err_image
                ErrKind.BAD_REQUEST -> R.string.err_bad_request
                ErrKind.TIMEOUT -> R.string.err_timeout
                ErrKind.BLOCKED -> R.string.err_blocked
                ErrKind.TERMS -> R.string.err_terms
                ErrKind.CANCELED -> R.string.reply_stopped
                ErrKind.UNKNOWN -> R.string.err_unknown
            }
        )
    }

    /** A few words, used when another model takes over. */
    fun short(k: ErrKind): String = Strings.get(
        when (k) {
            ErrKind.KEY -> R.string.short_key
            ErrKind.BALANCE -> R.string.short_balance
            ErrKind.NOT_FOUND -> R.string.short_not_found
            ErrKind.LIMIT -> R.string.short_limit
            ErrKind.TIMEOUT -> R.string.short_timeout
            ErrKind.IMAGE -> R.string.short_image
            ErrKind.TERMS -> R.string.short_terms
            else -> R.string.short_busy
        }
    )

    fun describe(e: ApiException): String {
        val code = if (e.code > 0) "HTTP ${e.code}" else ""
        return listOf(code, e.raw.take(1500)).filter { it.isNotBlank() }.joinToString("\n")
    }
}
