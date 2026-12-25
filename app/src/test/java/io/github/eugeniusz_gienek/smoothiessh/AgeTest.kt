package io.github.eugeniusz_gienek.smoothiessh

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

class AgeTest {
    private val password = "zażółć gęślą jaźń"

    private fun hex(data: ByteArray) = data.joinToString("") { "%02x".format(it) }

    @Test
    fun `scrypt as in RFC 7914`() {
        assertEquals(
            "77d6576238657b203b19ca42c18a0497f16b4844e3074ae8dfdffa3fede21442fcd0069ded0948f8326a753a0fc81f17e8d3e0fb2e0d3628cf35e20c38d18906",
            hex(Scrypt.derive(ByteArray(0), ByteArray(0), 4, 1, 1, 64)),
        )
        assertEquals(
            "fdbabe1c9d3472007856e7190d01e9fe7c6ad7cbc8237830e77376634b3731622eaf30d92e22a3886ff109279d9830dac727afb94a83ee6d8360cbdfa2cc0640",
            hex(Scrypt.derive("password".toByteArray(), "NaCl".toByteArray(), 10, 8, 16, 64)),
        )
        assertEquals(
            "7023bdcb3afd7348461c06cd81fd38ebfda8fbba904f8e3ea9b543f6545da1f2d5432955613f0fcf62d49705242a9af9e61e85dc0d651e40dfcf017b45575887",
            hex(Scrypt.derive("pleaseletmein".toByteArray(), "SodiumChloride".toByteArray(), 14, 8, 1, 64)),
        )
    }

    /** With age 1.3.2 itself: age -p -o small.age small */
    @Test
    fun `a file of the original`() {
        val file = Base64.getDecoder().decode(
            "YWdlLWVuY3J5cHRpb24ub3JnL3YxCi0+IHNjcnlwdCArUk9neTlvVDVCdEowQWwyK2ZBNE5nIDE4ClpYR2FBcm1FZnYvUCtTWGcyTGtPcGtGd2R0MWwwVmlwTkRNRlQzNmt1WVkKLS0tIDJGc0l1ZjFuTXhHaEVEWXRBV0Njam1yT0xwK1J1OGgzQ01iWmtwNWowMzAKsp9BhiQRpDdvB4crpDNs224P6HUtDp169BEAR4cVKst/l9XcBhMGi5lxfE7aash3DV/KE8c=",
        )
        assertTrue(Age.isOne(file))
        assertEquals("made by the original\n", String(Age.open(file, "zażółć")))
        assertThrows(Age.WrongPassword::class.java) { Age.open(file, "zazolc") }
    }

    @Test
    fun `there and back`() {
        for (size in listOf(0, 1, 100, 65535, 65536, 65537, 131072)) {
            val data = ByteArray(size) { (it * 7).toByte() }
            val file = Age.lock(data, password, 4)
            assertArrayEquals("$size", data, Age.open(file, password))
            assertThrows(Age.WrongPassword::class.java) { Age.open(file, password.dropLast(1)) }
        }
        assertFalse(Age.lock(ByteArray(10), password, 4).contentEquals(Age.lock(ByteArray(10), password, 4)))
    }

    @Test
    fun `every change is noticed`() {
        for (size in listOf(0, 100, 65537)) {
            val file = Age.lock(ByteArray(size) { 5 }, password, 4)
            for (at in file.indices.filter { size < 1000 || it % 997 == 0 || it > file.size - 20 }) {
                val changed = file.copyOf().also { it[at] = (it[at].toInt() xor 1).toByte() }
                assertTrue("$at of $size", runCatching { Age.open(changed, password) }.isFailure)
                assertTrue("cut at $at of $size", runCatching { Age.open(file.copyOf(at), password) }.isFailure)
            }
        }
        // Exactly between two parts
        val file = Age.lock(ByteArray(131072), password, 4)
        assertThrows(Age.Damaged::class.java) { Age.open(file.copyOf(file.size - 65552), password) }
    }

    @Test
    fun `something else`() {
        for (one in listOf("", "hello", "age-encryption.org/v1\n-> X25519 abc\n", "-----BEGIN OPENSSH PRIVATE KEY-----")) {
            assertFalse(Age.isOne(one.toByteArray()))
            assertThrows(Age.Unknown::class.java) { Age.open(one.toByteArray(), password) }
        }
    }
}
