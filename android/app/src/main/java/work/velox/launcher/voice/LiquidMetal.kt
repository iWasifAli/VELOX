package work.velox.launcher.voice

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

internal enum class VoicePhase { Listening, Thinking, Replying }

// A small orthographic surface with moving ridges. Render off the UI thread.
// The same floating-point math works on Android 9 panels without a shader runtime.
internal class LiquidMetal(val size: Int) {
    val pixels = IntArray(size * size)

    fun render(seconds: Float, energy: Float, violet: Float) {
        val t = seconds
        val swell = .065f + .042f * energy
        val a = sin(t * 1.6f) * swell
        val b = cos(t * 1.6f) * swell
        val c = sin(t * 2.3f + .6f) * .055f
        val d = cos(t * 2.3f + .6f) * .055f
        val l = sin(t * 1.3f) * .36f
        val k = cos(t * 1.1f) * .32f
        val step = 2f / (size * (.72f + energy * .078f))
        val red = .04f + .61f * violet
        val green = .85f - .54f * violet
        for (row in 0 until size) {
            val y = (row - (size - 1) * .5f) * step
            for (col in 0 until size) {
                val x = (col - (size - 1) * .5f) * step
                val index = row * size + col
                val xy = 2f * x * y
                val diff = x * x - y * y
                val u = x + a * diff + b * xy + c * y
                val v = y + b * diff - a * xy + d * x
                val depth = 1f - u * u - v * v
                if (depth < 0f) {
                    val glow = (1f + depth * 1.65f).coerceAtLeast(0f)
                    // At loud peaks the halo can reach a side of the bitmap. Ease it
                    // to transparent there so the square is invisible on any theme.
                    val inset = minOf(minOf(row, col), size - 1 - maxOf(row, col))
                    val edge = (inset * 14f / size).coerceAtMost(1f)
                    val fade = edge * edge * (3f - 2f * edge)
                    pixels[index] = rgba(red, green, 1f, glow * glow * .27f * fade)
                    continue
                }
                // Derivatives of the distorted silhouette and the raised fluid folds.
                val z = sqrt(depth)
                val dx = 2 * (a * x + b * y)
                val dy = 2 * (b * x - a * y)
                val nx = u * (1f + dx) + v * (dy + d) + z * (.76f * xy + l * y - k * x)
                val ny = v * (1f - dx) + u * (dy + c) + z * (.76f * diff + l * x + k * y)
                val f = 2f * z / (nx * nx + ny * ny + depth)
                val rx = f * nx
                val ry = f * ny
                val rz = f * z - 1f
                // A curved studio horizon, two strip lights and a softbox.
                val h = ry + .38f * rx + .26f * rz + l * rx * rx - k
                val strip = 1f / (1f + 200f * (h + .53f) * (h + .53f))
                val line = 1f / (1f + 850f * (h - .47f) * (h - .47f))
                val key = (.55f - .4f * rx - .60f * ry + .28f * rz).coerceIn(0f, 1f)
                val rim = 1f - z
                val horizon = (.52f - 9f * (h + .52f)).coerceIn(0f, 1f)
                val softbox = horizon * (1.2f + h).coerceIn(0f, 1f)
                val reflection = .015f + .23f * key + .87f / (1f + 9f * abs(h - .55f)) +
                    .45f * rim + .55f * softbox + .28f * strip
                val white = .74f * strip + .72f * line + .66f * rim * rim * rim +
                    .92f * key * key * key * softbox + .21f * softbox
                pixels[index] = rgba(red * reflection + white, green * reflection + white,
                    reflection + white, (.27f + depth / (step * 2f)).coerceAtMost(1f))
            }
        }
    }

    private fun rgba(r: Float, g: Float, b: Float, a: Float) =
        ((255 * a).toInt() shl 24) or ((255 * r).toInt().coerceAtMost(255) shl 16) or
            ((255 * g).toInt().coerceAtMost(255) shl 8) or (255 * b).toInt().coerceAtMost(255)
}

// Smooth the handoff without tying the animation speed to the panel frame rate.
internal class OrbMotion(initial: VoicePhase) {
    private var time = 0f
    private var energy = 0f
    private var violet = if (initial == VoicePhase.Listening) 0f else 1f

    fun advance(phase: VoicePhase, level: Float, elapsed: Float, animate: Boolean) {
        val tint = if (phase == VoicePhase.Listening) 0f else 1f
        if (!animate) {
            time = if (phase == VoicePhase.Replying) 1.3f else 0f
            energy = 0f
            violet = tint
            return
        }
        val dt = elapsed.coerceIn(0f, .1f)
        val target = when (phase) {
            VoicePhase.Listening -> level
            VoicePhase.Thinking -> .12f + .09f * sin(time * 4f)
            VoicePhase.Replying -> maxOf(level, .37f + .19f * sin(time * 5f))
        }
        energy += (target - energy) * (dt * if (target > energy) 13f else 6f).coerceAtMost(1f)
        violet += (tint - violet) * (dt * 9f).coerceAtMost(1f)
        time += dt * (if (phase == VoicePhase.Thinking) .63f else .40f + energy * 1.18f)
    }

    fun draw(surface: LiquidMetal) = surface.render(time, energy, violet)
}
