package work.velox.launcher.updates

import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.net.URI
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.Signature
import java.util.Base64
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PanelUpdatesTest {
    @get:Rule val temp = TemporaryFolder()

    private val pin = "ab".repeat(32)
    private val current = AppIdentity("work.velox.launcher", "1.0.0", 1_000_000, pin, 28)
    private val next = current.copy(versionName = "1.2.3", versionCode = 1_002_003)
    private val expected = ByteArray(160_001) { it.toByte() }
    private val hash = MessageDigest.getInstance("SHA-256").digest(expected).hex()
    private val releases = "https://github.com/iWasifAli/VELOX/releases"
    private val notice = "$releases/latest/download/update.json"
    private val apkUrl = "$releases/download/v1.2.3/velox.apk"

    // The same sorted fields and trailing newline as tools/release/release.py.
    private val manifest = """
        {
          "apkSha256": "$hash",
          "apkSizeBytes": 160001,
          "apkUrl": "$apkUrl",
          "channel": "stable",
          "minSdk": 28,
          "packageName": "work.velox.launcher",
          "releaseNotesUrl": "$releases/tag/v1.2.3",
          "rolloutPercent": 100,
          "schemaVersion": 1,
          "signerSha256": "$pin",
          "versionCode": 1002003,
          "versionName": "1.2.3"
        }
    """.trimIndent() + "\n"
    private var raw = manifest.toByteArray()
    private var signature = sign(raw)
    private var payload = expected
    private var inspected: AppIdentity? = next
    private val calls = mutableListOf<String>()
    private val server = Assets { url, consume ->
        calls.add(url)
        when (url) {
            notice -> raw
            "$notice.sig" -> signature
            apkUrl -> payload
            else -> error("Unexpected request")
        }.inputStream().use(consume)
    }

    private fun client(
        installed: AppIdentity = current,
        compatible: Boolean = true,
        assets: Assets = server,
        sdk: Int = 28,
        folder: File = temp.root
    ) = PanelUpdates(
        feed = { StableFeed("iWasifAli/VELOX", publicKey(encodedKey), pin, installed, sdk, compatible) },
        directory = { folder },
        inspect = { inspected },
        assets = assets
    )

    private fun publish(json: String) {
        raw = json.toByteArray()
        signature = sign(raw)
    }

    @Test fun verifiesExactPublishedBytesAndStreamsIntoPrivateStorage() = runBlocking {
        val updates = client()
        val offer = (updates.check() as UpdateStatus.Available).offer
        assertEquals(next.versionCode, offer.versionCode)
        assertEquals("$releases/tag/v1.2.3", offer.releaseNotesUrl)
        val progress = mutableListOf<Long>()
        val result = updates.download(offer) { bytes, total ->
            assertEquals(expected.size.toLong(), total)
            progress.add(bytes)
        }
        assertEquals(UpdateStatus.Downloaded(offer), result)
        assertEquals(listOf(notice, "$notice.sig", notice, "$notice.sig", apkUrl), calls)
        assertEquals(listOf(65536L, 131072L, 160001L), progress)
        assertArrayEquals(expected, temp.root.resolve("velox.apk").readBytes())
    }

    @Test fun stagingIsReverifiedOnEveryCheckAndBeforeSubmission() = runBlocking {
        val updates = client()
        val offer = (updates.check() as UpdateStatus.Available).offer
        val staged = temp.newFile("velox.apk").apply { writeBytes(expected) }
        assertEquals(UpdateStatus.Downloaded(offer), updates.check())
        assertTrue(staged.verifiedCopy(offer) { _, _ -> })
        assertEquals(UpdateStatus.Available(offer), updates.latest())
        staged.writeBytes(ByteArray(expected.size))
        assertFalse(staged.verifiedCopy(offer) { _, _ -> })
        assertEquals(UpdateStatus.Available(offer), updates.check())
        assertFalse(staged.exists())
        staged.writeBytes(expected)
        inspected = null
        assertEquals(UpdateStatus.Available(offer), updates.check())
        assertFalse(staged.exists())
        assertFalse(apkUrl in calls)
    }

    @Test fun meteringIsRecheckedBeforeRequestingAnyApkBytes() = runBlocking {
        val updates = client()
        val offer = (updates.check() as UpdateStatus.Available).offer
        try {
            updates.download(offer, beforeTransfer = { throw CancellationException() })
            fail("download started after cancellation")
        } catch (_: CancellationException) {
            assertFalse(apkUrl in calls)
            assertTrue(temp.root.listFiles()!!.isEmpty())
        }
    }

    @Test fun defaultAllowsMeteredAndManualControlsSurviveOptOut() {
        val policy = UpdatePolicy()
        assertTrue(policy.mayDownload(manual = false, metered = true))
        val off = policy.copy(automatic = false)
        assertFalse(off.mayDownload(manual = false, metered = false))
        assertTrue(off.mayDownload(manual = true, metered = true))
        for (manual in listOf(true, false)) {
            assertFalse(policy.copy(unmetered = true).mayDownload(manual, metered = true))
            assertTrue(policy.copy(unmetered = true).mayDownload(manual, metered = false))
            assertFalse(policy.copy(paused = true).mayDownload(manual, metered = false))
        }
    }

    @Test fun policyCancellationRetriesOnlyEnabledAutomaticWork() = runBlocking {
        suspend fun interrupt(next: UpdatePolicy, automatic: Boolean = true): Boolean {
            var policy = UpdatePolicy()
            val active = CompletableDeferred<Job>()
            val worker = async {
                retryAfterPolicyChange(automatic, { policy }) {
                    withContext(Dispatchers.Default) {
                        active.complete(coroutineContext.job)
                        awaitCancellation()
                    }
                }
            }
            val transfer = active.await()
            policy = next
            transfer.cancel(PolicyChange())
            return worker.await()
        }
        assertTrue(interrupt(UpdatePolicy(unmetered = true)))
        assertFalse(interrupt(UpdatePolicy(paused = true)))
        assertFalse(interrupt(UpdatePolicy(automatic = false)))
        assertFalse(interrupt(UpdatePolicy(), automatic = false))
    }

    @Test fun workerCancellationIsNeverTranslatedIntoRetry() = runBlocking {
        val stopped = CancellationException("Worker stopped")
        try {
            retryAfterPolicyChange(true, { UpdatePolicy() }) { throw stopped }
            fail("Worker cancellation swallowed")
        } catch (cancelled: CancellationException) {
            assertSame(stopped, cancelled)
        }
        val worker = async {
            retryAfterPolicyChange(true, { error("Stopped worker must not read policy") }) {
                coroutineContext.job.cancel(stopped)
                throw PolicyChange()
            }
        }
        worker.join()
        assertTrue(worker.isCancelled)
    }

    @Test fun losingAnyHandoffConditionBlocksInstallation() {
        assertFalse(canSubmit(true, true, true, true, guiding = true))
        assertTrue(canSubmit(true, true, true, true, guiding = false))
        assertFalse(canSubmit(false, true, true, true, guiding = false))
        assertFalse(canSubmit(true, false, true, true, guiding = false))
        assertFalse(canSubmit(true, true, false, true, guiding = false))
        assertFalse(canSubmit(true, true, true, false, guiding = false))
    }

    @Test fun retriesMixedLatestPairOnceAndRejectsPersistentMismatch() = runBlocking {
        raw += ' '.code.toByte()
        assertEquals(UpdateStatus.Rejected, client().check())
        assertEquals(listOf(notice, "$notice.sig", notice, "$notice.sig"), calls)
        val changed = Assets { url, consume ->
            if (calls.size == 6) raw = manifest.toByteArray()
            server.read(url, consume)
        }
        assertTrue(client(assets = changed).check() is UpdateStatus.Available)
        assertEquals(8, calls.size)
    }

    @Test fun refusesSignedPolicyIdentityUrlAndFieldViolations() = runBlocking {
        for ((from, to) in listOf(
            "stable" to "preview", "100," to "99,", "work.velox" to "another.package",
            pin to "c".repeat(64), "1002003" to "1002004", "1.2.3" to "01.2.3",
            "velox.apk" to "other.apk", "/tag/" to "/download/", "VELOX" to "VELOX-other",
            "160001" to "268435457", hash to "xyz", "1002003" to "\"1002003\"",
            "{" to "{\"schemaVersion\":1,", "}" to ",\"extra\":1}"
        )) {
            publish(manifest.replace(from, to))
            assertEquals("accepted $to", UpdateStatus.Rejected, client().check())
        }
        assertFalse(apkUrl in calls)
    }

    @Test fun enforcesInstalledVersionCertificateAndHardware() = runBlocking {
        assertEquals(UpdateStatus.UpToDate, client(installed = next).check())
        assertEquals(UpdateStatus.Rejected, client(installed = next.copy(versionCode = 2_000_000)).check())
        assertEquals(UpdateStatus.Incompatible, client(compatible = false).check())
        publish(manifest.replace(": 28,", ": 35,"))
        assertEquals(UpdateStatus.Incompatible, client().check())
        assertEquals(UpdateStatus.Incompatible, client(sdk = 34).check())
        assertTrue(client(sdk = 35).check() is UpdateStatus.Available)
        calls.clear()
        assertEquals(UpdateStatus.Rejected, client(current.copy(signerSha256 = "f".repeat(64))).check())
        assertTrue(calls.isEmpty())
    }

    @Test fun neverFollowsChangedOrFabricatedOffers() = runBlocking {
        val updates = client()
        val offer = (updates.check() as UpdateStatus.Available).offer
        assertEquals(UpdateStatus.OfferChanged, updates.download(offer.copy(apkUrl = "https://example.org")))
        publish(manifest.replace("1.2.3", "1.2.4").replace("1002003", "1002004"))
        assertEquals(UpdateStatus.OfferChanged, updates.download(offer))
        assertFalse(apkUrl in calls)
    }

    @Test fun rejectsWrongPackageOrSignerEvenWhenHashMatches() = runBlocking {
        val updates = client()
        val offer = (updates.check() as UpdateStatus.Available).offer
        for (invalid in listOf(null, current, next.copy(signerSha256 = "c".repeat(64)),
            next.copy(packageName = "different.app"), next.copy(minSdk = 27), next.copy(versionName = "2"))) {
            inspected = invalid
            assertEquals(UpdateStatus.Rejected, updates.download(offer))
            assertTrue(temp.root.listFiles()!!.isEmpty())
        }
    }

    @Test fun failedOrCancelledTransferNeverReplacesEarlierBuild() = runBlocking {
        val updates = client()
        val offer = (updates.check() as UpdateStatus.Available).offer
        val staged = temp.newFile("velox.apk").apply { writeText("prior build") }
        for (invalid in listOf(expected + 0, ByteArray(expected.size))) {
            payload = invalid
            assertEquals(UpdateStatus.Rejected, updates.download(offer))
        }
        payload = expected
        try {
            updates.download(offer) { _, _ -> throw CancellationException() }
            fail("cancellation swallowed")
        } catch (_: CancellationException) {
            assertEquals("prior build", staged.readText())
            assertEquals(listOf(staged), temp.root.listFiles()!!.toList())
        }
    }

    @Test fun storageAndNetworkFailureAllowSafeRetry() = runBlocking {
        val offer = (client().check() as UpdateStatus.Available).offer
        val blocked = client(folder = temp.newFile())
        assertEquals(UpdateStatus.StorageLow(offer), blocked.download(offer))
        assertFalse(apkUrl in calls)
        val interrupted = client(assets = Assets { url, consume ->
            if (url == apkUrl) {
                consume(expected.copyOf(100).inputStream())
                throw IOException()
            }
            server.read(url, consume)
        })
        assertEquals(UpdateStatus.Interrupted(offer), interrupted.download(offer))
        assertFalse(temp.root.resolve("velox.partial.apk").exists())
        assertEquals(UpdateStatus.Downloaded(offer), client().download(offer))
    }

    @Test fun reserveBothApkCopiesBeforeDownloadingAndOneMoreWhenStaged() = runBlocking {
        val reserve = 16L * 1024 * 1024
        var free = 2L * expected.size + reserve - 1
        val folder = object : File(temp.root.path) {
            override fun getUsableSpace() = free
        }
        val updates = client(folder = folder)
        val offer = (updates.check() as UpdateStatus.Available).offer
        assertEquals(UpdateStatus.StorageLow(offer), updates.download(offer))
        assertFalse(apkUrl in calls)
        assertTrue(temp.root.listFiles()!!.isEmpty())
        free++
        assertEquals(UpdateStatus.Downloaded(offer), updates.download(offer))
        free -= expected.size + 1
        val interrupted = temp.newFile("velox.partial.apk")
        assertEquals(UpdateStatus.StorageLow(offer), updates.check())
        assertFalse(interrupted.exists())
        assertArrayEquals(expected, temp.root.resolve("velox.apk").readBytes())
        free++
        assertEquals(UpdateStatus.Downloaded(offer), updates.check())
        assertEquals(1, calls.count { it == apkUrl })
    }

    @Test fun aSignedCurrentNoticeReclaimsOnlyTheMatchingCachedApkAndAbandonedPartial() = runBlocking {
        val updates = client(installed = next)
        val staged = temp.newFile("velox.apk").apply { writeBytes(expected) }
        val partial = temp.newFile("velox.partial.apk")
        val other = temp.newFile("unrelated")
        signature = ByteArray(12)
        assertEquals(UpdateStatus.Rejected, updates.check())
        assertTrue(staged.isFile)
        assertTrue(partial.isFile)
        publish(manifest)
        assertEquals(UpdateStatus.Rejected, client(installed = next.copy(versionCode = 2_000_000)).check())
        assertEquals(UpdateStatus.UpToDate, updates.latest())
        assertTrue(staged.isFile)
        assertTrue(partial.isFile)
        assertEquals(UpdateStatus.UpToDate, updates.check())
        assertFalse(staged.exists())
        assertFalse(partial.exists())
        assertTrue(other.isFile)
    }

    @Test fun olderNoticesCannotDiscardANewerStagedApkBeforeReplacement() = runBlocking {
        val updates = client(installed = next)
        val newer = next.copy(versionName = "1.2.4", versionCode = 1_002_004)
        val bytes = ByteArray(expected.size)
        val newerNotice = manifest.replace(next.versionName, newer.versionName)
            .replace(next.versionCode.toString(), newer.versionCode.toString())
            .replace(hash, MessageDigest.getInstance("SHA-256").digest(bytes).hex())
        inspected = newer
        publish(newerNotice)
        val offer = (updates.check() as UpdateStatus.Available).offer
        temp.newFile("velox.apk").writeBytes(bytes)
        assertEquals(UpdateStatus.Downloaded(offer), updates.check())
        publish(manifest)
        assertEquals(UpdateStatus.UpToDate, updates.check())
        // With an older installation the very same notice is an available update.
        val older = client()
        val intermediate = (older.check() as UpdateStatus.Available).offer
        assertEquals(next.versionCode, intermediate.versionCode)
        val staged = temp.root.resolve("velox.apk")
        assertArrayEquals(bytes, staged.readBytes())
        payload = byteArrayOf()
        assertEquals(UpdateStatus.Interrupted(intermediate), older.download(intermediate))
        assertArrayEquals(bytes, staged.readBytes())
        publish(newerNotice)
        assertEquals(UpdateStatus.Downloaded(offer), updates.check())
    }

    @Test fun failedReadKeepsThePendingVersionButNeverMakesItInstallable() = runBlocking {
        val previous = next.copy(versionCode = next.versionCode - 1, versionName = "1.2.2")
        val staged = temp.newFile("velox.apk").apply { writeText("previous") }
        inspected = previous
        val updates = client(assets = Assets { url, consume ->
            if (url != apkUrl) server.read(url, consume) else {
                consume(object : ByteArrayInputStream(expected) {
                    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
                        if (pos >= 65_536) throw IOException("connection lost")
                        return super.read(buffer, offset, length)
                    }
                })
            }
        })
        val offer = (updates.check() as UpdateStatus.Available).offer
        val progress = mutableListOf<Long>()
        val result = updates.download(offer) { downloaded, _ -> progress.add(downloaded) }
        assertEquals(listOf(65_536L), progress)
        assertEquals(UpdateStatus.Interrupted(offer), result)
        assertEquals(listOf(staged), temp.root.listFiles()!!.toList())
        assertEquals("previous", staged.readText())
        assertEquals(UpdateStatus.Available(offer), updates.check())

        // Invalid, already installed or incompatible files should not occupy scarce cache space.
        for (invalid in listOf(current, previous.copy(signerSha256 = "cd".repeat(32)),
            previous.copy(packageName = "other.app"), previous.copy(minSdk = 29))) {
            staged.writeText("invalid")
            inspected = invalid
            assertEquals(UpdateStatus.Available(offer), updates.check())
            assertFalse(staged.exists())
        }
    }

    @Test fun disabledOfflineAndOversizedResponsesAreDistinct() = runBlocking {
        val disabled = PanelUpdates({ null }, { temp.root }, { null }, server)
        assertEquals(UpdateStatus.Disabled, disabled.check())
        assertTrue(calls.isEmpty())
        assertEquals(UpdateStatus.Unavailable, client(assets = Assets { _, _ -> throw IOException() }).check())
        signature = ByteArray(1025)
        assertEquals(UpdateStatus.Rejected, client().check())
        raw = ByteArray(16385)
        assertEquals(UpdateStatus.Rejected, client().check())
    }

    @Test fun redirectsRemainOnGitHubHttpsAssetHosts() {
        assertTrue(GitHubAssets.trusted(URI.create(apkUrl)))
        assertTrue(GitHubAssets.trusted(URI.create("https://release-assets.githubusercontent.com/asset?sig=x")))
        for (uri in listOf("http://github.com/a", "https://github.com.example.com",
            "https://github.com:444", "https://github.com@malicious.org", "https://user@github.com")) {
            assertFalse(GitHubAssets.trusted(URI.create(uri)))
        }
    }

    @Test fun shortDownloadCanRetryWithoutReplacingStagedBytes() = runBlocking {
        val updates = client()
        val offer = (updates.check() as UpdateStatus.Available).offer
        val staged = temp.newFile("velox.apk").apply { writeText("prior") }
        for (size in listOf(0, expected.size - 1)) {
            payload = expected.copyOf(size)
            assertEquals(UpdateStatus.Interrupted(offer), updates.download(offer))
            assertEquals("prior", staged.readText())
            assertFalse(temp.root.resolve("velox.partial.apk").exists())
        }
        payload = expected
        assertEquals(UpdateStatus.Downloaded(offer), updates.download(offer))
        assertArrayEquals(expected, staged.readBytes())
    }

    companion object {
        private val testKeys = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
        private val encodedKey = Base64.getEncoder().run {
            val pem = "-----BEGIN PUBLIC KEY-----\n${encodeToString(testKeys.public.encoded)}\n-----END PUBLIC KEY-----\n"
            encodeToString(pem.toByteArray())
        }
        private fun sign(bytes: ByteArray) = Signature.getInstance("SHA256withRSA").run {
            initSign(testKeys.private)
            update(bytes)
            sign()
        }
    }
}
