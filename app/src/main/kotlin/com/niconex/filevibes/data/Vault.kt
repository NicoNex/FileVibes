package com.niconex.filevibes.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import android.util.Log
import androidx.core.util.writeBytes
import com.niconex.filevibes.fs.Connection
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.serialization.json.Json

/** The saved servers, passwords included, encrypted with a key that never leaves the device's keystore. */
class Vault(context: Context) {
    private val file = File(context.filesDir, "connections")
    private val json = Json { ignoreUnknownKeys = true }

    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(
                KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256).build(),
            )
        }.generateKey()
    }

    fun load(): List<Connection> {
        if (!file.exists()) return emptyList()
        return try {
            val bytes = file.readBytes()
            val cipher = Cipher.getInstance(AES).apply { init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, bytes, 0, IV)) }
            json.decodeFromString(String(cipher.doFinal(bytes, IV, bytes.size - IV)))
        } catch (e: Exception) {
            // Set aside, not overwritten by the next save.
            Log.e("FileVibes", "Saved servers can't be read", e)
            file.renameTo(File(file.path + ".unreadable"))
            emptyList()
        }
    }

    fun save(connections: List<Connection>) {
        val cipher = Cipher.getInstance(AES).apply { init(Cipher.ENCRYPT_MODE, key()) }
        AtomicFile(file).writeBytes(cipher.iv + cipher.doFinal(json.encodeToString(connections).toByteArray()))
    }

    private companion object {
        const val ALIAS = "connections"
        const val AES = "AES/GCM/NoPadding"
        const val IV = 12
    }
}
