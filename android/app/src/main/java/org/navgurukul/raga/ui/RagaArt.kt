package org.navgurukul.raga.ui

import androidx.compose.foundation.Canvas
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.runtime.Composable
import kotlin.math.PI
import kotlin.math.sin

/**
 * Tile artwork, drawn rather than downloaded.
 *
 * A port of the web app's generator, and the same two ideas: the palette comes
 * from the hour the raga belongs to, and the composition comes from the raga's
 * character. Everything is seeded from the raga's own name, so a given raga
 * always draws the same picture and no image files ship with the app.
 */
private val Skies: List<Triple<Color, Color, Color>> = listOf(
    Triple(Color(0xFF3B2A4D), Color(0xFFFF9A6B), Color(0xFFFFD9B8)), // 0 Early Morning
    Triple(Color(0xFF8A5A1A), Color(0xFFFFC24B), Color(0xFFFFE9A8)), // 1 Morning
    Triple(Color(0xFF14506E), Color(0xFF57C7FF), Color(0xFFCDEEFF)), // 2 Late Morning
    Triple(Color(0xFF14453A), Color(0xFF4FD1C5), Color(0xFFD8F5EF)), // 3 Afternoon
    Triple(Color(0xFF7A2412), Color(0xFFFF7241), Color(0xFFFFC59E)), // 4 Dusk
    Triple(Color(0xFF2B1B52), Color(0xFFB58CFF), Color(0xFFE6D9FF)), // 5 Evening
    Triple(Color(0xFF111A3D), Color(0xFF6F8CFF), Color(0xFFC3CDFF)), // 6 Night
    Triple(Color(0xFF0B0A1C), Color(0xFF8A7DFF), Color(0xFFB9B2FF)), // 7 Late Night
)

/** 0 = on the horizon, 1 = top of the frame. */
private val DiscHeight = listOf(0.14f, 0.42f, 0.78f, 0.66f, 0.20f, 0.46f, 0.70f, 0.30f)

enum class Character { DAWN, GRAVE, ASCETIC, MONSOON, ROMANTIC, BRIGHT, PLAYFUL, SPRING, YEARNING }

private val RagaCharacter: Map<String, Character> = buildMap {
    listOf("Bhairav", "Bhairavi", "Mishra Bhairavi", "Sindhi Bhairavi", "Jangla Bhairavi",
        "Nat Bhairav", "Ahir Bhairav", "Ramkali", "Jogiya", "Lalit", "Bhankar",
        "Kalingada", "Vibhas", "Gunkali", "Bhatiyar").forEach { put(it, Character.DAWN) }
    listOf("Darbari Kanada", "Malkauns", "Sampurna Malkauns", "Todi", "Miyan ki Todi",
        "Gujari Todi", "Bilaskhani Todi", "Adana", "Nayaki Kanada", "Kaunsi Kanada",
        "Multani", "Asavari", "Jaunpuri", "Chandrakauns", "Desi").forEach { put(it, Character.GRAVE) }
    listOf("Megh", "Miyan ki Malhar", "Gaud Malhar", "Desh", "Malhar")
        .forEach { put(it, Character.MONSOON) }
    listOf("Basant", "Bahar").forEach { put(it, Character.SPRING) }
    listOf("Marwa", "Puriya", "Shri", "Puriya Dhanashri", "Puriya Kalyan", "Sohni")
        .forEach { put(it, Character.ASCETIC) }
    listOf("Khamaj", "Piloo", "Mishra Piloo", "Jhinjhoti", "Tilak Kamod", "Kafi",
        "Mishra Kafi", "Pahadi", "Gara", "Dhani", "Sindhura", "Mishra Gara")
        .forEach { put(it, Character.PLAYFUL) }
    listOf("Bilawal", "Alhaiya Bilawal", "Shankara", "Hansadhwani", "Deshkar", "Bhupali",
        "Shuddh Kalyan", "Shuddh Sarang", "Gaud Sarang", "Brindavani Sarang", "Durga",
        "Devgiri Bilawal", "Madhyamavati").forEach { put(it, Character.BRIGHT) }
    listOf("Yaman", "Yaman Kalyan", "Bihag", "Maru Bihag", "Kedar", "Nand", "Hameer",
        "Kamod", "Chhayanat", "Rageshri", "Bageshri", "Jaijaiwanti", "Kalavati")
        .forEach { put(it, Character.ROMANTIC) }
    listOf("Bhimpalasi", "Madhuvanti", "Patdeep", "Charukeshi", "Kirwani", "Jog",
        "Jogkauns", "Chandranandan").forEach { put(it, Character.YEARNING) }
}

private val FallbackByPrahar = listOf(
    Character.DAWN, Character.GRAVE, Character.BRIGHT, Character.YEARNING,
    Character.ASCETIC, Character.ROMANTIC, Character.ROMANTIC, Character.GRAVE,
)

fun characterOf(name: String, prahar: Int): Character =
    RagaCharacter[name] ?: FallbackByPrahar.getOrElse(prahar) { Character.ROMANTIC }

/** FNV-1a, so the same name always seeds the same picture. */
private fun seedOf(s: String): Int {
    var h = -2128831035
    for (ch in s) {
        h = h xor ch.code
        h *= 16777619
    }
    return h
}

/** Small deterministic PRNG. */
private class Rng(seed: Int) {
    private var a = if (seed == 0) 1 else seed
    fun next(): Float {
        a += -1640531527
        var t = a xor (a ushr 15)
        t *= 1 or a
        t = (t + ((t xor (t ushr 7)) * (61 or t))) xor t
        return ((t xor (t ushr 14)).toLong() and 0xFFFFFFFFL).toFloat() / 4294967296f
    }
}

@Composable
fun RagaArt(name: String, prahar: Int, modifier: Modifier = Modifier) {
    val safePrahar = if (prahar in Skies.indices) prahar else 5
    val character = characterOf(name, safePrahar)
    Canvas(modifier) { drawRagaArt(name, safePrahar, character) }
}

/**
 * The same picture as an off-screen bitmap, for places Compose doesn't draw:
 * the lock screen and the media notification, so they match the app.
 */
fun ragaArtBitmap(name: String, prahar: Int, width: Int = 640, height: Int = 640): ImageBitmap {
    val safePrahar = if (prahar in Skies.indices) prahar else 5
    val bitmap = ImageBitmap(width, height)
    CanvasDrawScope().draw(
        density = Density(1f),
        layoutDirection = LayoutDirection.Ltr,
        canvas = androidx.compose.ui.graphics.Canvas(bitmap),
        size = Size(width.toFloat(), height.toFloat()),
    ) { drawRagaArt(name, safePrahar, characterOf(name, safePrahar)) }
    return bitmap
}

private fun DrawScope.drawRagaArt(name: String, prahar: Int, character: Character) {
    val rng = Rng(seedOf(name))
    val (deep, mid, light) = Skies[prahar]
    val w = size.width
    val h = size.height

    drawRect(Brush.verticalGradient(listOf(deep, mid, light), startY = 0f, endY = h))

    // Sun or moon, at the height the hour implies.
    val cy = h - DiscHeight[prahar] * h * 0.9f
    val cx = w * (0.2f + rng.next() * 0.6f)
    val r = h * (0.10f + rng.next() * 0.07f)
    if (prahar >= 5) {
        // A crescent: the disc with a second one bitten out of it.
        drawCircle(light.copy(alpha = 0.92f), r, Offset(cx, cy))
        drawCircle(deep, r, Offset(cx + r * 0.55f, cy - r * 0.3f))
    } else {
        drawCircle(light.copy(alpha = 0.18f), r * 1.9f, Offset(cx, cy))
        drawCircle(light.copy(alpha = 0.9f), r, Offset(cx, cy))
    }

    when (character) {
        Character.DAWN -> {
            for (i in 0 until 9) {
                val angle = (PI / 8 * i + PI).toFloat()
                drawLine(
                    color = light.copy(alpha = (0.45f - i * 0.04f).coerceAtLeast(0.05f)),
                    start = Offset(cx, cy),
                    end = Offset(cx + kotlin.math.cos(angle) * w, cy + sin(angle) * w),
                    strokeWidth = h * 0.012f,
                )
            }
            horizon(rng, deep, 2, 0.72f, 0.7f)
        }
        Character.GRAVE -> {
            drawRect(Color(0xFF0D0D10).copy(alpha = 0.30f))
            horizon(rng, deep, 2, 0.60f, 1.25f)
            val mx = w * (0.2f + rng.next() * 0.6f)
            val mw = w * 0.055f
            val mh = h * (0.4f + rng.next() * 0.22f)
            drawRect(
                color = Color(0xFF0D0D10).copy(alpha = 0.92f),
                topLeft = Offset(mx - mw / 2, h - mh),
                size = Size(mw, mh),
            )
        }
        Character.ASCETIC -> {
            val x = w * (0.2f + rng.next() * 0.6f)
            drawLine(
                Color(0xFF0D0D10).copy(alpha = 0.85f),
                Offset(x, h), Offset(x, h * 0.16f),
                strokeWidth = w * 0.022f,
            )
            drawRect(
                Color(0xFF0D0D10).copy(alpha = 0.8f),
                topLeft = Offset(0f, h * 0.82f),
                size = Size(w, h * 0.18f),
            )
        }
        Character.MONSOON -> {
            for (i in 0 until 4) {
                drawCircle(
                    Color(0xFF0D0D10).copy(alpha = 0.5f),
                    radius = h * (0.10f + rng.next() * 0.09f),
                    center = Offset(rng.next() * w, h * (0.08f + rng.next() * 0.2f)),
                )
            }
            for (i in 0 until 16) {
                val x = rng.next() * w
                val y = h * (0.2f + rng.next() * 0.5f)
                drawLine(
                    light.copy(alpha = 0.45f),
                    Offset(x, y), Offset(x - w * 0.025f, y + h * 0.13f),
                    strokeWidth = h * 0.009f,
                )
            }
            horizon(rng, deep, 2, 0.74f, 0.6f)
        }
        Character.SPRING -> {
            horizon(rng, deep, 2, 0.74f, 0.8f)
            for (i in 0 until 12) {
                drawCircle(
                    light.copy(alpha = 0.3f + rng.next() * 0.4f),
                    radius = h * (0.015f + rng.next() * 0.014f),
                    center = Offset(rng.next() * w, rng.next() * h * 0.8f),
                )
            }
        }
        Character.PLAYFUL -> {
            horizon(rng, deep, 1, 0.80f, 0.5f)
            val y0 = h * 0.55f
            val amp = h * (0.09f + rng.next() * 0.07f)
            val path = Path().apply {
                moveTo(0f, y0)
                for (i in 1..4) {
                    val x = w / 4 * i
                    quadraticBezierTo(
                        x - w / 8, y0 + if (i % 2 == 0) amp else -amp, x, y0,
                    )
                }
            }
            drawPath(path, light.copy(alpha = 0.6f), style = stroke(h * 0.022f))
        }
        Character.BRIGHT -> {
            for (i in 0 until 3) {
                val px = w / 3 * i + rng.next() * w * 0.15f
                val pw = w * (0.2f + rng.next() * 0.18f)
                val ph = h * (0.28f + rng.next() * 0.3f)
                val peak = Path().apply {
                    moveTo(px - pw / 2, h)
                    lineTo(px, h - ph)
                    lineTo(px + pw / 2, h)
                    close()
                }
                drawPath(peak, if (i == 2) Color(0xFF0D0D10).copy(alpha = 0.82f) else deep.copy(alpha = 0.6f))
            }
        }
        Character.ROMANTIC -> {
            for (i in 0 until 3) {
                val y = h * (0.42f + i * 0.1f)
                val amp = h * (0.11f - i * 0.025f)
                val path = Path().apply {
                    moveTo(0f, y)
                    for (k in 1..3) {
                        val x = w / 3 * k
                        quadraticBezierTo(x - w / 6, y - amp, x, y)
                    }
                }
                drawPath(path, light.copy(alpha = 0.4f - i * 0.09f), style = stroke(h * (0.022f - i * 0.005f)))
            }
            horizon(rng, deep, 2, 0.72f, 0.85f)
        }
        Character.YEARNING -> {
            horizon(rng, deep, 2, 0.70f, 0.9f)
            val y1 = h * (0.2f + rng.next() * 0.2f)
            drawLine(
                light.copy(alpha = 0.5f),
                Offset(-4f, y1), Offset(w + 4f, y1 + h * 0.25f),
                strokeWidth = h * 0.018f,
            )
        }
    }
}

private fun stroke(width: Float) =
    androidx.compose.ui.graphics.drawscope.Stroke(width = width)

/** Layered hills whose crests come from the seeded PRNG. */
private fun DrawScope.horizon(rng: Rng, deep: Color, layers: Int, baseFrac: Float, ampScale: Float) {
    val w = size.width
    val h = size.height
    for (layer in 0 until layers) {
        val base = h * (baseFrac + layer * 0.15f)
        val amp = h * (0.08f + rng.next() * 0.14f) * (1 - layer * 0.35f) * ampScale
        val path = Path().apply {
            moveTo(0f, h)
            lineTo(0f, base)
            val steps = 4
            for (i in 1..steps) {
                val x = w / steps * i
                val y = base - amp * sin(rng.next() * 2f * PI.toFloat() + i)
                quadraticBezierTo(x - w / (steps * 2), y - amp * 0.6f, x, y)
            }
            lineTo(w, h)
            close()
        }
        drawPath(
            path,
            if (layer == 0) deep.copy(alpha = 0.55f) else Color(0xFF0D0D10).copy(alpha = 0.78f),
        )
    }
}
