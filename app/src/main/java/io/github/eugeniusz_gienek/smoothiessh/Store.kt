package io.github.eugeniusz_gienek.smoothiessh

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import android.util.Log
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * Servers, keys and passwords, in one file that's encrypted with a key of the phone's own safe (Android Keystore). That
 * key can't leave the phone, so the file is worthless anywhere else.
 */
class Store(context: Context, private val scope: CoroutineScope) {
    private val file = AtomicFile(File(context.filesDir, "safe"))
    private val writing = Mutex()
    private val state = MutableStateFlow<Saved?>(null)

    /** null until it's read */
    val saved: StateFlow<Saved?> = state

    /** If there was something the phone couldn't decrypt any more. It's kept next to the new one */
    val broken = MutableStateFlow(false)

    init {
        scope.launch(Dispatchers.IO) {
            state.value = try {
                if (file.baseFile.exists()) Saved.from(JSONObject(String(unlock(file.readFully())))) else Saved()
            } catch (e: Exception) {
                Log.w("SmoothieSSH", "The safe can't be opened", e)
                file.baseFile.renameTo(File(file.baseFile.path + ".unreadable"))
                broken.value = true
                Saved()
            }
        }
    }

    suspend fun ready(): Saved = saved.filterNotNull().first()

    fun host(id: String) = state.value?.hosts?.find { it.id == id }

    fun key(id: String?) = state.value?.keys?.find { it.id == id }

    fun put(host: Host) = change { saved ->
        saved.copy(hosts = if (saved.hosts.any { it.id == host.id }) saved.hosts.map { if (it.id == host.id) host else it } else saved.hosts + host)
    }

    /** Several at once, all of them new, with the names of their groups */
    fun add(hosts: Map<Host, List<String>>) = change { saved -> saved.copy(hosts = saved.hosts + hosts.keys).grouped(hosts) }

    fun remove(host: Host) = change { saved ->
        saved.copy(hosts = saved.hosts.filter { it.id != host.id }, groups = saved.groups.map { it.copy(hosts = it.hosts - host.id) })
    }

    /** From a backup, only what isn't here */
    fun add(other: Saved) = change { it.with(other) }

    /** From a backup, and nothing of what was here before */
    fun replace(other: Saved) = change { other }

    /** The groups these servers are in from now on, and only those */
    fun put(host: Host, groups: Set<String>) = change { saved ->
        saved.copy(groups = saved.groups.map { it.copy(hosts = if (it.id in groups) it.hosts + host.id else it.hosts - host.id) })
    }

    /** Servers that are there already get groups */
    fun group(hosts: Map<Host, List<String>>) = change { saved -> saved.grouped(hosts) }

    fun put(group: Group) = change { saved -> saved.copy(groups = (saved.groups.filter { it.id != group.id } + group).sortedBy { it.name.lowercase() }) }

    /** Only the group, the servers stay */
    fun remove(group: Group) = change { saved -> saved.copy(groups = saved.groups.filter { it.id != group.id }) }

    fun put(key: Key) = change { saved ->
        saved.copy(keys = if (saved.keys.any { it.id == key.id }) saved.keys.map { if (it.id == key.id) key else it } else saved.keys + key)
    }

    fun put(snippet: Snippet) = change { saved -> saved.copy(snippets = (saved.snippets.filter { it.id != snippet.id } + snippet).sortedBy { it.title.lowercase() }) }

    fun remove(snippet: Snippet) = change { saved -> saved.copy(snippets = saved.snippets.filter { it.id != snippet.id }) }

    /** From JuiceSSH, only what isn't here */
    fun add(snippets: List<Snippet>) = change { saved -> saved.copy(snippets = saved.snippets.with(snippets)) }

    fun remove(key: Key) = change { saved ->
        saved.copy(keys = saved.keys.filter { it.id != key.id }, hosts = saved.hosts.map { if (it.key == key.id) it.copy(key = null) else it })
    }

    /** From now on, only this key is right for this server */
    fun trust(known: Known) = change { saved -> saved.copy(known = saved.known.filter { it.server != known.server } + known) }

    private fun change(how: (Saved) -> Saved) {
        synchronized(this) { state.value = how(state.value ?: return) }
        scope.launch {
            writing.withLock {
                withContext(Dispatchers.IO) {
                    val out = file.startWrite()
                    try {
                        out.write(lock(state.value!!.json().toString().toByteArray()))
                        file.finishWrite(out)
                    } catch (e: Exception) {
                        file.failWrite(out)
                        Log.e("SmoothieSSH", "Can't write the safe", e)
                    }
                }
            }
        }
    }

    private fun secret(): SecretKey {
        val safe = KeyStore.getInstance(SAFE).apply { load(null) }
        (safe.getKey(NAME, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, SAFE).apply {
            init(
                KeyGenParameterSpec.Builder(NAME, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .build(),
            )
        }.generateKey()
    }

    private fun lock(data: ByteArray): ByteArray {
        val cipher = Cipher.getInstance(CIPHER).apply { init(Cipher.ENCRYPT_MODE, secret()) }
        return cipher.iv + cipher.doFinal(data)
    }

    private fun unlock(data: ByteArray): ByteArray {
        val cipher = Cipher.getInstance(CIPHER).apply { init(Cipher.DECRYPT_MODE, secret(), GCMParameterSpec(128, data, 0, IV)) }
        return cipher.doFinal(data, IV, data.size - IV)
    }

    private companion object {
        const val SAFE = "AndroidKeyStore"
        const val NAME = "smoothiessh"
        const val CIPHER = "AES/GCM/NoPadding"
        const val IV = 12
    }
}
