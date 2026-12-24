package io.github.eugeniusz_gienek.smoothiessh

import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/**
 * A server somebody saved.
 *
 * @property password null to ask for it every time
 * @property key the id of the key to log in with, null for a password only
 */
data class Host(
    val id: String = UUID.randomUUID().toString(),
    val name: String = "",
    val address: String = "",
    val port: Int = 22,
    val user: String = "",
    val password: String? = null,
    val key: String? = null,
) {
    val title get() = name.ifBlank { address }
    val subtitle get() = (if (user.isEmpty()) "" else "$user@") + address + if (port == 22) "" else ":$port"

    fun json() = JSONObject().put("id", id).put("name", name).put("address", address).put("port", port).put("user", user)
        .putOpt("password", password).putOpt("key", key)

    companion object {
        fun from(json: JSONObject) = Host(
            json.getString("id"), json.getString("name"), json.getString("address"), json.getInt("port"),
            json.getString("user"), json.text("password"), json.text("key"),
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

/** Everything that's kept in the safe */
data class Saved(val hosts: List<Host> = emptyList(), val keys: List<Key> = emptyList(), val known: List<Known> = emptyList()) {
    fun json() = JSONObject().put("version", 1)
        .put("hosts", JSONArray(hosts.map(Host::json)))
        .put("keys", JSONArray(keys.map(Key::json)))
        .put("known", JSONArray(known.map(Known::json)))

    companion object {
        fun from(json: JSONObject) = Saved(
            json.getJSONArray("hosts").each(Host::from),
            json.getJSONArray("keys").each(Key::from),
            json.getJSONArray("known").each(Known::from),
        )
    }
}

private fun <T> JSONArray.each(read: (JSONObject) -> T): List<T> = (0 until length()).map { read(getJSONObject(it)) }

private fun JSONObject.text(name: String): String? = if (isNull(name)) null else getString(name)
