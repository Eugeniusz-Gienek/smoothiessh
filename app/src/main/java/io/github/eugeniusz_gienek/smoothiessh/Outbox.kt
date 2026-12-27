package io.github.eugeniusz_gienek.smoothiessh

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.connectbot.sshlib.SftpException
import org.connectbot.sshlib.SftpStatusCode
import org.json.JSONObject

/**
 * Files that another app has written, on their way to a server. That app thinks it's done as soon as it has closed the
 * file, so from then on it's our business that it arrives: it's kept here until it does, even if Android ends the app in
 * the meantime. And if it can't arrive at all, it's put where somebody can find it.
 */
class Outbox(private val app: App) {
    private val folder = File(app.filesDir, "outbox")
    private val turn = Mutex()

    /** Here it's noticed when another app closes a file. Not in the main thread: that one can be busy just then */
    private val ear by lazy { Handler(HandlerThread("outbox").apply { start() }.looper) }

    /** What's written later has to arrive later, even within the same moment */
    private val clock = AtomicLong()

    private class Letter(val place: File) {
        private val about = JSONObject(File(place, ABOUT).readText())
        val server: String = about.getString("server")
        val path: String = about.getString("path")
        val time = about.getLong("time")
        val content = File(place, CONTENT)
    }

    /** A place to write to. What's written there is sent when it's closed */
    fun open(server: String, path: String, mode: String): ParcelFileDescriptor {
        val place = File(folder, UUID.randomUUID().toString() + OPEN)
        if (!place.mkdirs()) throw FileNotFoundException(place.path)
        try {
            val content = File(place, CONTENT)
            // With "w" Android doesn't say if the old one should be gone, but everybody means it
            if ('r' in mode && 't' !in mode || 'a' in mode) {
                // What's still on its way is the newer one
                val newer = find(server, path)?.let { runCatching { it.copyTo(content, true) }.isSuccess } == true
                if (!newer) runBlocking(Dispatchers.Default) { withTimeout(120_000) { app.visits.files(server) { files -> content.outputStream().use { files.read(path, it) { } } } } }
            }
            File(place, ABOUT).writeText(JSONObject().put("server", server).put("path", path).put("time", clock.updateAndGet { maxOf(it + 1, System.currentTimeMillis()) }).toString())
            // Older phones only know the second of a change. So it's an old one, and every change is seen
            content.setLastModified(1_000)
            val before = content.lastModified() to content.length()
            val how = ParcelFileDescriptor.parseMode(if (mode == "w") "wt" else mode)
            return ParcelFileDescriptor.open(content, how, ear) { problem ->
                val same = content.exists() && content.lastModified() to content.length() == before
                if (problem != null && problem !is ParcelFileDescriptor.FileDescriptorDetachedException) {
                    // The other app has given up in the middle of it, so the old one is the better one
                    Log.w(Connection.TAG, "Not written", problem)
                    place.deleteRecursively()
                } else if (same) {
                    place.deleteRecursively()
                } else {
                    val closed = File(folder, place.name.removeSuffix(OPEN))
                    if (place.renameTo(closed)) send()
                }
            }
        } catch (e: Exception) {
            place.deleteRecursively()
            Log.w(Connection.TAG, "Can't be written", e)
            throw FileNotFoundException(e.said().text(app)).initCause(e)
        }
    }

    private fun waiting(): List<Letter> = folder.listFiles().orEmpty().filter { !it.name.endsWith(OPEN) }.mapNotNull { runCatching { Letter(it) }.getOrNull() }.sortedBy { it.time }

    /**
     * Whoever closes a file and opens it again wants to see what's in it now, and that's faster than the news about the
     * closing. All of those that are there already are heard before the second one of these: Android looks for them each time.
     */
    private fun listen() {
        val heard = CountDownLatch(1)
        ear.post { ear.post(heard::countDown) }
        heard.await(5, TimeUnit.SECONDS)
    }

    /** The newest content of this file, if the server doesn't have it yet. It can be gone the next moment, when it has arrived */
    fun find(server: String, path: String): File? = listen().let { waiting() }.lastOrNull { it.server == server && it.path == path }?.content

    /** What's on its way to this file or into this folder has to arrive before that one is called something else, or gone */
    fun settle(server: String, path: String) {
        fun left() = waiting().any { it.server == server && (it.path == path || it.path.startsWith("$path/")) }
        listen()
        if (left()) runBlocking(Dispatchers.Default) { withTimeoutOrNull(60_000) { deliver() } }
        if (left()) throw FileNotFoundException(path)
    }

    /**
     * What was still being written when the app ended was never complete. Everything else is sent now.
     *
     * @param since when the app was started. Another app can be writing something new already
     */
    fun tidy(since: Long) {
        for (place in folder.listFiles().orEmpty()) if (place.name.endsWith(OPEN) && place.lastModified() < since) place.deleteRecursively()
        if (waiting().isNotEmpty()) send()
    }

    /** Android lets the app do that, even if nothing of it is on the screen */
    fun send() {
        val scheduler = app.getSystemService(JobScheduler::class.java)
        val job = JobInfo.Builder(JOB, ComponentName(app, OutboxService::class.java)).setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
        if (Build.VERSION.SDK_INT >= 31) job.setExpedited(true) else job.setOverrideDeadline(0)
        scheduler.schedule(job.build())
        // Usually there's time enough without that, too
        app.scope.launch(Dispatchers.Default) { deliver() }
    }

    /** @return false if there's something left that may arrive later */
    suspend fun deliver(): Boolean = turn.withLock {
        for (letter in withContext(Dispatchers.IO) { waiting() }) {
            for (attempt in 1..TRIES) {
                try {
                    app.visits.files(letter.server) { files ->
                        val there = files.look(letter.path) != null
                        letter.content.inputStream().use { files.write(letter.path, there, it) { } }
                    }
                    withContext(Dispatchers.IO) { letter.place.deleteRecursively() }
                    val parent = Paths.parent(letter.path) ?: "/"
                    app.contentResolver.notifyChange(DocumentsContract.buildChildDocumentsUri(Shelf.AUTHORITY, "${letter.server}:$parent"), null)
                    app.contentResolver.notifyChange(DocumentsContract.buildDocumentUri(Shelf.AUTHORITY, "${letter.server}:${letter.path}"), null)
                    break
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(Connection.TAG, "Not delivered", e)
                    val hopeless = e is Problem && !e.passing ||
                        e is SftpException && e.statusCode !in setOf(SftpStatusCode.NO_CONNECTION, SftpStatusCode.CONNECTION_LOST)
                    val late = System.currentTimeMillis() - letter.time > LONGEST
                    if (hopeless || late) {
                        giveBack(letter, e.said())
                        break
                    }
                    if (attempt == TRIES) return false
                    delay(attempt * 2_000L)
                }
            }
        }
        true
    }

    /** It's put into the folder of the phone's terminal. That one can be opened from everywhere */
    private suspend fun giveBack(letter: Letter, why: Said) = withContext(Dispatchers.IO) {
        val home = File(app.phoneFiles.home(), app.getString(R.string.outbox_folder))
        home.mkdirs()
        val name = Paths.free(Paths.name(letter.path), home.list().orEmpty().toSet())
        if (!letter.content.renameTo(File(home, name))) throw IOException(name)
        letter.place.deleteRecursively()
        Shelf.changed(app)
        tell(letter, name, why)
    }

    private fun tell(letter: Letter, name: String, why: Said) {
        if (Build.VERSION.SDK_INT >= 33 && app.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val manager = NotificationManagerCompat.from(app)
        manager.createNotificationChannel(NotificationChannel(CHANNEL, app.getString(R.string.outbox_channel), NotificationManager.IMPORTANCE_HIGH))
        val server = app.store.host(letter.server)?.title ?: "?"
        val text = why.text(app) + "\n" + app.getString(R.string.outbox_where, "${app.getString(R.string.outbox_folder)}/$name")
        val look = PendingIntent.getActivity(
            app, 4,
            Intent(Intent.ACTION_VIEW).setDataAndType(DocumentsContract.buildRootUri(Shelf.AUTHORITY, Phone.ID), DocumentsContract.Root.MIME_TYPE_ITEM),
            PendingIntent.FLAG_IMMUTABLE,
        )
        manager.notify(
            letter.place.name, ID,
            NotificationCompat.Builder(app, CHANNEL)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(app.getString(R.string.outbox_failed, Paths.name(letter.path), server))
                .setContentText(text)
                .setStyle(NotificationCompat.BigTextStyle().bigText(text))
                .setContentIntent(look)
                .setAutoCancel(true)
                .build(),
        )
    }

    private companion object {
        const val ABOUT = "about"
        const val CONTENT = "content"
        const val OPEN = ".open"
        const val JOB = 1
        const val TRIES = 3
        const val CHANNEL = "outbox"
        const val ID = 5

        /** After that nobody expects it to arrive any more */
        const val LONGEST = 24 * 60 * 60_000L
    }
}

/** Android calls it when there's something to deliver and a network for that */
class OutboxService : JobService() {
    private var work: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        work = app.scope.launch(Dispatchers.Default) {
            val done = runCatching { app.outbox.deliver() }.getOrDefault(false)
            jobFinished(params, !done)
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        work?.cancel()
        return true
    }
}
