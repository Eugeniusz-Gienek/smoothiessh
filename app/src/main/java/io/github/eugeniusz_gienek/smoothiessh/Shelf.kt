package io.github.eugeniusz_gienek.smoothiessh

import android.app.AuthenticationRequiredException
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.res.AssetFileDescriptor
import android.database.Cursor
import android.database.MatrixCursor
import android.graphics.Point
import android.os.Bundle
import android.os.CancellationSignal
import android.os.Handler
import android.os.HandlerThread
import android.os.ParcelFileDescriptor
import android.os.ProxyFileDescriptorCallback
import android.os.storage.StorageManager
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import android.provider.DocumentsContract.Root
import android.provider.DocumentsProvider
import android.system.ErrnoException
import android.system.OsConstants
import android.util.Log
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Lets other apps get at the files of the servers and of the phone's own terminal, through Android's file picker. They
 * only get what somebody chooses there.
 *
 * Every file has a name for Android: the id of the server, a colon, and the path. Without a path, it's the server itself,
 * and that shows where one is right after logging in. For the phone the path begins at its [Phone.home].
 */
class Shelf : DocumentsProvider() {
    private class Listing(val files: Deferred<List<RemoteFile>>, val since: Long)

    /** A folder of a server can take longer than Android wants to wait. Then it comes back for it */
    private val listings = ConcurrentHashMap<String, Listing>()
    private val app get() = context!!.app

    override fun onCreate() = true

    /** The app, as soon as it's there. It may be this question that starts it */
    private fun ready(): App {
        runBlocking { withTimeout(10_000) { App.started.await() } }
        return app
    }

    /** What the app doesn't show without a fingerprint, nobody else gets either */
    private fun open(): App = ready().also {
        if (it.lock.locked) {
            val unlock = PendingIntent.getActivity(it, 3, Intent(it, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
            throw AuthenticationRequiredException(SecurityException(it.getString(R.string.shelf_locked)), unlock)
        }
    }

    override fun queryRoots(projection: Array<String>?): Cursor {
        val app = ready()
        val roots = MatrixCursor(projection ?: ROOT)
        if (app.phone.home.isDirectory) {
            roots.newRow().add(Root.COLUMN_ROOT_ID, Phone.ID).add(Root.COLUMN_DOCUMENT_ID, "${Phone.ID}:")
                .add(Root.COLUMN_TITLE, app.getString(R.string.app_name)).add(Root.COLUMN_SUMMARY, app.getString(R.string.shelf_phone))
                .add(Root.COLUMN_ICON, R.mipmap.ic_launcher)
                .add(Root.COLUMN_FLAGS, Root.FLAG_SUPPORTS_CREATE or Root.FLAG_SUPPORTS_IS_CHILD or Root.FLAG_LOCAL_ONLY)
        }
        val saved = runBlocking { withTimeoutOrNull(5_000) { app.store.ready() } }
        if (app.settings.shelf && saved?.hosts.orEmpty().any { it.kind.ssh }) {
            roots.newRow().add(Root.COLUMN_ROOT_ID, SERVERS).add(Root.COLUMN_DOCUMENT_ID, SERVERS)
                .add(Root.COLUMN_TITLE, app.getString(R.string.app_name)).add(Root.COLUMN_SUMMARY, app.getString(R.string.shelf_servers))
                .add(Root.COLUMN_ICON, R.mipmap.ic_launcher)
                .add(Root.COLUMN_FLAGS, Root.FLAG_SUPPORTS_CREATE or Root.FLAG_SUPPORTS_IS_CHILD)
        }
        return roots
    }

    override fun queryDocument(documentId: String, projection: Array<String>?): Cursor {
        val app = open()
        val all = MatrixCursor(projection ?: DOCUMENT)
        val (id, path) = split(documentId)
        when {
            documentId == SERVERS -> all.folder(SERVERS, app.getString(R.string.shelf_servers), 0)
            path.isEmpty() -> all.folder(documentId, title(id), Document.FLAG_DIR_SUPPORTS_CREATE)
            path == "/" -> all.folder(documentId, "/", Document.FLAG_DIR_SUPPORTS_CREATE)
            else -> {
                val known = Paths.parent(path)?.let { listing("$id:$it")?.find { file -> file.path == path } }
                val file = known ?: get(id) { it.look(real(id, path)) } ?: throw FileNotFoundException(documentId)
                all.file(id, file)
            }
        }
        return all
    }

    override fun queryChildDocuments(parentDocumentId: String, projection: Array<String>?, sortOrder: String?): Cursor {
        val app = open()
        val (id, path) = split(parentDocumentId)
        val address = DocumentsContract.buildChildDocumentsUri(AUTHORITY, parentDocumentId)
        val more = Bundle()
        val all = object : MatrixCursor(projection ?: DOCUMENT) {
            override fun getExtras() = more
        }
        all.setNotificationUri(app.contentResolver, address)
        if (parentDocumentId == SERVERS) {
            for (host in runBlocking { app.store.ready() }.hosts) if (host.kind.ssh) all.folder("${host.id}:", host.title, Document.FLAG_DIR_SUPPORTS_CREATE)
            return all
        }
        allowed(id)
        val now = System.currentTimeMillis()
        // What was asked for again because it's there now
        val before = listings[parentDocumentId]?.takeIf { it.files.isActive || now - it.since < FRESH }
        val listing = before ?: Listing(app.scope.async(Dispatchers.Default) { app.visits.files(id) { files -> list(files, id, path) } }, now).also { new ->
            listings[parentDocumentId] = new
        }
        try {
            val files = runBlocking { withTimeoutOrNull(PATIENCE) { listing.files.await() } }
            if (files == null) {
                more.putBoolean(DocumentsContract.EXTRA_LOADING, true)
                app.scope.launch(Dispatchers.Default) {
                    runCatching { listing.files.await() }
                    // From now on it's as fresh as if somebody had asked just now
                    listings.replace(parentDocumentId, listing, Listing(listing.files, System.currentTimeMillis()))
                    app.contentResolver.notifyChange(address, null)
                }
                return all
            }
            // Now it's known which folder that is
            if (path.isEmpty()) files.firstOrNull()?.let { listings["$id:${Paths.parent(it.path)}"] = Listing(listing.files, System.currentTimeMillis()) }
            // The way to everything else on the server
            if (id != Phone.ID && path.isEmpty()) all.folder("$id:/", "/", Document.FLAG_DIR_SUPPORTS_CREATE)
            // The same as in our own file manager
            for (file in files) if (app.settings.hiddenFiles || !file.hidden) all.file(id, file)
        } catch (e: Exception) {
            if (e is CancellationException) Log.i(Connection.TAG, "Cancelled", e) else Log.w(Connection.TAG, "Not on the shelf", e)
            listings.remove(parentDocumentId, listing)
            more.putString(DocumentsContract.EXTRA_ERROR, e.said().text(app))
        }
        return all
    }

    private suspend fun list(files: Files, id: String, path: String): List<RemoteFile> {
        if (id != Phone.ID) return files.list(path.ifEmpty { files.home() })
        val home = files.home()
        // The link to the phone's storage: other apps get there without us
        return files.list(real(id, path)).filter { !it.link || inside(home, it.path) }
    }

    /** What's known already about a folder */
    private fun listing(documentId: String): List<RemoteFile>? =
        listings[documentId]?.takeIf { it.files.isCompleted && System.currentTimeMillis() - it.since < FRESH }?.files?.let { done -> runCatching { runBlocking { done.await() } }.getOrNull() }

    override fun isChildDocument(parentDocumentId: String, documentId: String): Boolean {
        if (parentDocumentId == SERVERS || parentDocumentId == documentId) return true
        val (id, path) = split(parentDocumentId)
        val (otherId, other) = split(documentId)
        if (id != otherId) return false
        return below(path.ifEmpty { "/" }, other)
    }

    private fun below(folder: String, path: String) = path == folder || path.startsWith(folder.trimEnd('/') + "/")

    override fun getDocumentType(documentId: String): String {
        val (_, path) = split(documentId)
        if (documentId == SERVERS || path.isEmpty() || path == "/") return Document.MIME_TYPE_DIR
        return super.getDocumentType(documentId)
    }

    override fun createDocument(parentDocumentId: String, mimeType: String, displayName: String): String {
        open()
        if (parentDocumentId == SERVERS) throw FileNotFoundException(app.getString(R.string.shelf_only_servers))
        val (id, path) = split(parentDocumentId)
        val name = displayName.replace('/', '_').trim().ifEmpty { "_" }.let { if (it == "." || it == "..") "_" else it }
        val new = get(id) { files ->
            val folder = if (id == Phone.ID) real(id, path) else path.ifEmpty { files.home() }
            val there = files.list(folder).map { it.name }.toSet()
            val file = Paths.join(folder, Paths.free(name, there))
            if (mimeType == Document.MIME_TYPE_DIR) files.newFolder(file) else files.write(file, false, ByteArray(0).inputStream()) { }
            file
        }
        changed(id, Paths.parent(new)!!)
        return document(id, new)
    }

    override fun renameDocument(documentId: String, displayName: String): String {
        open()
        val (id, path) = split(documentId)
        val from = real(id, path)
        val to = Paths.join(Paths.parent(from)!!, displayName.replace('/', '_'))
        app.outbox.settle(id, from)
        get(id) { it.rename(from, to) }
        changed(id, Paths.parent(from)!!)
        return document(id, to)
    }

    override fun moveDocument(sourceDocumentId: String, sourceParentDocumentId: String?, targetParentDocumentId: String): String {
        open()
        val (id, path) = split(sourceDocumentId)
        val (otherId, target) = split(targetParentDocumentId)
        // Android copies it then
        if (id != otherId) throw UnsupportedOperationException("Only on the same server")
        val from = real(id, path)
        app.outbox.settle(id, from)
        val to = get(id) { files ->
            val folder = if (id == Phone.ID) real(id, target) else target.ifEmpty { files.home() }
            Paths.join(folder, Paths.name(from)).also { files.rename(from, it) }
        }
        changed(id, Paths.parent(from)!!)
        changed(id, Paths.parent(to)!!)
        return document(id, to)
    }

    override fun deleteDocument(documentId: String) {
        open()
        val (id, path) = split(documentId)
        val file = real(id, path)
        app.outbox.settle(id, file)
        get(id) { files -> files.look(file)?.let { files.delete(it) } }
        revokeDocumentPermission(documentId)
        changed(id, Paths.parent(file)!!)
    }

    override fun removeDocument(documentId: String, parentDocumentId: String) = deleteDocument(documentId)

    override fun openDocumentThumbnail(documentId: String, sizeHint: Point?, signal: CancellationSignal?): AssetFileDescriptor? = null

    override fun openDocument(documentId: String, mode: String, signal: CancellationSignal?): ParcelFileDescriptor {
        val app = open()
        val (id, path) = split(documentId)
        val file = real(id, path)
        if (id == Phone.ID) {
            val opened = File(file)
            if ('w' !in mode) return ParcelFileDescriptor.open(opened, ParcelFileDescriptor.MODE_READ_ONLY)
            return ParcelFileDescriptor.open(opened, ParcelFileDescriptor.parseMode(mode), Handler(app.mainLooper)) { changed(id, Paths.parent(file)!!) }
        }
        allowed(id)
        return if ('w' in mode) app.outbox.open(id, file, mode) else read(app, id, file)
    }

    /** The parts of it are fetched when somebody wants to read them */
    private fun read(app: App, id: String, path: String): ParcelFileDescriptor {
        // Somebody has just written it, and it's still on its way
        try {
            app.outbox.find(id, path)?.let { return ParcelFileDescriptor.open(it, ParcelFileDescriptor.MODE_READ_ONLY) }
        } catch (_: FileNotFoundException) {
            // It has arrived in the meantime
        }
        val reader = get(id) { it.reader(path) }
        val thread = HandlerThread("reads a file").apply { start() }
        val callback = object : ProxyFileDescriptorCallback() {
            // Most apps read one small piece after the other
            private var ahead = ByteArray(0)
            private var from = 0L

            override fun onGetSize() = reader.size

            override fun onRead(offset: Long, size: Int, data: ByteArray): Int {
                if (offset >= reader.size) return 0
                if (offset < from || offset + size > from + ahead.size) {
                    // Whoever jumps around in it wouldn't have much of that
                    val next = offset == from + ahead.size || (offset in from..from + ahead.size)
                    ahead = try {
                        runBlocking { withTimeout(LONG) { app.visits.files(id) { reader.read(offset, if (next || offset == 0L) maxOf(size, AHEAD) else size) } } }
                    } catch (e: Exception) {
                        Log.w(Connection.TAG, "Can't be read", e)
                        throw ErrnoException("read", OsConstants.EIO)
                    }
                    from = offset
                }
                val begin = (offset - from).toInt()
                val got = minOf(size, ahead.size - begin).coerceAtLeast(0)
                ahead.copyInto(data, 0, begin, begin + got)
                return got
            }

            override fun onRelease() {
                app.scope.launch(Dispatchers.Default) { runCatching { reader.close() } }
                thread.quitSafely()
            }
        }
        try {
            return app.getSystemService(StorageManager::class.java).openProxyFileDescriptor(ParcelFileDescriptor.MODE_READ_ONLY, callback, Handler(thread.looper))
        } catch (e: IOException) {
            callback.onRelease()
            throw FileNotFoundException(e.message)
        }
    }

    // Names and paths

    private fun split(documentId: String): Pair<String, String> = documentId.substringBefore(':') to documentId.substringAfter(':', "")

    /** The path for [Files]. Nobody gets out of the phone's folder with dots or links */
    private fun real(id: String, path: String): String {
        if (id != Phone.ID) return path.ifEmpty { throw FileNotFoundException(id) }
        val home = app.phone.home.path
        val file = home + path.trimEnd('/')
        if (!inside(home, file)) throw FileNotFoundException(path)
        return file
    }

    private fun inside(home: String, file: String): Boolean = below(File(home).canonicalPath, File(file).canonicalPath)

    private fun document(id: String, path: String) = "$id:" + if (id == Phone.ID) path.removePrefix(app.phone.home.path) else path

    private fun title(id: String): String = if (id == Phone.ID) app.getString(R.string.shelf_phone) else allowed(id).title

    private fun allowed(id: String): Host {
        if (id == Phone.ID) return app.phone.host()
        val host = runBlocking { app.store.ready() }.hosts.find { it.id == id && it.kind.ssh }
        if (host == null || !app.settings.shelf) throw FileNotFoundException(app.getString(R.string.problem_server_gone))
        return host
    }

    private fun <T> get(id: String, what: suspend (Files) -> T): T {
        allowed(id)
        try {
            return runBlocking(Dispatchers.Default) { withTimeout(LONG) { app.visits.files(id, what) } }
        } catch (e: Exception) {
            Log.w(Connection.TAG, "Not on the shelf", e)
            throw FileNotFoundException(e.said().text(app)).initCause(e)
        }
    }

    private fun changed(id: String, folder: String) {
        val document = document(id, folder)
        listings.clear()
        for (one in listOf(document, "$id:")) app.contentResolver.notifyChange(DocumentsContract.buildChildDocumentsUri(AUTHORITY, one), null)
    }

    private fun MatrixCursor.folder(documentId: String, name: String, flags: Int) {
        newRow().add(Document.COLUMN_DOCUMENT_ID, documentId).add(Document.COLUMN_DISPLAY_NAME, name)
            .add(Document.COLUMN_MIME_TYPE, Document.MIME_TYPE_DIR).add(Document.COLUMN_FLAGS, flags)
    }

    private fun MatrixCursor.file(id: String, file: RemoteFile) {
        val change = Document.FLAG_SUPPORTS_DELETE or Document.FLAG_SUPPORTS_RENAME or Document.FLAG_SUPPORTS_MOVE or Document.FLAG_SUPPORTS_REMOVE
        newRow().add(Document.COLUMN_DOCUMENT_ID, document(id, file.path)).add(Document.COLUMN_DISPLAY_NAME, file.name)
            .add(Document.COLUMN_MIME_TYPE, if (file.folder) Document.MIME_TYPE_DIR else typeOf(file.name))
            .add(Document.COLUMN_SIZE, if (file.folder) null else file.size).add(Document.COLUMN_LAST_MODIFIED, file.time * 1000)
            .add(Document.COLUMN_FLAGS, change or if (file.folder) Document.FLAG_DIR_SUPPORTS_CREATE else Document.FLAG_SUPPORTS_WRITE)
    }

    companion object {
        const val AUTHORITY = "io.github.eugeniusz_gienek.smoothiessh.documents"
        const val SERVERS = "servers"
        private val ROOT = arrayOf(Root.COLUMN_ROOT_ID, Root.COLUMN_DOCUMENT_ID, Root.COLUMN_TITLE, Root.COLUMN_SUMMARY, Root.COLUMN_ICON, Root.COLUMN_FLAGS)
        private val DOCUMENT = arrayOf(
            Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE, Document.COLUMN_SIZE,
            Document.COLUMN_LAST_MODIFIED, Document.COLUMN_FLAGS,
        )

        /** Not every app knows that it can come back for more. So it waits a bit, but Android loses its patience after 20 seconds */
        private const val PATIENCE = 12_000L
        private const val LONG = 60_000L

        /** How long a list of files is good enough */
        private const val FRESH = 5_000L

        /** How much is read at once, that makes it a lot faster */
        private const val AHEAD = 1024 * 1024

        /** Without servers, there's no place for them either */
        fun watch(app: App, scope: CoroutineScope) = scope.launch {
            combine(app.store.saved, snapshotFlow { app.settings.shelf }) { saved, shown -> shown && saved?.hosts.orEmpty().any { it.kind.ssh } }
                .distinctUntilChanged().collect { changed(app) }
        }

        /** There's something new to see in the list of places */
        fun changed(context: Context) = context.contentResolver.notifyChange(DocumentsContract.buildRootsUri(AUTHORITY), null)
    }
}
