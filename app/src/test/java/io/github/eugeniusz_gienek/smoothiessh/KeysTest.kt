package io.github.eugeniusz_gienek.smoothiessh

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

class KeysTest {
    /** Only the beginning of one, it says what's needed here */
    private fun openssh(cipher: String): String {
        val inside = "openssh-key-v1\u0000".toByteArray() + byteArrayOf(0, 0, 0, cipher.length.toByte()) + cipher.toByteArray() + ByteArray(90)
        val lines = Base64.getMimeEncoder(70, "\n".toByteArray()).encodeToString(inside)
        return "-----BEGIN OPENSSH PRIVATE KEY-----\n$lines\n-----END OPENSSH PRIVATE KEY-----\n"
    }

    @Test
    fun seesIfAKeyIsLocked() {
        assertFalse(Keys.isLocked(openssh("none")))
        assertTrue(Keys.isLocked(openssh("aes256-ctr")))
        assertTrue(Keys.isLocked("-----BEGIN ENCRYPTED PRIVATE KEY-----\n"))
        assertTrue(Keys.isLocked("-----BEGIN RSA PRIVATE KEY-----\nProc-Type: 4,ENCRYPTED\n"))
        assertFalse(Keys.isLocked("-----BEGIN RSA PRIVATE KEY-----\nMII\n"))
    }

    @Test
    fun knowsThePublicPart() {
        assertTrue(Keys.isPublic("ssh-ed25519 AAAAC3NzaC1lZDI1NTE5 me@home"))
        assertTrue(Keys.isPublic("ecdsa-sha2-nistp256 AAAAE2VjZHNh"))
        assertFalse(Keys.isPublic(openssh("none")))
    }

    @Test
    fun knownKindsComeFirst() {
        val all = "ssh-ed25519,ecdsa-sha2-nistp256,rsa-sha2-512,rsa-sha2-256"
        assertEquals(all, Connection.knownFirst(all, emptySet()))
        assertEquals("rsa-sha2-512,rsa-sha2-256,ssh-ed25519,ecdsa-sha2-nistp256", Connection.knownFirst(all, setOf("ssh-rsa")))
        assertEquals("ecdsa-sha2-nistp256,ssh-ed25519,rsa-sha2-512,rsa-sha2-256", Connection.knownFirst(all, setOf("ecdsa-sha2-nistp256")))
    }
}
