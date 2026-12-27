package io.github.eugeniusz_gienek.smoothiessh

import android.content.Context
import androidx.annotation.StringRes
import org.connectbot.sshlib.SftpException
import org.connectbot.sshlib.SftpStatusCode
import java.io.FileNotFoundException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

/** Something to tell the user, in the language of the phone at the time it's shown */
class Said(@param:StringRes val id: Int, vararg val args: Any) {
    fun text(context: Context): String = context.getString(id, *args.map { if (it is Said) it.text(context) else it }.toTypedArray())
}

/**
 * Something went wrong, and it's known what.
 *
 * @property passing if it can be fine again in a moment without anybody doing something, as with a network that's gone
 */
class Problem(val said: Said, cause: Throwable? = null, val passing: Boolean = false) : Exception(cause) {
    constructor(@StringRes id: Int, vararg args: Any) : this(Said(id, *args))
}

/** If it's only because of who it was that wanted it */
val Throwable.forbidden: Boolean
    get() = generateSequence(this) { it.cause }.take(10).any {
        it is SftpException && it.statusCode == SftpStatusCode.PERMISSION_DENIED || it is Problem && it.said.id == R.string.problem_phone_not_allowed
    }

/** What to say about a mistake that comes from the network or the server */
fun Throwable.said(): Said {
    val all = generateSequence(this) { it.cause }.take(10).toList()
    all.filterIsInstance<Problem>().firstOrNull()?.let { return it.said }
    all.filterIsInstance<SftpException>().firstOrNull()?.let {
        return when (it.statusCode) {
            SftpStatusCode.PERMISSION_DENIED -> Said(R.string.problem_not_allowed)
            SftpStatusCode.NO_SUCH_FILE -> Said(R.string.problem_not_there)
            SftpStatusCode.NO_CONNECTION, SftpStatusCode.CONNECTION_LOST -> Said(R.string.problem_lost)
            // Servers say only "Failure" for nearly everything else
            else -> if (it.message.isNullOrBlank() || it.message == "Failure") Said(R.string.problem_server_refused) else Said(R.string.problem_other, it.message.orEmpty())
        }
    }
    for (one in all) {
        when (one) {
            is UnknownHostException -> return Said(R.string.problem_unknown_host)
            is NoRouteToHostException -> return Said(R.string.problem_no_route)
            is SocketTimeoutException -> return Said(R.string.problem_no_answer)
            is FileNotFoundException -> return Said(R.string.problem_phone_file)
        }
        // The library tries all addresses of a server and puts what Android said about them into one text
        val text = one.message.orEmpty().lowercase()
        when {
            "enospc" in text -> return Said(R.string.problem_phone_full)
            "could not resolve" in text || "unable to resolve" in text -> return Said(R.string.problem_unknown_host)
            "refused" in text -> return Said(R.string.problem_refused)
            "unreachable" in text || "no route" in text -> return Said(R.string.problem_no_route)
            "timed out" in text -> return Said(R.string.problem_no_answer)
        }
        if (one is ConnectException) return Said(R.string.problem_no_route)
    }
    val text = all.firstNotNullOfOrNull { it.message?.takeIf(String::isNotBlank) } ?: javaClass.simpleName
    return Said(R.string.problem_other, text)
}
