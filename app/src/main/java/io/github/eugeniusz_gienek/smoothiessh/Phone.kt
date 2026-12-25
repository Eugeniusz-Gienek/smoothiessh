package io.github.eugeniusz_gienek.smoothiessh

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
import android.util.Log
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.io.RandomAccessFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield
import org.connectbot.terminal.TerminalDimensions

/**
 * What a terminal on the phone itself needs: a shell, small tools and nano, and a folder for files that other apps can
 * use, too, see [Shelf].
 *
 * The programs come with the app. Android only runs them from the folder with the app's libraries, so there are links to
 * them under their real names. What they need besides that is copied to [usr].
 */
class Phone(private val app: App) {
    /** Without links in it, or the shell wouldn't recognize its own home */
    private val files = app.filesDir.canonicalFile
    private val usr = File(files, "usr")
    private val bin = File(usr, "bin")
    private val share = File(usr, "share")

    /** Where the terminal begins, and where its files are */
    val home = File(files, "home")
    private val temporary = File(app.cacheDir, "tmp")
    private val libraries = File(app.applicationInfo.nativeLibraryDir)
    private val shell = File(bin, "sh")
    private val preparing = Mutex()
    private var ready = false

    /** Not one that somebody saved, it's always there */
    fun host() = Host(id = ID, name = app.getString(R.string.phone), kind = Kind.PHONE)

    /** Makes everything ready, after an update of the app once more */
    suspend fun prepare(): Unit = preparing.withLock {
        withContext(Dispatchers.IO) {
            // Somebody can delete the first one, and Android the second one
            val new = !home.exists()
            for (folder in listOf(home, temporary, bin, share)) if (!folder.isDirectory && !folder.mkdirs()) throw IOException(folder.path)
            if (new) storageLink()
            if (new) Shelf.changed(app)
        }
        if (ready) return@withLock
        withContext(Dispatchers.IO) {
            val mark = File(usr, "version")
            // Android puts the libraries somewhere else with every update
            val now = "${BuildConfig.VERSION_CODE} ${libraries.path}"
            if (runCatching { mark.readText() }.getOrNull() != now) {
                mark.delete()
                bin.listFiles()?.forEach(File::delete)
                link("libbusybox.so", "busybox")
                for (name in applets()) if (name != "busybox") link("libbusybox.so", name)
                for (name in listOf("nano", "rnano")) link("libnano.so", name)
                share.deleteRecursively()
                copy("terminal/share", share)
                File(usr, "etc").mkdirs()
                File(usr, "etc/profile").writeText(profile())
                File(usr, "etc/nanorc").writeText(NANO.replace("SHARE", share.path))
                mark.writeText(now)
            }
            storageLink()
        }
        ready = true
    }

    private fun link(program: String, name: String) {
        val link = File(bin, name)
        link.delete()
        Os.symlink(File(libraries, program).path, link.path)
    }

    /** The names of all the tools that are in there */
    private fun applets(): List<String> {
        val process = ProcessBuilder(File(bin, "busybox").path, "--list").redirectErrorStream(true).start()
        process.outputStream.close()
        val said = process.inputStream.bufferedReader().readLines()
        if (process.waitFor() != 0 || "sh" !in said) throw IOException(said.joinToString(" ").take(300))
        return said
    }

    private fun copy(from: String, to: File) {
        val inside = app.assets.list(from).orEmpty()
        if (inside.isEmpty()) {
            app.assets.open(from).use { input -> to.outputStream().use(input::copyTo) }
        } else {
            to.mkdirs()
            for (name in inside) copy("$from/$name", File(to, name))
        }
    }

    /** Whether the terminal may use everything that's on the phone's storage, like photos and downloads */
    val wholeStorage: Boolean
        get() = if (Build.VERSION.SDK_INT >= 30) {
            Environment.isExternalStorageManager()
        } else {
            STORAGE_PERMISSIONS.all { app.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }
        }

    /** A short way to it, as long as that's allowed */
    private fun storageLink() {
        val link = File(home, STORAGE)
        val there = try {
            OsConstants.S_ISLNK(Os.lstat(link.path).st_mode)
        } catch (_: ErrnoException) {
            false
        }
        try {
            @Suppress("DEPRECATION")
            if (wholeStorage && !there && !link.exists()) Os.symlink(Environment.getExternalStorageDirectory().path, link.path) else if (!wholeStorage && there) link.delete()
        } catch (e: ErrnoException) {
            Log.w(Connection.TAG, "No link to the storage", e)
        }
    }

    /** After somebody allowed or forbade it */
    suspend fun storageChanged() = withContext(Dispatchers.IO) { if (home.exists()) storageLink() }

    fun environment(terminal: String): Map<String, String> = buildMap {
        // Without these, the tools that Android itself has don't work
        for ((name, value) in System.getenv()) if (name.startsWith("ANDROID_") || name.endsWith("CLASSPATH") || name in setOf("EXTERNAL_STORAGE", "ASEC_MOUNTPOINT")) put(name, value)
        put("HOME", home.path)
        put("PATH", "${bin.path}:/system/bin:/system/xbin")
        put("SHELL", shell.path)
        put("TMPDIR", temporary.path)
        put("TERM", terminal)
        put("COLORTERM", "truecolor")
        put("LANG", "C.UTF-8")
        put("TERMINFO", File(share, "terminfo").path)
        put("EDITOR", "nano")
        put("PAGER", "less")
        put("LESS", "-R")
        // What the shell reads when it starts
        put("ENV", File(usr, "etc/profile").path)
        put("USER", "phone")
    }

    /** A shell in this folder, or at home if that's not there any more */
    fun shell(folder: String?, terminal: String, size: TerminalDimensions) =
        Program(listOf(shell.path, "sh"), environment(terminal), folder?.let(::File)?.takeIf { it.isDirectory } ?: home, size)

    /** The part of Mosh that's on the phone */
    fun mosh(address: String, answer: Mosh.Answer, terminal: String, size: TerminalDimensions) = Program(
        listOf(File(libraries, "libmosh-client.so").path, Mosh.CLIENT, address, answer.port.toString()),
        environment(terminal) + ("MOSH_KEY" to answer.key), home, size, patience = 10_000,
    )

    private fun profile() = """
        # Made by SmoothieSSH, and written anew with every update. Your own things belong into ~/.profile
        PS1='\[\e[32m\]phone\[\e[0m\]:\[\e[34m\]\w\[\e[0m\]${'$'} '
        HISTFILE=~/.history
        alias ll='ls -l'
        alias la='ls -la'
        [ -r ~/.profile ] && . ~/.profile
        :
    """.trimIndent() + "\n"

    companion object {
        const val ID = "phone"

        /** The link to the phone's storage */
        const val STORAGE = "storage"

        /** Up to Android 10. Without the first one, the second one is worth nothing */
        val STORAGE_PERMISSIONS = arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.WRITE_EXTERNAL_STORAGE)
        private const val NANO = "include \"SHARE/nano/*.nanorc\"\n"
    }
}

/** The files on the phone, as far as the app may see them */
class PhoneFiles(private val phone: Phone) : Files {
    override suspend fun home(): String = work {
        phone.prepare()
        phone.home.path
    }

    override suspend fun real(path: String): String = work { File(path).canonicalPath }

    override suspend fun list(folder: String): List<RemoteFile> = work {
        val names = File(folder).list() ?: throw Problem(if (File(folder).exists()) R.string.problem_phone_not_allowed else R.string.problem_not_there)
        names.mapNotNull { file(Paths.join(folder, it)) }
    }

    override suspend fun look(path: String): RemoteFile? = work { file(path) }

    override suspend fun newFolder(path: String) = work { Os.mkdir(path, 0x1c0) }

    override suspend fun rename(from: String, to: String) = work {
        if (file(to) != null) throw Problem(R.string.problem_exists, Paths.name(to))
        Os.rename(from, to)
    }

    override suspend fun delete(file: RemoteFile): Unit = work { remove(file) }

    private fun remove(file: RemoteFile) {
        if (file.folder && !file.link) {
            for (name in File(file.path).list().orEmpty()) file(Paths.join(file.path, name))?.let(::remove)
        }
        Os.remove(file.path)
    }

    override suspend fun read(path: String, out: OutputStream, progress: (Long) -> Unit) = work {
        File(path).inputStream().use { copy(it, out, progress) }
    }

    override suspend fun reader(path: String): Files.Reader = work {
        val file = RandomAccessFile(path, "r")
        object : Files.Reader {
            override val size = file.length()
            override suspend fun read(at: Long, size: Int): ByteArray = work {
                val data = ByteArray(size)
                var got = 0
                synchronized(file) {
                    file.seek(at)
                    while (got < size) {
                        val n = file.read(data, got, size - got)
                        if (n < 0) break
                        got += n
                    }
                }
                if (got == size) data else data.copyOf(got)
            }

            override suspend fun close() = work { file.close() }
        }
    }

    override suspend fun write(path: String, replace: Boolean, input: InputStream, progress: (Long) -> Unit) = work {
        if (!replace) {
            val file = File(path)
            if (!file.createNewFile()) throw Problem(R.string.problem_exists, file.name)
            whole(file) { file.outputStream().use { copy(input, it, progress) } }
        } else {
            // The old one stays until the new one is complete
            val real = File(path).canonicalFile
            val part = File(real.parentFile, ".${real.name}.smoothiessh")
            val mode = Os.stat(real.path).st_mode and 0x1ff
            whole(part) {
                part.outputStream().use { copy(input, it, progress) }
                // The phone's storage has no such rights
                runCatching { Os.chmod(part.path, mode) }
                Os.rename(part.path, real.path)
            }
        }
    }

    private inline fun whole(file: File, what: () -> Unit) {
        var fine = false
        try {
            what()
            fine = true
        } finally {
            if (!fine) file.delete()
        }
    }

    private suspend fun copy(from: InputStream, to: OutputStream, progress: (Long) -> Unit) {
        val buffer = ByteArray(64 * 1024)
        var done = 0L
        while (true) {
            yield()
            val got = from.read(buffer)
            if (got < 0) break
            to.write(buffer, 0, got)
            done += got
            progress(done)
        }
    }

    private fun file(path: String): RemoteFile? = try {
        val own = Os.lstat(path)
        val link = OsConstants.S_ISLNK(own.st_mode)
        val what = if (link) runCatching { Os.stat(path) }.getOrDefault(own) else own
        RemoteFile(path, OsConstants.S_ISDIR(what.st_mode), link, what.st_size, what.st_mtime, what.st_mode)
    } catch (_: ErrnoException) {
        null
    }

    private suspend fun <T> work(what: suspend () -> T): T = withContext(Dispatchers.IO) {
        try {
            what()
        } catch (e: ErrnoException) {
            throw when (e.errno) {
                OsConstants.EACCES, OsConstants.EPERM, OsConstants.EROFS -> Problem(R.string.problem_phone_not_allowed)
                OsConstants.ENOENT -> Problem(R.string.problem_not_there)
                OsConstants.ENOSPC -> Problem(R.string.problem_phone_full)
                else -> e
            }
        }
    }
}
