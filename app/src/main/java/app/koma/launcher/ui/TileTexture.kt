package app.koma.launcher.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.sin

/** The textured tile styles. */
internal fun isMaterial(style: String) = style == "metal" || style == "wood" || style == "leather" || style == "carbon" || style == "marble" || style == "aurora" || style == "paper" || style == "concrete" || style == "ceramic" || style == "denim"

private fun cols(vararg v: Long) = v.map { Color(it) }

// Each material has a light-theme set (lighter, brighter) and a dark-theme set (deeper), so tiles suit the theme they sit in.
private val metalsL = cols(0xFFAEB8C4, 0xFFD2D4D7, 0xFFD8A58A, 0xFFD9C27E, 0xFFC3CAD2)
private val metalsD = cols(0xFF59626D, 0xFF6D7178, 0xFF8A5538, 0xFF8C7436, 0xFF3A4048)
private val woodsL = cols(0xFFD2A972, 0xFFE4C795, 0xFFB06A4C, 0xFF9C6D48, 0xFFEBD9B4)
private val woodsD = cols(0xFF8F6A3F, 0xFF54351F, 0xFF6E3B2A, 0xFF4A2A22, 0xFF2F231C)
private val leathersL = cols(0xFFC48B58, 0xFFE2CBA4, 0xFFB5654A, 0xFF8FA38A, 0xFF7F93B0)
private val leathersD = cols(0xFF7A4A2A, 0xFF26221F, 0xFF5A2327, 0xFF222E48, 0xFF2B4132)
private val carbonsL = cols(0xFFA5ABB3, 0xFF98A2AF, 0xFFAAA39B, 0xFF9AA8A2)
private val carbonsD = cols(0xFF1E2023, 0xFF171C24, 0xFF241F1B, 0xFF1B2220)
private val marblesL = cols(0xFFEDEBE6, 0xFFE3C7C1, 0xFFC6D6C8, 0xFFD3D8DE, 0xFFE6D9C3)
private val marblesD = cols(0xFF22252A, 0xFF2F4A3C, 0xFF6B4A4A, 0xFF39404A, 0xFF263042)
private val papersL = cols(0xFFF5EEDD, 0xFFD9BD94, 0xFFF2DCD5, 0xFFDDEBDD, 0xFFD9E6F2)
private val papersD = cols(0xFF3A3834, 0xFF3F342A, 0xFF3B2F33, 0xFF2F3A34, 0xFF2D3640)
private val concretesL = cols(0xFFC9C9C6, 0xFFB9BBBC, 0xFFD4CFC7, 0xFFBFC4C6)
private val concretesD = cols(0xFF55575A, 0xFF4A4D50, 0xFF5A5650, 0xFF464C50)
private val ceramicsL = cols(0xFFE07A5F, 0xFF5B86B8, 0xFF9DC3B0, 0xFFF1E6D3, 0xFFE9B949)
private val ceramicsD = cols(0xFFA9503A, 0xFF2D4F7C, 0xFF4F7F6C, 0xFF6F6657, 0xFFA77C1F)
private val denimsL = cols(0xFFA9C0DE, 0xFFBCCDE3, 0xFF9FB5C8, 0xFFB5BFD6)
private val denimsD = cols(0xFF27385A, 0xFF1F2E4A, 0xFF30415F, 0xFF22262E)
private val aurorasL = cols(0xFFEEF3FA, 0xFFF6EEF8, 0xFFEAF6F3, 0xFFFAF0EA)
private val aurorasD = cols(0xFF121826, 0xFF1C1424, 0xFF0F1E1F, 0xFF22141A)
// The three colours of each aurora, as hue sets.
private val auroraHues = listOf(
    cols(0xFF35D6FF, 0xFF8B6BFF, 0xFFFF5FB0),
    cols(0xFF3DE6A5, 0xFF2FB8D6, 0xFF5A7BFF),
    cols(0xFFFFB347, 0xFFFF6F91, 0xFFB07CFF),
    cols(0xFFFF6FB5, 0xFFFF9A5A, 0xFFFFD866),
)

/** Smooth, low-contrast cloudy noise as a repeating tile: random values smoothed several times (wrapping, so it has no seam). */
private fun softNoise(n: Int, passes: Int, gain: Float, cap: Float, rnd: java.util.Random): androidx.compose.ui.graphics.ShaderBrush {
    var a = FloatArray(n * n) { rnd.nextFloat() }
    repeat(passes) {
        val b = FloatArray(n * n)
        for (y in 0 until n) for (x in 0 until n) {
            var sum = 0f
            for (dy in -1..1) for (dx in -1..1) sum += a[((y + dy + n) % n) * n + (x + dx + n) % n]
            b[y * n + x] = sum / 9f
        }
        a = b
    }
    val mean = a.average().toFloat()
    var peak = 0.0001f
    for (v in a) peak = maxOf(peak, abs(v - mean))
    val ints = IntArray(n * n)
    for (i in a.indices) {
        val v = (a[i] - mean) / peak
        val al = (abs(v) * cap * gain).coerceAtMost(cap)
        val c = if (v > 0f) 255 else 0
        ints[i] = ((al * 255f).toInt() shl 24) or (c shl 16) or (c shl 8) or c
    }
    return androidx.compose.ui.graphics.ShaderBrush(
        androidx.compose.ui.graphics.ImageShader(
            android.graphics.Bitmap.createBitmap(ints, n, n, android.graphics.Bitmap.Config.ARGB_8888).asImageBitmap(),
            androidx.compose.ui.graphics.TileMode.Repeated, androidx.compose.ui.graphics.TileMode.Repeated,
        )
    )
}

/** The colours of a textured tile. [pick] chooses the material (it is the tile's usual colour slot), [tint] is a colour the person set. */
internal fun materialLook(style: String, pick: Int, tint: Color?, dark: Boolean): TileLook {
    val i = abs(pick)
    val list = when (style) {
        "metal" -> if (dark) metalsD else metalsL
        "wood" -> if (dark) woodsD else woodsL
        "leather" -> if (dark) leathersD else leathersL
        "carbon" -> if (dark) carbonsD else carbonsL
        "paper" -> if (dark) papersD else papersL
        "concrete" -> if (dark) concretesD else concretesL
        "ceramic" -> if (dark) ceramicsD else ceramicsL
        "denim" -> if (dark) denimsD else denimsL
        "aurora" -> if (dark) aurorasD else aurorasL
        else -> if (dark) marblesD else marblesL
    }
    var fill = list[i % list.size]
    // The tile's own colour leads: the material only shades it, so a red tile is red leather, red marble, red denim.
    if (tint != null) fill = lerp(fill, tint, when (style) { "metal" -> 0.62f; "carbon" -> 0.5f; "aurora" -> 0.55f; "concrete" -> 0.5f; "marble" -> 0.6f; else -> 0.74f })
    val light = if (style == "carbon") !dark else fill.luminance() > 0.4f
    val ink = when (style) {
        "metal" -> if (light) Color(0xFF1B1F24) else Color(0xFFF2F4F6)
        "wood" -> if (light) Color(0xFF2A1A10) else Color(0xFFF6EBDD)
        "leather" -> if (light) Color(0xFF2A1A10) else Color(0xFFF3E6D3)
        "carbon" -> if (light) Color(0xFF14171B) else Color(0xFFE8EBEF)
        "paper" -> if (light) Color(0xFF2B2824) else Color(0xFFEDE8DE)
        "concrete" -> if (light) Color(0xFF1E2022) else Color(0xFFEDEEEF)
        "ceramic" -> if (light) Color(0xFF2A1C16) else Color(0xFFFBF3E8)
        "denim" -> if (light) Color(0xFF14233B) else Color(0xFFEAF0FA)
        "aurora" -> if (light) Color(0xFF1B2030) else Color(0xFFF4F6FB)
        else -> if (light) Color(0xFF22252A) else Color(0xFFF2F2F0)
    }
    return TileLook(tint ?: fill, fill, ink)
}

/**
 * The panel behind the app drawer, made in one of the tile styles. Materials start from the page colour (not a tile colour), so the
 * drawer's text keeps reading well on them; "glass" is the frosted panel the drawer has always had.
 */
@androidx.compose.runtime.Composable
internal fun Modifier.drawerPanel(
    style: String, shape: androidx.compose.ui.graphics.Shape, ground: Color, line: Color, tone: Color, dark: Boolean, pick: Color? = null,
    transparency: Int = 42, tint: Int = 0, edge: Int = 50,
): Modifier {
    val cut = this.clip(shape)
    return when {
        // The default style: the page colour moved toward the tile colour by "tint", as see-through as "transparency" says, with an edge line.
        style == "default" -> cut.liquidGlass(shape, transparency > 0).background(lerp(ground, pick ?: tone, (tint / 100f) * (if (pick != null) 0.5f else 0.3f)).copy(alpha = 1f - transparency / 100f))
            .then(if (edge > 0) Modifier.border(1.dp, line.copy(alpha = (edge / 100f) * 0.35f), shape) else Modifier)
        isMaterial(style) -> {
            val look = materialLook(style, 0, pick ?: ground, dark)
            cut.background(look.fill).tileTexture(style, 11, look.fill.luminance() < 0.35f, pick ?: tone, shape, under = true)
        }
        else -> cut.background(ground).border(1.dp, line, shape)
    }
}

/** Every tile style, in the order they are offered. */
internal val TILE_STYLES = listOf(
    "default" to "DEFAULT", "metal" to "METAL", "wood" to "WOOD", "leather" to "LEATHER",
    "carbon" to "CARBON FIBRE", "marble" to "MARBLE", "aurora" to "AURORA", "paper" to "PAPER", "concrete" to "CONCRETE", "ceramic" to "CERAMIC", "denim" to "DENIM",
)

/**
 * The surface of a metal or wood tile, drawn over whatever the tile shows. It is clipped to the tile's rounded shape.
 * Metal: a turned-steel sheen (light and dark bands fanning out from the middle), fine brushing, and a crisp bevel.
 * Wood: broad tone bands, grain lines that start and stop, pores, sometimes a knot, a satin light and a darker edge.
 * [seed] makes every tile's pattern a little different.
 */
@androidx.compose.runtime.Composable
internal fun Modifier.tileTexture(
    style: String, seed: Int, fillDark: Boolean, accent: Color,
    shape: androidx.compose.ui.graphics.Shape = TileShape,
    under: Boolean = false,
): Modifier {
    // The same block for the same settings. A new lambda on every recompose made the whole texture be painted again each time
    // (every scroll tick in the drawer), which is what made textured panels lag.
    val block = androidx.compose.runtime.remember(style, seed, fillDark, accent, shape, under) { textureBlock(style, seed, fillDark, accent, shape, under) }
    return this.drawWithCache(block)
}

private fun textureBlock(
    style: String, seed: Int, fillDark: Boolean, accent: Color,
    shape: androidx.compose.ui.graphics.Shape, under: Boolean,
): androidx.compose.ui.draw.CacheDrawScope.() -> androidx.compose.ui.draw.DrawResult = {
    val w = size.width
    val h = size.height
    val dp = density
    // The shape's own outline, so panels with unequal corners are followed exactly; [corner] is its smallest radius, for the insets.
    val outline = shape.createOutline(size, layoutDirection, this)
    val clip = when (outline) {
        is androidx.compose.ui.graphics.Outline.Rounded -> Path().apply { addRoundRect(outline.roundRect) }
        is androidx.compose.ui.graphics.Outline.Generic -> outline.path
        is androidx.compose.ui.graphics.Outline.Rectangle -> Path().apply { addRect(outline.rect) }
    }
    val corner = (shape as? KomaShape)?.minRadius(size, dp)
        ?: (outline as? androidx.compose.ui.graphics.Outline.Rounded)?.roundRect?.let {
            minOf(it.topLeftCornerRadius.x, it.topRightCornerRadius.x, it.bottomLeftCornerRadius.x, it.bottomRightCornerRadius.x)
        }
        ?: 15.6.dp.toPx()
    val rnd = java.util.Random(seed.toLong() * 7919L + 13L)
    val metal = style == "metal"
    val wood = style == "wood"
    val white = Color.White
    val black = Color.Black

    // Fine lines, worked out once for this size.
    val lines = ArrayList<Triple<Path, Color, Float>>()
    // Wood only: broad, soft bands of lighter and darker wood.
    val bands = ArrayList<Triple<Float, Float, Color>>()
    // Wood only: pores, tiny dark dashes along the grain.
    val pores = ArrayList<Triple<Offset, Float, Float>>()

    if (metal) {
        // Brushing: dense hairlines of different length, light and dark.
        var y = 0.8f * dp
        while (y < h) {
            val x0 = rnd.nextFloat() * w * 0.45f
            val x1 = w - rnd.nextFloat() * w * 0.45f
            val light = rnd.nextFloat() < 0.55f
            val a = 0.025f + rnd.nextFloat() * 0.065f
            lines += Triple(Path().apply { moveTo(x0, y); lineTo(x1, y) }, (if (light) white else black).copy(alpha = a), (0.4f + rnd.nextFloat() * 0.6f) * dp)
            y += (1.1f + rnd.nextFloat() * 1.5f) * dp
        }
    } else if (wood) {
        for (i in 0 until 5) {
            val c = if (rnd.nextBoolean()) black else white
            bands += Triple(rnd.nextFloat() * h, (14f + rnd.nextFloat() * 30f) * dp, c.copy(alpha = 0.05f + rnd.nextFloat() * 0.07f))
        }
        var y = 2f * dp
        val step = 10f * dp
        while (y < h) {
            val amp = (1f + rnd.nextFloat() * 3.4f) * dp
            val freq = 0.005f + rnd.nextFloat() * 0.012f
            val phase = rnd.nextFloat() * 6.28f
            val drift = (rnd.nextFloat() - 0.5f) * 0.06f * w
            // Each grain line starts and stops somewhere, as real grain does.
            val x0 = if (rnd.nextFloat() < 0.5f) -step else rnd.nextFloat() * w * 0.5f
            val x1 = if (rnd.nextFloat() < 0.5f) w + step else w - rnd.nextFloat() * w * 0.5f
            val p = Path()
            var x = x0
            var first = true
            while (x <= x1) {
                val yy = y + amp * sin(phase + x * freq) + drift * (x / w)
                if (first) { p.moveTo(x, yy); first = false } else p.lineTo(x, yy)
                x += step
            }
            val dark = rnd.nextFloat() < 0.78f
            val a = if (dark) 0.05f + rnd.nextFloat() * 0.17f else 0.04f + rnd.nextFloat() * 0.07f
            lines += Triple(p, (if (dark) black else white).copy(alpha = a), (0.5f + rnd.nextFloat() * 1.2f) * dp)
            y += (2f + rnd.nextFloat() * 4f) * dp
        }
        val n = ((w * h) / (500f * dp * dp)).toInt().coerceIn(6, 140)
        for (i in 0 until n) pores += Triple(Offset(rnd.nextFloat() * w, rnd.nextFloat() * h), (2f + rnd.nextFloat() * 5f) * dp, 0.06f + rnd.nextFloat() * 0.10f)
    }

    // One knot, on wood tiles with room for it.
    val knot = wood && w > 120f * dp && h > 70f * dp && rnd.nextFloat() < 0.5f
    val kx = w * (0.2f + rnd.nextFloat() * 0.6f)
    val ky = h * (0.3f + rnd.nextFloat() * 0.4f)

    val centre = Offset(w / 2f, h / 2f)
    // Metal: soft vertical bands of light and shade, left to right, the way light slides over brushed steel. No centre point, so no cross.
    val fan = Brush.horizontalGradient(
        0f to white.copy(alpha = 0.16f), 0.18f to black.copy(alpha = 0.07f), 0.38f to white.copy(alpha = 0.18f),
        0.58f to black.copy(alpha = 0.06f), 0.8f to white.copy(alpha = 0.14f), 1f to black.copy(alpha = 0.10f),
        startX = 0f, endX = w,
    )
    // A soft diagonal glint across metal, or a satin light on wood.
    val glint = if (metal) Brush.linearGradient(
        0f to Color.Transparent, 0.3f to white.copy(alpha = 0.16f), 0.4f to Color.Transparent, 0.62f to white.copy(alpha = 0.08f), 1f to Color.Transparent,
        start = Offset(0f, 0f), end = Offset(w, h),
    ) else Brush.linearGradient(
        0f to white.copy(alpha = 0.12f), 0.45f to Color.Transparent, 1f to black.copy(alpha = 0.12f),
        start = Offset(0f, 0f), end = Offset(w, h),
    )
    // Edges a little darker than the middle, so the face feels slightly domed.
    val edge = Brush.radialGradient(
        0f to Color.Transparent, 0.7f to Color.Transparent, 1f to black.copy(alpha = if (metal) 0.16f else 0.24f),
        center = centre, radius = maxOf(w, h) * 0.78f,
    )
    // The bevel: a bright line along the top and left, a shaded one along the bottom and right.
    val rim = Brush.linearGradient(
        0f to white.copy(alpha = if (metal) 0.70f else 0.34f), 0.45f to Color.Transparent, 0.55f to Color.Transparent, 1f to black.copy(alpha = if (metal) 0.45f else 0.40f),
        start = Offset(0f, 0f), end = Offset(w, h),
    )

    // ---- the other styles' pieces, worked out once ----
    val leather = style == "leather"
    val carbon = style == "carbon"
    val marble = style == "marble"
    val aurora = style == "aurora"

    // Leather: pebbled grain, soft mottling, and a stitched seam inset from the edge.
    var leatherGrain: androidx.compose.ui.graphics.ShaderBrush? = null
    val creases = ArrayList<Path>()
    val mottle = ArrayList<Triple<Offset, Float, Color>>()
    val stitches = ArrayList<Pair<Offset, Offset>>()
    val seam = 5.5f * dp
    val thread = if (fillDark) Color(0xFFF1E3C8) else Color(0xFF4A2E18)
    if (leather) {
        // Fine, soft, irregular grain: random noise, smoothed twice (wrapping at the edges so the tile repeats without a seam),
        // then turned into faint light and dark. No dots or shapes, just an uneven surface.
        val n = (40f * dp).toInt().coerceAtLeast(24)
        var a = FloatArray(n * n) { rnd.nextFloat() }
        repeat(4) {
            val b = FloatArray(n * n)
            for (y in 0 until n) for (x in 0 until n) {
                var sum = 0f
                for (dy in -1..1) for (dx in -1..1) sum += a[((y + dy + n) % n) * n + (x + dx + n) % n]
                b[y * n + x] = sum / 9f
            }
            a = b
        }
        val mean = a.average().toFloat()
        val ints = IntArray(n * n)
        for (i in a.indices) {
            val v = (a[i] - mean) * 6f
            val al = (kotlin.math.abs(v) * 0.5f).coerceAtMost(0.055f)
            val c = if (v > 0f) 255 else 0
            ints[i] = ((al * 255f).toInt() shl 24) or (c shl 16) or (c shl 8) or c
        }
        leatherGrain = androidx.compose.ui.graphics.ShaderBrush(
            androidx.compose.ui.graphics.ImageShader(
                android.graphics.Bitmap.createBitmap(ints, n, n, android.graphics.Bitmap.Config.ARGB_8888).asImageBitmap(),
                androidx.compose.ui.graphics.TileMode.Repeated, androidx.compose.ui.graphics.TileMode.Repeated,
            )
        )
        // A few faint creases, where the hide has flexed.
        for (i in 0 until 0) {
            val p = Path()
            var x = rnd.nextFloat() * w * 0.4f
            var y = rnd.nextFloat() * h
            p.moveTo(x, y)
            val len = (40f + rnd.nextFloat() * 60f) * dp
            val end = x + len
            while (x < end) {
                x += 8f * dp
                y += (rnd.nextFloat() - 0.5f) * 5f * dp
                p.lineTo(x, y)
            }
            creases += p
        }
        for (i in 0 until 5) mottle += Triple(Offset(rnd.nextFloat() * w, rnd.nextFloat() * h), (30f + rnd.nextFloat() * 50f) * dp, (if (rnd.nextBoolean()) black else white).copy(alpha = 0.05f + rnd.nextFloat() * 0.05f))
        // Stitches: short slanted strokes spaced along a rounded rectangle.
        val path = Path().apply { addRoundRect(androidx.compose.ui.geometry.RoundRect(seam, seam, w - seam, h - seam, androidx.compose.ui.geometry.CornerRadius((corner - seam).coerceAtLeast(3f)))) }
        val pm = androidx.compose.ui.graphics.PathMeasure()
        pm.setPath(path, false)
        val total = pm.length
        val step = 6.5f * dp
        val count = (total / step).toInt().coerceAtLeast(1)
        val gap = total / count
        for (i in 0 until count) {
            val d = i * gap
            val pos = pm.getPosition(d)
            val tg = pm.getTangent(d)
            // Slant the stitch about 25 degrees off the seam, like thread passing through.
            val ca = 0.906f
            val sa = 0.423f
            val dx = tg.x * ca - tg.y * sa
            val dy = tg.x * sa + tg.y * ca
            val half = 1.9f * dp
            stitches += Offset(pos.x - dx * half, pos.y - dy * half) to Offset(pos.x + dx * half, pos.y + dy * half)
        }
    }

    // Carbon fibre: a 2x2 twill. Each fibre bundle is lit like a small cylinder (bright along its middle, dark at the sides),
    // and the diagonal of bundles gives the familiar ridges. Drawn once into a small tile, then repeated.
    val weave: androidx.compose.ui.graphics.ShaderBrush? = if (carbon) {
        val cell = (3.4f * dp).toInt().coerceAtLeast(3)
        val px = cell * 4
        val ints = IntArray(px * px)
        val lift = if (fillDark) 1f else 0.7f
        for (yy in 0 until px) for (xx in 0 until px) {
            val cx = xx / cell
            val cy = yy / cell
            val u = (xx % cell + 0.5f) / cell
            val v = (yy % cell + 0.5f) / cell
            // Twill: which direction the fibre runs here.
            val vertical = ((cx - cy) % 4 + 4) % 4 < 2
            val t = if (vertical) u else v
            val tube = 1f - abs(2f * t - 1f)
            val hi = (0.02f + 0.20f * tube * tube) * lift
            val lo = 0.30f * (1f - tube) * (1f - tube)
            val a = hi + lo * (1f - hi)
            val c = if (a > 0f) (255f * hi / a).toInt().coerceIn(0, 255) else 0
            ints[yy * px + xx] = ((a * 255f).toInt().coerceIn(0, 255) shl 24) or (c shl 16) or (c shl 8) or c
        }
        val bmp = android.graphics.Bitmap.createBitmap(ints, px, px, android.graphics.Bitmap.Config.ARGB_8888)
        androidx.compose.ui.graphics.ShaderBrush(
            androidx.compose.ui.graphics.ImageShader(bmp.asImageBitmap(), androidx.compose.ui.graphics.TileMode.Repeated, androidx.compose.ui.graphics.TileMode.Repeated)
        )
    } else null

    // Marble: a few veins that wander across the tile, each with a faint wide smudge beside it.
    val veins = ArrayList<Triple<Path, Float, Float>>()
    val veinColour = if (fillDark) white else Color(0xFF39414B)
    if (marble) {
        for (k in 0 until 3) {
            val p = Path()
            var x = -10f * dp
            var y = rnd.nextFloat() * h
            var ang = (rnd.nextFloat() - 0.5f) * 1.2f + 0.35f
            p.moveTo(x, y)
            while (x < w + 10f * dp) {
                ang += (rnd.nextFloat() - 0.5f) * 0.9f
                ang = ang.coerceIn(-0.9f, 1.2f)
                val len = (10f + rnd.nextFloat() * 16f) * dp
                x += kotlin.math.cos(ang) * len
                y += kotlin.math.sin(ang) * len
                p.lineTo(x, y)
            }
            veins += Triple(p, (if (k == 0) 1.6f else 0.8f) * dp, if (k == 0) 0.34f else 0.18f)
        }
    }

    val paper = style == "paper"
    val concrete = style == "concrete"
    val ceramic = style == "ceramic"
    val denim = style == "denim"

    // Paper: a scatter of fine fibres.
    val fibres = ArrayList<Path>()
    if (paper) {
        val n = ((w * h) / (700f * dp * dp)).toInt().coerceIn(8, 80)
        for (i in 0 until n) {
            val x = rnd.nextFloat() * w
            val y = rnd.nextFloat() * h
            val len = (4f + rnd.nextFloat() * 8f) * dp
            val ang = rnd.nextFloat() * 6.28f
            val bend = (rnd.nextFloat() - 0.5f) * 3f * dp
            fibres += Path().apply {
                moveTo(x, y)
                quadraticTo(x + kotlin.math.cos(ang) * len * 0.5f + bend, y + kotlin.math.sin(ang) * len * 0.5f - bend, x + kotlin.math.cos(ang) * len, y + kotlin.math.sin(ang) * len)
            }
        }
    }

    // Concrete, board-formed: poured against planks, so each board leaves its own tone and a faint wood grain, with a seam between boards.
    val cloud: androidx.compose.ui.graphics.ShaderBrush? = if (concrete) softNoise((72f * dp).toInt().coerceAtLeast(32), 6, 1.8f, 0.14f, rnd) else null
    val boardGap = 26f * dp
    val boardShift = rnd.nextFloat() * boardGap
    val boardTones = ArrayList<Triple<Float, Float, Color>>()
    val boardGrain = ArrayList<Pair<Path, Float>>()
    if (concrete) {
        var y = boardShift - boardGap
        while (y < h) {
            boardTones += Triple(y, boardGap, (if (rnd.nextBoolean()) black else white).copy(alpha = 0.02f + rnd.nextFloat() * 0.05f))
            for (g in 0 until 3) {
                val gy = y + boardGap * (0.2f + 0.3f * g + rnd.nextFloat() * 0.12f)
                val amp = (0.6f + rnd.nextFloat() * 1.6f) * dp
                val freq = 0.006f + rnd.nextFloat() * 0.01f
                val ph = rnd.nextFloat() * 6.28f
                val x0 = rnd.nextFloat() * w * 0.3f
                val x1 = w - rnd.nextFloat() * w * 0.3f
                val p = Path()
                var x = x0
                var first = true
                while (x <= x1) {
                    val yy = gy + amp * sin(ph + x * freq)
                    if (first) { p.moveTo(x, yy); first = false } else p.lineTo(x, yy)
                    x += 9f * dp
                }
                boardGrain += p to (0.04f + rnd.nextFloat() * 0.06f)
            }
            y += boardGap
        }
    }

    // Ceramic: the line where the glaze was dipped, wavering across the lower part of the tile.
    val dip = Path()
    val dipLine = Path()
    val dipY = h * 0.66f
    if (ceramic) {
        val ph1 = rnd.nextFloat() * 6.28f
        val ph2 = rnd.nextFloat() * 6.28f
        val amp = (3f + rnd.nextFloat() * 3f) * dp
        fun edgeY(x: Float) = dipY + amp * sin(ph1 + x * 0.012f) + amp * 0.5f * sin(ph2 + x * 0.031f)
        dip.moveTo(0f, edgeY(0f))
        dipLine.moveTo(0f, edgeY(0f))
        var x = 0f
        while (x <= w) { x += 6f * dp; dip.lineTo(x, edgeY(x)); dipLine.lineTo(x, edgeY(x)) }
        dip.lineTo(w, h); dip.lineTo(0f, h); dip.close()
    }

    // Aurora: three big soft glows in one of the hue sets, placed differently on every tile.
    val glows = ArrayList<Triple<Offset, Float, Color>>()
    if (aurora) {
        val set = auroraHues[abs(seed) % auroraHues.size]
        for (k in 0 until 3) {
            val c = Offset(w * (0.05f + 0.9f * ((k * 0.37f + rnd.nextFloat() * 0.3f) % 1f)), h * (0.1f + 0.8f * ((k * 0.41f + 0.2f + rnd.nextFloat() * 0.3f) % 1f)))
            glows += Triple(c, maxOf(w, h) * (0.55f + rnd.nextFloat() * 0.35f), lerp(set[k], accent, 0.55f))
        }
    }

    // Everything the texture draws. It is painted once into a picture (below) and that picture is what each frame draws, so a tile
    // whose content keeps changing (a clock, a player) does not redo hundreds of strokes every time.
    fun androidx.compose.ui.graphics.drawscope.DrawScope.texture() {
        if (!(metal || wood)) {
            clipPath(clip) {
                val tl = Offset(0f, 0f)
                when {
                    leather -> {
                        mottle.forEach { (c, r, col) -> drawCircle(Brush.radialGradient(0f to col, 1f to Color.Transparent, center = c, radius = r), radius = r, center = c) }
                        leatherGrain?.let { drawRect(it, size = Size(w, h)) }
                        creases.forEach { drawPath(it, black.copy(alpha = 0.10f), style = Stroke(width = 1.1f * dp, cap = StrokeCap.Round)); drawPath(it, white.copy(alpha = 0.07f), style = Stroke(width = 0.7f * dp, cap = StrokeCap.Round)) }
                        drawRect(Brush.linearGradient(0f to white.copy(alpha = 0.12f), 0.5f to Color.Transparent, 1f to black.copy(alpha = 0.16f), start = tl, end = Offset(w, h)), size = Size(w, h))
                        // Burnished edge: darker right at the rim.
                        drawPath(clip, black.copy(alpha = 0.20f), style = Stroke(width = 5f * dp))
                        // The welt the stitching runs along: a dark groove with a light edge under it.
                        val gap = seam - 2.6f * dp
                        val gs = Size(w - gap * 2, h - gap * 2)
                        val gr = androidx.compose.ui.geometry.CornerRadius((corner - gap).coerceAtLeast(3f))
                        drawRoundRect(black.copy(alpha = 0.24f), topLeft = Offset(gap, gap), size = gs, cornerRadius = gr, style = Stroke(width = 1.1f * dp))
                        drawRoundRect(white.copy(alpha = 0.12f), topLeft = Offset(gap + 1.1f * dp, gap + 1.1f * dp), size = gs, cornerRadius = gr, style = Stroke(width = 0.8f * dp))
                        // Thread: a shadow, the stitch, and a small highlight along it.
                        stitches.forEach { (a, b) ->
                            drawLine(black.copy(alpha = 0.30f), Offset(a.x + 0.7f * dp, a.y + 0.9f * dp), Offset(b.x + 0.7f * dp, b.y + 0.9f * dp), strokeWidth = 1.6f * dp, cap = StrokeCap.Round)
                            drawLine(thread.copy(alpha = 0.92f), a, b, strokeWidth = 1.4f * dp, cap = StrokeCap.Round)
                            drawLine(white.copy(alpha = 0.35f), Offset(a.x - 0.2f * dp, a.y - 0.3f * dp), Offset(b.x - 0.2f * dp, b.y - 0.3f * dp), strokeWidth = 0.5f * dp, cap = StrokeCap.Round)
                        }
                        drawRect(Brush.radialGradient(0f to Color.Transparent, 0.72f to Color.Transparent, 1f to black.copy(alpha = 0.18f), center = Offset(w / 2f, h / 2f), radius = maxOf(w, h) * 0.78f), size = Size(w, h))
                        drawPath(clip, Brush.linearGradient(0f to white.copy(alpha = 0.26f), 0.5f to Color.Transparent, 1f to black.copy(alpha = 0.32f), start = tl, end = Offset(w, h)), style = Stroke(width = 3f * dp))
                    }
                    carbon -> {
                        weave?.let { drawRect(it, size = Size(w, h)) }
                        // A broad gloss sweeping across the weave, like lacquer.
                        drawRect(Brush.linearGradient(0f to white.copy(alpha = if (fillDark) 0.14f else 0.22f), 0.3f to Color.Transparent, 0.62f to white.copy(alpha = if (fillDark) 0.06f else 0.10f), 1f to black.copy(alpha = 0.16f), start = tl, end = Offset(w, h)), size = Size(w, h))
                        drawRect(Brush.radialGradient(0f to Color.Transparent, 0.7f to Color.Transparent, 1f to black.copy(alpha = 0.26f), center = Offset(w / 2f, h / 2f), radius = maxOf(w, h) * 0.78f), size = Size(w, h))
                        drawPath(clip, Brush.linearGradient(0f to white.copy(alpha = 0.45f), 0.5f to Color.Transparent, 1f to black.copy(alpha = 0.45f), start = tl, end = Offset(w, h)), style = Stroke(width = 3f * dp))
                    }
                    marble -> {
                        // Soft clouds of tone, then the veins, then a polished glint.
                        for (k in 0 until 3) {
                            val c = Offset(w * (0.15f + 0.35f * k), h * (0.25f + 0.25f * ((k + 1) % 3)))
                            drawCircle(Brush.radialGradient(0f to veinColour.copy(alpha = 0.08f), 1f to Color.Transparent, center = c, radius = maxOf(w, h) * 0.5f), radius = maxOf(w, h) * 0.5f, center = c)
                        }
                        veins.forEach { (p, wd, a) ->
                            drawPath(p, veinColour.copy(alpha = a * 0.25f), style = Stroke(width = wd * 5f, cap = StrokeCap.Round, join = androidx.compose.ui.graphics.StrokeJoin.Round))
                            drawPath(p, veinColour.copy(alpha = a), style = Stroke(width = wd, cap = StrokeCap.Round, join = androidx.compose.ui.graphics.StrokeJoin.Round))
                        }
                        drawRect(Brush.linearGradient(0f to white.copy(alpha = 0.34f), 0.28f to white.copy(alpha = 0.04f), 0.5f to Color.Transparent, 0.75f to white.copy(alpha = 0.10f), 1f to Color.Transparent, start = tl, end = Offset(w, h)), size = Size(w, h))
                        drawPath(clip, Brush.linearGradient(0f to white.copy(alpha = 0.6f), 0.5f to Color.Transparent, 1f to black.copy(alpha = 0.22f), start = tl, end = Offset(w, h)), style = Stroke(width = 3f * dp))
                    }
                    paper -> {
                        val fib = if (fillDark) white else Color(0xFF6B5A44)
                        fibres.forEach { drawPath(it, fib.copy(alpha = if (fillDark) 0.06f else 0.08f), style = Stroke(width = 0.6f * dp, cap = StrokeCap.Round)) }
                        drawRect(Brush.linearGradient(0f to white.copy(alpha = if (fillDark) 0.07f else 0.30f), 0.5f to Color.Transparent, 1f to black.copy(alpha = 0.08f), start = tl, end = Offset(w, h)), size = Size(w, h))
                        // Ruled notebook paper: pale blue lines, and a red margin down the left.
                        val rule = if (fillDark) Color(0xFF9DB8F0) else Color(0xFF5E86CC)
                        val margin = if (fillDark) Color(0xFFF08A8A) else Color(0xFFD9534F)
                        val gap = 15f * dp
                        var ly = gap * 1.4f
                        while (ly < h - 6f * dp) {
                            drawLine(rule.copy(alpha = if (fillDark) 0.16f else 0.26f), Offset(0f, ly), Offset(w, ly), strokeWidth = 0.9f * dp)
                            ly += gap
                        }
                        val mx = 30f * dp
                        drawLine(margin.copy(alpha = if (fillDark) 0.26f else 0.34f), Offset(mx, 0f), Offset(mx, h), strokeWidth = 1f * dp)
                        // Binder holes down the left edge, on tiles with room for them.
                        if (h > 90f * dp && w > 90f * dp) {
                            for (f in listOf(0.2f, 0.5f, 0.8f)) {
                                val c = Offset(12f * dp, h * f)
                                drawCircle(black.copy(alpha = if (fillDark) 0.45f else 0.28f), 3.6f * dp, c)
                                drawCircle(white.copy(alpha = if (fillDark) 0.18f else 0.7f), 3.6f * dp, Offset(c.x, c.y + 0.8f * dp), style = Stroke(width = 0.9f * dp))
                            }
                        }
                        drawPath(clip, Brush.linearGradient(0f to white.copy(alpha = if (fillDark) 0.18f else 0.7f), 0.5f to Color.Transparent, 1f to black.copy(alpha = 0.14f), start = tl, end = Offset(w, h)), style = Stroke(width = 2.4f * dp))
                    }
                    concrete -> {
                        cloud?.let { drawRect(it, size = Size(w, h)) }
                        boardTones.forEach { (y, bh, col) -> drawRect(col, topLeft = Offset(0f, y), size = Size(w, bh)) }
                        boardGrain.forEach { (p, a) -> drawPath(p, black.copy(alpha = a), style = Stroke(width = 0.8f * dp, cap = StrokeCap.Round)) }
                        // The seam between boards: a dark line with a light one just below it.
                        var by = boardShift
                        while (by < h) {
                            drawLine(black.copy(alpha = 0.16f), Offset(0f, by), Offset(w, by), strokeWidth = 1.1f * dp)
                            drawLine(white.copy(alpha = if (fillDark) 0.07f else 0.24f), Offset(0f, by + 1.1f * dp), Offset(w, by + 1.1f * dp), strokeWidth = 0.8f * dp)
                            by += boardGap
                        }
                        drawRect(Brush.linearGradient(0f to white.copy(alpha = if (fillDark) 0.06f else 0.16f), 0.5f to Color.Transparent, 1f to black.copy(alpha = 0.12f), start = tl, end = Offset(w, h)), size = Size(w, h))
                        drawPath(clip, Brush.linearGradient(0f to white.copy(alpha = 0.3f), 0.5f to Color.Transparent, 1f to black.copy(alpha = 0.3f), start = tl, end = Offset(w, h)), style = Stroke(width = 2.4f * dp))
                    }
                    ceramic -> {
                        // Glaze: light falling across it, then the dipped lower part in a deeper tone with a ridge where the glaze stopped.
                        drawRect(Brush.linearGradient(0f to white.copy(alpha = if (fillDark) 0.10f else 0.20f), 0.55f to Color.Transparent, 1f to black.copy(alpha = 0.12f), start = tl, end = Offset(w, h)), size = Size(w, h))
                        drawPath(dip, Brush.verticalGradient(0f to black.copy(alpha = 0.20f), 1f to black.copy(alpha = 0.30f), startY = dipY, endY = h))
                        drawPath(dipLine, black.copy(alpha = 0.22f), style = Stroke(width = 1.6f * dp, cap = StrokeCap.Round))
                        drawPath(dipLine, white.copy(alpha = if (fillDark) 0.14f else 0.34f), style = Stroke(width = 1.2f * dp, cap = StrokeCap.Round), blendMode = androidx.compose.ui.graphics.BlendMode.SrcOver)
                        // The lip of glaze around the edge, and a glossy bevel.
                        drawRoundRect(black.copy(alpha = 0.16f), topLeft = Offset(1.6f * dp, 1.6f * dp), size = Size(w - 3.2f * dp, h - 3.2f * dp), cornerRadius = androidx.compose.ui.geometry.CornerRadius(corner - 1.6f * dp), style = Stroke(width = 1.4f * dp))
                        drawPath(clip, Brush.linearGradient(0f to white.copy(alpha = 0.7f), 0.45f to Color.Transparent, 1f to black.copy(alpha = 0.28f), start = tl, end = Offset(w, h)), style = Stroke(width = 3.2f * dp))
                    }
                    denim -> {
                        // Twill: fine diagonal ridges, in light and dark pairs.
                        var d = -h
                        while (d < w) {
                            drawLine(white.copy(alpha = if (fillDark) 0.05f else 0.16f), Offset(d, h), Offset(d + h, 0f), strokeWidth = 1f * dp)
                            drawLine(black.copy(alpha = if (fillDark) 0.18f else 0.07f), Offset(d + 1.4f * dp, h), Offset(d + 1.4f * dp + h, 0f), strokeWidth = 0.9f * dp)
                            d += 2.8f * dp
                        }
                        // Faded wear.
                        drawRect(Brush.linearGradient(0f to white.copy(alpha = if (fillDark) 0.10f else 0.24f), 0.4f to Color.Transparent, 0.75f to white.copy(alpha = if (fillDark) 0.04f else 0.10f), 1f to black.copy(alpha = 0.14f), start = tl, end = Offset(w, h)), size = Size(w, h))
                        // Double top-stitching in amber thread along the edge.
                        val thread = Color(0xFFE2A445)
                        val dash = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(5f * dp, 3f * dp))
                        for (inset in listOf(4.5f * dp, 7.5f * dp)) {
                            val sz = Size(w - inset * 2, h - inset * 2)
                            val rr = androidx.compose.ui.geometry.CornerRadius((corner - inset).coerceAtLeast(3f))
                            drawRoundRect(black.copy(alpha = 0.28f), topLeft = Offset(inset + 0.7f * dp, inset + 0.8f * dp), size = sz, cornerRadius = rr, style = Stroke(width = 1.4f * dp, cap = StrokeCap.Round, pathEffect = dash))
                            drawRoundRect(thread.copy(alpha = 0.95f), topLeft = Offset(inset, inset), size = sz, cornerRadius = rr, style = Stroke(width = 1.2f * dp, cap = StrokeCap.Round, pathEffect = dash))
                        }
                        drawPath(clip, Brush.linearGradient(0f to white.copy(alpha = 0.26f), 0.5f to Color.Transparent, 1f to black.copy(alpha = 0.3f), start = tl, end = Offset(w, h)), style = Stroke(width = 3f * dp))
                    }
                    aurora -> {
                        // Soft glows blending into each other, then a pane-of-glass light over the top.
                        val al = if (fillDark) 0.55f else 0.42f
                        glows.forEach { (c, r, col) -> drawRect(Brush.radialGradient(0f to col.copy(alpha = al), 0.55f to col.copy(alpha = al * 0.35f), 1f to Color.Transparent, center = c, radius = r), size = Size(w, h)) }
                        drawRect(Brush.verticalGradient(0f to white.copy(alpha = if (fillDark) 0.10f else 0.35f), 0.45f to Color.Transparent, startY = 0f, endY = h), size = Size(w, h))
                        drawPath(clip, Brush.linearGradient(0f to white.copy(alpha = if (fillDark) 0.45f else 0.8f), 0.5f to Color.Transparent, 1f to white.copy(alpha = if (fillDark) 0.12f else 0.3f), start = tl, end = Offset(w, h)), style = Stroke(width = 2.4f * dp))
                    }
                }
            }
            return
        }
        clipPath(clip) {
            if (metal) drawRect(fan, size = Size(w, h))
            bands.forEach { (y, th, c) ->
                drawRect(Brush.verticalGradient(0f to Color.Transparent, 0.5f to c, 1f to Color.Transparent, startY = y - th, endY = y + th), topLeft = Offset(0f, y - th), size = Size(w, th * 2))
            }
            lines.forEach { (p, c, wd) -> drawPath(p, c, style = Stroke(width = wd, cap = StrokeCap.Round)) }
            pores.forEach { (o, len, a) -> drawLine(black.copy(alpha = a), o, Offset(o.x + len, o.y), strokeWidth = 0.8f * dp, cap = StrokeCap.Round) }
            if (knot) {
                for (i in 1..5) {
                    val rx = i * 7.5f * dp
                    val ry = i * 4.4f * dp
                    drawOval(black.copy(alpha = 0.17f - i * 0.025f), Offset(kx - rx, ky - ry), Size(rx * 2, ry * 2), style = Stroke(width = 0.9f * dp))
                }
                drawOval(black.copy(alpha = 0.26f), Offset(kx - 3.5f * dp, ky - 2.2f * dp), Size(7f * dp, 4.4f * dp))
            }
            drawRect(glint, size = Size(w, h))
            drawRect(edge, size = Size(w, h))
            // Outer bevel, then a thin dark line just inside it.
            drawPath(clip, rim, style = Stroke(width = 3f * dp))
            drawRoundRect(black.copy(alpha = 0.18f), topLeft = Offset(2.2f * dp, 2.2f * dp), size = Size(w - 4.4f * dp, h - 4.4f * dp), cornerRadius = androidx.compose.ui.geometry.CornerRadius(corner - 2f * dp), style = Stroke(width = 0.7f * dp))
        }
    }

    val bw = w.toInt()
    val bh = h.toInt()
    if (bw < 1 || bh < 1) {
        onDrawWithContent { drawContent() }
    } else {
        val picture = androidx.compose.ui.graphics.ImageBitmap(bw, bh)
        androidx.compose.ui.graphics.drawscope.CanvasDrawScope().draw(this, layoutDirection, androidx.compose.ui.graphics.Canvas(picture), Size(w, h)) { texture() }
        onDrawWithContent {
            if (under) {
                drawImage(picture)
                drawContent()
            } else {
                drawContent()
                drawImage(picture)
            }
        }
    }
}
