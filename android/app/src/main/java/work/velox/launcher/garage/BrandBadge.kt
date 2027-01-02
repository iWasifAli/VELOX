package work.velox.launcher.garage

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.IOException
import java.nio.ByteBuffer
import org.json.JSONObject

// Catalog makes map to local, transparent 3:2 textures. Absent artwork leaves
// the body bare. The driver's optional text label is a separate overlay.
private fun Context.emblem(make: String, personal: VehicleEmblem?): ByteArray? {
    personal?.artwork?.let { return it }
    if (make.isBlank() || make.any { !it.isLetterOrDigit() && it != ' ' && it != '-' }) return null
    return try {
        assets.open("garage/emblems/$make.png").use { it.readBytes() }
    } catch (_: IOException) { null }
}

internal fun Context.brandBadgeImage(make: String, personal: VehicleEmblem? = null): Bitmap? =
    emblem(make, personal)?.let { BitmapFactory.decodeByteArray(it, 0, it.size) }

internal fun Context.brandBadgeModel(asset: String, make: String, personal: VehicleEmblem? = null): ByteBuffer? {
    val image = emblem(make, personal) ?: return null
    val mounts = try {
        assets.open("garage/badges.json").bufferedReader().use {
            JSONObject(it.readText()).optJSONObject(asset)
        }
    } catch (_: IOException) { null }
    // Both ends share a texture and outward-facing UVs. The alpha mask in
    // plateMesh cuts out the silhouette, including holes in the symbol.
    return mounts?.let { plateMesh(it, image) }
}
