package work.velox.launcher.calls

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import java.io.File
import java.security.KeyStore
import java.util.UUID
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import work.velox.launcher.sync.openSnapshot
import work.velox.launcher.sync.protectSnapshot

// Reuse the authenticated encoding only. This file never enters the sync queue.
// Serialize IO across screen disposal, driver deletion and PIN changes.
internal class PhoneBookStore(context: Context, owner: String) {
    private companion object { val lock = Mutex() }
    init { require(owner == "local" || UUID.fromString(owner).toString() == owner) }
    private val alias = "velox.phone.v1.$owner"
    private val file = AtomicFile(File(context.noBackupFilesDir, alias))
    private val backup = File(file.baseFile.path + ".bak")
    private fun keys() = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

    private fun key(create: Boolean): SecretKey {
        (keys().getKey(alias, null) as? SecretKey)?.let { return it }
        check(create && !file.baseFile.exists() && !backup.exists())
        val params = KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256).build()
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(params)
        }.generateKey()
    }

    private fun read(): PhoneBook? {
        val source = if (backup.exists()) backup else file.baseFile
        if (!source.exists()) return null
        check(source.length() in 29L..8192L)
        return PhoneBook.read(openSnapshot(key(false), alias, file.readFully()))
    }

    suspend fun load() = lock.withLock { read() }

    suspend fun save(before: PhoneBook?, after: PhoneBook, allowed: suspend () -> Boolean) = lock.withLock {
        check(allowed() && read() == before)
        if (after.entries.isEmpty()) {
            check(allowed())
            delete()
        } else {
            val bytes = protectSnapshot(key(true), alias, after.json())
            val output = file.startWrite()
            try {
                output.write(bytes)
                check(allowed())
                file.finishWrite(output)
            } catch (error: Exception) {
                file.failWrite(output)
                throw error
            }
            check(file.readFully().contentEquals(bytes))
        }
    }

    private fun delete() {
        keys().apply { deleteEntry(alias); check(!containsAlias(alias)) }
        file.delete()
        check(!file.baseFile.exists() && !backup.exists() && !File(file.baseFile.path + ".new").exists())
    }

    suspend fun erase(allowed: suspend () -> Boolean = { true }) = lock.withLock {
        check(allowed())
        delete()
    }
}
