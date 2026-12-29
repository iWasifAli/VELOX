package work.velox.launcher.navigation

import java.time.Instant
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class ConditionsTest {
    private val entry = CatalogEntry("sample", 1, "a".repeat(64))
    private val bounds = listOf(73.0, 30.0, 75.0, 32.0)
    private val now = Instant.parse("2026-12-01T12:00:00Z")
    private val road = listOf(GeoPoint(31.0, 74.0), GeoPoint(31.0, 74.01))
    private fun envelope(service: String = "weather") = JSONObject().put("service", service)
        .put("region", entry.region).put("editionDigest", entry.digest)
        .put("status", "available").put("observedAt", now.toString())
        .put("expiresAt", now.plusSeconds(300).toString())
        .put("source", "Fixture").put("attribution", "Test only")
    private fun weather() = envelope().put("weather", JSONObject().put("temperatureC", 24.5).put("condition", "rain"))
    private fun incident(kind: String = "congestion", start: Double = 74.002, finish: Double = 74.006) =
        JSONObject().put("kind", kind).put("from", JSONArray().put(start).put(31.0))
            .put("to", JSONArray().put(finish).put(31.0)).put("delaySeconds", 120)
    private fun traffic(vararg incidents: JSONObject) =
        envelope("traffic").put("traffic", JSONObject().put("incidents", JSONArray(incidents.toList())))
    private fun read(payload: JSONObject, service: ConditionService = ConditionService.Weather,
                     path: List<GeoPoint> = road) =
        readConditions(payload, service, entry, bounds, path, now, 1000L)

    @Test fun onlyCurrentRegionalWeatherCanChangeARainEvent() {
        val rain = read(weather())
        assertEquals(true, rain.currentRain(now, 1000))
        assertNull(rain.currentRain(now.plusSeconds(300), 1001))
        assertNull(rain.currentRain(now, 301000))
        assertNull(rain.currentRain(now.minusSeconds(1), 1010))
        val dry = read(weather().also { it.getJSONObject("weather").put("condition", "clear") })
        assertEquals(false, dry.currentRain(now, 1000))
        assertNull(read(traffic(incident()), ConditionService.Traffic).currentRain(now, 1000))
        assertNull(Conditions("Unavailable").currentRain(now, 1000))
    }

    @Test fun expiryRequiresBothFreshUtcAndMonotonicTime() {
        val result = read(weather())
        assertTrue(result.summary.contains("rain"))
        assertTrue(result.summary.contains("24.5"))
        assertTrue(result.fresh(now.plusSeconds(299), 300_999))
        assertFalse(result.fresh(now.plusSeconds(300), 1500))
        assertFalse(result.fresh(now.minusSeconds(1), 1030))
        assertFalse(result.fresh(now.plusSeconds(20), 301_000))
        assertFalse(result.fresh(now, 999))
    }

    @Test fun mismatchedExpiredAndMalformedDataCannotBecomeCurrent() {
        for (payload in listOf(weather().put("region", "other"), weather().put("editionDigest", "b".repeat(64)),
            weather().put("service", "traffic"), weather().put("observedAt", now.plusSeconds(1).toString()),
            weather().put("expiresAt", now.toString()), weather().put("expiresAt", now.plusSeconds(3601).toString()),
            weather().put("source", "bad\nsource"), weather().put("traffic", JSONObject()),
            weather().also { it.getJSONObject("weather").put("condition", "good") },
            weather().also { it.getJSONObject("weather").put("temperatureC", "24") })) {
            assertThrows(IllegalArgumentException::class.java) { read(payload) }
        }
    }

    @Test fun directionAndDistanceMatterAndOverlapsNeverAddDelaysTwice() {
        fun report(vararg entries: JSONObject) = read(traffic(*entries), ConditionService.Traffic)
        assertEquals(120L, report(incident(), incident()).delaySeconds)
        assertEquals(240L, report(incident(), incident(start = 74.007, finish = 74.009)).delaySeconds)
        assertTrue(report(incident("closure")).closed)
        assertFalse(report(incident("closure", 74.006, 74.002)).closed)
        assertFalse(report(incident("closure", 74.5, 74.6)).closed)
        assertFalse(read(traffic(incident("closure")), ConditionService.Traffic, road.reversed()).closed)
        assertNull(report().delaySeconds)
        assertThrows(IllegalArgumentException::class.java) { report(incident(start = 72.0)) }
        assertThrows(IllegalArgumentException::class.java) { report(incident().put("delaySeconds", 3.25)) }
        assertThrows(IllegalArgumentException::class.java) {
            read(traffic().put("expiresAt", now.plusSeconds(301).toString()), ConditionService.Traffic)
        }
    }

    @Test fun shortOrAmbiguousMatchesCannotCreateAClosure() {
        val service = ConditionService.Traffic
        val loop = road + road.reversed()
        assertFalse(read(traffic(incident("closure")), service, loop).closed)
        assertFalse(read(traffic(incident("closure", 74.002, 74.00201)), service).closed)
        assertThrows(IllegalArgumentException::class.java) {
            read(traffic(incident().put("delaySeconds", -1)), service)
        }
    }

    @Test fun freshClosureSurvivesFailedOrOlderRefreshUntilItExpires() {
        val service = ConditionService.Traffic
        val original = read(traffic(incident("closure")), service)
        val old = read(traffic().put("observedAt", now.minusSeconds(1).toString())
            .put("expiresAt", now.plusSeconds(290).toString()), service)
        assertTrue(original.retainClosure(Conditions("Unavailable"), now, 1001))
        assertTrue(original.retainClosure(old, now, 1001))
        assertFalse(original.retainClosure(Conditions("Stale"), now, 301000))
        assertFalse(original.retainClosure(read(traffic(), service), now, 1001))
    }

    @Test fun unlinkKeepsOnlyAnUnattributedClosureGuardWithTheOriginalExpiry() {
        val closure = read(traffic(incident("closure")), ConditionService.Traffic)
        val warning = requireNotNull(closure.afterUnlink(now.plusSeconds(60), 61_000))
        assertTrue(warning.closed)
        assertTrue(warning.credit.isEmpty())
        assertNull(warning.delaySeconds)
        assertTrue(warning.fresh(now.plusSeconds(299), 300_999))
        assertFalse(warning.fresh(now.plusSeconds(300), 300_999))
        assertNull(warning.afterUnlink(now.plusSeconds(299), 301_000))
        assertNull(read(weather()).afterUnlink(now, 1000))
        assertNull(read(traffic(incident()), ConditionService.Traffic).afterUnlink(now, 1000))
    }

    @Test fun unavailableStatesDoNotMakeClaimsAboutTraffic() {
        for (state in listOf("unavailable", "stale", "uncovered")) {
            val reply = JSONObject().put("service","traffic").put("region",entry.region)
                .put("editionDigest",entry.digest).put("status",state)
            val result = read(reply, ConditionService.Traffic)
            assertNull(result.delaySeconds)
            assertNull(result.observedAt)
        }
    }
}
