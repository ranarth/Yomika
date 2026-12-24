package ranarth.yomika.app.features.opds.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.io.File
import java.security.KeyStore
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * Encrypts/decrypts the credential payload. The Android implementation is
 * AES-GCM with a non-exportable Android Keystore key; tests inject a fake.
 */
interface OpdsCredentialCipher {
    fun encrypt(plain: ByteArray): ByteArray

    /** Null when the payload cannot be decrypted (e.g. key invalidated). */
    fun decrypt(payload: ByteArray): ByteArray?
}

/** AES-256-GCM, IV (12 bytes) prepended to the ciphertext. */
class KeystoreOpdsCredentialCipher(
    private val alias: String = "yomika_opds_credentials",
) : OpdsCredentialCipher {
    override fun encrypt(plain: ByteArray): ByteArray {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key())
        return cipher.iv + cipher.doFinal(plain)
    }

    override fun decrypt(payload: ByteArray): ByteArray? = runCatching {
        if (payload.size <= IV_BYTES) return null
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(
            Cipher.DECRYPT_MODE,
            key(),
            GCMParameterSpec(GCM_TAG_BITS, payload.copyOfRange(0, IV_BYTES)),
        )
        cipher.doFinal(payload.copyOfRange(IV_BYTES, payload.size))
    }.getOrNull()

    private fun key(): SecretKey {
        val keyStore = KeyStore.getInstance(KEYSTORE).apply { load(null) }
        (keyStore.getKey(alias, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(
                alias,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return generator.generateKey()
    }

    private companion object {
        const val KEYSTORE = "AndroidKeyStore"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val IV_BYTES = 12
        const val GCM_TAG_BITS = 128
    }
}

/**
 * Login/password pairs for OPDS catalogs, keyed by catalog id.
 *
 * Stored in noBackupFilesDir (never in a backup export) and, when a [cipher]
 * is present, encrypted at rest with an Android Keystore key. A legacy
 * plaintext JSON file is read as-is and rewritten encrypted on first read,
 * so existing credentials survive the upgrade.
 */
class OpdsCredentialStore(
    private val file: File,
    private val cipher: OpdsCredentialCipher? = null,
) {
    // org.json cannot run in JVM unit tests (the android.jar stub returns
    // null under returnDefaultValues); kotlinx.serialization is already an app
    // dependency and behaves the same on both.
    @Serializable
    data class Credentials(val login: String, val password: String)

    private val json = Json { ignoreUnknownKeys = true }

    @Synchronized
    fun read(): Map<String, Credentials> {
        val text = runCatching { file.readText() }.getOrNull() ?: return emptyMap()
        if (text.startsWith(ENCRYPTED_PREFIX)) {
            val activeCipher = cipher ?: return emptyMap()
            val payload = runCatching {
                Base64.getDecoder().decode(text.removePrefix(ENCRYPTED_PREFIX).trim())
            }.getOrNull() ?: return emptyMap()
            val plain = activeCipher.decrypt(payload) ?: return emptyMap()
            return decode(plain.decodeToString())
        }
        val credentials = decode(text)
        // Migration: a plaintext file from before encryption existed is
        // rewritten encrypted in place (best effort; a failed rewrite keeps
        // the readable plaintext and retries on the next read/write).
        if (cipher != null && credentials.isNotEmpty()) {
            runCatching { write(credentials) }
        }
        return credentials
    }

    @Synchronized
    fun put(id: String, login: String, password: String) {
        val all = read().toMutableMap()
        all[id] = Credentials(login, password)
        write(all)
    }

    fun get(id: String): Credentials? = read()[id]

    @Synchronized
    fun remove(id: String) {
        val all = read().toMutableMap()
        if (all.remove(id) == null) return
        write(all)
    }

    @Synchronized
    fun clear() {
        file.delete()
    }

    private fun decode(text: String): Map<String, Credentials> =
        runCatching { json.decodeFromString<Map<String, Credentials>>(text) }
            .getOrDefault(emptyMap())

    private fun write(all: Map<String, Credentials>) {
        val plain = json.encodeToString(all)
        // If Keystore encryption fails unexpectedly, keep the credentials
        // usable in the app sandbox rather than losing the user's logins.
        val text = cipher
            ?.let {
                runCatching {
                    ENCRYPTED_PREFIX +
                        Base64.getEncoder().encodeToString(it.encrypt(plain.encodeToByteArray()))
                }.getOrNull()
            }
            ?: plain
        file.parentFile?.mkdirs()
        // Temp + rename: a process death mid-write must not leave a truncated
        // file that reads as "no saved credentials".
        val temp = File(file.parentFile, "${file.name}.tmp")
        temp.writeText(text)
        if (!temp.renameTo(file)) file.writeText(text)
        temp.delete()
    }

    companion object {
        private const val FILE_NAME = "opds_credentials.json"
        private const val ENCRYPTED_PREFIX = "YOMIKA-ENC1:"

        /** Excluded from Auto Backup and from the app's own export by location. */
        fun android(context: Context): OpdsCredentialStore = OpdsCredentialStore(
            File(context.noBackupFilesDir, FILE_NAME),
            KeystoreOpdsCredentialCipher(),
        )
    }
}
