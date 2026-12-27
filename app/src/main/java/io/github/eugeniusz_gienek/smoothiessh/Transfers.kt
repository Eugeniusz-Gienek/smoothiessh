package io.github.eugeniusz_gienek.smoothiessh

import android.net.Uri
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Something on its way to the phone or to the server: one file, several, or whole folders.
 *
 * @property label what it is, for the user
 */
class Transfer(val label: Said, val up: Boolean) {
    /**
     * @property total null while it isn't known
     * @property problems what couldn't be copied, and why. The rest goes on nevertheless
     */
    data class State(
        val done: Long = 0,
        val total: Long? = null,
        val file: String = "",
        val finished: Boolean = false,
        val cancelled: Boolean = false,
        val copied: Int = 0,
        val problems: List<Pair<String, Said>> = emptyList(),
    ) {
        /** Nothing has arrived, only because root would have to do it */
        val denied get() = finished && copied == 0 && problems.any { it.second.id == R.string.problem_not_allowed }
    }

    private val mutable = MutableStateFlow(State())
    val state: StateFlow<State> = mutable

    /** What it has become on the phone, in the end */
    val result = CompletableDeferred<List<Uri>>()
    internal var job: Job? = null

    /** Does the same once more */
    var again: () -> Unit = { }

    fun cancel() {
        job?.cancel()
    }

    internal fun change(how: (State) -> State) = mutable.update(how)
}

/** One after the other, so the first ones are complete if it's interrupted */
class Transfers(private val connection: Connection, private val scope: CoroutineScope) {
    /** Something that's to be uploaded */
    data class Upload(val uri: Uri, val name: String, val size: Long?, val replace: Boolean)

    private val state = MutableStateFlow<List<Transfer>>(emptyList())
    val list: StateFlow<List<Transfer>> = state
    private val turn = Mutex()

    /** Folders on the server that aren't as they were */
    val changed = MutableSharedFlow<String>(extraBufferCapacity = 16)

    fun forget(transfer: Transfer) = state.update { it - transfer }

    fun download(files: List<RemoteFile>, target: Target): Transfer = begin(label(files.map { it.name }), false) { transfer, uris ->
        val all = mutableListOf<Pair<RemoteFile, List<String>>>()
        for (file in files) collect(transfer, file, emptyList(), all)
        transfer.change { it.copy(total = all.sumOf { (file, _) -> file.size }) }
        var before = 0L
        for ((file, folders) in all) {
            one(transfer, file.name) {
                uris += save(transfer, file, before) { target.create(folders, file.name) }
            }
            before += file.size
        }
    }

    /** One file, to a place that was chosen for it */
    fun download(file: RemoteFile, open: () -> Made): Transfer = begin(label(listOf(file.name)), false) { transfer, uris ->
        transfer.change { it.copy(total = file.size) }
        one(transfer, file.name) { uris += save(transfer, file, 0, open) }
    }

    fun upload(uploads: List<Upload>, folder: String): Transfer = begin(label(uploads.map { it.name }), true) { transfer, _ ->
        transfer.change { state -> state.copy(total = uploads.map { it.size }.takeIf { null !in it }?.sumOf { it!! }) }
        var before = 0L
        for (upload in uploads) {
            one(transfer, upload.name) {
                val input = withContext(Dispatchers.IO) { connection.app.contentResolver.openInputStream(upload.uri) } ?: throw Problem(R.string.problem_phone_file)
                input.use {
                    connection.files.write(Paths.join(folder, upload.name), upload.replace, it) { done ->
                        transfer.change { state -> state.copy(done = before + done) }
                    }
                }
                changed.tryEmit(folder)
            }
            before += upload.size ?: 0
        }
    }

    private fun label(names: List<String>) = if (names.size == 1) Said(R.string.as_it_is, names[0]) else Said(R.string.several_files, names.size)

    private suspend fun save(transfer: Transfer, file: RemoteFile, before: Long, open: () -> Made): Uri {
        val made = withContext(Dispatchers.IO) { open() }
        var fine = false
        try {
            connection.files.read(file.path, made.out) { done -> transfer.change { it.copy(done = before + done) } }
            withContext(Dispatchers.IO) { made.finish() }
            fine = true
            return made.uri
        } finally {
            if (!fine) made.discard()
        }
    }

    /** All the files in a folder. Links to other folders are left out, they can lead around in circles */
    private suspend fun collect(transfer: Transfer, file: RemoteFile, folders: List<String>, all: MutableList<Pair<RemoteFile, List<String>>>) {
        if (!file.folder) {
            all += file to folders
        } else if (!file.link || folders.isEmpty()) {
            one(transfer, file.name, counts = false) {
                for (inside in connection.files.list(file.path)) collect(transfer, inside, folders + file.name, all)
            }
        }
    }

    private suspend fun one(transfer: Transfer, name: String, counts: Boolean = true, work: suspend () -> Unit) {
        currentCoroutineContext().ensureActive()
        transfer.change { it.copy(file = name) }
        try {
            work()
            if (counts) transfer.change { it.copy(copied = it.copied + 1) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Without a connection there's no point in trying the others
            if (!connection.works) throw e
            transfer.change { it.copy(problems = it.problems + (name to e.said())) }
        }
    }

    private fun begin(label: Said, up: Boolean, work: suspend (Transfer, MutableList<Uri>) -> Unit): Transfer {
        val transfer = Transfer(label, up)
        transfer.again = {
            forget(transfer)
            begin(label, up, work)
        }
        // What's finished well doesn't have to stay on the screen
        state.update { all -> all.filter { !it.state.value.finished || it.state.value.problems.isNotEmpty() } + transfer }
        transfer.job = scope.launch(Dispatchers.Default) {
            val uris = mutableListOf<Uri>()
            try {
                turn.withLock { work(transfer, uris) }
                transfer.change { it.copy(finished = true) }
                transfer.result.complete(uris)
            } catch (e: CancellationException) {
                transfer.change { it.copy(finished = true, cancelled = true) }
                transfer.result.cancel()
                throw e
            } catch (e: Exception) {
                transfer.change { it.copy(finished = true, problems = it.problems + (it.file to e.said())) }
                transfer.result.complete(uris)
            }
        }
        return transfer
    }
}
