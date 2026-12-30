package io.github.eugeniusz_gienek.smoothiessh

import java.text.Normalizer
import java.util.UUID
import org.json.JSONArray
import org.json.JSONObject

/**
 * How to get there.
 *
 * @property port the usual one
 * @property ssh if there's an SSH connection, with everything that comes with it, like files
 */
enum class Kind(val port: Int, val ssh: Boolean, val label: String) {
    SSH(22, true, "SSH"), MOSH(22, true, "Mosh"), TELNET(23, false, "Telnet"),

    /** No server at all, but the phone itself. There's only one of it, see [Phone] */
    PHONE(0, false, ""),
}

/**
 * A door from here to somewhere behind the server, or the other way round.
 *
 * @property port where somebody has to knock: on the phone, or on the server if it's [Way.THERE]
 * @property address where that leads to, seen from the other end. Nothing for [Way.ANYWHERE]
 * @property begin if it's opened together with the connection
 * @property others if other devices may use it, too, and not only the one it's on
 */
data class Forward(
    val id: String = UUID.randomUUID().toString(),
    val way: Way = Way.HERE,
    val port: Int,
    val address: String = "",
    val to: Int = 0,
    val begin: Boolean = true,
    val others: Boolean = false,
) {
    /** What ssh calls -L, -R and -D */
    enum class Way { HERE, THERE, ANYWHERE }

    fun json() = JSONObject().put("id", id).put("way", way.name).put("port", port).put("address", address).put("to", to).put("begin", begin).put("others", others)

    companion object {
        /** Names for the one who's asked */
        val OWN = setOf("localhost", "127.0.0.1", "::1")

        fun from(json: JSONObject) = Forward(
            json.getString("id"), Way.valueOf(json.getString("way")), json.getInt("port"), json.getString("address"), json.getInt("to"),
            json.getBoolean("begin"), json.getBoolean("others"),
        )
    }
}

/**
 * A command somebody needs again and again.
 *
 * @property enter if it's run right away. Otherwise it's only written, and there's still time to change something
 */
data class Snippet(val id: String = UUID.randomUUID().toString(), val name: String = "", val text: String, val enter: Boolean = true) {
    val title get() = name.ifBlank { text.trim().lineSequence().first() }

    fun json() = JSONObject().put("id", id).put("name", name).put("text", text).put("enter", enter)

    companion object {
        fun from(json: JSONObject) = Snippet(json.getString("id"), json.getString("name"), json.getString("text"), json.getBoolean("enter"))
    }
}

/**
 * A server somebody saved.
 *
 * @property password null to ask for it every time
 * @property key the id of the key to log in with, null for a password only
 * @property terminal what the terminal says it is, null for what's in the settings
 * @property agent if this server may use the keys of the phone to log in to others
 * @property start what's entered in the first terminal right after logging in, null for nothing
 * @property letters the encoding of the server, null for what's in the settings
 * @property mosh the command that starts Mosh there, null for the usual one
 * @property moshPorts one, or several like 60000:60010, null for the usual ones
 * @property asking if somebody is asked before the connection ends, null for what's in the settings
 */
data class Host(
    val id: String = UUID.randomUUID().toString(),
    val name: String = "",
    val address: String = "",
    val port: Int = 22,
    val user: String = "",
    val password: String? = null,
    val key: String? = null,
    val terminal: String? = null,
    val agent: Boolean = false,
    val start: String? = null,
    val kind: Kind = Kind.SSH,
    val letters: String? = null,
    val mosh: String? = null,
    val moshPorts: String? = null,
    val forwards: List<Forward> = emptyList(),
    val asking: Asking? = null,
) {
    val title get() = name.ifBlank { address }
    val subtitle get() = (if (user.isEmpty()) "" else "$user@") + address + if (port == kind.port) "" else ":$port"

    /** Nobody would want both */
    fun isLike(other: Host) = address.equals(other.address, ignoreCase = true) && port == other.port && user == other.user && title == other.title && kind == other.kind

    fun json() = JSONObject().put("id", id).put("name", name).put("address", address).put("port", port).put("user", user)
        .putOpt("password", password).putOpt("key", key).putOpt("terminal", terminal).put("agent", agent).putOpt("start", start)
        .put("kind", kind.name).putOpt("letters", letters).putOpt("mosh", mosh).putOpt("moshPorts", moshPorts).put("forwards", JSONArray(forwards.map(Forward::json)))
        .putOpt("asking", asking?.name)

    companion object {
        fun from(json: JSONObject) = Host(
            json.getString("id"), json.getString("name"), json.getString("address"), json.getInt("port"),
            json.getString("user"), json.text("password"), json.text("key"), json.text("terminal"), json.optBoolean("agent"), json.text("start"),
            // These came later
            Kind.entries.find { it.name == json.optString("kind") } ?: Kind.SSH, json.text("letters"), json.text("mosh"), json.text("moshPorts"),
            json.optJSONArray("forwards")?.each(Forward::from).orEmpty(), Asking.of(json.text("asking")),
        )
    }
}

/**
 * A key to log in with.
 *
 * @property public what goes into ~/.ssh/authorized_keys on the server
 * @property private in OpenSSH's or another usual format, as it was imported
 * @property passphrase null if there's none, or if it should be asked for
 */
data class Key(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val type: String,
    val public: String,
    val private: String,
    val locked: Boolean = false,
    val passphrase: String? = null,
) {
    val line get() = "$type $public ${name.replace(Regex("\\s+"), "-")}"

    fun json() = JSONObject().put("id", id).put("name", name).put("type", type).put("public", public)
        .put("private", private).put("locked", locked).putOpt("passphrase", passphrase)

    companion object {
        fun from(json: JSONObject) = Key(
            json.getString("id"), json.getString("name"), json.getString("type"), json.getString("public"),
            json.getString("private"), json.getBoolean("locked"), json.text("passphrase"),
        )
    }
}

/** The key a server showed when it was accepted. It has to show the same one from then on */
data class Known(val server: String, val type: String, val key: String) {
    fun json() = JSONObject().put("server", server).put("type", type).put("key", key)

    companion object {
        fun from(json: JSONObject) = Known(json.getString("server"), json.getString("type"), json.getString("key"))

        fun name(address: String, port: Int) = "${address.lowercase()}:$port"
    }
}

/**
 * Servers that belong together. One can be in several groups.
 *
 * @property hosts their ids
 */
data class Group(val id: String = UUID.randomUUID().toString(), val name: String, val hosts: Set<String> = emptySet()) {
    fun json() = JSONObject().put("id", id).put("name", name).put("hosts", JSONArray(hosts))

    companion object {
        fun from(json: JSONObject) = Group(
            json.getString("id"), json.getString("name"),
            json.getJSONArray("hosts").let { all -> (0 until all.length()).map(all::getString).toSet() },
        )
    }
}

/** Everything that's kept in the safe */
data class Saved(
    val hosts: List<Host> = emptyList(),
    val keys: List<Key> = emptyList(),
    val known: List<Known> = emptyList(),
    val groups: List<Group> = emptyList(),
    val snippets: List<Snippet> = emptyList(),
) {
    fun json() = JSONObject().put("version", 1)
        .put("hosts", JSONArray(hosts.map(Host::json)))
        .put("keys", JSONArray(keys.map(Key::json)))
        .put("known", JSONArray(known.map(Known::json)))
        .put("groups", JSONArray(groups.map(Group::json)))
        .put("snippets", JSONArray(snippets.map(Snippet::json)))

    /**
     * The servers somebody is looking for. Every word has to be somewhere: in the name, the address, the user or the name of
     * a group. Those that begin with it come first.
     */
    fun find(text: String): List<Host> {
        val words = text.plain().split(' ').filter(String::isNotEmpty)
        if (words.isEmpty()) return hosts
        return hosts.filter { host ->
            val all = (listOf(host.name, host.subtitle) + groups.filter { host.id in it.hosts }.map { it.name }).joinToString("\n").plain()
            words.all { it in all }
        }.sortedByDescending { it.title.plain().startsWith(words[0]) }
    }

    /** These servers also belong to the groups with these names. Those that aren't there yet are made */
    fun grouped(names: Map<Host, List<String>>): Saved {
        val all = groups.toMutableList()
        for ((host, wanted) in names) {
            for (name in wanted) {
                val at = all.indexOfFirst { it.name.equals(name, ignoreCase = true) }
                if (at < 0) all += Group(name = name, hosts = setOf(host.id)) else all[at] = all[at].copy(hosts = all[at].hosts + host.id)
            }
        }
        return copy(groups = all.sortedBy { it.name.lowercase() })
    }

    /** What's here together with what's only in the other one. If something is in both, it stays the way it is here */
    fun with(other: Saved): Saved {
        // The same thing may have been added here once more, so it has another id
        val sameKeys = other.keys.associate { one -> one.id to keys.find { it.id == one.id || it.public == one.public }?.id }
        val sameHosts = other.hosts.associate { one -> one.id to hosts.find { it.id == one.id || it.isLike(one) }?.id }
        val newKeys = other.keys.filter { sameKeys[it.id] == null }
        val newHosts = other.hosts.filter { sameHosts[it.id] == null }.map { it.copy(key = it.key?.let { id -> sameKeys[id] ?: id }) }
        val all = groups.toMutableList()
        for (group in other.groups) {
            val inside = group.hosts.map { sameHosts[it] ?: it }.toSet()
            val at = all.indexOfFirst { it.id == group.id || it.name.equals(group.name, ignoreCase = true) }
            if (at < 0) all += group.copy(hosts = inside) else all[at] = all[at].copy(hosts = all[at].hosts + inside)
        }
        return Saved(
            hosts + newHosts,
            keys + newKeys,
            known + other.known.filter { one -> known.none { it.server == one.server } },
            all.sortedBy { it.name.lowercase() },
            snippets.with(other.snippets),
        )
    }

    companion object {
        fun from(json: JSONObject) = Saved(
            json.getJSONArray("hosts").each(Host::from),
            json.getJSONArray("keys").each(Key::from),
            json.getJSONArray("known").each(Known::from),
            // There were none in the first versions
            json.optJSONArray("groups")?.each(Group::from).orEmpty(),
            json.optJSONArray("snippets")?.each(Snippet::from).orEmpty(),
        )
    }
}

/** Without those that are here already, whatever they're called */
fun List<Snippet>.with(others: List<Snippet>) = (this + others.filter { one -> none { it.id == one.id || it.text.trim() == one.text.trim() } }).sortedBy { it.title.lowercase() }

private val marks = Regex("\\p{Mn}+")

/** Nobody wants to type "Łódź" only to find it */
private fun String.plain() = Normalizer.normalize(lowercase(), Normalizer.Form.NFD).replace(marks, "").replace('ł', 'l').replace('ø', 'o').replace('đ', 'd').replace("ß", "ss")

private fun <T> JSONArray.each(read: (JSONObject) -> T): List<T> = (0 until length()).map { read(getJSONObject(it)) }

private fun JSONObject.text(name: String): String? = if (isNull(name)) null else getString(name)
