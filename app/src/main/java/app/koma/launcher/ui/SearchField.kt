package app.koma.launcher.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/** The search box used across Koma's lists: a squircle with a search tile that lights up while typing, an accent outline on focus, and a clear button. */
@Composable
internal fun SearchField(value: String, onChange: (String) -> Unit, hint: String, modifier: Modifier = Modifier, autoFocus: Boolean = false) {
    val pal = LocalPalette.current
    var focused by remember { mutableStateOf(false) }
    val line by animateColorAsState(if (focused) pal.tiles[0] else Color.Transparent, label = "searchLine")
    val lit = focused || value.isNotEmpty()
    val focus = remember { androidx.compose.ui.focus.FocusRequester() }
    androidx.compose.runtime.LaunchedEffect(Unit) { if (autoFocus) try { focus.requestFocus() } catch (e: Exception) { } }
    Row(
        modifier.fillMaxWidth().clip(KomaCorner(20.dp)).background(surfaceColor(0.1f))
            .border(2.dp, line, KomaCorner(20.dp)).padding(horizontal = 8.dp).height(52.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(36.dp).clip(KomaCorner(12.dp)).background(if (lit) pal.tiles[0] else surfaceColor(0.1f)), contentAlignment = Alignment.Center) {
            Glyph("search", if (lit) pal.ink else pal.onGround.copy(alpha = 0.7f), 20.dp, 2f)
        }
        Spacer(Modifier.width(12.dp))
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (value.isEmpty()) BasicText(hint, style = bodyStyle(pal.onGround.copy(alpha = 0.45f), 16), maxLines = 1)
            Field(value, onChange, "", Modifier.fillMaxWidth().focusRequester(focus).onFocusChanged { focused = it.isFocused })
        }
        if (value.isNotEmpty()) Box(Modifier.size(36.dp).clip(KomaCorner(12.dp)).clickable { onChange("") }, contentAlignment = Alignment.Center) {
            Glyph("close", pal.onGround.copy(alpha = 0.7f), 18.dp, 2f)
        }
    }
}
