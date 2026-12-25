package io.github.eugeniusz_gienek.smoothiessh

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout

/**
 * Tells other apps the names, addresses and groups of the servers, but nothing about how to log in there. The tables
 * look like those of JuiceSSH.
 */
class DoorProvider : ContentProvider() {
    override fun onCreate() = true

    override fun query(uri: Uri, projection: Array<String>?, selection: String?, selectionArgs: Array<String>?, sortOrder: String?): Cursor? {
        val table = uri.pathSegments.firstOrNull()?.removeSuffix("s")?.takeIf { it in TABLES } ?: return null
        val saved = runBlocking {
            withTimeout(10_000) {
                // It may be this question that starts the app
                App.started.await()
                context!!.app.store.ready()
            }
        }
        // A real database, as they send parts of SQL. There's nothing in it that they may not know, and it's gone after that
        return SQLiteDatabase.create(null).use { database ->
            fill(database, saved)
            val one = uri.pathSegments.getOrNull(1)
            if (one != null) database.execSQL("DELETE FROM $table WHERE id != ?", arrayOf(one))
            database.query(table, projection, selection, selectionArgs, null, null, sortOrder).use(::copy)
        }
    }

    private fun fill(database: SQLiteDatabase, saved: Saved) {
        database.execSQL("CREATE TABLE connection (id TEXT, modified INTEGER, nickname TEXT, address TEXT, port INTEGER, type INTEGER)")
        database.execSQL("CREATE TABLE connectiongroup (id TEXT, modified INTEGER, name TEXT)")
        database.execSQL("CREATE TABLE connectiongroupmembership (id TEXT, modified INTEGER, group_id TEXT, connection_id TEXT)")
        // Those that can't run commands would be of no use to them
        for (host in saved.hosts) if (host.kind.ssh) {
            database.execSQL("INSERT INTO connection VALUES (?, 0, ?, ?, ?, 0)", arrayOf<Any>(host.id, host.name, host.address, host.port))
        }
        for (group in saved.groups) {
            database.execSQL("INSERT INTO connectiongroup VALUES (?, 0, ?)", arrayOf<Any>(group.id, group.name))
            for (host in group.hosts) {
                database.execSQL("INSERT INTO connectiongroupmembership VALUES (?, 0, ?, ?)", arrayOf<Any>("${group.id} $host", group.id, host))
            }
        }
    }

    private fun copy(from: Cursor) = MatrixCursor(from.columnNames, from.count).also { to ->
        while (from.moveToNext()) {
            to.addRow((0 until from.columnCount).map { if (from.getType(it) == Cursor.FIELD_TYPE_INTEGER) from.getLong(it) else from.getString(it) })
        }
    }

    override fun getType(uri: Uri): String? = null

    override fun insert(uri: Uri, values: ContentValues?): Uri = throw UnsupportedOperationException(ONLY_READING)

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<String>?): Int = throw UnsupportedOperationException(ONLY_READING)

    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<String>?): Int = throw UnsupportedOperationException(ONLY_READING)

    private companion object {
        val TABLES = setOf("connection", "connectiongroup", "connectiongroupmembership")
        const val ONLY_READING = "Other apps can't change the servers"
    }
}
