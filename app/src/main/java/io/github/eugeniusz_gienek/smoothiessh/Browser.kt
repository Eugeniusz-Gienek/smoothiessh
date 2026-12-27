package io.github.eugeniusz_gienek.smoothiessh

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** What the file manager of a connection shows */
class Browser(private val connection: Connection, private val scope: CoroutineScope) {
    var visible by mutableStateOf(false)
    var folder by mutableStateOf<String?>(null)
        private set
    var files by mutableStateOf<List<RemoteFile>>(emptyList())
        private set
    var loading by mutableStateOf(false)
        private set
    var problem by mutableStateOf<Said?>(null)

    /**
     * Something only root may do.
     *
     * @property folder what couldn't be opened, or null if something in it couldn't be changed
     * @property again the same once more
     */
    class Denied(val folder: String?, val again: () -> Unit)

    var denied by mutableStateOf<Denied?>(null)
        private set

    /** The terminal is in a folder of another user, so this is only where that began */
    var unsure by mutableStateOf(false)
        private set

    /** Paths of what's selected */
    var selected by mutableStateOf<Set<String>>(emptySet())
    private var job: Job? = null

    init {
        scope.launch { connection.transfers.changed.collect { if (it == folder) refresh() } }
    }

    /** If root is at work here, with sudo */
    var root by mutableStateOf(false)
        private set

    /** If there's something like sudo for the one who's logged in */
    val couldBeRoot get() = connection.host.kind.ssh && connection.host.user != "root"

    /** @param then what couldn't be done before. Usually it's only to see the same folder with other eyes */
    fun become(root: Boolean, then: () -> Unit = ::refresh) {
        denied = null
        scope.launch {
            loading = true
            try {
                (connection.files as ServerFiles).become(root)
                this@Browser.root = root
                if (root) then() else load { allowed() }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                loading = false
                problem = e.said()
            }
        }
    }

    /** Without root, it can be that one isn't allowed to be here any more */
    private suspend fun allowed(): String {
        val here = folder ?: return connection.files.home()
        return try {
            connection.files.list(here)
            here
        } catch (e: Exception) {
            if (e.forbidden) connection.files.home() else throw e
        }
    }

    /** Which terminal was in which folder when somebody came from there the last time */
    private var before: Pair<Tab, String>? = null

    /**
     * Goes along with the terminal, but only if that one has gone somewhere since the last time. Whoever has changed a file
     * in /etc and restarts something at home wants to be in /etc again afterwards.
     */
    fun show(tab: Tab?) {
        visible = true
        val here = folder
        if (here != null && !connection.app.settings.follow) return refresh()
        load {
            val place = tab?.place()
            val moved = place != null && before != tab to place.folder
            if (place != null) before = tab!! to place.folder
            if (here == null || moved) {
                unsure = place != null && !place.certain
                place?.folder ?: here ?: connection.files.home()
            } else {
                here
            }
        }
    }

    /** To where the terminal is right now */
    fun toTerminal(tab: Tab?) = load {
        val place = tab?.place() ?: throw Problem(R.string.no_place)
        before = tab to place.folder
        unsure = !place.certain
        place.folder
    }

    /** They don't want sudo. If there's no other folder on the screen yet, there should be one */
    fun leaveIt() {
        denied = null
        if (folder == null) load { connection.files.home() }
    }

    fun go(path: String) {
        unsure = false
        load { path }
    }

    fun refresh() = load { folder ?: connection.files.home() }

    /** Something that changes the folder, and then how it looks afterwards */
    fun change(what: suspend (Files) -> Unit) {
        scope.launch {
            try {
                what(connection.files)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (e.forbidden && couldBeRoot && !root) denied = Denied(null) { change(what) } else problem = e.said()
            }
            refresh()
        }
    }

    private fun load(where: suspend () -> String) {
        job?.cancel()
        job = scope.launch {
            loading = true
            problem = null
            var path: String? = null
            try {
                path = where()
                val new = connection.files.list(path)
                if (path != folder) selected = emptySet()
                folder = path
                files = new
                selected = selected intersect new.map { it.path }.toSet()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val wanted = path
                if (wanted != null && e.forbidden && couldBeRoot && !root) denied = Denied(wanted) { go(wanted) } else problem = e.said()
            }
            loading = false
        }
    }
}
