package work.velox.launcher.garage

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint as Ink
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.nativeCanvas
import androidx.core.graphics.BitmapCompat
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.tan
import work.velox.launcher.OpeningLight
import work.velox.launcher.OPENING_MS
import work.velox.launcher.phase

// Keep most of the revolution visible after the emblem clears. This distance is
// never added to vehicle motion, the speedometer, navigation or trip recording.
internal val Float.startupTurns get() = phase(.20f, .96f)
// Hold the lamps dark for 84 ms so even a 15 fps panel can show two pulses.
internal val Float.headlightPower get() =
    phase(.47f, .56f) * (1f - phase(.60f, .655f)) +
        phase(.705f, .76f) * (1f - phase(.83f, .96f))

private data class Rim(val x: Float, val y: Float, val rx: Float, val ry: Float)
// Project the printed face along the slope of the blank bumper bracket.
private class Bumper(val x: Float, val y: Float, width: Float, height: Float, drop: Float) {
    private val slope = drop / width
    private val face = RectF(0f, 0f, width, height)

    fun draw(c: Canvas, plate: Bitmap, ink: Ink) {
        c.save()
        c.translate(x, y)
        c.skew(0f, slope)
        c.drawBitmap(plate, null, face, ink)
        c.restore()
    }
}

private data class PosterMounts(
    val front: Rim, val rear: Rim, val badge: Offset, val near: Offset, val far: Offset, val plate: Bumper
)

// The bundled posters all use the same 920 × 543 canvas. Coordinates are in
// half-resolution design units, including transparent margins. Do not guess
// attachment points for an unknown asset.
private val posters = mapOf(
    "civic-x" to PosterMounts(Rim(188.5f,190f,18f,22f), Rim(366.5f,161.5f,13f,19f),
        Offset(65f,160.5f), Offset(100f,164f), Offset(43f,151f), Bumper(54f, 172.5f, 21f, 17f, 4.5f)),
    "corolla-2011" to PosterMounts(Rim(196.5f,193f,17f,22f), Rim(364f,163.5f,12f,18f),
        Offset(72.5f,156f), Offset(123f,162f), Offset(49f,148f), Bumper(55f, 173.5f, 29.5f, 14.5f, 6.5f)),
    "cultus-2007" to PosterMounts(Rim(192f,198f,19f,23f), Rim(386f,169f,14f,19f),
        Offset(64f,160f), Offset(104f,168f), Offset(40f,151f), Bumper(49f, 174.5f, 23.5f, 18.5f, 5.5f)),
    "coupe" to PosterMounts(Rim(178f,193f,22f,25f), Rim(375f,156f,17f,21f),
        Offset(60f,169f), Offset(95f,179f), Offset(39f,153f), Bumper(50f, 176f, 18f, 9f, 8.5f)),
    "hatchback" to PosterMounts(Rim(179f,210f,22f,25f), Rim(379f,171f,17f,21f),
        Offset(62f,173f), Offset(96f,182f), Offset(40f,157f), Bumper(50f, 181.5f, 19f, 9.5f, 10f)),
    "pickup" to PosterMounts(Rim(167f,203f,21f,24f), Rim(364f,164f,16f,21f),
        Offset(58f,165f), Offset(86f,175f), Offset(38f,150f), Bumper(50f, 174.5f, 16.5f, 9f, 8.5f)),
    "sedan" to PosterMounts(Rim(172f,198f,21f,24f), Rim(370f,159f,16f,20f),
        Offset(59f,166f), Offset(92f,176f), Offset(40f,153f), Bumper(50f, 176.5f, 17f, 9f, 8.5f)),
    "suv" to PosterMounts(Rim(175f,206f,23f,26f), Rim(373f,167f,18f,22f),
        Offset(57f,166f), Offset(90f,180f), Offset(38f,155f), Bumper(50f, 177f, 18f, 9.5f, 9f)),
    "van" to PosterMounts(Rim(174f,219f,18f,21f), Rim(372f,177f,15f,18f),
        Offset(58f,184f), Offset(88f,195f), Offset(39f,168f), Bumper(51f, 193f, 17f, 9f, 9f)),
    "wagon" to PosterMounts(Rim(174f,199f,20f,22f), Rim(370f,162f,16f,20f),
        Offset(61f,169f), Offset(92f,177f), Offset(41f,155f), Bumper(50f, 177.5f, 17f, 8.5f, 8.5f))
)

private fun gradient(vararg colors: Int) = Ink(Ink.ANTI_ALIAS_FLAG).apply {
    shader = RadialGradient(0f, 0f, 1f, colors, null, Shader.TileMode.CLAMP)
}

private class IgnitionLight {
    private val beam = gradient(0xFFFFFFFF.toInt(), 0xD2D9F6FF.toInt(), 0x528DC9FF, 0x1173ACFC, 0x0073ACFC)
    private val mist = gradient(0xFFD5E0EA.toInt(), 0xBBBBC6D2.toInt(), 0x00A3B4C4)
    private fun Canvas.pool(x: Float, y: Float, w: Float, h: Float, paint: Ink, alpha: Float) {
        save()
        translate(x, y)
        scale(w, h)
        paint.alpha = (alpha * 255).toInt().coerceIn(0, 255)
        drawCircle(0f, 0f, 1f, paint)
        restore()
    }

    fun draw(c: Canvas, t: Float, front: Offset, near: Offset, far: Offset, unit: Float) {
        val power = t.headlightPower
        if (power > 0f) {
            // Small white projectors, an anamorphic streak and a soft pool on the road.
            for (side in 0..1) {
                val light = if (side == 0) near else far
                val u = if (side == 0) unit else unit * .7f
                c.pool(light.x, light.y, 42*u, 31*u, beam, power * .82f)
                c.pool(light.x, light.y, 66*u, 2.2f*u, beam, power)
                c.pool(light.x, light.y, 12*u, 7*u, beam, power)
                val roadX = (light.x - 29*u).coerceAtLeast(30*u)
                c.pool(roadX, front.y - 5*u, min(80*u, roadX), 10*u, beam, power * .33f)
            }
        }
        // Alternate a low trail with rising wisps. As each one lifts it slows
        // down horizontally, leaving fresh smoke at the contact patch.
        for (i in 0..16) {
            val age = (t - .38f - .016f * i) / .35f
            if (age !in 0f..1f) continue
            val lift = i % 3
            val alpha = age.phase(0f, .21f) * (1f - age.phase(.44f, 1f))
            val x = front.x + unit * age * (92 + 14 * (i % 5) - age * (20 + 10 * lift))
            val y = front.y - unit * (age * age * (12 + 33 * lift) + 2 + i % 5)
            val radius = unit * (6 + age * (21 + 4 * (i % 4)))
            c.pool(x, y, radius, radius * (.46f + .23f * lift), mist, alpha * .46f)
        }
    }
}

// Average the chrome highlights before fitting the tiny grille, off the UI thread.
// A decoder can omit the color space. Canvas can still fit the original safely.
internal fun Bitmap.grilleMark(): Bitmap =
    if (colorSpace == null) this else BitmapCompat.createScaledBitmap(this, 48, 32, null, true)

internal fun Modifier.posterDetails(
    asset: String, photo: Bitmap, badge: Bitmap?, opening: OpeningLight?, plate: Bitmap?
): Modifier {
    val mounts = posters[asset] ?: return this
    if (badge == null && opening == null && plate == null) return this
    return drawWithCache {
        val k = min(size.width / 460f, size.height / 271.5f)
        val ink = Ink(Ink.ANTI_ALIAS_FLAG or Ink.FILTER_BITMAP_FLAG)
        val body = RectF(0f, 0f, 460f, 271.5f)
        val mount = RectF(-9f, -6.4f, 9f, 6.4f)
        val symbol = RectF(-11.2f, -6.4f, 11.2f, 6.4f)
        val disk = Path().apply { addCircle(0f, 0f, 1f, Path.Direction.CW) }
        val light = if (opening != null) IgnitionLight() else null

        // Undo the wheel plane's foreshortening before spinning its own spokes.
        // Both the clip and the axle stay fixed in body space.
        fun wheel(c: Canvas, rim: Rim, angle: Float) {
            c.save()
            c.translate(rim.x, rim.y)
            c.skew(-.12f, 0f)
            c.scale(rim.rx, rim.ry)
            c.clipPath(disk)
            c.rotate(angle)
            c.scale(1f / rim.rx, 1f / rim.ry)
            c.skew(.12f, 0f)
            c.translate(-rim.x, -rim.y)
            c.drawBitmap(photo, null, body, ink)
            c.restore()
        }
        onDrawWithContent {
            drawContent()
            if (k <= 0f) return@onDrawWithContent
            val c = drawContext.canvas.nativeCanvas
            c.save()
            c.translate((size.width - 460*k) * .5f, (size.height - 271.5f*k) * .5f)
            c.scale(k, k)
            val t = opening?.fraction?.value ?: 0f
            val turn = t.startupTurns
            if (turn > 0f && turn < 1f) {
                wheel(c, mounts.front, -360 * turn)
                wheel(c, mounts.rear, -360 * turn)
            }
            if (badge != null) {
                c.save()
                c.translate(mounts.badge.x, mounts.badge.y)
                c.rotate(12f)
                ink.color = 0xFF10151B.toInt()
                c.drawRoundRect(mount, 3f, 3f, ink)
                c.drawBitmap(badge, null, symbol, ink)
                c.restore()
            }
            if (plate != null) mounts.plate.draw(c, plate, ink)
            val front = mounts.front
            light?.draw(c, t, Offset(front.x, front.y + 1.37f * front.ry), mounts.near, mounts.far, 1f)
            c.restore()
        }
    }
}

// Match Studio.aimCamera in the actual viewport so the flares and smoke stay
// attached as the 3D camera settles, even when its render buffer is downscaled.
internal fun Modifier.liveIgnition(asset: String, model: HomeOptics?, opening: OpeningLight): Modifier {
    if (model == null) return this
    val contact = frontContact(asset) ?: return this
    return drawWithCache {
        if (size.minDimension <= 0f) return@drawWithCache onDrawBehind {}
        val effects = IgnitionLight()
        val tangent = tan(Math.toRadians(12.0))
        val focal = size.height * .5 / tangent
        val distance = 1.25 * model.extent / (tangent * min(1.8, size.width.toDouble() / size.height))
        val unit = (focal / distance * model.extent / 180).toFloat()
        onDrawBehind {
            val t = opening.fraction.value
            if (t <= .38f || t >= .99f) return@onDrawBehind
            val yaw = RenderTier.Full.yaw((t * OPENING_MS).toLong())
            val s = sin(yaw)
            val c = cos(yaw)
            fun project(x: Float, y: Float, z: Float): Offset {
                val dx = x - model.centerX
                val dy = y - model.centerY
                val along = dx * s + z * c
                val k = focal / (distance - along * cos(.22) - dy * sin(.22))
                return center + Offset((k * (dx * c - z * s)).toFloat(),
                    (k * (along * sin(.22) - dy * cos(.22))).toFloat())
            }
            effects.draw(drawContext.canvas.nativeCanvas, t,
                project(contact.first, 0f, contact.second),
                project(model.x, model.y, model.z), project(model.x, model.y, -model.z), unit)
        }
    }
}
