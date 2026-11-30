package app.tornex.vpn.data

import java.nio.ByteBuffer
import java.security.SecureRandom
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Portable, password-encrypted backup container.
 * The passphrase is never stored. Header metadata is authenticated as GCM AAD.
 */
object EncryptedBackup {
    private val MAGIC = byteArrayOf(0x4E, 0x58, 0x42, 0x4B, 0x30, 0x30, 0x31, 0x00) // NXBK001\0
    private const val ITERATIONS = 310_000
    private const val MIN_ITERATIONS = 200_000
    private const val MAX_ITERATIONS = 1_000_000
    private const val SALT_SIZE = 16
    private const val IV_SIZE = 12
    private const val TAG_BITS = 128
    const val MIN_PASSPHRASE_LENGTH = 12
    const val MAX_PLAINTEXT_BYTES = 4 * 1024 * 1024
    const val MAX_BACKUP_BYTES = MAX_PLAINTEXT_BYTES + 128

    fun encrypt(plaintext: ByteArray, passphrase: CharArray): ByteArray {
        require(plaintext.isNotEmpty() && plaintext.size <= MAX_PLAINTEXT_BYTES) {
            "Размер резервной копии должен быть от 1 байта до 4 МБ"
        }
        require(passphrase.size in MIN_PASSPHRASE_LENGTH..128) {
            "Пароль резервной копии должен содержать от 12 до 128 символов"
        }
        val random = SecureRandom()
        val salt = ByteArray(SALT_SIZE).also(random::nextBytes)
        val iv = ByteArray(IV_SIZE).also(random::nextBytes)
        val header = ByteBuffer.allocate(MAGIC.size + 4 + SALT_SIZE + IV_SIZE)
            .put(MAGIC)
            .putInt(ITERATIONS)
            .put(salt)
            .put(iv)
            .array()
        return try {
            val key = deriveKey(passphrase, salt, ITERATIONS)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(TAG_BITS, iv))
            cipher.updateAAD(header)
            val ciphertext = cipher.doFinal(plaintext)
            (header + ciphertext).also {
                require(it.size <= MAX_BACKUP_BYTES) { "Резервная копия слишком большая" }
            }
        } finally {
            salt.fill(0)
            iv.fill(0)
        }
    }

    fun decrypt(blob: ByteArray, passphrase: CharArray): ByteArray {
        val headerSize = MAGIC.size + 4 + SALT_SIZE + IV_SIZE
        require(blob.size in (headerSize + 16)..MAX_BACKUP_BYTES) { "Размер резервной копии недопустим" }
        require(passphrase.size in MIN_PASSPHRASE_LENGTH..128) { "Пароль должен содержать от 12 до 128 символов" }
        require(blob.copyOfRange(0, MAGIC.size).contentEquals(MAGIC)) { "Неизвестный формат резервной копии" }

        val buffer = ByteBuffer.wrap(blob)
        buffer.position(MAGIC.size)
        val iterations = buffer.int
        require(iterations in MIN_ITERATIONS..MAX_ITERATIONS) { "Неподдерживаемые параметры резервной копии" }
        val salt = ByteArray(SALT_SIZE).also(buffer::get)
        val iv = ByteArray(IV_SIZE).also(buffer::get)
        val header = blob.copyOfRange(0, headerSize)
        val ciphertext = blob.copyOfRange(headerSize, blob.size)
        return try {
            val key = deriveKey(passphrase, salt, iterations)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, iv))
            cipher.updateAAD(header)
            cipher.doFinal(ciphertext).also { clear ->
                require(clear.isNotEmpty() && clear.size <= MAX_PLAINTEXT_BYTES) {
                    "Содержимое резервной копии превышает допустимый размер"
                }
            }
        } catch (_: AEADBadTagException) {
            throw IllegalArgumentException("Неверный пароль или резервная копия повреждена")
        } finally {
            salt.fill(0)
            iv.fill(0)
        }
    }

    private fun deriveKey(passphrase: CharArray, salt: ByteArray, iterations: Int): SecretKeySpec {
        val spec = PBEKeySpec(passphrase, salt, iterations, 256)
        return try {
            val material = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
                .generateSecret(spec).encoded
            try {
                SecretKeySpec(material, "AES")
            } finally {
                material.fill(0)
            }
        } finally {
            spec.clearPassword()
        }
    }
}
