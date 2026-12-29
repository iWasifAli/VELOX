package work.velox.launcher.voice

import android.app.KeyguardManager
import android.content.Context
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

internal fun seal(access: Access, secret: SecretKey, alias: String): ByteArray {
    val cipher = Cipher.getInstance(ALGORITHM)
    cipher.init(Cipher.ENCRYPT_MODE, secret)
    require(cipher.iv.size == 12)
    cipher.updateAAD("$alias|$DESTINATION".toByteArray())
    val plain = JSONObject().put("model", access.model).put("key", access.key)
        .put("tested", access.testedAt).toString().toByteArray()
    return try { cipher.iv + cipher.doFinal(plain) } finally { plain.fill(0) }
}

internal fun unseal(data: ByteArray, secret: SecretKey, alias: String): Access {
    require(data.size in 29..2048)
    val cipher = Cipher.getInstance(ALGORITHM)
    cipher.init(Cipher.DECRYPT_MODE, secret, GCMParameterSpec(128, data, 0, 12))
    cipher.updateAAD("$alias|$DESTINATION".toByteArray())
    val plain = cipher.doFinal(data, 12, data.size - 12)
    return try {
        val json = JSONObject(plain.toString(Charsets.UTF_8))
        Access(json.getString("model"), json.getString("key"), json.getLong("tested"))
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
    private fun key(): SecretKey {
        if (guard?.isDeviceSecure != true) throw VoiceFailure(Problem.Protection)
        if (guard.isDeviceLocked || guard.isKeyguardLocked) throw VoiceFailure(Problem.Unlock)
        val existing = store().getKey(alias, null) as? SecretKey
        val result = existing ?: run {
            if (file.baseFile.exists()) throw VoiceFailure(Problem.Storage)
            val spec = KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .setRandomizedEncryptionRequired(true)
                .setUserAuthenticationRequired(true)
                .setUnlockedDeviceRequired(true)
            if (Build.VERSION.SDK_INT >= 30) {
                spec.setUserAuthenticationParameters(300, KeyProperties.AUTH_DEVICE_CREDENTIAL)
            } else spec.setUserAuthenticationValidityDurationSeconds(300)
            KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, STORE).apply { init(spec.build()) }.generateKey()
        }
        val info = SecretKeyFactory.getInstance(result.algorithm, STORE)
            .getKeySpec(result, KeyInfo::class.java) as KeyInfo
        if (!info.isUserAuthenticationRequired || !info.isInsideSecureHardware) throw VoiceFailure(Problem.Protection)
        return result
    }

    private fun <T> guarded(action: () -> T) = synchronized(lock) {
        try { action() }
        catch (failure: VoiceFailure) { throw failure }
        catch (_: UserNotAuthenticatedException) { throw VoiceFailure(Problem.Unlock) }
        catch (_: Exception) { throw VoiceFailure(if (file.baseFile.exists()) Problem.Storage else Problem.Protection) }
    }

    fun prepare() = guarded {
        val cipher = Cipher.getInstance(ALGORITHM)
        cipher.init(Cipher.ENCRYPT_MODE, key())
        cipher.doFinal()
        Unit
    }

    fun read(): Access? = guarded {
        if (!file.baseFile.exists()) return@guarded null
        if (file.baseFile.length() !in 29..2048) throw VoiceFailure(Problem.Storage)
        unseal(file.readFully(), key(), alias)
    }

    fun write(access: Access, active: () -> Boolean) = guarded {
        if (!active()) throw VoiceFailure(Problem.Unlock)
        val encoded = seal(access, key(), alias)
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
            !keys.containsAlias(alias) && !file.baseFile.exists()
        } catch (_: Exception) { false }
    }
}
