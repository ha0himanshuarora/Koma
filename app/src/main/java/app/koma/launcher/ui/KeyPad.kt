package app.koma.launcher.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

private val letters = mapOf('2' to "ABC", '3' to "DEF", '4' to "GHI", '5' to "JKL", '6' to "MNO", '7' to "PQRS", '8' to "TUV", '9' to "WXYZ", '0' to "+")

/** The short vibration of a key under a finger, as far as the "Key vibration" setting allows (off, light or strong). Shared by the keypad and the calculator. */
internal fun keyBuzz(view: android.view.View) {
    when (app.koma.launcher.data.CallPrefs.of(view.context).keyHaptic) {
        "light" -> view.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP)
        "strong" -> view.performHapticFeedback(if (android.os.Build.VERSION.SDK_INT >= 30) android.view.HapticFeedbackConstants.CONFIRM else android.view.HapticFeedbackConstants.LONG_PRESS)
    }
}

/**
 * The twelve keys, used by the Phone app's keypad and by the keypad in a call. A key fills with the accent colour and
 * shrinks a little while it is held. [onKey] runs when a key is tapped; [onDown] and [onUp] run as it is pressed and let go
 * (for tones that last as long as the finger); [onLongZero] runs when 0 is held.
 */
@Composable
fun KeyPad(
    keyHeight: Dp,
    ink: Color,
    tile: Color,
    accent: Color,
    modifier: Modifier = Modifier,
    showLetters: Boolean = true,
    style: String = "classic",
    onDown: ((Char) -> Unit)? = null,
    onUp: ((Char) -> Unit)? = null,
    onLongZero: (() -> Unit)? = null,
    onKey: (Char) -> Unit,
) {
    // Split keys are flat blocks with thin seams; the others sit apart.
    val gap = if (style == "split") 2.dp else 10.dp
    Column(modifier, verticalArrangement = Arrangement.spacedBy(gap)) {
        listOf("123", "456", "789", "*0#").forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(gap)) {
                row.forEach { k -> Key(k, keyHeight, ink, tile, accent, showLetters, style, onDown, onUp, onLongZero, onKey) }
            }
        }
    }
}

/** One key, drawn in the look of [style]: Classic and the Phone app's own soft squircle, Quiet bare, Tiles a tile with the digit in the corner, Split a flat block, Orbit an outline. */
@Composable
private fun RowScope.Key(
    k: Char, keyHeight: Dp, ink: Color, tile: Color, accent: Color, showLetters: Boolean, style: String,
    onDown: ((Char) -> Unit)?, onUp: ((Char) -> Unit)?, onLongZero: (() -> Unit)?, onKey: (Char) -> Unit,
) {
    var pressed by remember { mutableStateOf(false) }
    val t by animateFloatAsState(if (pressed) 1f else 0f, tween(if (pressed) 70 else 220), label = "key")
    val key by rememberUpdatedState(onKey)
    val down by rememberUpdatedState(onDown)
    val up by rememberUpdatedState(onUp)
    val long by rememberUpdatedState(onLongZero)
    val shape: Shape = when (style) { "split" -> RectangleShape; "tiles" -> KomaCorner(24.dp); "orbit" -> KomaPill; else -> KomaCorner(50) }
    val fill = when (style) {
        "quiet" -> accent.copy(alpha = 0.3f * t)
        "orbit" -> accent.copy(alpha = 0.9f * t)
        else -> accent.copy(alpha = 0.5f * t).compositeOver(tile)
    }
    val view = androidx.compose.ui.platform.LocalView.current
    fun buzz() = keyBuzz(view)
    val left = style == "tiles" || style == "split"
    val letterLine = if (showLetters) letters[k] ?: " " else null
    Column(
        Modifier.weight(1f).height(keyHeight)
            .graphicsLayer { scaleX = 1f - 0.05f * t; scaleY = 1f - 0.05f * t }
            .clip(shape).background(fill).then(if (style == "orbit") Modifier.border(1.5.dp, ink.copy(alpha = 0.3f), shape) else Modifier)
            .pointerInput(k) {
                detectTapGestures(
                    onPress = { pressed = true; buzz(); down?.invoke(k); tryAwaitRelease(); pressed = false; up?.invoke(k) },
                    onTap = { key(k) },
                    onLongPress = { if (k == '0') { buzz(); long?.invoke() } },
                )
            }
            .then(if (left) Modifier.padding(start = 14.dp, top = 10.dp, bottom = 10.dp) else Modifier),
        horizontalAlignment = if (left) Alignment.Start else Alignment.CenterHorizontally,
        verticalArrangement = when (style) { "tiles" -> Arrangement.SpaceBetween; "split" -> Arrangement.Bottom; else -> Arrangement.Center },
    ) {
        val digit = when (style) { "split" -> dispStyle(ink, 26); "quiet" -> bodyStyle(ink, 32); "tiles" -> bodyStyle(ink, 26, medium = true); else -> bodyStyle(ink, 28, medium = true) }
        val letterStyle = monoStyle(ink.copy(alpha = 0.45f), 8, bold = true)
        // The asterisk is drawn high in its line, so it is nudged down to sit level with the digits.
        val mod = if (k == '*' && style != "split") Modifier.offset(y = 7.dp) else Modifier
        if (style == "split" && letterLine != null) BasicText(letterLine, style = letterStyle, maxLines = 1)
        BasicText(k.toString(), style = digit, modifier = mod)
        if (style != "split" && letterLine != null) BasicText(letterLine, style = letterStyle, maxLines = 1)
    }
}
