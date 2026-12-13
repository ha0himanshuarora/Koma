package app.koma.launcher.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.text.BasicText
import androidx.compose.ui.unit.dp

/**
 * The three settings of the default style, used wherever the style is chosen (Settings and the edit bar). The one style covers
 * the tiles, the app drawer and search, so these three change all of them together.
 */
@Composable
internal fun StyleControls(state: HomeState) {
    val pal = state.palette
    val prefs = state.prefs
    @Composable
    fun Row3(title: String, sub: String, value: Int, max: Int, onSet: (Int) -> Unit) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    BasicText(title, style = bodyStyle(pal.onGround, 15, medium = true))
                    BasicText(sub, style = monoStyle(pal.onGround.copy(alpha = 0.55f), 9), maxLines = 1)
                }
                BasicText("${value * 100 / 10}%", style = monoStyle(pal.onGround, 12, bold = true))
            }
            SegBar(value, 10, { onSet(it.coerceIn(0, max)) }, { }, Modifier.fillMaxWidth())
        }
    }
    Group("DEFAULT STYLE", "One look for tiles, the app drawer and search.") {
        GroupPad {
            Row3("Transparency", "HOW MUCH THE WALLPAPER SHOWS THROUGH", prefs.styleAlpha / 10, 10) { prefs.styleAlpha = it * 10 }
            Row3("Colour", "PAGE COLOUR  TO  TILE COLOUR", prefs.styleTint / 10, 10) { prefs.styleTint = it * 10 }
            Row3("Liquid glass", "BLURS THE WALLPAPER BEHIND SURFACES", prefs.styleBlur / 10, 10) { prefs.styleBlur = it * 10 }
            Row3("Grain", "FINE NOISE OVER SEE-THROUGH SURFACES", prefs.styleGrain / 10, 10) { prefs.styleGrain = it * 10 }
            Row3("Edge", "THE SOFT LINE AROUND SURFACES", prefs.styleBorder / 10, 10) { prefs.styleBorder = it * 10 }
        }
    }
}
