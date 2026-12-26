package io.github.eugeniusz_gienek.smoothiessh

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import androidx.annotation.RequiresApi
import androidx.core.content.FileProvider
import java.io.File
import java.io.OutputStream
import java.util.UUID

/** Where files go on the phone */
interface Target {
    /** Makes a new file in these folders, which are made, too, if they don't exist */
    fun create(folders: List<String>, name: String): Made
}

/** A file on the phone that's being written */
interface Made {
    val uri: Uri
    val out: OutputStream

    /** It's complete */
    fun finish() = out.close()

    /** It isn't going to be */
    fun discard()
}

/** The type of a file nobody knows more about */
const val UNKNOWN = "application/octet-stream"

fun typeOf(name: String): String =
    MimeTypeMap.getSingleton().getMimeTypeFromExtension(name.substringAfterLast('.', "").lowercase()) ?: UNKNOWN

/** Not for a picture or a song. All the others could be one, only what's in it can tell */
fun couldBeText(name: String): Boolean {
    val type = typeOf(name)
    return type.substringBefore('/') !in setOf("image", "video", "audio", "font") && type !in NO_TEXT || name.endsWith(".svg", true) || name.endsWith(".ts", true)
}

private val NO_TEXT = setOf(
    "application/zip", "application/gzip", "application/x-gzip", "application/x-tar", "application/x-7z-compressed", "application/x-xz", "application/x-bzip2",
    "application/vnd.rar", "application/x-rar-compressed", "application/rar", "application/pdf", "application/vnd.android.package-archive", "application/java-archive",
    "application/epub+zip", "application/msword", "application/vnd.ms-excel", "application/vnd.ms-powerpoint", "application/x-iso9660-image",
)

/** Of a copy for another app. Android knows only a few endings, but a config is a text, whatever it's called */
fun Context.typeOf(copy: Uri): String {
    val type = typeOf(copy.lastPathSegment.orEmpty())
    if (type != UNKNOWN) return type
    val begin = ByteArray(4096)
    val got = contentResolver.openInputStream(copy)?.use { it.read(begin) } ?: 0
    return if (got > 0 && Writing.looksLikeText(begin.copyOf(got))) "text/plain" else type
}

/** Name and size of a file another app or the file picker gave us */
fun Context.nameAndSize(uri: Uri): Pair<String, Long?> {
    runCatching {
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use {
            if (it.moveToFirst()) {
                val name = it.getString(0)
                val size = if (it.isNull(1)) null else it.getLong(1)
                // Somebody else's app says what it's called. It has to stay in the folder it's meant for
                if (!name.isNullOrBlank()) return name.replace('/', '_') to size
            }
        }
    }
    return (uri.lastPathSegment?.substringAfterLast('/')?.ifBlank { null } ?: "file") to null
}

/** The folder "Download" of the phone. It needs no permission to put something there */
@RequiresApi(Build.VERSION_CODES.Q)
class DownloadFolder(private val context: Context) : Target {
    override fun create(folders: List<String>, name: String): Made {
        val resolver = context.contentResolver
        val place = resolver.insert(
            MediaStore.Downloads.EXTERNAL_CONTENT_URI,
            ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, name)
                put(MediaStore.Downloads.MIME_TYPE, typeOf(name))
                put(MediaStore.Downloads.RELATIVE_PATH, (listOf(Environment.DIRECTORY_DOWNLOADS) + folders).joinToString("/"))
                put(MediaStore.Downloads.IS_PENDING, 1)
            },
        ) ?: throw Problem(R.string.problem_phone_file)
        return object : Made {
            override val uri = place
            override val out = resolver.openOutputStream(place) ?: throw Problem(R.string.problem_phone_file)

            override fun finish() {
                out.close()
                resolver.update(place, ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }, null, null)
            }

            override fun discard() {
                runCatching { out.close() }
                runCatching { resolver.delete(place, null, null) }
            }
        }
    }
}

/** A folder that was chosen in Android's file picker */
class ChosenFolder(private val context: Context, private val tree: Uri) : Target {
    private val made = mutableMapOf<List<String>, Uri>()

    private fun folder(names: List<String>): Uri = made.getOrPut(names) {
        if (names.isEmpty()) {
            DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        } else {
            val above = folder(names.dropLast(1))
            existing(above, names.last()) ?: DocumentsContract.createDocument(context.contentResolver, above, DocumentsContract.Document.MIME_TYPE_DIR, names.last())
                ?: throw Problem(R.string.problem_phone_file)
        }
    }

    private fun existing(above: Uri, name: String): Uri? {
        val inside = DocumentsContract.buildChildDocumentsUriUsingTree(tree, DocumentsContract.getDocumentId(above))
        val columns = arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME, DocumentsContract.Document.COLUMN_MIME_TYPE)
        context.contentResolver.query(inside, columns, null, null, null)?.use {
            while (it.moveToNext()) {
                if (it.getString(1) == name && it.getString(2) == DocumentsContract.Document.MIME_TYPE_DIR) {
                    return DocumentsContract.buildDocumentUriUsingTree(tree, it.getString(0))
                }
            }
        }
        return null
    }

    override fun create(folders: List<String>, name: String): Made {
        val uri = DocumentsContract.createDocument(context.contentResolver, folder(folders), typeOf(name), name) ?: throw Problem(R.string.problem_phone_file)
        return OneFile(context, uri)
    }
}

/** A file that exists already, because the file picker has made it */
class OneFile(private val context: Context, override val uri: Uri) : Made {
    override val out: OutputStream = context.contentResolver.openOutputStream(uri, "wt") ?: throw Problem(R.string.problem_phone_file)

    override fun discard() {
        runCatching { out.close() }
        runCatching { DocumentsContract.deleteDocument(context.contentResolver, uri) }
    }
}

/** Copies for another app, to open them there or to send them. They're gone the next time SmoothieSSH starts */
class SharedCopies(private val context: Context) : Target {
    private val folder = File(File(context.cacheDir, App.SHARED), UUID.randomUUID().toString())

    override fun create(folders: List<String>, name: String): Made {
        val inside = folders.fold(folder, ::File)
        inside.mkdirs()
        val file = File(inside, name)
        return object : Made {
            override val uri = FileProvider.getUriForFile(context, context.packageName + ".files", file)
            override val out = file.outputStream()

            override fun discard() {
                runCatching { out.close() }
                file.delete()
            }
        }
    }
}
