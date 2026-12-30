package work.velox.launcher.updates

import java.security.KeyFactory
import java.security.Signature
import java.security.SignatureException
import java.security.interfaces.RSAPublicKey
import java.security.spec.X509EncodedKeySpec
import java.util.Base64

internal const val MAX_APK_BYTES = 256L * 1024 * 1024
internal const val PREVIEW_PACKAGE = "work.velox.launcher.preview"
internal const val PREVIEW_SIGNER_SHA256 = "d9ec2228eb1c6c37f7958f333bd937321cb42c04842571f2d2ccf9f9f69e8092"
internal const val PREVIEW_REPOSITORY = "iWasifAli/VELOX"
private val sha256 = Regex("[a-f0-9]{64}")
private val version = Regex("""(0|[1-9][0-9]{0,3})\.(0|[1-9][0-9]{0,2})\.(0|[1-9][0-9]{0,2})""")
private val previewVersion = Regex("""([0-9.]+)-(alpha|beta|rc)\.([1-9][0-9]?)""")
private val jsonField = Regex("""\s*"([A-Za-z0-9]+)"\s*:\s*("[A-Za-z0-9._:/-]+"|0|[1-9][0-9]*)\s*""")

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

internal enum class PreviewAbi(val abi: String, val apkFileName: String) {
    Arm64("arm64-v8a", "velox-preview.apk"),
    X86_64("x86_64", "velox-preview-x86_64.apk")
}

internal interface ReleaseFeed {
    suspend fun check(assets: Assets): UpdateStatus
    fun matches(offer: UpdateOffer, apk: AppIdentity?): Boolean
}

internal fun ByteArray.hex() = joinToString("") { "%02x".format(it) }

internal fun publicKey(base64Pem: String): RSAPublicKey {
    val decoder = Base64.getDecoder()
    val lines = decoder.decode(base64Pem).toString(Charsets.US_ASCII).trim().lines()
    require(lines.first() == "-----BEGIN PUBLIC KEY-----" && lines.last() == "-----END PUBLIC KEY-----")
    val der = decoder.decode(lines.drop(1).dropLast(1).joinToString(""))
    return (KeyFactory.getInstance("RSA").generatePublic(X509EncodedKeySpec(der)) as RSAPublicKey)
        .also { require(it.modulus.bitLength() in 2048..8192) }
}

internal fun stableVersionCode(name: String): Long {
    val (major, minor, patch) = requireNotNull(version.matchEntire(name)).destructured
    val code = major.toLong() * 1_000_000 + minor.toLong() * 1_000 + patch.toLong()
    require(code in 1..2_100_000_000L)
    return code
}

internal fun previewVersionCode(name: String): Long {
    val (base, stage, number) = requireNotNull(previewVersion.matchEntire(name)).destructured
    val baseCode = stableVersionCode(base)
    val stageIndex = when (stage) {
        "alpha" -> 0L
        "beta" -> 1L
        "rc" -> 2L
        else -> throw IllegalArgumentException()
    }
    val code = (baseCode - 1000L) * 300L + stageIndex * 100L + number.toLong()
    require(code in 1..2_100_000_000L)
    return code
}

internal fun parsePreviewTag(raw: ByteArray): Pair<String, Long> {
    require(raw.isNotEmpty() && raw.size <= MAX_PREVIEW_TAG_BYTES && raw.all { it.toInt() in 0x20..0x7E })
    val tag = raw.toString(Charsets.US_ASCII)
    require(tag.startsWith('v'))
    return tag to previewVersionCode(tag.substring(1))
}

internal fun detectPreviewAbi(nativeLibraryDir: String?, supportedAbis: Array<String>): PreviewAbi? {
    when (nativeLibraryDir?.trimEnd('/', '\\')?.substringAfterLast('/')?.substringAfterLast('\\')) {
        "arm64", "arm64-v8a" -> return PreviewAbi.Arm64
        "x86_64" -> return PreviewAbi.X86_64
    }
    return supportedAbis.firstNotNullOfOrNull { abi ->
        when (abi) {
            "arm64-v8a" -> PreviewAbi.Arm64
            "x86_64" -> PreviewAbi.X86_64
            else -> null
        }
    }
}

private fun verifySignature(key: RSAPublicKey, raw: ByteArray, signature: ByteArray): Boolean {
    val verifier = Signature.getInstance("SHA256withRSA")
    verifier.initVerify(key)
    verifier.update(raw)
    return try {
        verifier.verify(signature)
    } catch (_: SignatureException) {
        false
    }
}

private fun parseFlatJson(raw: ByteArray, expectedFields: Int): Map<String, String> {
    // Schema 1 uses only unescaped ASCII strings and unsigned integers (tools/release/release.py).
    val json = raw.toString(Charsets.US_ASCII).trim(' ', '\r', '\n', '\t')
    require(json.startsWith('{') && json.endsWith('}'))
    val fields = mutableMapOf<String, String>()
    for (member in json.drop(1).dropLast(1).split(',')) {
        val (name, value) = requireNotNull(jsonField.matchEntire(member)).destructured
        require(fields.put(name, value) == null)
    }
    require(fields.size == expectedFields)
    return fields
}

private fun Map<String, String>.jsonText(name: String): String {
    val value = requireNotNull(this[name])
    require(value.startsWith('"'))
    return value.drop(1).dropLast(1)
}

private fun Map<String, String>.jsonNumber(name: String) = requireNotNull(this[name]).toLong()

internal class StableFeed(
    repository: String,
    private val key: RSAPublicKey,
    private val signer: String,
    private val installed: AppIdentity,
    private val deviceSdk: Int,
    private val arm64: Boolean
) : ReleaseFeed {
    private val releases = "https://github.com/$repository/releases"
    private val notice = "$releases/latest/download/update.json"

    init {
        require(repository.matches(Regex("[A-Za-z0-9-]+/[A-Za-z0-9_.-]+")))
        require(repository.substringAfter('/') !in setOf(".", ".."))
        require(signer.matches(sha256) && installed.signerSha256 == signer)
    }

    override suspend fun check(assets: Assets): UpdateStatus {
        // Latest can change between the two requests. Retry one complete pair.
        repeat(2) {
            val raw = assets.bytes(notice, 16 * 1024)
            val signature = assets.bytes("$notice.sig", 1024)
            if (verifySignature(key, raw, signature)) return parse(raw)
        }
        return UpdateStatus.Rejected
    }

    private fun parse(raw: ByteArray): UpdateStatus {
        val fields = parseFlatJson(raw, 12)
        fun text(name: String) = fields.jsonText(name)
        fun number(name: String) = fields.jsonNumber(name)
        require(number("schemaVersion") == 1L && text("channel") == "stable" && number("rolloutPercent") == 100L)
        require(text("packageName") == installed.packageName && text("signerSha256") == signer)
        val name = text("versionName")
        val code = stableVersionCode(name)
        require(code == number("versionCode"))
        require(text("apkUrl") == "$releases/download/v$name/velox.apk")
        require(text("releaseNotesUrl") == "$releases/tag/v$name")
        require(number("apkSizeBytes") in 1..MAX_APK_BYTES && text("apkSha256").matches(sha256))
        val sdk = number("minSdk")
        require(sdk in 1..Int.MAX_VALUE.toLong())
        if (!arm64 || sdk > deviceSdk) return UpdateStatus.Incompatible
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

    override fun matches(offer: UpdateOffer, apk: AppIdentity?) = apk == AppIdentity(
        installed.packageName, offer.versionName, offer.versionCode, signer, offer.minSdk
    )
}

internal class PreviewFeed(
    private val key: RSAPublicKey,
    private val installed: AppIdentity,
    private val deviceSdk: Int,
    private val abi: PreviewAbi?,
    private val discovery: Assets = PreviewDiscovery
) : ReleaseFeed {
    private val releases = "https://github.com/$PREVIEW_REPOSITORY/releases"

    init {
        require(installed.packageName == PREVIEW_PACKAGE)
        require(installed.signerSha256 == PREVIEW_SIGNER_SHA256)
        require(key.modulus.bitLength() in 2048..8192)
    }

    override suspend fun check(assets: Assets): UpdateStatus {
        val (tag, tagCode) = parsePreviewTag(discovery.bytes(PREVIEW_DISCOVERY_URL, MAX_PREVIEW_TAG_BYTES))
        require(tagCode >= installed.versionCode)
        val notice = "$releases/download/$tag/preview.json"
        val raw = assets.bytes(notice, 16 * 1024)
        val signature = assets.bytes("$notice.sig", 1024)
        if (!verifySignature(key, raw, signature)) return UpdateStatus.Rejected
        return parse(raw, tag, tagCode)
    }

    private fun parse(raw: ByteArray, tag: String, tagCode: Long): UpdateStatus {
        val fields = parseFlatJson(raw, 14)
        fun text(name: String) = fields.jsonText(name)
        fun number(name: String) = fields.jsonNumber(name)
        require(number("schemaVersion") == 1L && text("channel") == "preview" && number("rolloutPercent") == 100L)
        require(text("packageName") == PREVIEW_PACKAGE && text("signerSha256") == PREVIEW_SIGNER_SHA256)
        val name = text("versionName")
        require("v$name" == tag)
        val code = previewVersionCode(name)
        require(code == tagCode && code == number("versionCode"))
        require(text("apkUrl") == "$releases/download/$tag/${PreviewAbi.Arm64.apkFileName}")
        val notesUrl = "$releases/tag/$tag"
        require(text("releaseNotesUrl") == notesUrl)
        val apkSize = number("apkSizeBytes")
        val apkDigest = text("apkSha256")
        val emulatorSize = number("emulatorSizeBytes")
        val emulatorDigest = text("emulatorSha256")
        require(apkSize in 1..MAX_APK_BYTES && apkDigest.matches(sha256))
        require(emulatorSize in 1..MAX_APK_BYTES && emulatorDigest.matches(sha256))
        val sdk = number("minSdk")
        require(sdk == 29L)
        if (abi == null || sdk > deviceSdk) return UpdateStatus.Incompatible
        require(code >= installed.versionCode)
        if (code == installed.versionCode) {
            require(name == installed.versionName)
            return UpdateStatus.UpToDate
        }
        val (size, digest) = when (abi) {
            PreviewAbi.Arm64 -> apkSize to apkDigest
            PreviewAbi.X86_64 -> emulatorSize to emulatorDigest
        }
        val url = "$releases/download/$tag/${abi.apkFileName}"
        return UpdateStatus.Available(UpdateOffer(name, code, size, notesUrl, url, digest, sdk.toInt()))
    }

    override fun matches(offer: UpdateOffer, apk: AppIdentity?) = apk == AppIdentity(
        PREVIEW_PACKAGE, offer.versionName, offer.versionCode, PREVIEW_SIGNER_SHA256, offer.minSdk
    )
}
