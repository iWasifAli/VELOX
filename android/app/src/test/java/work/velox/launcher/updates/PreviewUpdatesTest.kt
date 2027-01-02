package work.velox.launcher.updates

import java.io.File
import java.io.IOException
import java.net.URI
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.Signature
import java.security.interfaces.RSAPublicKey
import java.util.Base64
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PreviewUpdatesTest {
    @get:Rule val temp = TemporaryFolder()

    private val current = AppIdentity(PREVIEW_PACKAGE, "0.1.0-alpha.1", 1, PREVIEW_SIGNER_SHA256, 29)
    private val next = current.copy(versionName = "0.1.0-alpha.2", versionCode = 2)
    private val arm64Bytes = ByteArray(140_003) { (it * 3 + 1).toByte() }
    private val x86Bytes = ByteArray(150_007) { (it * 7 + 5).toByte() }
    private val arm64Hash = sha256(arm64Bytes)
    private val x86Hash = sha256(x86Bytes)
    private val releases = "https://github.com/$PREVIEW_REPOSITORY/releases"
    private val tag = "v0.1.0-alpha.2"
    private val noticeUrl = "$releases/download/$tag/preview.json"
    private val sigUrl = "$noticeUrl.sig"
    private val arm64Url = "$releases/download/$tag/velox-preview.apk"
    private val x86Url = "$releases/download/$tag/velox-preview-x86_64.apk"

    private fun manifestJson(
        versionName: String = "0.1.0-alpha.2",
        versionCode: Long = 2,
        apkHash: String = arm64Hash,
        apkSize: Int = arm64Bytes.size,
        emuHash: String = x86Hash,
        emuSize: Int = x86Bytes.size,
        tagName: String = "v$versionName"
    ) = """
        {
          "apkSha256": "$apkHash",
          "apkSizeBytes": $apkSize,
          "apkUrl": "$releases/download/$tagName/velox-preview.apk",
          "channel": "preview",
          "emulatorSha256": "$emuHash",
          "emulatorSizeBytes": $emuSize,
          "minSdk": 29,
          "packageName": "$PREVIEW_PACKAGE",
          "releaseNotesUrl": "$releases/tag/$tagName",
          "rolloutPercent": 100,
          "schemaVersion": 1,
          "signerSha256": "$PREVIEW_SIGNER_SHA256",
          "versionCode": $versionCode,
          "versionName": "$versionName"
        }
    """.trimIndent() + "\n"

    private var discoveryBytes = tag.toByteArray(Charsets.US_ASCII)
    private var noticeBytes = manifestJson().toByteArray(Charsets.US_ASCII)
    private var signatureBytes = sign(noticeBytes, previewKeys)
    private var arm64Payload = arm64Bytes
    private var x86Payload = x86Bytes
    private var inspected: AppIdentity? = next
    private val discoveryCalls = mutableListOf<String>()
    private val assetCalls = mutableListOf<String>()

    private val discoveryServer = Assets { url, consume ->
        discoveryCalls.add(url)
        assertEquals(PREVIEW_DISCOVERY_URL, url)
        discoveryBytes.inputStream().use(consume)
    }

    private val assetServer = Assets { url, consume ->
        assetCalls.add(url)
        when (url) {
            noticeUrl -> noticeBytes
            sigUrl -> signatureBytes
            arm64Url -> arm64Payload
            x86Url -> x86Payload
            else -> error("Unexpected asset URL: $url")
        }.inputStream().use(consume)
    }

    private fun client(
        installed: AppIdentity = current,
        abi: UpdateApk? = UpdateApk.Primary,
        sdk: Int = 29,
        key: RSAPublicKey = previewKeys.public as RSAPublicKey,
        discovery: Assets = discoveryServer,
        assets: Assets = assetServer,
        folder: File = temp.root
    ) = PanelUpdates(
        feed = { PreviewFeed(key, installed, sdk, abi, discovery) },
        directory = { folder },
        inspect = { inspected },
        assets = assets
    )

    private fun publish(json: String, keys: KeyPair = previewKeys) {
        noticeBytes = json.toByteArray(Charsets.US_ASCII)
        signatureBytes = sign(noticeBytes, keys)
    }

    @Test fun verifiesValidArm64PreviewAndStreamsIntoPrivateStorage() = runBlocking {
        val updates = client(abi = UpdateApk.Primary)
        val offer = (updates.check() as UpdateStatus.Available).offer
        assertEquals("0.1.0-alpha.2", offer.versionName)
        assertEquals(2L, offer.versionCode)
        assertEquals(arm64Bytes.size.toLong(), offer.apkSizeBytes)
        assertEquals(arm64Url, offer.apkUrl)
        assertEquals(arm64Hash, offer.apkSha256)
        assertEquals(29, offer.minSdk)
        assertEquals("$releases/tag/$tag", offer.releaseNotesUrl)

        val result = updates.download(offer)
        assertEquals(UpdateStatus.Downloaded(offer), result)
        assertEquals(listOf(PREVIEW_DISCOVERY_URL, PREVIEW_DISCOVERY_URL), discoveryCalls)
        assertEquals(listOf(noticeUrl, sigUrl, noticeUrl, sigUrl, arm64Url), assetCalls)
        assertArrayEquals(arm64Bytes, temp.root.resolve("velox.apk").readBytes())
        assertEquals(UpdateStatus.Downloaded(offer), updates.check())
        assertEquals(UpdateStatus.Available(offer), updates.latest())
        assertFalse(x86Url in assetCalls)
    }

    @Test fun derivesEmulatorUrlAndUsesEmulatorDigestAndSizeForX86_64() = runBlocking {
        val updates = client(abi = UpdateApk.Emulator)
        val offer = (updates.check() as UpdateStatus.Available).offer
        assertEquals("0.1.0-alpha.2", offer.versionName)
        assertEquals(2L, offer.versionCode)
        assertEquals(x86Bytes.size.toLong(), offer.apkSizeBytes)
        assertEquals(x86Url, offer.apkUrl)
        assertEquals(x86Hash, offer.apkSha256)

        assertEquals(UpdateStatus.Downloaded(offer), updates.download(offer))
        assertEquals(listOf(noticeUrl, sigUrl, noticeUrl, sigUrl, x86Url), assetCalls)
        assertArrayEquals(x86Bytes, temp.root.resolve("velox.apk").readBytes())
        assertFalse(arm64Url in assetCalls)
    }

    @Test fun validatesPreviewTagFormatAndVersionCodeAlgorithm() {
        assertEquals("v0.1.0-alpha.1" to 1L, parsePreviewTag("v0.1.0-alpha.1".toByteArray()))
        assertEquals("v0.1.0-alpha.2" to 2L, parsePreviewTag("v0.1.0-alpha.2".toByteArray()))
        assertEquals("v0.1.0-beta.1" to 101L, parsePreviewTag("v0.1.0-beta.1".toByteArray()))
        assertEquals("v0.1.0-rc.99" to 299L, parsePreviewTag("v0.1.0-rc.99".toByteArray()))
        assertEquals("v0.1.1-alpha.1" to 301L, parsePreviewTag("v0.1.1-alpha.1".toByteArray()))
        assertEquals("v1.0.0-alpha.1" to 299_700_001L, parsePreviewTag("v1.0.0-alpha.1".toByteArray()))
        assertEquals("v7.0.0-rc.99" to 2_099_700_299L, parsePreviewTag("v7.0.0-rc.99".toByteArray()))

        for (invalid in listOf(
            "", "v0.1.0-alpha.2\n", "v0.1.0-alpha.2\r\n", " v0.1.0-alpha.2", "v0.1.0-alpha.2 ",
            "0.1.0-alpha.2", "v0.1.0", "v0.1.0-alpha.0", "v0.1.0-alpha.01", "v0.1.0-alpha.100",
            "v0.1.0-dev.1", "v01.1.0-alpha.1", "v0.0.1-alpha.1", "v0.0.999-rc.99",
            "v7.1.0-alpha.1", "v0.1.0-alpha.2/../v1.0.0"
        )) {
            assertThrows("accepted $invalid", IllegalArgumentException::class.java) {
                parsePreviewTag(invalid.toByteArray(Charsets.US_ASCII))
            }
        }
        assertThrows(IllegalArgumentException::class.java) {
            parsePreviewTag(byteArrayOf('v'.code.toByte(), 0x80.toByte()))
        }
    }

    @Test fun rejectsChangedAndFabricatedPreviewOffersWithoutFetchingApk() = runBlocking {
        val updates = client()
        val offer = (updates.check() as UpdateStatus.Available).offer
        assertEquals(UpdateStatus.OfferChanged, updates.download(offer.copy(apkUrl = "https://example.org")))

        val tag3 = "v0.1.0-alpha.3"
        val json3 = manifestJson(versionName = "0.1.0-alpha.3", versionCode = 3).toByteArray()
        val sig3 = sign(json3, previewKeys)
        val updated = client(
            discovery = Assets { _, consume -> tag3.toByteArray().inputStream().use(consume) },
            assets = Assets { url, consume ->
                assetCalls.add(url)
                when (url) {
                    "$releases/download/$tag3/preview.json" -> json3
                    "$releases/download/$tag3/preview.json.sig" -> sig3
                    else -> error("Unexpected asset URL: $url")
                }.inputStream().use(consume)
            }
        )
        assertEquals(UpdateStatus.OfferChanged, updated.download(offer))
        assertFalse(arm64Url in assetCalls)
        assertFalse("$releases/download/$tag3/velox-preview.apk" in assetCalls)

        // Same tag, changed digest/size on server.
        publish(manifestJson(apkSize = arm64Bytes.size + 1))
        assertEquals(UpdateStatus.OfferChanged, updates.download(offer))
        assertFalse(arm64Url in assetCalls)
    }

    @Test fun rejectsTamperedDiscoveryNoticeSignatureFieldsAndPayload() = runBlocking {
        // Oversized discovery response (>100 bytes).
        discoveryBytes = ByteArray(101) { 'a'.code.toByte() }
        assertEquals(UpdateStatus.Rejected, client().check())
        assertTrue(assetCalls.isEmpty())

        // Trailing newline in discovery response.
        discoveryBytes = "$tag\n".toByteArray(Charsets.US_ASCII)
        assertEquals(UpdateStatus.Rejected, client().check())
        assertTrue(assetCalls.isEmpty())
        discoveryBytes = tag.toByteArray(Charsets.US_ASCII)

        // Tampered JSON bytes (signature no longer matches).
        noticeBytes = manifestJson().toByteArray() + ' '.code.toByte()
        assertEquals(UpdateStatus.Rejected, client().check())
        noticeBytes = manifestJson().toByteArray()

        // Tampered signature bytes and oversized responses.
        signatureBytes = signatureBytes.copyOf().also { it[0] = (it[0].toInt() xor 0xff).toByte() }
        assertEquals(UpdateStatus.Rejected, client().check())
        signatureBytes = ByteArray(1025)
        assertEquals(UpdateStatus.Rejected, client().check())
        signatureBytes = sign(noticeBytes, previewKeys)
        noticeBytes = ByteArray(16385)
        assertEquals(UpdateStatus.Rejected, client().check())
        noticeBytes = manifestJson().toByteArray()

        // Signed field violations including tag/notice identity and BOTH digests/sizes.
        val base = manifestJson()
        for ((from, to) in listOf(
            "\"0.1.0-alpha.2\"" to "\"0.1.0-alpha.3\"",
            "\"versionCode\": 2," to "\"versionCode\": 3,",
            "\"minSdk\": 29," to "\"minSdk\": 28,",
            "\"minSdk\": 29," to "\"minSdk\": 30,",
            "\"rolloutPercent\": 100," to "\"rolloutPercent\": 50,",
            "\"schemaVersion\": 1," to "\"schemaVersion\": 2,",
            "velox-preview.apk" to "velox-preview-x86_64.apk",
            "/tag/" to "/download/",
            arm64Hash to "not-hex",
            x86Hash to "A".repeat(64),
            "\"apkSizeBytes\": ${arm64Bytes.size}," to "\"apkSizeBytes\": 0,",
            "\"emulatorSizeBytes\": ${x86Bytes.size}," to "\"emulatorSizeBytes\": 0,",
            "\"emulatorSizeBytes\": ${x86Bytes.size}," to "\"emulatorSizeBytes\": 268435457,",
            "\"emulatorSizeBytes\": ${x86Bytes.size}," to "\"emulatorSizeBytes\": \"${x86Bytes.size}\",",
            "{" to "{\"schemaVersion\":1,",
            "}" to ",\"extra\":1}"
        )) {
            publish(base.replace(from, to))
            assertEquals("accepted $to on arm64", UpdateStatus.Rejected, client(abi = UpdateApk.Primary).check())
            assertEquals("accepted $to on x86_64", UpdateStatus.Rejected, client(abi = UpdateApk.Emulator).check())
        }

        // Tampered APK bytes and bad inspected APK identity.
        publish(base)
        val offer = (client().check() as UpdateStatus.Available).offer
        val staged = temp.newFile("velox.apk").apply { writeText("prior") }
        for (bad in listOf(arm64Bytes + 0, ByteArray(arm64Bytes.size))) {
            arm64Payload = bad
            assertEquals(UpdateStatus.Rejected, client().download(offer))
            assertEquals("prior", staged.readText())
        }
        arm64Payload = arm64Bytes
        for (badId in listOf(
            null, current, next.copy(signerSha256 = "c".repeat(64)),
            next.copy(packageName = "work.velox.launcher"), next.copy(minSdk = 28),
            next.copy(versionName = "0.1.0-alpha.3")
        )) {
            inspected = badId
            assertEquals(UpdateStatus.Rejected, client().download(offer))
            assertEquals("prior", staged.readText())
        }
        inspected = next
        try {
            client().download(offer) { _, _ -> throw CancellationException() }
            fail("cancellation swallowed")
        } catch (_: CancellationException) {
            assertEquals("prior", staged.readText())
        }
    }

    @Test fun rejectsDowngradeAndHandlesUpToDateAndOffline() = runBlocking {
        assertEquals(UpdateStatus.UpToDate, client(installed = next).check())
        assertEquals(
            UpdateStatus.Rejected,
            client(installed = next.copy(versionName = "0.1.0-alpha.99")).check()
        )

        // Downgrade refused without even needing GitHub fetch.
        assetCalls.clear()
        val newer = current.copy(versionName = "0.1.0-alpha.3", versionCode = 3)
        assertEquals(UpdateStatus.Rejected, client(installed = newer).check())
        assertTrue(assetCalls.isEmpty())

        // Discovery network failure is Unavailable, not Rejected.
        assertEquals(
            UpdateStatus.Unavailable,
            client(discovery = Assets { _, _ -> throw IOException() }).check()
        )
    }

    @Test fun currentPreviewReclaimsOnlyTheMatchingApk() = runBlocking {
        val updates = client(installed = next, abi = UpdateApk.Primary)
        val staged = temp.newFile("velox.apk").apply { writeBytes(x86Bytes) }
        assertEquals(UpdateStatus.UpToDate, updates.check())
        assertArrayEquals(x86Bytes, staged.readBytes())
        assertEquals(UpdateStatus.UpToDate, client(installed = next, abi = UpdateApk.Emulator).check())
        assertFalse(staged.exists())
    }

    @Test fun unsupportedAbiOrSdkRejectsPreview() = runBlocking {
        assertEquals(UpdateStatus.Incompatible, client(abi = null).check())
        assertEquals(UpdateStatus.Incompatible, client(sdk = 28).check())
    }

    @Test fun armv7RetryKeepsTheLastVerifiedPreviewUntilItsReplacementPasses() = runBlocking {
        val source = temp.nativeApk()
        val target = installedUpdateApk(source, "/lib/arm", arrayOf("armeabi-v7a"), false, true)
        assertEquals(UpdateApk.Primary, target)
        fun version(code: Long) = current.copy(versionName = "0.1.0-alpha.$code", versionCode = code)
        val staged = temp.root.resolve("velox.apk")
        val prior = temp.nativeApk(dex = byteArrayOf(7)).readBytes()
        val replacement = temp.nativeApk(dex = kotlin.random.Random(8).nextBytes(150_000)).readBytes()
        var payload = prior
        fun offer(code: Long, bytes: ByteArray) {
            val name = version(code).versionName
            discoveryBytes = "v$name".toByteArray()
            publish(manifestJson(name, code, sha256(bytes), bytes.size))
        }
        val updates = PanelUpdates(
            feed = { PreviewFeed(previewKeys.public as RSAPublicKey, version(6), 29, target, discoveryServer) },
            directory = { temp.root },
            inspect = { file ->
                check(target!!.accepts(file, extract = true))
                if (file.length() == prior.size.toLong()) version(7) else version(8)
            },
            assets = Assets { url, consume ->
                val base = "$releases/download/${discoveryBytes.decodeToString()}"
                when (url) {
                    "$base/preview.json" -> noticeBytes
                    "$base/preview.json.sig" -> signatureBytes
                    "$base/velox-preview.apk" -> payload
                    else -> error("Unexpected URL: $url")
                }.inputStream().use(consume)
            }
        )
        offer(7, prior)
        val first = (updates.check() as UpdateStatus.Available).offer
        assertEquals(UpdateStatus.Downloaded(first), updates.download(first))
        offer(8, replacement)
        val second = (updates.check() as UpdateStatus.Available).offer
        assertTrue("check removed a verified update before its replacement arrived", staged.isFile)
        payload = replacement.copyOf(replacement.size - 1)
        assertEquals(UpdateStatus.Interrupted(second), updates.download(second))
        assertFalse(temp.root.resolve("velox.partial.apk").exists())
        assertArrayEquals(prior, staged.readBytes())
        offer(7, prior)
        assertEquals(UpdateStatus.Downloaded(first), updates.check())
        offer(8, replacement)
        payload = replacement
        assertEquals(UpdateStatus.Available(second), updates.check())
        assertEquals(UpdateStatus.Downloaded(second), updates.download(second))
        assertArrayEquals(replacement, staged.readBytes())
        assertEquals(UpdateApk.Primary, installedUpdateApk(source, "/lib/arm", arrayOf("armeabi-v7a"), false, true))
    }

    @Test fun shortDownloadCanRetryWithoutReplacingStagedBytes() = runBlocking {
        val updates = client()
        val offer = (updates.check() as UpdateStatus.Available).offer
        val staged = temp.newFile("velox.apk").apply { writeText("prior") }
        for (size in listOf(0, arm64Bytes.size - 1)) {
            arm64Payload = arm64Bytes.copyOf(size)
            assertEquals(UpdateStatus.Interrupted(offer), updates.download(offer))
            assertEquals("prior", staged.readText())
            assertFalse(temp.root.resolve("velox.partial.apk").exists())
        }
        arm64Payload = arm64Bytes
        assertEquals(UpdateStatus.Downloaded(offer), updates.download(offer))
        assertArrayEquals(arm64Bytes, staged.readBytes())
    }

    @Test fun blocksCrossChannelOffersWrongSignersAndUntrustedEndpoints() = runBlocking {
        // Stable tag on preview discovery is rejected before touching GitHub.
        discoveryBytes = "v1.0.0".toByteArray(Charsets.US_ASCII)
        assertEquals(UpdateStatus.Rejected, client().check())
        assertTrue(assetCalls.isEmpty())
        discoveryBytes = tag.toByteArray(Charsets.US_ASCII)

        // Preview notice claiming stable channel, package, apkUrl, or signed by stable key.
        val base = manifestJson()
        for ((from, to) in listOf(
            "\"preview\"" to "\"stable\"",
            "\"$PREVIEW_PACKAGE\"" to "\"work.velox.launcher\"",
            "velox-preview.apk" to "velox.apk"
        )) {
            publish(base.replace(from, to))
            assertEquals(UpdateStatus.Rejected, client().check())
        }
        publish(base, otherRsaKeys)
        assertEquals(UpdateStatus.Rejected, client().check())

        // Preview feed refuses non-preview installed package or wrong installed signer before network.
        discoveryCalls.clear()
        assertEquals(
            UpdateStatus.Rejected,
            client(installed = current.copy(packageName = "work.velox.launcher")).check()
        )
        assertEquals(
            UpdateStatus.Rejected,
            client(installed = current.copy(signerSha256 = "f".repeat(64))).check()
        )
        assertTrue(discoveryCalls.isEmpty())

        // Stable feed refuses preview notice.
        val stableInstalled = AppIdentity("work.velox.launcher", "1.0.0", 1_000_000, PREVIEW_SIGNER_SHA256, 28)
        val stableClient = PanelUpdates(
            feed = {
                StableFeed(
                    PREVIEW_REPOSITORY,
                    previewKeys.public as RSAPublicKey,
                    PREVIEW_SIGNER_SHA256,
                    stableInstalled,
                    35,
                    compatible = true
                )
            },
            directory = { temp.root },
            inspect = { null },
            assets = Assets { url, consume ->
                when {
                    url.endsWith("update.json") -> noticeBytes
                    url.endsWith("update.json.sig") -> signatureBytes
                    else -> error("Unexpected URL: $url")
                }.inputStream().use(consume)
            }
        )
        assertEquals(UpdateStatus.Rejected, stableClient.check())

        // Endpoint trust separation.
        assertTrue(PreviewDiscovery.trusted(URI.create(PREVIEW_DISCOVERY_URL)))
        assertFalse(GitHubAssets.trusted(URI.create(PREVIEW_DISCOVERY_URL)))
        for (uri in listOf(
            "http://velox-sepia-pi.vercel.app/api/preview",
            "https://velox-sepia-pi.vercel.app/api/preview/",
            "https://velox-sepia-pi.vercel.app/api/preview?v=1",
            "https://velox-sepia-pi.vercel.app/api/preview#top",
            "https://velox-sepia-pi.vercel.app:443/api/preview",
            "https://user@velox-sepia-pi.vercel.app/api/preview",
            "https://velox-sepia-pi.vercel.app/api/stable",
            "https://github.com/iWasifAli/VELOX/releases/latest/download/update.json"
        )) {
            assertFalse("accepted $uri", PreviewDiscovery.trusted(URI.create(uri)))
        }
    }

    @Test fun gatesPreviewChannel() {
        assertEquals(UpdateChannel.Preview, resolveUpdateChannel(debug = false, parkedPreview = true, "", ""))
        assertEquals(
            UpdateChannel.Preview,
            resolveUpdateChannel(debug = false, parkedPreview = true, encodedOtherKey, "ab".repeat(32))
        )
        assertEquals(
            UpdateChannel.Disabled,
            resolveUpdateChannel(debug = true, parkedPreview = true, "", "")
        )
        assertEquals(
            UpdateChannel.Stable,
            resolveUpdateChannel(debug = false, parkedPreview = false, encodedOtherKey, "ab".repeat(32))
        )
        assertEquals(
            UpdateChannel.Disabled,
            resolveUpdateChannel(debug = false, parkedPreview = false, "", "")
        )
        assertEquals(
            UpdateChannel.Disabled,
            resolveUpdateChannel(debug = true, parkedPreview = false, encodedOtherKey, "ab".repeat(32))
        )
    }

    companion object {
        private val previewKeys = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
        private val otherRsaKeys = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
        private val encodedOtherKey = Base64.getEncoder().run {
            val pem = "-----BEGIN PUBLIC KEY-----\n${encodeToString(otherRsaKeys.public.encoded)}\n-----END PUBLIC KEY-----\n"
            encodeToString(pem.toByteArray())
        }

        private fun sha256(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes).hex()

        private fun sign(bytes: ByteArray, keys: KeyPair) = Signature.getInstance("SHA256withRSA").run {
            initSign(keys.private)
            update(bytes)
            sign()
        }
    }
}
