package work.velox.launcher.profile

import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.UUID
import org.json.JSONArray
import org.json.JSONObject

// Android uses a non-exportable Keystore HMAC key. A copy of the roster alone
// cannot validate a guess. Slow repeated attempts before accepting another PIN.
internal fun interface PinSigner { fun sign(challenge: ByteArray): ByteArray }

private fun String.validId() = this == "local" || runCatching {
    UUID.fromString(this).toString() == this
}.getOrDefault(false)

private fun String.validName() = this == trim() && length in 1..32 &&
    !equals("Guest", true) && none { it.isISOControl() || it in '\u202a'..'\u202e' || it in '\u2066'..'\u2069' }

private val digits = Regex("[0-9]{6,10}")
private fun proof(id: String, salt: String, pin: String, signer: PinSigner): String {
    val bytes = "velox.driver.v1|$id|$salt|$pin".toByteArray()
    return try {
        Base64.getEncoder().encodeToString(signer.sign(bytes))
    } finally { bytes.fill(0) }
}

internal data class Driver(
    val id: String, val name: String, private val salt: String = "", private val verifier: String = "",
    val failed: Int = 0, val lockedUntil: Long = 0
) {
    init {
        require(id.validId() && name.validName() && failed in 0..100 && lockedUntil >= 0)
        require(if (verifier.isEmpty()) salt.isEmpty() && failed == 0 && lockedUntil == 0L
            else Base64.getDecoder().decode(salt).size == 16 && Base64.getDecoder().decode(verifier).size == 32)
    }

    val protected get() = verifier.isNotEmpty()

    fun withPin(pin: String, signer: PinSigner): Driver {
        if (pin.isEmpty()) return Driver(id, name)
        require(digits.matches(pin))
        val nonce = Base64.getEncoder().encodeToString(ByteArray(16).also { SecureRandom().nextBytes(it) })
        return Driver(id, name, nonce, proof(id, nonce, pin, signer))
    }

    fun matches(pin: String, signer: PinSigner) = if (!protected) pin.isEmpty() else
        digits.matches(pin) && MessageDigest.isEqual(verifier.toByteArray(), proof(id, salt, pin, signer).toByteArray())

    fun write(): JSONObject = JSONObject().put("id", id).put("name", name)
        .put("salt", salt).put("check", verifier).put("failed", failed).put("until", lockedUntil)

    override fun toString() = "Driver(redacted)"
}

internal class Attempt(val next: Drivers, val accepted: Boolean, val waitSeconds: Long = 0)

internal data class Drivers(
    val items: List<Driver>, val guest: Boolean = false, val erasing: String? = null
) {
    init {
        require(items.map { it.id }.distinct().size == items.size)
        require(items.map { it.name.lowercase() }.distinct().size == items.size)
        require(erasing == null || erasing.validId() && items.none { it.id == erasing })
    }

    fun onStart() = items.singleOrNull()?.takeIf { !it.protected && !guest && erasing == null }

    fun add(name: String, pin: String, signer: PinSigner): Drivers {
        require(erasing == null && items.none { it.name.equals(name, true) })
        val added = Driver(UUID.randomUUID().toString(), name).withPin(pin, signer)
        return copy(items = items + added)
    }

    private fun driver(id: String) = requireNotNull(items.singleOrNull { it.id == id })
    private fun update(next: Driver) = copy(items = items.map { if (it.id == next.id) next else it })
    fun protect(id: String, pin: String, signer: PinSigner) = update(driver(id).withPin(pin, signer))

    fun check(id: String, pin: String, now: Long, signer: PinSigner): Attempt {
        require(erasing == null && now >= 0)
        val active = driver(id)
        if (active.lockedUntil > now)
            return Attempt(this, false, (active.lockedUntil - now + 999) / 1000)
        if (active.matches(pin, signer)) {
            val clean = active.copy(failed = 0, lockedUntil = 0)
            return Attempt(update(clean), true)
        }
        if (!active.protected) return Attempt(this, false)
        val failed = (active.failed + 1).coerceAtMost(100)
        val seconds = if (failed < 5) 0L else (30L shl (failed - 5).coerceAtMost(7)).coerceAtMost(3600)
        return Attempt(update(active.copy(failed = failed, lockedUntil = now + 1000 * seconds)), false, seconds)
    }

    // The roster retains only a deletion marker if cleanup is interrupted.
    fun removing(id: String): Drivers {
        require(erasing == null)
        return Drivers(items - driver(id), guest = true, erasing = id)
    }

    fun cleaned() = copy(erasing = null)
    fun json(): String = JSONObject().put("schema", 1).put("guest", guest)
        .put("drivers", JSONArray(items.map { it.write() })).put("erasing", erasing).toString()

    companion object {
        fun fresh() = Drivers(listOf(Driver("local", "Driver")))
        fun read(json: String): Drivers {
            val doc = JSONObject(json)
            require(doc.getInt("schema") == 1)
            val rows = doc.getJSONArray("drivers")
            val items = List(rows.length()) { index ->
                val item = rows.getJSONObject(index)
                Driver(item.getString("id"), item.getString("name"), item.getString("salt"),
                    item.getString("check"), item.getInt("failed"), item.getLong("until"))
            }
            return Drivers(items, doc.getBoolean("guest"), if (doc.has("erasing")) doc.getString("erasing") else null)
        }
    }
}
