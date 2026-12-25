package io.github.eugeniusz_gienek.smoothiessh

import com.google.crypto.tink.aead.internal.InsecureNonceChaCha20Poly1305
import java.io.ByteArrayOutputStream
import java.security.GeneralSecurityException
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * Files in the format of age, locked with a password: https://c2sp.org/age
 *
 * So nobody depends on this app to get at what's inside, "age -d" can open them on any computer.
 */
object Age {
    /** It's not a file of age, or not one with a password */
    class Unknown : Exception()

    class WrongPassword : Exception()

    /** Something is missing, or somebody changed something */
    class Damaged : Exception()

    private const val FIRST = "age-encryption.org/v1"
    private const val WORK = 16
    private const val MOST_WORK = 20
    private const val CHUNK = 64 * 1024
    private const val TAG = 16
    private val encoder = Base64.getEncoder().withoutPadding()

    fun lock(data: ByteArray, password: String, work: Int = WORK): ByteArray {
        val key = random(16)
        val salt = random(16)
        val wrapped = InsecureNonceChaCha20Poly1305(wrapKey(password, salt, work)).encrypt(ByteArray(12), key, null)
        val header = "$FIRST\n-> scrypt ${encoder.encodeToString(salt)} $work\n${encoder.encodeToString(wrapped)}\n---"
        val nonce = random(16)
        val out = ByteArrayOutputStream()
        out.write("$header ${encoder.encodeToString(headerMac(key, header))}\n".toByteArray())
        out.write(nonce)
        val cipher = InsecureNonceChaCha20Poly1305(hkdf(key, nonce, "payload"))
        var at = 0
        var count = 0L
        do {
            val end = minOf(at + CHUNK, data.size)
            out.write(cipher.encrypt(nonce(count++, end == data.size), data.copyOfRange(at, end), null))
            at = end
        } while (at < data.size)
        return out.toByteArray()
    }

    fun open(file: ByteArray, password: String): ByteArray {
        val (header, salt, work, wrapped, mac, begin) = read(file)
        val key = try {
            InsecureNonceChaCha20Poly1305(wrapKey(password, salt, work)).decrypt(ByteArray(12), wrapped, null)
        } catch (_: GeneralSecurityException) {
            throw WrongPassword()
        }
        if (!MessageDigest.isEqual(mac, headerMac(key, header))) throw Damaged()
        if (file.size < begin + 16 + TAG) throw Damaged()
        val cipher = InsecureNonceChaCha20Poly1305(hkdf(key, file.copyOfRange(begin, begin + 16), "payload"))
        val out = ByteArrayOutputStream()
        var at = begin + 16
        var count = 0L
        while (true) {
            val end = minOf(at + CHUNK + TAG, file.size)
            val part = try {
                cipher.decrypt(nonce(count, end == file.size), file.copyOfRange(at, end), null)
            } catch (_: GeneralSecurityException) {
                throw Damaged()
            }
            // Only a file with nothing in it ends with nothing
            if (part.isEmpty() && count > 0) throw Damaged()
            out.write(part)
            if (end == file.size) return out.toByteArray()
            at = end
            count++
        }
    }

    /** If it could be one, without a look inside */
    fun isOne(file: ByteArray) = try {
        read(file)
        true
    } catch (_: Unknown) {
        false
    }

    private data class Header(val text: String, val salt: ByteArray, val work: Int, val wrapped: ByteArray, val mac: ByteArray, val end: Int)

    /** There's exactly one way to write it, if there's a password: the first line, how to get the key, the key, and a sum */
    private fun read(file: ByteArray): Header {
        // It's never longer than that
        val start = String(file, 0, minOf(file.size, 300), Charsets.ISO_8859_1)
        val found = Regex("^$FIRST\n-> scrypt ([A-Za-z0-9+/]{22}) ([1-9][0-9]?)\n([A-Za-z0-9+/]{43})\n--- ([A-Za-z0-9+/]{43})\n").find(start) ?: throw Unknown()
        val (salt, work, wrapped, mac) = found.destructured
        if (work.toInt() > MOST_WORK) throw Unknown()
        return Header(found.value.substringBeforeLast(' '), decode(salt), work.toInt(), decode(wrapped), decode(mac), found.value.length)
    }

    private fun decode(text: String): ByteArray = Base64.getDecoder().decode(text).also { if (encoder.encodeToString(it) != text) throw Unknown() }

    private fun wrapKey(password: String, salt: ByteArray, work: Int) =
        Scrypt.derive(password.toByteArray(), "$FIRST/scrypt".toByteArray() + salt, work, r = 8, p = 1, length = 32)

    private fun headerMac(key: ByteArray, header: String) = hmac(hkdf(key, ByteArray(0), "header"), header.toByteArray())

    /** The number of the part, and if it's the last one. So parts can't be left out, nor put in another order */
    private fun nonce(count: Long, last: Boolean) = ByteArray(12).also {
        for (i in 0..7) it[10 - i] = (count ushr 8 * i).toByte()
        it[11] = if (last) 1 else 0
    }

    /** RFC 5869, for 32 bytes */
    private fun hkdf(key: ByteArray, salt: ByteArray, what: String) = hmac(hmac(if (salt.isEmpty()) ByteArray(32) else salt, key), what.toByteArray() + 1)

    private fun hmac(key: ByteArray, data: ByteArray): ByteArray = Mac.getInstance("HmacSHA256").run {
        init(SecretKeySpec(key, "HmacSHA256"))
        doFinal(data)
    }

    private fun random(size: Int) = ByteArray(size).also(SecureRandom()::nextBytes)
}
