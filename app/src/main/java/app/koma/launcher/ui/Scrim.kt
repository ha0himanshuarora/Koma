package app.koma.launcher.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity

/**
 * Pop-ups and sheets dim what is behind them, but they live inside the screen's camera-cutout padding, so the strip beside the
 * camera (and the status bar over it) stayed bright. Each dim registers its strength here and [ScrimInsets] draws the same dim
 * over that strip.
 */
internal object Scrims {
    val levels = mutableStateMapOf<Any, Float>()

    /** All the dims showing at once, as one strength. */
    val combined: Float get() = 1f - levels.values.fold(1f) { acc, l -> acc * (1f - l.coerceIn(0f, 1f)) }
}

/** Tells [ScrimInsets] that a dim of this [alpha] is showing for as long as this is in the composition. */
@Composable
internal fun ScrimTrack(alpha: Float) {
    val key = remember { Any() }
    SideEffect { Scrims.levels[key] = alpha }
    DisposableEffect(Unit) { onDispose { Scrims.levels.remove(key) } }
}

/** Dims the camera-cutout strip the same as the pop-up's dim. Place it outside the padded screen. */
@Composable
internal fun ScrimInsets() {
    val ins = WindowInsets.displayCutout
    val d = LocalDensity.current
    Canvas(Modifier.fillMaxSize()) {
        val a = Scrims.combined
        if (a <= 0.001f) return@Canvas
        val c = Color.Black.copy(alpha = a)
        val t = ins.getTop(d).toFloat()
        val b = ins.getBottom(d).toFloat()
        val l = ins.getLeft(d, layoutDirection).toFloat()
        val r = ins.getRight(d, layoutDirection).toFloat()
        if (t > 0f) drawRect(c, Offset.Zero, Size(size.width, t))
        if (b > 0f) drawRect(c, Offset(0f, size.height - b), Size(size.width, b))
        if (l > 0f) drawRect(c, Offset(0f, t), Size(l, size.height - t - b))
        if (r > 0f) drawRect(c, Offset(size.width - r, t), Size(r, size.height - t - b))
    }
}
