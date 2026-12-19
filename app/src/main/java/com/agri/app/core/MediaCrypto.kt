package com.agri.app.core

import android.util.Base64
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.DigestOutputStream
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.CipherOutputStream
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Media encryption: a fresh random AES-256-GCM key and IV for every file. The
 * encrypted bytes go to the relay; the key travels only inside the Signal
 * ciphertext. The relay can never decrypt the media.
 */
object MediaCrypto {
    private val random = SecureRandom()

    fun newKey(): String = Base64.encodeToString(ByteArray(32).also { random.nextBytes(it) }, Base64.NO_WRAP)
    fun newIv(): String = Base64.encodeToString(ByteArray(12).also { random.nextBytes(it) }, Base64.NO_WRAP)

    private fun decode(value: String): ByteArray = Base64.decode(value, Base64.DEFAULT)

    fun encryptFile(input: File, output: File, keyB64: String, ivB64: String): String {
        require(input.exists()) { "Missing file to encrypt" }
        output.parentFile?.mkdirs()
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(decode(keyB64), "AES"), GCMParameterSpec(128, decode(ivB64)))
        val digest = MessageDigest.getInstance("SHA-256")
        FileInputStream(input).use { inputStream ->
            FileOutputStream(output).use { fileOut ->
                DigestOutputStream(fileOut, digest).use { digestOut ->
                    CipherOutputStream(digestOut, cipher).use { cipherOut ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            val read = inputStream.read(buffer)
                            if (read < 0) break
                            cipherOut.write(buffer, 0, read)
                        }
                    }
                }
            }
        }
        return PortalCrypto.hex(digest.digest())
    }

    fun decryptFile(input: File, output: File, keyB64: String, ivB64: String) {
        require(input.exists()) { "Missing encrypted file" }
        output.parentFile?.mkdirs()
        val temp = File(output.parentFile, output.name + ".part")
        try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(decode(keyB64), "AES"), GCMParameterSpec(128, decode(ivB64)))
            FileInputStream(input).use { fileIn ->
                CipherOutputStream(FileOutputStream(temp), cipher).use { cipherOut ->
                    fileIn.copyTo(cipherOut, 64 * 1024)
                }
            }
            if (output.exists()) output.delete()
            if (!temp.renameTo(output)) {
                temp.copyTo(output, overwrite = true)
                temp.delete()
            }
        } catch (e: Exception) {
            temp.delete()
            output.delete()
            throw IllegalStateException("Media could not be decrypted or was tampered with", e)
        }
    }

    fun encryptBytes(plain: ByteArray, keyB64: String, ivB64: String): ByteArray {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(decode(keyB64), "AES"), GCMParameterSpec(128, decode(ivB64)))
        return cipher.doFinal(plain)
    }

    fun decryptBytes(encrypted: ByteArray, keyB64: String, ivB64: String): ByteArray {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(decode(keyB64), "AES"), GCMParameterSpec(128, decode(ivB64)))
        return cipher.doFinal(encrypted)
    }

    fun sha256File(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return PortalCrypto.hex(digest.digest())
    }
}
