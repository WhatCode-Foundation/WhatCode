package com.whatcode.assistant

import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/** The optional password of an exported file: AES-GCM with a key stretched by PBKDF2. No Android here (unit tested). */
object PersonalBackup {

    private val MARK = "WCPA1".toByteArray()
    private const val SALT = 16
    private const val IV = 12

    fun isSealed(bytes: ByteArray): Boolean = bytes.size > MARK.size && bytes.copyOfRange(0, MARK.size).contentEquals(MARK)

    private fun cipher(mode: Int, password: String, salt: ByteArray, iv: ByteArray): Cipher {
        val spec = PBEKeySpec(password.toCharArray(), salt, 120_000, 256)
        val key = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        return Cipher.getInstance("AES/GCM/NoPadding").apply { init(mode, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv)) }
    }

    fun seal(plain: ByteArray, password: String): ByteArray {
        val random = SecureRandom()
        val salt = ByteArray(SALT).also(random::nextBytes)
        val iv = ByteArray(IV).also(random::nextBytes)
        return MARK + salt + iv + cipher(Cipher.ENCRYPT_MODE, password, salt, iv).doFinal(plain)
    }

    /** Throws when the password is wrong or the file was changed. */
    fun open(sealed: ByteArray, password: String): ByteArray {
        val salt = sealed.copyOfRange(MARK.size, MARK.size + SALT)
        val iv = sealed.copyOfRange(MARK.size + SALT, MARK.size + SALT + IV)
        return cipher(Cipher.DECRYPT_MODE, password, salt, iv).doFinal(sealed.copyOfRange(MARK.size + SALT + IV, sealed.size))
    }
}
