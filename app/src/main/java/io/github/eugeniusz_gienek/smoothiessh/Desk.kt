package io.github.eugeniusz_gienek.smoothiessh

import android.util.AtomicFile
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.File
import java.util.UUID
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * The texts somebody works on. What isn't saved on the server yet is always kept on the phone, too, so nothing is lost if
 * the connection breaks, if Android ends the app, or if somebody just wants to go on tomorrow.
 */
class Desk(private val app: App) {
    private val folder = File(app.filesDir, "papers")
    private val there = CompletableDeferred<Unit>()

    /** Those that are open, and those with changes that wait */
    var papers by mutableStateOf<List<Paper>>(emptyList())
        private set

    init {
        app.scope.launch {
            val before = withContext(Dispatchers.IO) {
                folder.listFiles().orEmpty().mapNotNull { place ->
                    try {
                        Paper.kept(app, place)
                    } catch (e: Exception) {
                        // It stays where it is, somebody may still want to have it
                        Log.w(Connection.TAG, "Can't be read: ${place.name}", e)
                        null
                    }
                }
            }
            papers = before + papers
            there.complete(Unit)
        }
    }

    suspend fun find(id: String): Paper? {
        there.await()
        return papers.find { it.id == id }
    }

    /** Those with changes that aren't on their server yet */
    fun waiting(server: String? = null) = papers.filter { it.changed && (server == null || it.server == server) }

    /**
     * Opens a file, or what somebody has begun to do with it.
     *
     * @param fresh if there's no such file yet
     * @param bytes if it isn't a text, or somebody wants to see what it's really made of
     */
    fun open(server: String, path: String, root: Boolean, fresh: Boolean = false, bytes: Boolean = false): Paper {
        papers.find { it.server == server && it.path == path }?.let {
            // Without changes, what counts is what's there now
            if (it.changed || it.fresh) it.wake() else it.load(asRoot = root || it.root, bytes = bytes)
            return it
        }
        val paper = Paper(app, File(folder, UUID.randomUUID().toString()), server, path, root, fresh)
        papers = papers + paper
        if (bytes) paper.load(bytes = true) else paper.wake()
        return paper
    }

    /** It's closed. If it has changes, they wait until somebody wants to go on */
    fun close(paper: Paper) {
        if (paper.changed) paper.rest() else remove(paper)
    }

    /** With all the changes in it */
    fun remove(paper: Paper) {
        papers = papers - paper
        paper.end()
    }

    companion object {
        /** What's needed to go on with it later */
        @Synchronized
        fun write(place: File, about: JSONObject, text: ByteArray) {
            place.mkdirs()
            // One after the other, and each of them completely or not at all
            for ((name, content) in listOf(TEXT to text, ABOUT to about.toString().toByteArray())) {
                val file = AtomicFile(File(place, name))
                val out = file.startWrite()
                try {
                    out.write(content)
                    file.finishWrite(out)
                } catch (e: Exception) {
                    file.failWrite(out)
                    throw e
                }
            }
        }

        // With AtomicFile, whoever reads while somebody writes throws the new one away. So they wait for each other
        @Synchronized
        fun about(place: File) = JSONObject(String(AtomicFile(File(place, ABOUT)).readFully()))

        fun text(place: File) = String(bytes(place))

        @Synchronized
        fun bytes(place: File): ByteArray = AtomicFile(File(place, TEXT)).readFully()

        private const val ABOUT = "about"
        private const val TEXT = "text"
    }
}
