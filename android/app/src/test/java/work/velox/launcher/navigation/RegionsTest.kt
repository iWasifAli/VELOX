package work.velox.launcher.navigation

import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import javax.net.ssl.HttpsURLConnection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class RegionsTest {
    @get:Rule val temp = TemporaryFolder()
    private val data = listOf("map.pmtiles", "search.sqlite", "style.json", "valhalla.tar")
        .associateWith { ("test-" + it).repeat(20).toByteArray() }
    private fun digest(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes)
        .joinToString("") { "%02x".format(it) }
    private fun pack(edition: Int = 1, edit: (JSONObject) -> Unit = {}): Pair<CatalogEntry, ByteArray> {
        val files = JSONObject()
        for ((name, bytes) in data) files.put(name, JSONObject().put("bytes", bytes.size).put("sha256", digest(bytes)))
        val doc = JSONObject()
            .put("schema", 1).put("pilotOnly", true).put("region", "demo").put("edition", edition).put("minVersionCode", 1)
            .put("source", JSONObject().put("kind", "synthetic").put("attribution", "Test map")
                .put("license", "Test only").put("name", "Fixture").put("sha256", "c".repeat(64)))
            .put("bounds", JSONArray(listOf(70,30,71,31)))
            .put("services", JSONObject().put("map", true).put("routing", true).put("search", true)
                .put("lanes", false).put("traffic", false))
            .put("components", JSONObject().put("map","pmtiles-v3").put("routing","valhalla-3.6.1")
                .put("search","fts4-rtree-v1"))
            .put("files", files)
        edit(doc)
        val bytes = doc.toString().toByteArray()
        return CatalogEntry("demo", edition, digest(bytes)) to bytes
    }
    private fun region(edition: Int = 1): Region {
        val (entry, raw) = pack(edition)
        return entry.verify(raw, 1, testData = true)
    }
    private val source = ChunkSource { name, offset ->
        val bytes = data.getValue(name)
        ByteArrayInputStream(bytes, offset.toInt(), bytes.size - offset.toInt())
    }

    @Test fun refusesFixtureDataInNormalBuildsAsWellAsUnsupportedAndModifiedEditions() {
        val (pin, raw) = pack()
        assertThrows(IllegalArgumentException::class.java) { pin.verify(raw, 1) }
        assertThrows(IllegalArgumentException::class.java) { pin.verify(raw + 10.toByte(), 1, true) }
        assertThrows(IllegalArgumentException::class.java) { pin.verify(raw, 0, true) }
        assertThrows(IllegalArgumentException::class.java) { pin.copy(region = "../test") }
        assertThrows(IllegalArgumentException::class.java) { pin.copy(edition = 2).verify(raw, 1, true) }
        val (wrong, manifest) = pack { it.getJSONObject("files").put("../outside", JSONObject()) }
        assertThrows(IllegalArgumentException::class.java) { wrong.verify(manifest, 1, true) }
        val (unsupported, future) = pack { it.getJSONObject("components").put("routing", "future") }
        assertThrows(IllegalArgumentException::class.java) { unsupported.verify(future, 1, true) }
    }

    @Test fun readersCanAcquireTheOldEditionDuringALongDownload() {
        val store = Regions(temp.root, setOf(region().entry, region(2).entry), 1, testData = true)
        store.install(region(), source)
        val transfer = java.util.concurrent.CountDownLatch(1)
        val proceed = java.util.concurrent.CountDownLatch(1)
        val worker = java.util.concurrent.Executors.newFixedThreadPool(2)
        try {
            val update = worker.submit {
                store.install(region(2)) { name, offset ->
                    transfer.countDown()
                    check(proceed.await(15, java.util.concurrent.TimeUnit.SECONDS))
                    source.open(name, offset)
                }
            }
            assertTrue(transfer.await(10, java.util.concurrent.TimeUnit.SECONDS))
            val reading = worker.submit<Int> { store.acquire("demo")!!.use { it.region.edition } }
            assertEquals(1, reading.get(5, java.util.concurrent.TimeUnit.SECONDS))
            proceed.countDown()
            update.get(10, java.util.concurrent.TimeUnit.SECONDS)
            assertEquals(2, store.active("demo")?.edition)
        } finally {
            proceed.countDown()
            worker.shutdownNow()
        }
    }

    @Test fun onDiskReferencesCannotAuthorizeUnlistedOrPilotContent() {
        val (pilot, raw) = pack { it.getJSONObject("source").put("kind", "osm") }
        assertThrows(IllegalArgumentException::class.java) { pilot.verify(raw, 1) }
        val trusted = Regions(temp.root, setOf(region().entry), 1, testData = true)
        trusted.install(region(), source)
        val newCatalog = Regions(temp.root, setOf(region(2).entry), 1, testData = true)
        assertNull(newCatalog.active("demo"))
        assertNull(newCatalog.acquire("demo"))
        assertThrows(IllegalArgumentException::class.java) { newCatalog.install(region(), source) }
        assertNull(Regions(temp.root, setOf(region().entry), 0, testData = true).acquire("demo"))
    }

    @Test fun publicObjectRangeAndOriginCannotBeReplacedByAServerResponse() {
        val source = RegionSource("https://maps.example.test/regions/", region()) { false }
        assertEquals("https://maps.example.test/regions/demo/1/map.pmtiles", source.objectUri("map.pmtiles").toString())
        for (base in listOf("http://maps.test/", "https://u@maps.test/", "https://maps.test/../",
            "https://maps.test/%2F", "https://maps.test/?q=x", "https://maps.test:443/")) {
            assertThrows(IllegalArgumentException::class.java) { RegionSource(base, region()) { true } }
        }
        assertThrows(IllegalArgumentException::class.java) { source.objectUri("../outside") }
        assertThrows(IOException::class.java) { source.open("style.json", 0) }
        assertTrue(validObjectResponse(0, 99, 200, null, 99, null))
        assertTrue(validObjectResponse(4, 99, 206, "bytes 4-98/99", 95, "identity"))
        assertFalse(validObjectResponse(4, 99, 200, null, 99, null))
        assertFalse(validObjectResponse(4, 99, 206, "bytes 4-98/100", 95, null))
        assertFalse(validObjectResponse(4, 99, 206, "bytes 3-98/99", 95, null))
        assertFalse(validObjectResponse(4, 99, 206, "bytes 4-98/99", 96, null))
        assertFalse(validObjectResponse(0, 99, 200, null, -1, "gzip"))
        assertFalse(validObjectResponse(0, 99, 302, null, -1, null))
    }

    @Test fun interruptionResumesOnlyTheMissingBytesAndKeepsTheWorkingCopy() {
        val store = Regions(temp.root, setOf(region().entry, region(2).entry), 1, testData = true)
        val original = region()
        val replacement = region(2)
        store.install(original, source)
        assertThrows(IOException::class.java) {
            store.install(replacement) { name, _ -> data.getValue(name).copyOf(7).inputStream() }
        }
        assertEquals(1, store.active("demo")?.edition)
        val offsets = mutableListOf<Long>()
        store.install(replacement) { name, offset ->
            offsets.add(offset)
            source.open(name, offset)
        }
        assertEquals(7L, offsets.first())
        val afterRestart = Regions(temp.root, setOf(region().entry, region(2).entry), 1, testData = true)
        assertEquals(2, afterRestart.active("demo")?.edition)
        assertThrows(IllegalArgumentException::class.java) { afterRestart.install(original, source) }
    }

    @Test fun mismatchedBytesNeverBecomeActiveAndAreNotReused() {
        val store = Regions(temp.root, setOf(region().entry, region(2).entry), 1, testData = true)
        assertThrows(IOException::class.java) {
            store.install(region()) { name, _ -> ByteArray(data.getValue(name).size).inputStream() }
        }
        assertNull(store.active("demo"))
        store.install(region()) { name, offset ->
            assertEquals(0L, offset)
            source.open(name, offset)
        }
        assertEquals(1, store.active("demo")?.edition)
    }

    @Test fun activeGuidanceKeepsItsFilesUntilReleased() = runBlocking {
        val store = Regions(temp.root, setOf(region().entry, region(2).entry), 1, testData = true)
        store.install(region(), source)
        val old = requireNotNull(store.acquire("demo"))
        val oldTiles = File(old.directory, "map.pmtiles")
        store.install(region(2), source)
        assertTrue(oldTiles.isFile)
        assertFalse(store.remove("demo") { true })
        old.close()
        old.close()
        assertTrue(store.remove("demo") { true })
        assertNull(store.active("demo"))
        assertFalse(oldTiles.exists())
    }

    @Test fun partialDataRemainsRemovableWhenWorkHistoryIsPruned() = runBlocking {
        val store = Regions(temp.newFolder(), setOf(region().entry), 1, testData = true)
        assertFalse(store.hasFiles("demo"))
        assertThrows(IOException::class.java) {
            store.install(region()) { name, _ -> data.getValue(name).copyOf(4).inputStream() }
        }
        assertNull(store.active("demo"))
        assertTrue(store.hasFiles("demo"))
        assertTrue(store.remove("demo") { true })
        assertFalse(store.hasFiles("demo"))
    }

    @Test fun fullVolumeAndTruncatedActiveFilesFailClosed() {
        val store = Regions(temp.root, setOf(region().entry, region(2).entry), 1, usableBytes = { 0L }, testData = true)
        assertThrows(IOException::class.java) { store.install(region(), source) }
        assertNull(store.active("demo"))
        val ready = Regions(temp.root, setOf(region().entry, region(2).entry), 1, testData = true)
        ready.install(region(), source)
        val file = requireNotNull(ready.acquire("demo")).use { File(it.directory, "map.pmtiles") }
        file.writeBytes(byteArrayOf(0))
        assertNull(ready.acquire("demo"))
    }

    @Test fun approvedCatalogRetainsEarlierEditionsButOffersOnlyTheLatest() {
        val assets = mutableMapOf<String, ByteArray>()
        fun row(version: Int): JSONObject {
            val (entry, raw) = pack(version) {
                it.put("pilotOnly", false)
                it.getJSONObject("source").put("kind", "osm")
            }
            assets[entry.digest + ".json"] = raw
            return JSONObject().put("region", entry.region).put("edition", version)
                .put("label", "Test region").put("base", "https://maps.velox.test/approved/")
                .put("sha256", entry.digest)
        }
        val one = row(1)
        val two = row(2)
        fun catalog(vararg choices: JSONObject) =
            mapCatalog(JSONArray(choices.toList()).toString(), 1) { assets.getValue(it) }
        assertTrue(catalog().isEmpty())
        assertEquals(2, catalog(one, two).size)
        assertEquals(2, catalog(two, one).latest().single().region.edition)
        assertThrows(IllegalArgumentException::class.java) { catalog(one, one) }
        assertThrows(IllegalArgumentException::class.java) { catalog(one.put("base", "http://maps.velox.test/")) }
        assertThrows(IllegalArgumentException::class.java) { catalog(two.put("region", "wrong")) }
    }

    @Test fun cancellationBetweenVerificationAndActivationPreservesThePreviousEdition() {
        val original = region()
        val next = region(2)
        val store = Regions(temp.newFolder(), setOf(original.entry, next.entry), 1, testData = true)
        store.install(original, source)
        var allowed = true
        val last = next.components.last().name
        val provider = ChunkSource { name, offset ->
            val stream = source.open(name, offset)
            if (name != last) stream else object : java.io.FilterInputStream(stream) {
                override fun close() {
                    super.close()
                    allowed = false
                }
            }
        }
        assertThrows(IOException::class.java) { store.install(next, provider) { allowed } }
        assertEquals(original.entry, store.active("demo"))
        store.install(next) { _, _ -> error("Verified files must be reused") }
        assertEquals(next.entry, store.active("demo"))
    }

    @Test fun unrelatedRegionsStayRemovableAndBusyRemovalNeverQueues() = runBlocking {
        val store = Regions(temp.root, setOf(region().entry), 1, testData = true)
        val other = temp.newFolder("other")
        val started = CountDownLatch(1)
        val resume = CountDownLatch(1)
        val worker = launch(Dispatchers.IO) {
            store.install(region()) { name, offset ->
                started.countDown()
                check(resume.await(5, TimeUnit.SECONDS))
                source.open(name, offset)
            }
        }
        try {
            assertTrue(started.await(3, TimeUnit.SECONDS))
            assertFalse(store.remove("demo") { error("Busy removal must fail immediately") })
            assertTrue(store.remove("other") { true })
            assertFalse(other.exists())
            assertThrows(IOException::class.java) { store.install(region(),source) }
        } finally { resume.countDown() }
        worker.join()
        assertEquals(1, store.active("demo")?.edition)
    }

    @Test fun cancelledOrNoLongerAuthorizedRemovalLeavesTheRegionAvailable() = runBlocking {
        val store = Regions(temp.root, setOf(region().entry), 1, testData = true)
        store.install(region(), source)
        assertFalse(store.remove("demo") { false })
        val checking = CountDownLatch(1)
        val release = CountDownLatch(1)
        val removing = launch(Dispatchers.IO) {
            store.remove("demo") {
                checking.countDown()
                check(release.await(5, TimeUnit.SECONDS))
                true
            }
        }
        try {
            assertTrue(checking.await(3, TimeUnit.SECONDS))
            assertNull(store.acquire("demo"))
            assertFalse(store.remove("demo") { true })
            removing.cancel()
        } finally { release.countDown() }
        removing.join()
        assertEquals(1,store.acquire("demo")!!.use { it.region.edition })
        assertTrue(store.remove("demo") { true })
    }

    @Test fun cancellingAWorkerDisconnectsAnInFlightResponseAndReleasesTheRegion() = runBlocking {
        val store = Regions(temp.root, setOf(region().entry), 1, testData = true)
        val started = CountDownLatch(1)
        val disconnected = CountDownLatch(1)
        val task = launch(Dispatchers.IO) {
            val transfer = RegionSource("https://maps.example.test/", region(), connect = { uri ->
                object : HttpsURLConnection(uri.toURL()) {
                    override fun connect() = Unit
                    override fun usingProxy() = false
                    override fun getCipherSuite() = "test"
                    override fun getLocalCertificates() = null
                    override fun getServerCertificates() = null
                    override fun disconnect() { disconnected.countDown() }
                    override fun getResponseCode(): Int {
                        started.countDown()
                        check(disconnected.await(5, TimeUnit.SECONDS))
                        throw IOException("Disconnected")
                    }
                }
            }) { true }
            transfer.install(store)
        }
        assertTrue(started.await(3, TimeUnit.SECONDS))
        task.cancel()
        assertTrue(disconnected.await(3, TimeUnit.SECONDS))
        task.cancelAndJoin()
        assertNull(store.active("demo"))
        assertTrue(store.remove("demo") { true })
    }
}
