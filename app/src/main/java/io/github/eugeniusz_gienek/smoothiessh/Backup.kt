package io.github.eugeniusz_gienek.smoothiessh

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONException
import org.json.JSONObject
import java.time.LocalDate

/**
 * Everything in one file, for a new phone or for the day the old one falls into the lake. It's locked with a password and
 * can be opened without this app, too: see [Age]. Inside it's the same text as in the safe, together with the settings.
 */
class Backup(val saved: Saved, val made: Long, private val settings: JSONObject) {
    fun json(): JSONObject = saved.json().put("app", APP).put("made", made).put("settings", settings)

    fun settings(to: Settings) = to.take(settings)

    companion object {
        private const val APP = "SmoothieSSH"
        private const val VERSION = 1

        /** Nobody has that many servers */
        private const val BIGGEST = 20_000_000

        /** So short that somebody could try them all */
        const val SHORTEST = 8

        fun name() = "smoothiessh-${LocalDate.now()}.age"

        fun from(json: JSONObject): Backup {
            if (json.optString("app") != APP) throw Problem(R.string.backup_unknown)
            if (json.getInt("version") > VERSION) throw Problem(R.string.backup_newer)
            return Backup(Saved.from(json), json.optLong("made"), json.optJSONObject("settings") ?: JSONObject())
        }

        suspend fun make(app: App, password: String): ByteArray {
            val saved = app.store.ready()
            val text = Backup(saved, System.currentTimeMillis(), app.settings.json()).json().toString(2)
            return heavy { Age.lock(text.toByteArray(), password) }
        }

        /** @throws Age.WrongPassword */
        suspend fun open(file: ByteArray, password: String): Backup {
            val data = try {
                heavy { Age.open(file, password) }
            } catch (e: Age.Damaged) {
                throw Problem(Said(R.string.backup_damaged), e)
            } catch (e: Age.Unknown) {
                throw Problem(Said(R.string.backup_unknown), e)
            }
            return try {
                from(JSONObject(String(data)))
            } catch (e: JSONException) {
                throw Problem(Said(R.string.backup_unknown), e)
            }
        }

        /** Files made somewhere else can need more memory than an app may have */
        private suspend fun <T> heavy(what: () -> T): T = withContext(Dispatchers.Default) {
            try {
                what()
            } catch (e: OutOfMemoryError) {
                throw Problem(Said(R.string.backup_memory), e)
            }
        }

        /** Writes it and looks if it arrived. A backup that can't be read is worse than none */
        suspend fun write(context: Context, place: Uri, data: ByteArray) = withContext(Dispatchers.IO) {
            val resolver = context.contentResolver
            try {
                (resolver.openOutputStream(place, "wt") ?: throw Problem(R.string.problem_phone_file)).use { it.write(data) }
                val there = try {
                    resolver.openInputStream(place)?.use { it.readBytes() }
                } catch (e: Exception) {
                    // Some places in a cloud only take something, and give it back later
                    Log.i(Connection.TAG, "The backup can't be read yet", e)
                    null
                }
                if (there != null && !there.contentEquals(data)) throw Problem(R.string.backup_not_written)
            } catch (e: Exception) {
                forget(context, place)
                throw e
            }
        }

        /** Half of one would only look like a backup */
        suspend fun forget(context: Context, place: Uri) = withContext(Dispatchers.IO) {
            runCatching { DocumentsContract.deleteDocument(context.contentResolver, place) }
        }

        /** @throws Problem if it isn't a backup */
        suspend fun read(context: Context, place: Uri): ByteArray = withContext(Dispatchers.IO) {
            val data = try {
                context.contentResolver.openInputStream(place)?.use { input ->
                    val size = context.nameAndSize(place).second
                    if (size != null && size > BIGGEST) throw Problem(R.string.backup_unknown)
                    input.readBytes()
                } ?: throw Problem(R.string.problem_phone_file)
            } catch (e: CancellationException) {
                throw e
            } catch (e: OutOfMemoryError) {
                throw Problem(Said(R.string.backup_unknown), e)
            }
            if (!Age.isOne(data)) throw Problem(R.string.backup_unknown)
            data
        }
    }
}
