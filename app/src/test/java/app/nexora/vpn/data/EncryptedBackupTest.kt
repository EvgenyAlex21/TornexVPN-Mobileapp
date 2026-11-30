package app.tornex.vpn.data

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class EncryptedBackupTest {
    @Test
    fun roundTripRestoresExactPayload() {
        val plain = "{\"schemaVersion\":2,\"nodes\":[]}".toByteArray()
        val password = "correct horse battery staple".toCharArray()
        val backup = EncryptedBackup.encrypt(plain, password)
        assertArrayEquals(plain, EncryptedBackup.decrypt(backup, password))
    }

    @Test
    fun encryptionUsesFreshSaltAndIv() {
        val plain = "sample payload".toByteArray()
        val password = "long enough password".toCharArray()
        val first = EncryptedBackup.encrypt(plain, password)
        val second = EncryptedBackup.encrypt(plain, password)
        assertNotEquals(first.toList(), second.toList())
    }

    @Test
    fun wrongPasswordIsRejected() {
        val backup = EncryptedBackup.encrypt("secret".toByteArray(), "valid backup password".toCharArray())
        assertThrows(IllegalArgumentException::class.java) {
            EncryptedBackup.decrypt(backup, "different password".toCharArray())
        }
    }

    @Test
    fun tamperedCiphertextIsRejected() {
        val backup = EncryptedBackup.encrypt("secret".toByteArray(), "valid backup password".toCharArray())
        backup[backup.lastIndex] = (backup.last().toInt() xor 0x01).toByte()
        assertThrows(IllegalArgumentException::class.java) {
            EncryptedBackup.decrypt(backup, "valid backup password".toCharArray())
        }
    }

    @Test
    fun shortPasswordIsRejected() {
        assertThrows(IllegalArgumentException::class.java) {
            EncryptedBackup.encrypt("secret".toByteArray(), "short".toCharArray())
        }
    }


    @Test
    fun unsupportedKdfCostIsRejectedBeforeDerivation() {
        val backup = EncryptedBackup.encrypt("secret".toByteArray(), "valid backup password".toCharArray())
        java.nio.ByteBuffer.wrap(backup).putInt(8, 100_000)
        assertThrows(IllegalArgumentException::class.java) {
            EncryptedBackup.decrypt(backup, "valid backup password".toCharArray())
        }
    }

    @Test
    fun oversizedAndMalformedFilesAreRejectedBeforeDecryption() {
        assertThrows(IllegalArgumentException::class.java) {
            EncryptedBackup.decrypt(ByteArray(EncryptedBackup.MAX_BACKUP_BYTES + 1), "valid backup password".toCharArray())
        }
        assertThrows(IllegalArgumentException::class.java) {
            EncryptedBackup.decrypt(ByteArray(40), "valid backup password".toCharArray())
        }
    }
}
