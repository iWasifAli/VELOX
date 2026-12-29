package work.velox.launcher.voice

import android.app.KeyguardManager
import android.content.Context
import work.velox.launcher.durableCopy
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyInfo
import android.security.keystore.KeyProperties
import android.security.keystore.UserNotAuthenticatedException
import android.util.AtomicFile
import java.security.KeyStore
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import org.json.JSONObject

private const val STORE = "AndroidKeyStore"
private const val ALGORITHM = "AES/GCM/NoPadding"

internal fun aliasFor(owner: String): String {
    require(owner.isNotBlank())
    val digest = MessageDigest.getInstance("SHA-256").digest(owner.toByteArray())
    return "velox.voice.v1." + digest.joinToString("") { "%02x".format(it) }
}

// This authenticated header selects a separate key for configurations containing no secret.
// Legacy files have no header and can only ever restore the original OpenAI destination.
private val header = "velox-v2".toByteArray()
private fun versioned(data: ByteArray) = data.size > header.size && header.indices.all { data[it] == header[it] }
internal fun keylessRecord(data: ByteArray) = versioned(data) && data[header.size].toInt() == 1

internal fun seal(access: Access, secret: SecretKey, alias: String): ByteArray {
    val cipher = Cipher.getInstance(ALGORITHM)
    cipher.init(Cipher.ENCRYPT_MODE, secret)
    require(cipher.iv.size == 12)
    val prefix = header + (if (access.keyless) 1 else 0).toByte()
    cipher.updateAAD(alias.toByteArray() + prefix)
    val plain = JSONObject().put("model", access.model).put("key", access.key)
        .put("tested", access.testedAt).put("service", access.service.name)
        .put("server", access.server).put("destination", access.destination).toString().toByteArray()
    return try { prefix + cipher.iv + cipher.doFinal(plain) } finally { plain.fill(0) }
}

internal fun unseal(data: ByteArray, secret: SecretKey, alias: String): Access {
    require(data.size in 29..2048)
    val offset = if (versioned(data)) header.size + 1 else 0
    val cipher = Cipher.getInstance(ALGORITHM)
    cipher.init(Cipher.DECRYPT_MODE, secret, GCMParameterSpec(128, data, offset, 12))
    cipher.updateAAD(if (offset == 0) "$alias|$DESTINATION".toByteArray()
        else alias.toByteArray() + data.copyOf(offset))
    val plain = cipher.doFinal(data, offset + 12, data.size - offset - 12)
    return try {
        val json = JSONObject(plain.toString(Charsets.UTF_8))
        val access = Access(json.getString("model"), json.getString("key"), json.getLong("tested"),
            if (offset == 0) Service.OpenAI else Service.valueOf(json.getString("service")),
            if (offset == 0) "" else json.getString("server"))
        require(access.keyless == keylessRecord(data))
        if (offset != 0) require(access.destination == json.getString("destination"))
        access
    } finally { plain.fill(0) }
}

// Serialize per-process file transactions, including deletion during driver removal.
internal class VoiceVault(context: Context, owner: String) {
    private companion object { val lock = Any() }
    private val alias = aliasFor(owner)
    private val guard = context.getSystemService(KeyguardManager::class.java)
    private val file = AtomicFile(context.noBackupFilesDir.resolve(alias))
    private fun store() = KeyStore.getInstance(STORE).apply { load(null) }

    @Suppress("DEPRECATION")
    private fun key(keyless: Boolean): SecretKey {
        if (guard == null || guard.isDeviceLocked || guard.isKeyguardLocked) throw VoiceFailure(Problem.Unlock)
        if (!keyless && !guard.isDeviceSecure) throw VoiceFailure(Problem.Protection)
        val name = if (keyless) "$alias.keyless" else alias
        val existing = store().getKey(name, null) as? SecretKey
        val result = existing ?: run {
            val stored = file.baseFile.durableCopy()
            if (stored != null && (!stored.isFile || stored.length() !in 29..2048 ||
                    keylessRecord(file.readFully()) == keyless)) throw VoiceFailure(Problem.Storage)
            val spec = KeyGenParameterSpec.Builder(name, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .setRandomizedEncryptionRequired(true)
            if (!keyless) {
                spec.setUserAuthenticationRequired(true).setUnlockedDeviceRequired(true)
                if (Build.VERSION.SDK_INT >= 30) {
                    spec.setUserAuthenticationParameters(300, KeyProperties.AUTH_DEVICE_CREDENTIAL)
                } else spec.setUserAuthenticationValidityDurationSeconds(300)
            }
            KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, STORE).apply { init(spec.build()) }.generateKey()
        }
        if (keyless) return result
        val info = SecretKeyFactory.getInstance(result.algorithm, STORE)
            .getKeySpec(result, KeyInfo::class.java) as KeyInfo
        if (!info.isUserAuthenticationRequired || !info.isInsideSecureHardware) throw VoiceFailure(Problem.Protection)
        return result
    }

    private fun <T> guarded(action: () -> T) = synchronized(lock) {
        try { action() }
        catch (failure: VoiceFailure) { throw failure }
        catch (_: UserNotAuthenticatedException) { throw VoiceFailure(Problem.Unlock) }
        catch (_: Exception) { throw VoiceFailure(if (file.baseFile.durableCopy() != null) Problem.Storage else Problem.Protection) }
    }

    fun prepare(keyless: Boolean) = guarded {
        val cipher = Cipher.getInstance(ALGORITHM)
        cipher.init(Cipher.ENCRYPT_MODE, key(keyless))
        cipher.doFinal()
        Unit
    }

    fun read(): Access? = guarded {
        val stored = file.baseFile.durableCopy() ?: return@guarded null
        if (!stored.isFile || stored.length() !in 29..2048) throw VoiceFailure(Problem.Storage)
        val bytes = file.readFully()
        unseal(bytes, key(keylessRecord(bytes)), alias)
    }

    fun write(access: Access, active: () -> Boolean) = guarded {
        if (!active()) throw VoiceFailure(Problem.Unlock)
        val encoded = seal(access, key(access.keyless), alias)
        if (!active()) throw VoiceFailure(Problem.Unlock)
        val output = file.startWrite()
        try {
            output.write(encoded)
            if (!active()) throw VoiceFailure(Problem.Unlock)
            file.finishWrite(output)
        } catch (failure: Exception) {
            file.failWrite(output)
            throw failure
        }
        if (!file.readFully().contentEquals(encoded)) throw VoiceFailure(Problem.Storage)
    }

    fun clear() = synchronized(lock) {
        try {
            file.delete()
            val keys = store()
            keys.deleteEntry(alias)
            keys.deleteEntry("$alias.keyless")
            !keys.containsAlias(alias) && !keys.containsAlias("$alias.keyless") && file.baseFile.durableCopy() == null
        } catch (_: Exception) { false }
    }
}
