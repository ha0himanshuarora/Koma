package app.koma.launcher.ui

import android.app.WallpaperManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas as AndroidCanvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.ImageShader
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The blurred wallpaper that glass surfaces show through: a soft copy of the wallpaper, the size of the screen, with the screen's
 * own dim laid over it so it matches what is around it. Surfaces draw the part that lies behind them.
 */
internal class Backdrop(val image: ImageBitmap?, val tint: Color, val blur: Int)

internal val LocalBackdrop = compositionLocalOf<Backdrop?> { null }

/** Builds the backdrop for the current wallpaper and blur setting (0 to 100). Nothing is made while blur is off. */
@Composable
internal fun rememberBackdrop(blur: Int, tint: Color, key: Any): Backdrop {
    val ctx = LocalContext.current
    val wall by produceState<Bitmap?>(null, blur > 0, key) {
        value = if (blur > 0) withContext(Dispatchers.IO) { loadWallpaper(ctx) } else null
    }
    val soft by produceState<ImageBitmap?>(null, wall, blur) {
        val w = wall
        value = if (w == null) null else withContext(Dispatchers.Default) { blurred(w, blur).asImageBitmap() }
    }
    return remember(soft, tint, blur) { Backdrop(soft, tint, blur) }
}

private const val SMALL_W = 270

/** The wallpaper scaled to fill a small screen-shaped bitmap, the way a still wallpaper sits behind the launcher. Null for live wallpapers. */
private fun loadWallpaper(ctx: Context): Bitmap? = try {
    val wm = WallpaperManager.getInstance(ctx)
    val d = wm.peekDrawable() ?: try { wm.drawable } catch (e: Throwable) { null }
    if (d == null) null else {
        val dm = ctx.resources.displayMetrics
        val w = SMALL_W
        val h = (w * dm.heightPixels.toFloat() / dm.widthPixels).toInt().coerceAtLeast(1)
        val iw = d.intrinsicWidth.coerceAtLeast(1)
        val ih = d.intrinsicHeight.coerceAtLeast(1)
        val sc = maxOf(w.toFloat() / iw, h.toFloat() / ih)
        val dw = (iw * sc).toInt().coerceAtLeast(w)
        val dh = (ih * sc).toInt().coerceAtLeast(h)
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val l = (w - dw) / 2
        val t = (h - dh) / 2
        d.setBounds(l, t, l + dw, t + dh)
        d.draw(AndroidCanvas(b))
        b
    }
} catch (e: Throwable) {
    null
}

/** A gaussian-like blur (three box passes) of [src]; [amount] 0 to 100 sets how far it spreads. */
internal fun blurred(src: Bitmap, amount: Int): Bitmap {
    val w = src.width
    val h = src.height
    val px = IntArray(w * h).also { src.getPixels(it, 0, w, 0, 0, w, h) }
    val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    out.setPixels(blurPixels(px, w, h, amount), 0, w, 0, 0, w, h)
    return out
}

/** How far the blur spreads, in pixels of the small backdrop picture, for an [amount] of 0 to 100. Never less than 2. */
internal fun blurRadius(amount: Int): Int = (amount / 100f * 34f).toInt().coerceAtLeast(2)

/** The blur on plain ARGB pixels: three horizontal and vertical box passes. Returns a new array and leaves [px] alone. */
internal fun blurPixels(px: IntArray, w: Int, h: Int, amount: Int): IntArray {
    val r = blurRadius(amount)
    val a = px.copyOf()
    val b = IntArray(w * h)
    repeat(3) {
        boxPass(a, b, w, h, r, true)
        boxPass(b, a, w, h, r, false)
    }
    return a
}

private fun boxPass(src: IntArray, dst: IntArray, w: Int, h: Int, r: Int, horizontal: Boolean) {
    val lines = if (horizontal) h else w
    val len = if (horizontal) w else h
    val div = 2 * r + 1
    for (line in 0 until lines) {
        fun px(i: Int): Int {
            val c = i.coerceIn(0, len - 1)
            return if (horizontal) src[line * w + c] else src[c * w + line]
        }
        var sr = 0
        var sg = 0
        var sb = 0
        for (i in -r..r) {
            val p = px(i)
            sr += (p shr 16) and 255; sg += (p shr 8) and 255; sb += p and 255
        }
        for (i in 0 until len) {
            val v = (0xFF shl 24) or ((sr / div) shl 16) or ((sg / div) shl 8) or (sb / div)
            if (horizontal) dst[line * w + i] = v else dst[i * w + line] = v
            val add = px(i + r + 1)
            val sub = px(i - r)
            sr += ((add shr 16) and 255) - ((sub shr 16) and 255)
            sg += ((add shr 8) and 255) - ((sub shr 8) and 255)
            sb += (add and 255) - (sub and 255)
        }
    }
}

/** A small tile of fine noise, made once and repeated over any surface that has grain. */
private val grainBrush: Brush by lazy {
    val n = 96
    val rnd = java.util.Random(7)
    val px = IntArray(n * n) {
        val v = rnd.nextInt(256)
        (255 shl 24) or (v shl 16) or (v shl 8) or v
    }
    val bmp = Bitmap.createBitmap(px, n, n, Bitmap.Config.ARGB_8888)
    ShaderBrush(ImageShader(bmp.asImageBitmap(), TileMode.Repeated, TileMode.Repeated))
}

/**
 * Liquid glass and grain. Liquid glass draws the blurred wallpaper that lies behind this surface (colours lifted a little), a
 * frost veil, and a light rim, brightest at the top left, like light catching a glass edge. Grain lays fine noise over the
 * surface. Both only draw on see-through surfaces. The blurred picture is made once; each surface only copies its own patch
 * of it, and nothing here allocates while drawing.
 */
@Composable
internal fun Modifier.liquidGlass(shape: Shape, seeThrough: Boolean, grain: Int = LocalGrain.current): Modifier {
    val bd = LocalBackdrop.current
    val blur = bd?.blur ?: 0
    if (!seeThrough || (blur <= 0 && grain <= 0)) return this
    val img = bd?.image
    val tint = bd?.tint ?: Color.Transparent
    val strength = blur / 100f
    var origin by remember { mutableStateOf(Offset.Zero) }
    val view = LocalView.current
    val filter = remember(strength) { ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(1f + 0.45f * strength) }) }
    val rim = remember(strength) {
        listOf(Color.White.copy(alpha = 0.8f * strength), Color.White.copy(alpha = 0.08f), Color.White.copy(alpha = 0.35f * strength))
    }
    return this
        .onGloballyPositioned { origin = it.positionInWindow() }
        .drawWithCache {
            val outline = shape.createOutline(size, layoutDirection, this)
            val path = when (outline) {
                is Outline.Rounded -> Path().apply { addRoundRect(outline.roundRect) }
                is Outline.Generic -> outline.path
                is Outline.Rectangle -> Path().apply { addRect(outline.rect) }
            }
            val sheen = Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.16f * strength), Color.Transparent), 0f, size.height * 0.6f)
            val edge = Brush.linearGradient(rim, start = Offset.Zero, end = Offset(size.width, size.height))
            val stroke = Stroke(width = 1.4.dp.toPx())
            val w = size.width.toInt()
            val h = size.height.toInt()
            onDrawWithContent {
                if (blur > 0) clipPath(path) {
                    if (img != null && view.width > 0) {
                        // Copy only the patch of the blurred picture that lies under this surface.
                        val k = img.width.toFloat() / view.width
                        drawImage(
                            img,
                            srcOffset = IntOffset((origin.x * k).toInt().coerceIn(0, img.width - 1), (origin.y * k).toInt().coerceIn(0, img.height - 1)),
                            srcSize = IntSize((w * k).toInt().coerceAtLeast(1), (h * k).toInt().coerceAtLeast(1)),
                            dstSize = IntSize(w, h),
                            colorFilter = filter,
                        )
                        drawRect(tint)
                    }
                    // A light veil and a soft top-lit sheen, so the glass reads as frosted even over a smooth wallpaper.
                    drawRect(Color.White.copy(alpha = 0.10f * strength))
                    drawRect(sheen)
                }
                if (grain > 0) clipPath(path) { drawRect(grainBrush, alpha = grain / 100f * 0.35f) }
                drawContent()
                if (blur > 0) drawPath(path, edge, style = stroke)
            }
        }
}

/** How much grain see-through surfaces get, 0 to 100. */
internal val LocalGrain = compositionLocalOf { 0 }
