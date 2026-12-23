package app.koma.launcher.ui

import android.content.Context
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.telecom.Call
import android.telecom.VideoProfile
import android.view.Surface
import android.view.TextureView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import app.koma.launcher.data.CallCenter
import app.koma.launcher.data.CallMeta
import app.koma.launcher.data.callState

/*
 * Video calls: one live picture that moves between the call screen's own spot (a tile, a block, a framed square, depending on the
 * call style) and the whole screen, and the two buttons that remain on top of it when it is full screen.
 */

/** Where the picture sits: its [shape], and whether it is the full screen (a bigger self view and a stronger shade). */
internal class FeedStyle(val shape: Shape, val full: Boolean)

internal val FeedFull = FeedStyle(RectangleShape, true)
private val FeedClassic = FeedStyle(KomaCorner(32.dp), false)
private val FeedTiles = FeedStyle(KomaCorner(34.dp), false)
private val FeedSplit = FeedStyle(RectangleShape, false)
private val FeedOrbit = FeedStyle(KomaCorner(44.dp), false)

private fun panelStyle(layout: String) = when (layout) {
    "tiles" -> FeedTiles
    "split" -> FeedSplit
    "orbit" -> FeedOrbit
    else -> FeedClassic
}

/** Taps with no ripple, for a picture that opens or closes full screen. */
@Composable
internal fun Modifier.tap(onClick: () -> Unit): Modifier = clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClick)

internal fun cameraId(ctx: Context, front: Boolean): String? = try {
    val cm = ctx.getSystemService(CameraManager::class.java)
    val want = if (front) CameraCharacteristics.LENS_FACING_FRONT else CameraCharacteristics.LENS_FACING_BACK
    cm.cameraIdList.firstOrNull { cm.getCameraCharacteristics(it).get(CameraCharacteristics.LENS_FACING) == want }
} catch (e: Exception) {
    null
}

/** The other person's picture, with your own camera as a small view in the corner while you are sending. */
@Composable
internal fun VideoFeed(call: Call, mod: Modifier, style: FeedStyle, front: Boolean, cameraGranted: Boolean) {
    val ctx = LocalContext.current
    // Read so the picture is set up again when the call's video object appears or the call changes state, not only when something else redraws the screen.
    CallCenter.rev.intValue
    val vc = call.videoCall ?: return
    val videoState = CallCenter.videoStateOf(call)
    val peer = CallCenter.peerSize.value
    val sending = VideoProfile.isTransmissionEnabled(videoState)
    var display by remember(vc) { mutableStateOf<Surface?>(null) }
    // The network starts the other side's picture a moment after the call is up, after the screen's surface already exists. Handing the surface over
    // again when the call connects, the video state changes or the other side's size becomes known makes it show without any button being pressed.
    DisposableEffect(vc, display, videoState, peer, call.callState) {
        display?.let { try { vc.setDisplaySurface(it) } catch (e: Exception) { } }
        onDispose { }
    }
    // The camera is opened once the small self view has a surface to draw on; opening it earlier shows nothing until the camera is switched.
    var previewOn by remember(vc) { mutableStateOf(false) }
    DisposableEffect(vc, front, cameraGranted, sending, previewOn, call.callState) {
        if (cameraGranted && sending && previewOn) {
            try {
                vc.setCamera(cameraId(ctx, front))
                vc.requestCameraCapabilities()
            } catch (e: Exception) {
            }
        }
        onDispose { }
    }
    DisposableEffect(vc) { onDispose { try { vc.setCamera(null); vc.setPreviewSurface(null); vc.setDisplaySurface(null) } catch (e: Exception) { } } }
    Box(mod.clip(style.shape).background(Color.Black)) {
        SurfaceBox(Modifier.fillMaxSize()) { s -> display = s; try { vc.setDisplaySurface(s) } catch (e: Exception) { } }
        // A fixed shade, drawn once: darker at the bottom so the words and buttons over the picture stay readable.
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(if (style.full) listOf(Color.Black.copy(alpha = 0.45f), Color.Transparent, Color.Black.copy(alpha = 0.6f)) else listOf(Color.Transparent, Color.Transparent, Color.Black.copy(alpha = 0.55f))),
            ),
        )
        if (sending && cameraGranted) {
            val self = if (style.full) Modifier.statusBarsPadding().padding(top = 16.dp, end = 16.dp).size(width = 104.dp, height = 144.dp)
            else Modifier.padding(10.dp).size(width = 72.dp, height = 100.dp)
            Box(self.align(Alignment.TopEnd).clip(KomaCorner(if (style.full) 16.dp else 14.dp)).background(Color.Black)) {
                SurfaceBox(Modifier.fillMaxSize()) { s -> try { vc.setPreviewSurface(s) } catch (e: Exception) { }; previewOn = s != null }
            }
        }
    }
}

@Composable
internal fun SurfaceBox(mod: Modifier, onSurface: (Surface?) -> Unit) {
    AndroidView(
        modifier = mod,
        factory = { c ->
            TextureView(c).apply {
                isOpaque = true
                surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                    private var surface: Surface? = null
                    override fun onSurfaceTextureAvailable(st: SurfaceTexture, width: Int, height: Int) { surface = Surface(st); onSurface(surface) }
                    override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, width: Int, height: Int) {}
                    override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean { onSurface(null); surface?.release(); surface = null; return true }
                    override fun onSurfaceTextureUpdated(st: SurfaceTexture) {}
                }
            }
        },
    )
}

/**
 * The picture in the call screen's own spot, in the look of [layout]: a rounded tile, a flat block edge to edge, or a framed square with
 * the minute ticks under it. Tapping it opens it full screen. [feed] draws the picture itself (it is moved, not rebuilt, so the video keeps running).
 */
@Composable
internal fun VideoPanel(
    layout: String, mod: Modifier, m: CallMeta?, stateText: String, fg: Color, accent: Color, onAccent: Color, tick: Int?,
    onOpen: () -> Unit, feed: @Composable (Modifier, FeedStyle) -> Unit,
) {
    val white = Color.White
    val title = m?.title ?: "…"
    when (layout) {
        "orbit" -> Column(mod) {
            Box(Modifier.weight(1f).fillMaxWidth().border(1.5.dp, fg.copy(alpha = 0.3f), FeedOrbit.shape)) {
                feed(Modifier.fillMaxSize().tap(onOpen), FeedOrbit)
                Row(
                    Modifier.align(Alignment.BottomCenter).padding(14.dp).clip(KomaPill).background(Color.Black.copy(alpha = 0.5f)).padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    BasicText(title, style = dispStyle(white, 16), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                    BasicText(stateText, style = monoStyle(accent, 11, bold = true), maxLines = 1)
                }
            }
            Spacer(Modifier.height(10.dp))
            val lit = if (tick != null) tick + 1 else 0
            Canvas(Modifier.fillMaxWidth().height(16.dp).padding(horizontal = 6.dp)) {
                val step = size.width / 60f
                for (i in 0 until 60) {
                    val len = if (i % 5 == 0) size.height else size.height * 0.6f
                    val x = step * (i + 0.5f)
                    drawLine(if (i < lit) accent else fg.copy(alpha = 0.16f), Offset(x, size.height - len), Offset(x, size.height), strokeWidth = 3.dp.toPx(), cap = StrokeCap.Round)
                }
            }
        }
        "split" -> Box(mod) {
            feed(Modifier.fillMaxSize().tap(onOpen), panelStyle(layout))
            Column(Modifier.align(Alignment.BottomStart).padding(start = 18.dp, end = 18.dp, bottom = 16.dp)) {
                BasicText(stateText, style = monoStyle(white.copy(alpha = 0.75f), 11, bold = true), maxLines = 1)
                BasicText(title, style = dispStyle(white, 40, -0.04f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        "tiles" -> Box(mod) {
            feed(Modifier.fillMaxSize().tap(onOpen), FeedTiles)
            Column(Modifier.align(Alignment.BottomStart).padding(12.dp).clip(KomaCorner(20.dp)).background(accent).padding(horizontal = 14.dp, vertical = 10.dp)) {
                BasicText(title, style = dispStyle(onAccent, 22, -0.03f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                BasicText(stateText, style = monoStyle(onAccent.copy(alpha = 0.7f), 10, bold = true), maxLines = 1)
            }
        }
        else -> Box(mod) {
            feed(Modifier.fillMaxSize().tap(onOpen), FeedClassic)
            Column(Modifier.align(Alignment.BottomStart).padding(start = 20.dp, end = 20.dp, bottom = 18.dp)) {
                BasicText(title, style = dispStyle(white, 28), maxLines = 1, overflow = TextOverflow.Ellipsis)
                BasicText(stateText, style = monoStyle(white.copy(alpha = 0.85f), 11, bold = true), maxLines = 1, modifier = Modifier.padding(top = 2.dp))
            }
        }
    }
}

/** The only two controls over a full screen picture, each in the look of the call style: flip the camera on the left, end the call on the right. */
@Composable
internal fun VideoFullControls(layout: String, accent: Color, onAccent: Color, onFlip: () -> Unit, onEnd: () -> Unit, mod: Modifier) {
    val white = Color.White
    val soft = white.copy(alpha = 0.18f)
    when (layout) {
        "tiles" -> Row(mod.navigationBarsPadding().padding(20.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            CallKey("tiles", "refresh", "FLIP", false, true, accent, onAccent, white, Modifier.weight(1f)) { onFlip() }
            Box(Modifier.weight(1f).height(84.dp).clip(KomaCorner(26.dp)).background(Decline).clickable(onClick = onEnd)) {
                Box(Modifier.align(Alignment.TopStart).padding(start = 14.dp, top = 14.dp)) { Glyph("close", white, 24.dp, 2f) }
                BasicText("END CALL", style = monoStyle(white.copy(alpha = 0.9f), 10, bold = true), maxLines = 1, modifier = Modifier.align(Alignment.BottomStart).padding(start = 14.dp, bottom = 12.dp))
            }
        }
        "split" -> Column(mod.fillMaxWidth().background(Color.Black.copy(alpha = 0.5f)).navigationBarsPadding()) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                SplitCell("CAMERA", "Flip", soft, white, Modifier.weight(1f)) { onFlip() }
                SplitCell("TAP TO HANG UP", "End", Decline, white, Modifier.weight(1f)) { onEnd() }
            }
        }
        "orbit" -> Row(mod.navigationBarsPadding().padding(20.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.weight(1f).height(64.dp).clip(KomaPill).border(1.5.dp, white.copy(alpha = 0.55f), KomaPill).clickable(onClick = onFlip), contentAlignment = Alignment.Center) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Glyph("refresh", white, 22.dp, 2f)
                    BasicText("FLIP", style = monoStyle(white, 12, bold = true))
                }
            }
            Box(Modifier.weight(1f).height(64.dp).clip(KomaPill).background(Decline).clickable(onClick = onEnd), contentAlignment = Alignment.Center) {
                BasicText("END CALL", style = monoStyle(white, 12, bold = true))
            }
        }
        "quiet" -> Row(mod.fillMaxWidth().navigationBarsPadding().padding(24.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            Box(Modifier.size(64.dp).clip(KomaCorner(24.dp)).background(soft).clickable(onClick = onFlip), contentAlignment = Alignment.Center) { Glyph("refresh", white, 26.dp, 2f) }
            Box(Modifier.size(64.dp).clip(KomaCorner(24.dp)).background(Decline).clickable(onClick = onEnd), contentAlignment = Alignment.Center) { Glyph("close", white, 26.dp, 2f) }
        }
        else -> Row(mod.navigationBarsPadding().padding(20.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(
                Modifier.width(88.dp).height(72.dp).clip(KomaCorner(26.dp)).background(soft).clickable(onClick = onFlip),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
            ) {
                Glyph("refresh", white, 24.dp, 2f)
                Spacer(Modifier.height(6.dp))
                BasicText("FLIP", style = monoStyle(white.copy(alpha = 0.85f), 9, bold = true))
            }
            Box(Modifier.weight(1f).height(72.dp).clip(KomaCorner(26.dp)).background(Decline).clickable(onClick = onEnd), contentAlignment = Alignment.Center) {
                BasicText("END CALL", style = monoStyle(white, 13, bold = true))
            }
        }
    }
}
