package io.github.eugeniusz_gienek.smoothiessh

import kotlinx.coroutines.CompletableDeferred

/** Something only the user can answer while a connection is made */
sealed class Question {
    /**
     * A password, or whatever else the server wants to know.
     *
     * @property shown if one may see what's typed
     * @property keep if it makes sense to remember it
     * @property wrong if the last answer wasn't right
     */
    class Secret(val title: Said, val label: Said, val shown: Boolean, val keep: Boolean, val wrong: Boolean) : Question() {
        data class Answer(val text: String, val keep: Boolean)

        val answer = CompletableDeferred<Answer?>()
    }

    /**
     * Whether the server is the right one.
     *
     * @property before the fingerprint it had up to now, null for a server that's new
     */
    class Server(val name: String, val type: String, val fingerprint: String, val before: String?) : Question() {
        val answer = CompletableDeferred<Boolean>()
    }
}
