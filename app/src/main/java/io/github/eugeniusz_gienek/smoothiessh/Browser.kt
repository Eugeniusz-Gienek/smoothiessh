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

    fun become(root: Boolean) {
        scope.launch {
            loading = true
            try {
                (connection.files as ServerFiles).become(root)
                this@Browser.root = root
                refresh()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                loading = false
                problem = e.said()
            }
        }
    }

    /** Always begins where the terminal is */
    fun show(tab: Tab?) {
        visible = true
        unsure = false
        load {
            val place = tab?.place()
            unsure = place != null && !place.certain
            place?.folder ?: folder ?: connection.files.home()
        }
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
                problem = e.said()
            }
            refresh()
        }
    }

    private fun load(where: suspend () -> String) {
        job?.cancel()
        job = scope.launch {
            loading = true
            problem = null
            try {
                val path = where()
                val new = connection.files.list(path)
                if (path != folder) selected = emptySet()
                folder = path
                files = new
                selected = selected intersect new.map { it.path }.toSet()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                problem = e.said()
            }
            loading = false
        }
    }
}
