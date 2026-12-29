package work.velox.launcher.navigation

import org.json.JSONArray

// Only APK-bundled entries and manifests can authorize public region downloads.
// Retain older approved manifests while their editions remain supported.
internal class MapOffer(val label: String, val base: String, val region: Region) {
    val id get() = region.entry.region
    init {
        require(label.isNotBlank() && label == label.trim() && label.length <= 88 &&
            label.none { it.isISOControl() || it in '\u202a'..'\u202e' || it in '\u2066'..'\u2069' })
        RegionSource(base, region) { false }
    }
}

internal fun mapCatalog(
    source: String, version: Int, manifest: (String) -> ByteArray
): List<MapOffer> {
    val rows = JSONArray(source)
    val seen = mutableSetOf<Pair<String, Int>>()
    return List(rows.length()) { i ->
        val row = rows.getJSONObject(i)
        val entry = CatalogEntry(row.getString("region"), row.get("edition") as Int, row.getString("sha256"))
        require(seen.add(entry.region to entry.edition))
        val pack = entry.verify(manifest(entry.digest + ".json"), version)
        MapOffer(row.getString("label"), row.getString("base"), pack)
    }
}

internal fun List<MapOffer>.latest() = groupBy { it.id }.values.map { offers ->
    offers.maxBy { it.region.edition }
}.sortedBy { it.label }
