package work.velox.launcher.profile

import android.app.Application
import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.preferencesDataStoreFile
import java.security.KeyStore
import javax.crypto.KeyGenerator
import javax.crypto.Mac
import javax.crypto.SecretKey
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import work.velox.launcher.audio.SoundTuning
import work.velox.launcher.link.PanelLink
import work.velox.launcher.media.Music
import work.velox.launcher.trip.JournalDatabase

internal class GuestPreferences : DataStore<Preferences> {
    private val lock = Mutex()
    override val data = MutableStateFlow(emptyPreferences())
    override suspend fun updateData(transform: suspend (Preferences) -> Preferences) = lock.withLock {
        transform(data.value).also { data.value = it }
    }
}

private val stores = mutableMapOf<String, DataStore<Preferences>>()
internal fun Context.driverPreferences(owner: String?): DataStore<Preferences> {
    if (owner == null) return GuestPreferences()
    val app = applicationContext
    return synchronized(stores) {
        stores.getOrPut(owner) {
            val file = if (owner == "local") "cockpit" else "cockpit-$owner"
            PreferenceDataStoreFactory.create { app.preferencesDataStoreFile(file) }
        }
    }
}

// All calls run on one serialized IO path. A corrupt roster must never open the original driver.
internal class DriverStore(private val app: Application) : PinSigner {
    private val file = AtomicFile(app.noBackupFilesDir.resolve("drivers-v1"))
    fun load(): Drivers {
        if (!file.baseFile.exists() && !file.baseFile.resolveSibling("drivers-v1.bak").exists()) return Drivers.fresh()
        return Drivers.read(file.readFully().toString(Charsets.UTF_8))
    }
    fun write(next: Drivers): Drivers {
        val bytes = next.json().toByteArray()
        val stream = file.startWrite()
        try {
            stream.write(bytes)
            file.finishWrite(stream)
        } catch (e: Exception) {
            file.failWrite(stream)
            throw e
        }
        check(file.readFully().contentEquals(bytes))
        return next
    }

    override fun sign(challenge: ByteArray): ByteArray {
        val alias = "velox.driver.pin.v1"
        val vault = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val algorithm = KeyProperties.KEY_ALGORITHM_HMAC_SHA256
        val key = vault.getKey(alias, null) as? SecretKey ?: KeyGenerator.getInstance(algorithm, "AndroidKeyStore").run {
            load().requireNewPinKeySafe()
            check(!vault.containsAlias(alias))
            init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_SIGN).setKeySize(256).build())
            generateKey()
        }
        return Mac.getInstance(algorithm).run { init(key); doFinal(challenge) }
    }

    suspend fun cleanup(roster: Drivers): Drivers {
        val owner = roster.erasing ?: return roster
        app.driverPreferences(owner).edit { it.clear() }
        JournalDatabase.open(app).records().erase(owner)
        KeyStore.getInstance("AndroidKeyStore").apply {
            load(null)
            deleteEntry("velox.journal.v1.$owner")
        }
        work.velox.launcher.calls.PhoneBookStore(app, owner).erase()
        PanelLink.clearProfile(app, owner)
        check(work.velox.launcher.voice.OpenAiVoice.clearProfile(app, owner))
        check(work.velox.launcher.sync.BackupClient.clearProfile(app, owner))
        check(Music.erase(app, owner))
        check(SoundTuning.erase(app, owner))
        check(work.velox.launcher.diagnostics.DiagnosticStorage.erase(app, owner))
        return write(roster.cleaned())
    }
}
