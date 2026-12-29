package work.velox.launcher.updates

import java.security.KeyFactory
import java.security.Signature
import java.security.SignatureException
import java.security.interfaces.RSAPublicKey
import java.security.spec.X509EncodedKeySpec
import java.util.Base64

internal const val MAX_APK_BYTES = 256L * 1024 * 1024
private val sha256 = Regex("[a-f0-9]{64}")
private val version = Regex("""(0|[1-9][0-9]{0,3})\.(0|[1-9][0-9]{0,2})\.(0|[1-9][0-9]{0,2})""")

@ConsistentCopyVisibility
data class UpdateOffer internal constructor(
    val versionName: String,
    val versionCode: Long,
    val apkSizeBytes: Long,
    val releaseNotesUrl: String,
    internal val apkUrl: String,
    internal val apkSha256: String,
    internal val minSdk: Int
)

internal data class AppIdentity(
    val packageName: String,
    val versionName: String,
    val versionCode: Long,
    val signerSha256: String,
    val minSdk: Int
)

internal fun ByteArray.hex() = joinToString("") { "%02x".format(it) }

internal fun publicKey(base64Pem: String): RSAPublicKey {
    val decoder = Base64.getDecoder()
    val lines = decoder.decode(base64Pem).toString(Charsets.US_ASCII).trim().lines()
    require(lines.first() == "-----BEGIN PUBLIC KEY-----" && lines.last() == "-----END PUBLIC KEY-----")
    val der = decoder.decode(lines.drop(1).dropLast(1).joinToString(""))
    return (KeyFactory.getInstance("RSA").generatePublic(X509EncodedKeySpec(der)) as RSAPublicKey)
        .also { require(it.modulus.bitLength() in 2048..8192) }
}

internal class StableFeed(
    repository: String,
    private val key: RSAPublicKey,
    private val signer: String,
    private val installed: AppIdentity,
    private val deviceSdk: Int,
    private val arm64: Boolean
) {
    private val releases = "https://github.com/$repository/releases"
    private val notice = "$releases/latest/download/update.json"

    init {
        require(repository.matches(Regex("[A-Za-z0-9-]+/[A-Za-z0-9_.-]+")))
        require(repository.substringAfter('/') !in setOf(".", ".."))
        require(signer.matches(sha256) && installed.signerSha256 == signer)
    }

    fun check(assets: Assets): UpdateStatus {
        // Latest can change between the two requests. Retry one complete pair.
        repeat(2) {
            val raw = assets.bytes(notice, 16 * 1024)
            val signature = assets.bytes("$notice.sig", 1024)
            val verifier = Signature.getInstance("SHA256withRSA")
            verifier.initVerify(key)
            verifier.update(raw)
            val valid = try {
                verifier.verify(signature)
            } catch (_: SignatureException) {
                false
            }
            if (valid) return parse(raw)
        }
        return UpdateStatus.Rejected
    }

    private fun parse(raw: ByteArray): UpdateStatus {
        // Schema 1 uses only unescaped ASCII strings and unsigned integers (tools/release/release.py).
        val json = raw.toString(Charsets.US_ASCII).trim(' ', '\r', '\n', '\t')
        require(json.startsWith('{') && json.endsWith('}'))
        val field = Regex("""\s*"([A-Za-z0-9]+)"\s*:\s*("[A-Za-z0-9._:/-]+"|0|[1-9][0-9]*)\s*""")
        val fields = mutableMapOf<String, String>()
        for (member in json.drop(1).dropLast(1).split(',')) {
            val (name, value) = requireNotNull(field.matchEntire(member)).destructured
            require(fields.put(name, value) == null)
        }
        require(fields.size == 12)
        fun text(name: String): String {
            val value = requireNotNull(fields[name])
            require(value.startsWith('"'))
            return value.drop(1).dropLast(1)
        }
        fun number(name: String) = requireNotNull(fields[name]).toLong()
        require(number("schemaVersion") == 1L && text("channel") == "stable" && number("rolloutPercent") == 100L)
        require(text("packageName") == installed.packageName && text("signerSha256") == signer)
        val name = text("versionName")
        val (major, minor, patch) = requireNotNull(version.matchEntire(name)).destructured
        val code = major.toLong() * 1_000_000 + minor.toLong() * 1_000 + patch.toLong()
        require(code in 1..2_100_000_000L && code == number("versionCode"))
        require(text("apkUrl") == "$releases/download/v$name/velox.apk")
        require(text("releaseNotesUrl") == "$releases/tag/v$name")
        require(number("apkSizeBytes") in 1..MAX_APK_BYTES && text("apkSha256").matches(sha256))
        val sdk = number("minSdk")
        require(sdk in 1..Int.MAX_VALUE.toLong())
        if (!arm64 || sdk > deviceSdk || sdk > 28) return UpdateStatus.Incompatible
        require(code >= installed.versionCode)
        if (code == installed.versionCode) {
            require(name == installed.versionName)
            return UpdateStatus.UpToDate
        }
        return UpdateStatus.Available(UpdateOffer(
            name, code, number("apkSizeBytes"), text("releaseNotesUrl"), text("apkUrl"),
            text("apkSha256"), sdk.toInt()
        ))
    }

    fun matches(offer: UpdateOffer, apk: AppIdentity?) = apk == AppIdentity(
        installed.packageName, offer.versionName, offer.versionCode, signer, offer.minSdk
    )
}
