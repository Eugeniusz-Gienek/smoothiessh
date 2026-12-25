package io.github.eugeniusz_gienek.smoothiessh

import org.json.JSONArray
import org.json.JSONObject
import java.text.Normalizer
import java.util.UUID

/**
 * A server somebody saved.
 *
 * @property password null to ask for it every time
 * @property key the id of the key to log in with, null for a password only
 * @property terminal what the terminal says it is, null for what's in the settings
 * @property agent if this server may use the keys of the phone to log in to others
 * @property start what's entered in the first terminal right after logging in, null for nothing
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
) {
    val title get() = name.ifBlank { address }
    val subtitle get() = (if (user.isEmpty()) "" else "$user@") + address + if (port == 22) "" else ":$port"

    /** Nobody would want both */
    fun isLike(other: Host) = address.equals(other.address, ignoreCase = true) && port == other.port && user == other.user && title == other.title

    fun json() = JSONObject().put("id", id).put("name", name).put("address", address).put("port", port).put("user", user)
        .putOpt("password", password).putOpt("key", key).putOpt("terminal", terminal).put("agent", agent).putOpt("start", start)

    companion object {
        fun from(json: JSONObject) = Host(
            json.getString("id"), json.getString("name"), json.getString("address"), json.getInt("port"),
            json.getString("user"), json.text("password"), json.text("key"), json.text("terminal"), json.optBoolean("agent"), json.text("start"),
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
) {
    fun json() = JSONObject().put("version", 1)
        .put("hosts", JSONArray(hosts.map(Host::json)))
        .put("keys", JSONArray(keys.map(Key::json)))
        .put("known", JSONArray(known.map(Known::json)))
        .put("groups", JSONArray(groups.map(Group::json)))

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
        )
    }

    companion object {
        fun from(json: JSONObject) = Saved(
            json.getJSONArray("hosts").each(Host::from),
            json.getJSONArray("keys").each(Key::from),
            json.getJSONArray("known").each(Known::from),
            // There were none in the first versions
            json.optJSONArray("groups")?.each(Group::from).orEmpty(),
        )
    }
}

private val marks = Regex("\\p{Mn}+")

/** Nobody wants to type "Łódź" only to find it */
private fun String.plain() = Normalizer.normalize(lowercase(), Normalizer.Form.NFD).replace(marks, "").replace('ł', 'l').replace('ø', 'o').replace('đ', 'd').replace("ß", "ss")

private fun <T> JSONArray.each(read: (JSONObject) -> T): List<T> = (0 until length()).map { read(getJSONObject(it)) }

private fun JSONObject.text(name: String): String? = if (isNull(name)) null else getString(name)
