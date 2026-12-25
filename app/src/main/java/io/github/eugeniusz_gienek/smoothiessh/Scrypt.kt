package io.github.eugeniusz_gienek.smoothiessh

import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * Makes a key out of a password (RFC 7914). It takes a lot of memory on purpose, so whoever wants to try many passwords
 * needs a lot of it, too.
 */
object Scrypt {
    /** @param work how much there is to do: every step more takes twice the time and the memory. 16 is 64 MB with [r] 8 */
    fun derive(password: ByteArray, salt: ByteArray, work: Int, r: Int, p: Int, length: Int): ByteArray {
        val part = 128 * r
        val all = pbkdf2(password, salt, p * part)
        for (i in 0..<p) mix(all, i * part, 1 shl work, r)
        return pbkdf2(password, all, length)
    }

    /** With one round only, the slow part is somewhere else */
    private fun pbkdf2(password: ByteArray, salt: ByteArray, length: Int): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        // Java doesn't want an empty key, but it's the same as one with nothing but zeros
        mac.init(SecretKeySpec(password.ifEmpty { ByteArray(1) }, "HmacSHA256"))
        val out = ByteArray(length)
        var at = 0
        var block = 1
        while (at < length) {
            mac.update(salt)
            for (shift in intArrayOf(24, 16, 8, 0)) mac.update((block ushr shift).toByte())
            val new = mac.doFinal()
            val size = minOf(new.size, length - at)
            new.copyInto(out, at, 0, size)
            at += size
            block++
        }
        return out
    }

    private fun ByteArray.ifEmpty(other: () -> ByteArray) = if (isEmpty()) other() else this

    private fun mix(data: ByteArray, at: Int, n: Int, r: Int) {
        val size = 32 * r
        var x = IntArray(size) { i ->
            val o = at + i * 4
            (data[o].toInt() and 255) or (data[o + 1].toInt() and 255 shl 8) or (data[o + 2].toInt() and 255 shl 16) or (data[o + 3].toInt() shl 24)
        }
        var y = IntArray(size)
        val block = IntArray(16)
        val v = IntArray(size * n)
        for (i in 0..<n) {
            x.copyInto(v, i * size)
            shuffle(x, y, block, r)
            x = y.also { y = x }
        }
        repeat(n) {
            val from = (x[size - 16] and (n - 1)) * size
            for (k in 0..<size) x[k] = x[k] xor v[from + k]
            shuffle(x, y, block, r)
            x = y.also { y = x }
        }
        for (i in 0..<size) {
            for (k in 0..3) data[at + i * 4 + k] = (x[i] ushr 8 * k).toByte()
        }
    }

    /** scryptBlockMix: the even blocks go to the first half, the odd ones to the second */
    private fun shuffle(from: IntArray, to: IntArray, block: IntArray, r: Int) {
        val last = (2 * r - 1) * 16
        for (i in 0..15) block[i] = from[last + i]
        for (i in 0..<2 * r) {
            for (k in 0..15) block[k] = block[k] xor from[i * 16 + k]
            salsa(block)
            block.copyInto(to, (i / 2 + if (i % 2 == 0) 0 else r) * 16)
        }
    }

    /** Salsa20 with 8 rounds */
    private fun salsa(b: IntArray) {
        var x0 = b[0]; var x1 = b[1]; var x2 = b[2]; var x3 = b[3]
        var x4 = b[4]; var x5 = b[5]; var x6 = b[6]; var x7 = b[7]
        var x8 = b[8]; var x9 = b[9]; var x10 = b[10]; var x11 = b[11]
        var x12 = b[12]; var x13 = b[13]; var x14 = b[14]; var x15 = b[15]
        repeat(4) {
            x4 = x4 xor (x0 + x12).rotateLeft(7); x8 = x8 xor (x4 + x0).rotateLeft(9)
            x12 = x12 xor (x8 + x4).rotateLeft(13); x0 = x0 xor (x12 + x8).rotateLeft(18)
            x9 = x9 xor (x5 + x1).rotateLeft(7); x13 = x13 xor (x9 + x5).rotateLeft(9)
            x1 = x1 xor (x13 + x9).rotateLeft(13); x5 = x5 xor (x1 + x13).rotateLeft(18)
            x14 = x14 xor (x10 + x6).rotateLeft(7); x2 = x2 xor (x14 + x10).rotateLeft(9)
            x6 = x6 xor (x2 + x14).rotateLeft(13); x10 = x10 xor (x6 + x2).rotateLeft(18)
            x3 = x3 xor (x15 + x11).rotateLeft(7); x7 = x7 xor (x3 + x15).rotateLeft(9)
            x11 = x11 xor (x7 + x3).rotateLeft(13); x15 = x15 xor (x11 + x7).rotateLeft(18)
            x1 = x1 xor (x0 + x3).rotateLeft(7); x2 = x2 xor (x1 + x0).rotateLeft(9)
            x3 = x3 xor (x2 + x1).rotateLeft(13); x0 = x0 xor (x3 + x2).rotateLeft(18)
            x6 = x6 xor (x5 + x4).rotateLeft(7); x7 = x7 xor (x6 + x5).rotateLeft(9)
            x4 = x4 xor (x7 + x6).rotateLeft(13); x5 = x5 xor (x4 + x7).rotateLeft(18)
            x11 = x11 xor (x10 + x9).rotateLeft(7); x8 = x8 xor (x11 + x10).rotateLeft(9)
            x9 = x9 xor (x8 + x11).rotateLeft(13); x10 = x10 xor (x9 + x8).rotateLeft(18)
            x12 = x12 xor (x15 + x14).rotateLeft(7); x13 = x13 xor (x12 + x15).rotateLeft(9)
            x14 = x14 xor (x13 + x12).rotateLeft(13); x15 = x15 xor (x14 + x13).rotateLeft(18)
        }
        b[0] += x0; b[1] += x1; b[2] += x2; b[3] += x3
        b[4] += x4; b[5] += x5; b[6] += x6; b[7] += x7
        b[8] += x8; b[9] += x9; b[10] += x10; b[11] += x11
        b[12] += x12; b[13] += x13; b[14] += x14; b[15] += x15
    }
}
