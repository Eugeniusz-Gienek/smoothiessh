package io.github.eugeniusz_gienek.smoothiessh

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.connectbot.sshlib.SshKeys
import org.connectbot.sshlib.SshSigning
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.util.Base64

/** Making new keys and reading others */
object Keys {
    /** The key is protected, and there was no passphrase or the wrong one */
    class Locked : Exception()

    suspend fun create(app: App, name: String): Key = withContext(Dispatchers.Default) {
        app.ready.await()
        val pair = KeyPairGenerator.getInstance("Ed25519").apply { initialize(255) }.generateKeyPair()
        key(pair, name, SshKeys.encodeOpenSshPrivateKey(pair), false, null)
    }

    /** @throws Locked if a passphrase is needed */
    suspend fun read(app: App, name: String, text: String, passphrase: String?, keep: Boolean): Key = withContext(Dispatchers.Default) {
        app.ready.await()
        val clean = text.trim().replace("\r\n", "\n") + "\n"
        when {
            clean.startsWith("PuTTY-User-Key-File") -> throw Problem(R.string.key_putty)
            isPublic(clean) -> throw Problem(R.string.key_public_only)
            "PRIVATE KEY-----" !in clean -> throw Problem(R.string.key_not_one)
        }
        val locked = isLocked(clean)
        if (locked && passphrase == null) throw Locked()
        val pair = try {
            SshKeys.decodePemPrivateKey(clean, passphrase)
        } catch (e: Exception) {
            if (locked) throw Locked()
            throw Problem(Said(R.string.key_not_one), e)
        }
        key(pair, name, clean, locked, passphrase.takeIf { locked && keep })
    }

    private fun key(pair: KeyPair, name: String, private: String, locked: Boolean, passphrase: String?): Key {
        val public = SshSigning.encodePublicKey(pair)
        return Key(
            name = name, type = public.algorithmName, public = Base64.getEncoder().encodeToString(public.publicKeyBlob),
            private = private, locked = locked, passphrase = passphrase,
        )
    }

    fun isPublic(text: String) = Regex("^(ssh-|ecdsa-|sk-)\\S+ AAAA").containsMatchIn(text) || "BEGIN PUBLIC KEY" in text || "BEGIN SSH2 PUBLIC KEY" in text

    fun isLocked(text: String): Boolean {
        if ("ENCRYPTED" in text) return true
        if ("BEGIN OPENSSH PRIVATE KEY" !in text) return false
        // In OpenSSH's own format it's further inside: a mark, then the name of the cipher
        return try {
            val inside = Base64.getDecoder().decode(text.lines().filter { it.isNotBlank() && !it.startsWith("-----") }.joinToString("") { it.trim() })
            val at = "openssh-key-v1".length + 1
            val length = inside[at + 3].toInt()
            String(inside, at + 4, length) != "none"
        } catch (_: RuntimeException) {
            false
        }
    }
}
