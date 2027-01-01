package work.velox.launcher.sync

import android.app.KeyguardManager
import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyInfo
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import java.io.File
import java.security.KeyStore
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec

internal data class Binding(val account: UUID, val device: UUID)

internal interface BackupStore {
    fun binding(device: UUID): Binding?
    fun discard(binding: Binding, category: Category)
    fun read(binding: Binding, category: Category): String?
    fun write(binding: Binding, category: Category, value: String)
}

// File names locate a potential queue only. The encrypted binding and current
// server registration must both agree before any mutation can be submitted.
internal fun savedBinding(device: UUID, names: List<String>): Binding? {
    val accounts = names.mapNotNull { name ->
        val parts = name.removeSuffix(".bak").split('.')
        if (parts.size == 3 && parts[1] == device.toString() && Category.entries.any { it.key == parts[2] })
            parts[0] else null
    }.distinct()
    return accounts.singleOrNull()?.let { Binding(uuid(it), device) }
}

private const val KEYSTORE = "AndroidKeyStore"
private const val MAX_SNAPSHOT = 16 * 1024 * 1024

internal fun protectSnapshot(key: SecretKey, binding: String, value: String): ByteArray {
    val cipher = Cipher.getInstance("AES/GCM/NoPadding")
    cipher.init(Cipher.ENCRYPT_MODE, key)
    check(cipher.iv.size == 12)
    cipher.updateAAD(binding.toByteArray())
    val bytes = value.toByteArray()
    return try {
        require(bytes.size <= MAX_SNAPSHOT)
        cipher.iv + cipher.doFinal(bytes)
    } finally { bytes.fill(0) }
}

internal fun openSnapshot(key: SecretKey, binding: String, bytes: ByteArray): String {
    require(bytes.size in 29..(MAX_SNAPSHOT + 28))
    val cipher = Cipher.getInstance("AES/GCM/NoPadding")
    cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, bytes, 0, 12))
    cipher.updateAAD(binding.toByteArray())
    val payload = cipher.doFinal(bytes, 12, bytes.size - 12)
    return try { payload.toString(Charsets.UTF_8) } finally { payload.fill(0) }
}

internal class AndroidBackupStore(context: Context, owner: String) : BackupStore {
    private companion object { val lock = Any() }
    init { if (owner != "local") uuid(owner) }
    private val alias = "velox.backup.v1.$owner"
    private val root = File(context.noBackupFilesDir, alias)
    private val guard = context.getSystemService(KeyguardManager::class.java)

    private fun file(binding: Binding, category: Category) = AtomicFile(
        File(root, "${binding.account}.${binding.device}.${category.key}")
    )

    private fun store() = KeyStore.getInstance(KEYSTORE).apply { load(null) }

    @Suppress("DEPRECATION")
    private fun key(): SecretKey {
        check(guard?.isDeviceSecure == true && !guard.isDeviceLocked && !guard.isKeyguardLocked)
        val existing = store().getKey(alias, null) as? SecretKey
        val key = existing ?: run {
            check(!root.exists() || root.list()?.isEmpty() == true)
            val params = KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setUnlockedDeviceRequired(true)
                .setKeySize(256)
                .build()
            KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE).apply { init(params) }.generateKey()
        }
        val info = SecretKeyFactory.getInstance(key.algorithm, KEYSTORE).getKeySpec(key, KeyInfo::class.java) as KeyInfo
        check(info.isInsideSecureHardware)
        return key
    }

    override fun binding(device: UUID) = synchronized(lock) {
        savedBinding(device, root.list().orEmpty().toList())
    }

    override fun discard(binding: Binding, category: Category) = synchronized(lock) {
        val data = file(binding, category)
        data.delete()
        check(!data.baseFile.exists() && !File(data.baseFile.path + ".bak").exists())
    }

    override fun read(binding: Binding, category: Category): String? = synchronized(lock) {
        val data = file(binding, category)
        // API 28 and 29 can leave only the rollback file after interrupted replacement.
        val previous = File(data.baseFile.path + ".bak")
        val source = if (previous.isFile) previous else data.baseFile
        if (!source.isFile) return@synchronized null
        require(source.length() in 29..(MAX_SNAPSHOT + 28).toLong())
        openSnapshot(key(), "$alias|${data.baseFile.name}", data.readFully())
    }

    override fun write(binding: Binding, category: Category, value: String) = synchronized(lock) {
        val data = file(binding, category)
        val encoded = protectSnapshot(key(), "$alias|${data.baseFile.name}", value)
        val output = data.startWrite()
        try {
            output.write(encoded)
            data.finishWrite(output)
        } catch (failure: Exception) {
            data.failWrite(output)
            throw failure
        }
        check(data.readFully().contentEquals(encoded))
    }

    fun clear(): Boolean = synchronized(lock) {
        val keyStore = store()
        keyStore.deleteEntry(alias)
        (!root.exists() || root.deleteRecursively()) && !keyStore.containsAlias(alias)
    }
}
