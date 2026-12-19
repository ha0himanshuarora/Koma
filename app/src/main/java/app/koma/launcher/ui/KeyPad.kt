package app.koma.launcher.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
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
    onDown: ((Char) -> Unit)? = null,
    onUp: ((Char) -> Unit)? = null,
    onLongZero: (() -> Unit)? = null,
    onKey: (Char) -> Unit,
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        listOf("123", "456", "789", "*0#").forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                row.forEach { k -> Key(k, keyHeight, ink, tile, accent, showLetters, onDown, onUp, onLongZero, onKey) }
            }
        }
    }
}

@Composable
private fun RowScope.Key(
    k: Char, keyHeight: Dp, ink: Color, tile: Color, accent: Color, showLetters: Boolean,
    onDown: ((Char) -> Unit)?, onUp: ((Char) -> Unit)?, onLongZero: (() -> Unit)?, onKey: (Char) -> Unit,
) {
    var pressed by remember { mutableStateOf(false) }
    val t by animateFloatAsState(if (pressed) 1f else 0f, tween(if (pressed) 70 else 220), label = "key")
    val key by rememberUpdatedState(onKey)
    val down by rememberUpdatedState(onDown)
    val up by rememberUpdatedState(onUp)
    val long by rememberUpdatedState(onLongZero)
    // The same key as the calculator's: a soft box on the card colour, with the digit in the body face.
    val shape = KomaCorner(50)
    val view = androidx.compose.ui.platform.LocalView.current
    fun buzz() = keyBuzz(view)
    Column(
        Modifier.weight(1f).height(keyHeight)
            .graphicsLayer { scaleX = 1f - 0.05f * t; scaleY = 1f - 0.05f * t }
            .clip(shape).background(accent.copy(alpha = 0.5f * t).compositeOver(tile))
            .pointerInput(k) {
                detectTapGestures(
                    onPress = { pressed = true; buzz(); down?.invoke(k); tryAwaitRelease(); pressed = false; up?.invoke(k) },
                    onTap = { key(k) },
                    onLongPress = { if (k == '0') { buzz(); long?.invoke() } },
                )
            },
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
    ) {
        // The asterisk is drawn high in its line, so it is nudged down to sit level with the digits.
        BasicText(k.toString(), style = bodyStyle(ink, 28, medium = true), modifier = if (k == '*') Modifier.offset(y = 7.dp) else Modifier)
        if (showLetters) BasicText(letters[k] ?: " ", style = monoStyle(ink.copy(alpha = 0.45f), 8, bold = true), maxLines = 1)
    }
}
