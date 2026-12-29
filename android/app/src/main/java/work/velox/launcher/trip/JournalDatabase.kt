package work.velox.launcher.trip

import android.content.Context
import org.json.JSONObject
import work.velox.launcher.sync.PortableSettings
import work.velox.launcher.sync.RemoteRecord
import work.velox.launcher.sync.uuid
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import androidx.room.*
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

// Keep identifiers opaque. Neither positions nor timings belong in cleartext indexes.
@Entity(tableName = "journal", primaryKeys = ["owner", "slot"])
internal class Record(val owner: String, val slot: String, val value: ByteArray)

@Dao
internal interface Records {
    @Query("SELECT * FROM journal WHERE owner = :owner")
    suspend fun list(owner: String): List<Record>

    @Query("DELETE FROM journal WHERE owner = :owner")
    suspend fun erase(owner: String)

    @Upsert suspend fun put(records: List<Record>)

    @Query("DELETE FROM journal WHERE owner = :owner AND slot IN (:slots)")
    suspend fun delete(owner: String, slots: List<String>)
}

@Database(entities = [Record::class], version = 1)
internal abstract class JournalDatabase : RoomDatabase() {
    abstract fun records(): Records

    companion object {
        @Volatile private var instance: JournalDatabase? = null
        fun open(context: Context): JournalDatabase = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(context.applicationContext, JournalDatabase::class.java,
                "journeys.db").build().also { instance = it }
        }
    }
}

private fun journalKey(owner: String, create: Boolean): SecretKey {
    val alias = "velox.journal.v1.$owner"
    val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
    val existing = store.getKey(alias, null) as? SecretKey
    if (existing != null) return existing
    check(create)
    val spec = KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
        .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
        .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
        .setKeySize(256)
        .build()
    return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        .apply { init(spec) }.generateKey()
}

internal class JournalCipher(private val key: SecretKey, private val owner: String) {
    private fun aad(slot: String) = "journal|v1|$owner|$slot".toByteArray()
    fun seal(slot: String, text: String): Record {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key)
        cipher.updateAAD(aad(slot))
        check(cipher.iv.size == 12)
        return Record(owner, slot, cipher.iv + cipher.doFinal(text.toByteArray()))
    }

    fun read(record: Record): String {
        check(record.owner == owner && record.value.size >= 28)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, record.value, 0, 12))
        cipher.updateAAD(aad(record.slot))
        return cipher.doFinal(record.value, 12, record.value.size - 12).toString(Charsets.UTF_8)
    }
}

internal interface JournalStore {
    suspend fun load(): Journal
    suspend fun write(journal: Journal)
}

internal fun readJournal(stored: Map<String, String>): Journal {
    fun records(prefix: String) = stored.filterKeys { it.startsWith(prefix) }.map { (slot, text) ->
        RemoteRecord(slot.removePrefix(prefix), 0, JSONObject(text))
    }
    val tracks = records("track/").map { row ->
        val trip = row.value!!.remove("tripId")?.let { uuid(it as String).toString() }
        TrackPart(trip, PortableSettings.restoreTracks(emptyList(), listOf(row)).single())
    }
    val entries = stored.filterKeys { it.startsWith("entry/") }.values.map(Summary::decode)
    val save = stored["save"] != "off"
    return Journal(save, stored["open"]?.takeIf { save }?.let(Summary::decode),
        entries.sortedByDescending { it.startedAt }, stored["spot"]?.let(Spot::decode),
        places = PortableSettings.restorePlaces(emptyList(), records("place/")).sortedByDescending { it.point.at },
        routes = stored.filterKeys { it.startsWith("route/") }.map { (slot, text) ->
            FavoriteRoute.decode(slot.removePrefix("route/"), text)
        }.sortedBy { it.name.lowercase() },
        tracks = tracks.sortedByDescending { it.chunk.points.first().at })
}

internal fun Journal.slots(): Map<String, String> {
    check(!guest)
    return buildMap {
        put("save", if (save) "on" else "off")
        if (save) interrupted?.let { put("open", it.encode()) }
        parking?.let { put("spot", it.encode()) }
        for (route in routes) put("route/" + route.id, route.encode())
        for (entry in history) put("entry/" + entry.id, entry.encode())
        for (place in PortableSettings.places(places)) put("place/" + place.id, place.value!!.toString())
        for (part in tracks) put("track/" + part.chunk.id, part.encoded)
    }
}

// Called on one serial IO path. Commit a completed drive and clear its recovery copy atomically.
internal class RoomJournal(context: Context, private val owner: String) : JournalStore {
    private val database by lazy { JournalDatabase.open(context) }
    private lateinit var cipher: JournalCipher
    private var stored = emptyMap<String, String>()

    override suspend fun load(): Journal {
        val rows = database.records().list(owner)
        cipher = JournalCipher(journalKey(owner, rows.isEmpty()), owner)
        stored = rows.associate { it.slot to cipher.read(it) }
        return readJournal(stored)
    }

    override suspend fun write(journal: Journal) {
        val next = journal.slots()
        val removed = stored.keys - next.keys
        val changed = next.filter { (slot, text) -> stored[slot] != text }.map { (slot, text) -> cipher.seal(slot, text) }
        database.withTransaction {
            val dao = database.records()
            for (slots in removed.chunked(500)) dao.delete(owner, slots)
            if (changed.isNotEmpty()) dao.put(changed)
        }
        stored = next
    }
}
