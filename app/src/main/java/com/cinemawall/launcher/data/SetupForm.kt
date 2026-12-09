package com.cinemawall.launcher.data

import java.net.URLDecoder

/**
 * What the phone setup page sends, checked before anything is saved.
 * Plain Kotlin (no Android classes) so it can be unit tested.
 */
data class SetupForm(
    val xtream: Boolean,
    /** null = leave the saved value alone (blank box). */
    val server: String?,
    val user: String?,
    val pass: String?,
    val m3u: String?,
    val epg: String?,
    /** Tick box: forget the saved guide address. */
    val clearEpg: Boolean,
    val pin: String,
) {
    sealed interface Check {
        data class Ok(val form: SetupForm) : Check
        data class Bad(val message: String) : Check
    }

    companion object {
        /** Largest form accepted, in bytes. */
        const val MAX_BODY = 16 * 1024

        /** Decodes an application/x-www-form-urlencoded body; null if it is malformed. */
        fun decode(body: String): Map<String, String>? = try {
            body.split('&').filter { it.isNotEmpty() }.associate {
                URLDecoder.decode(it.substringBefore('='), "UTF-8") to
                    URLDecoder.decode(it.substringAfter('=', ""), "UTF-8")
            }
        } catch (_: IllegalArgumentException) {
            null
        }

        private fun looksLikeWebAddress(s: String) =
            Regex("""^https?://[^\s/?#]+""", RegexOption.IGNORE_CASE).containsMatchIn(s)

        /**
         * Checks a submitted form against the PIN shown on the TV and the
         * values already saved (so blank boxes keep what's there).
         */
        fun check(fields: Map<String, String>, expectedPin: String, hasSavedM3u: Boolean, hasSavedXtream: Boolean): Check {
            val pin = fields["pin"].orEmpty().filter { it.isDigit() }
            if (pin != expectedPin) return Check.Bad("That code doesn't match the one on the TV screen.")
            fun opt(k: String) = fields[k]?.trim()?.ifEmpty { null }
            val xtream = fields["src"] == "xtream"
            val form = SetupForm(
                xtream = xtream,
                server = opt("server"),
                user = opt("user"),
                pass = fields["pass"]?.ifEmpty { null }, // passwords keep their spaces
                m3u = opt("m3u"),
                epg = opt("epg"),
                clearEpg = fields["clear_epg"] != null,
                pin = pin,
            )
            if (xtream) {
                if (form.server == null && !hasSavedXtream) return Check.Bad("Enter the server address.")
                if (form.server != null && form.server.contains(' ')) return Check.Bad("The server address can't contain spaces.")
                if (form.user == null && !hasSavedXtream) return Check.Bad("Enter your username.")
                if (form.pass == null && !hasSavedXtream) return Check.Bad("Enter your password.")
            } else {
                if (form.m3u == null && !hasSavedM3u) return Check.Bad("Enter the playlist address.")
                if (form.m3u != null && !looksLikeWebAddress(form.m3u)) {
                    return Check.Bad("The playlist address should start with http:// or https://")
                }
            }
            if (form.epg != null && !looksLikeWebAddress(form.epg)) {
                return Check.Bad("The guide address should start with http:// or https://")
            }
            return Check.Ok(form)
        }
    }
}
