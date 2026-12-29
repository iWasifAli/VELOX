package work.velox.launcher.link

import android.app.KeyguardManager
import android.content.Context
import work.velox.launcher.durableCopy
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyInfo
import android.security.keystore.KeyProperties
import android.security.keystore.UserNotAuthenticatedException
import android.util.AtomicFile
import java.io.IOException
import java.security.KeyStore
import java.time.Instant
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import org.json.JSONObject

private const val KEYSTORE = "AndroidKeyStore"
private const val AUTH_SECONDS = 300

internal class AndroidVault(context: Context, binding: String, owner: String) : Vault {
    private val suffix = if (owner == "local") "" else ".$owner"
    private val alias = "velox.panel.device.v1$suffix"
    private val guard = context.getSystemService(KeyguardManager::class.java)
    private val data = AtomicFile(context.noBackupFilesDir.resolve("linked-panel.v1$suffix"))
    private val aad = "$alias|$binding".toByteArray()

    private fun keyStore() = KeyStore.getInstance(KEYSTORE).apply { load(null) }

    @Suppress("DEPRECATION")
    private fun key(): SecretKey {
        if (guard?.isDeviceSecure != true) fail(LinkProblem.LockRequired)
        if (guard.isDeviceLocked || guard.isKeyguardLocked) fail(LinkProblem.UnlockRequired)
        val store = keyStore()
        val existing = store.getKey(alias, null) as? SecretKey
        val key = if (existing != null) existing else {
            if (data.baseFile.durableCopy() != null) fail(LinkProblem.Unreadable)
            val spec = KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true)
                .setKeySize(256)
                .setUserAuthenticationRequired(true)
                .setUnlockedDeviceRequired(true)
            if (Build.VERSION.SDK_INT >= 30) {
                spec.setUserAuthenticationParameters(AUTH_SECONDS, KeyProperties.AUTH_DEVICE_CREDENTIAL)
            } else {
                spec.setUserAuthenticationValidityDurationSeconds(AUTH_SECONDS)
            }
            KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE)
                .apply { init(spec.build()) }.generateKey()
        }
        val info = SecretKeyFactory.getInstance(key.algorithm, KEYSTORE)
            .getKeySpec(key, KeyInfo::class.java) as KeyInfo
        if (!info.isUserAuthenticationRequired || !info.isInsideSecureHardware) {
            fail(LinkProblem.ProtectionUnavailable)
        }
        return key
    }

    private fun <T> protect(action: () -> T): T = try {
        action()
    } catch (failure: LinkFailure) {
        throw failure
    } catch (_: UserNotAuthenticatedException) {
        fail(LinkProblem.UnlockRequired)
    } catch (_: IOException) {
        fail(LinkProblem.Storage)
    } catch (_: Exception) {
        fail(if (data.baseFile.durableCopy() != null) LinkProblem.Unreadable else LinkProblem.ProtectionUnavailable)
    }

    override fun prepare() = protect {
        // A credential challenge should happen before showing a redeemable QR.
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key())
        cipher.doFinal()
        Unit
    }

    override fun read(): Credential? = protect {
        val stored = data.baseFile.durableCopy() ?: return@protect null
        if (!stored.isFile || stored.length() !in 29..4096) fail(LinkProblem.Unreadable)
        decode(data.readFully(), key(), aad)
    }

    override fun write(credential: Credential) = protect {
        val sealed = encode(credential, key(), aad)
        val output = data.startWrite()
        try {
            output.write(sealed)
            data.finishWrite(output)
        } catch (failure: Exception) {
            data.failWrite(output)
            throw failure
        }
        if (!data.readFully().contentEquals(sealed)) fail(LinkProblem.Storage)
    }

    override fun clear() = protect {
        data.delete()
        keyStore().deleteEntry(alias)
        if (data.baseFile.durableCopy() != null) fail(LinkProblem.Storage)
    }
}

internal fun encode(credential: Credential, key: SecretKey, binding: ByteArray): ByteArray {
    val cipher = Cipher.getInstance("AES/GCM/NoPadding")
    cipher.init(Cipher.ENCRYPT_MODE, key)
    cipher.updateAAD(binding)
    val plain = JSONObject().put("device", credential.panel.deviceId.toString())
        .put("expires", credential.panel.expiresAt.toString())
        .put("access", credential.bearer).toString().toByteArray()
    try {
        require(cipher.iv.size == 12)
        return cipher.iv + cipher.doFinal(plain)
    } finally {
        plain.fill(0)
    }
}

internal fun decode(sealed: ByteArray, key: SecretKey, binding: ByteArray): Credential {
    val cipher = Cipher.getInstance("AES/GCM/NoPadding")
    cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, sealed, 0, 12))
    cipher.updateAAD(binding)
    val plain = cipher.doFinal(sealed, 12, sealed.size - 12)
    try {
        val json = JSONObject(plain.toString(Charsets.UTF_8))
        return Credential(LinkedPanel(UUID.fromString(json.getString("device")),
            Instant.parse(json.getString("expires"))), json.getString("access"))
    } finally {
        plain.fill(0)
    }
}
