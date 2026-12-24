package io.github.eugeniusz_gienek.smoothiessh

import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The servers somebody has in JuiceSSH, through the door it has for its plugins:
 * https://github.com/Sonelli/juicessh-pluginlibrary
 *
 * It only tells the name, the address and the port. User names, passwords and keys are what it calls identities, and it
 * never gives those to anybody. But see [JuiceSessions].
 */
object JuiceSsh {
    private const val DOOR = "com.sonelli.juicessh.api.v1"
    private const val SERVERS = "$DOOR.permission.READ_CONNECTIONS"
    private const val GROUPS = "$DOOR.permission.READ_CONNECTION_GROUPS"
    val PERMISSIONS = arrayOf(SERVERS, GROUPS)
    const val LOGIN = "$DOOR.permission.OPEN_SESSIONS"

    /** @property groups the names of the groups it's in */
    data class Server(val id: String, val name: String, val address: String, val port: Int, val kind: Kind, val groups: List<String>) {
        /** Some people have the user name in the address */
        private val read get() = Address.read(address)

        fun host(user: String, password: String?, key: String?) = Host(
            name = name.takeIf { it != address }.orEmpty(),
            address = read.host,
            port = read.port ?: port,
            user = user.trim().ifEmpty { read.user.orEmpty() },
            password = password,
            key = key,
        )

        /** The same one here */
        fun find(hosts: List<Host>): Host? {
            val own = host("", null, null)
            return hosts.find { it.address.equals(own.address, ignoreCase = true) && it.port == own.port && it.title == own.title }
        }

        fun isSaved(hosts: List<Host>) = find(hosts) != null
    }

    /**
     * In the order JuiceSSH numbers them.
     *
     * @property usable if it's something for SmoothieSSH. Servers with Mosh have SSH, too
     * @property commands if JuiceSSH can run commands there for somebody else
     */
    enum class Kind(val usable: Boolean, val commands: Boolean) { SSH(true, true), MOSH(true, false), LOCAL(false, false), TELNET(false, false) }

    /** The name Android knows it by, null if it's not on this phone */
    fun app(context: Context): String? = context.packageManager.resolveContentProvider(DOOR, 0)?.packageName

    fun isThere(context: Context) = app(context) != null

    suspend fun read(context: Context): List<Server> = withContext(Dispatchers.IO) {
        val groups = try {
            groups(context)
        } catch (e: Exception) {
            // It's nice to have them, but it works without
            Log.w(Connection.TAG, "No groups from JuiceSSH", e)
            emptyMap()
        }
        rows(
            context, "connections", "name COLLATE NOCASE ASC",
            // Exactly what its own library asks for, as nobody knows what else it would answer to
            arrayOf("id", "rowid AS _id", "modified", "COALESCE(NULLIF(nickname,''), address) AS name", "address", "port", "nickname", "type"),
        ) { row ->
            val id = row.text("id")
            val address = row.text("address")
            Server(
                id, row.text("name").ifBlank { address }, address,
                port = row.text("port").toIntOrNull()?.takeIf { it in 1..65535 } ?: 22,
                kind = Kind.entries.getOrNull(row.text("type").toIntOrNull() ?: 0) ?: Kind.SSH,
                groups = groups[id].orEmpty(),
            )
        }
    }

    private fun groups(context: Context): Map<String, List<String>> {
        val names = rows(context, "connectiongroups", "name COLLATE NOCASE ASC", arrayOf("id", "rowid AS _id", "modified", "name")) {
            it.text("id") to it.text("name")
        }.toMap()
        return rows(context, "connectiongroupmemberships", "id ASC", arrayOf("id", "rowid AS _id", "modified", "group_id", "connection_id")) {
            it.text("connection_id") to names[it.text("group_id")]
        }.groupBy({ it.first }, { it.second }).mapValues { (_, all) -> all.filterNotNull().sorted() }
    }

    private fun <T> rows(context: Context, table: String, order: String, columns: Array<String>, read: (Cursor) -> T): List<T> {
        val cursor = context.contentResolver.query(Uri.parse("content://$DOOR/$table"), columns, null, null, order)
            ?: throw Problem(R.string.juicessh_silent)
        return cursor.use { generateSequence { if (it.moveToNext()) read(it) else null }.toList() }
    }

    private fun Cursor.text(name: String): String = getColumnIndex(name).let { if (it < 0 || isNull(it)) "" else getString(it) }
}
