package app.koma.launcher.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.ContactsContract
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.Density
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.runtime.produceState
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.zIndex
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.koma.launcher.data.Author
import app.koma.launcher.data.Qr

/** The privacy policy has a version; a person has to accept the current one before Koma works. Raise it when the text changes. */
internal const val POLICY_VERSION = 1
private const val POLICY_UPDATED = "19 December 2026"

private class Build(val name: String, val code: Long)

@Composable
private fun rememberBuild(): Build {
    val ctx = LocalContext.current
    return remember {
        try {
            val p = ctx.packageManager.getPackageInfo(ctx.packageName, 0)
            Build(p.versionName ?: "", p.longVersionCode)
        } catch (e: Exception) {
            Build("", 0L)
        }
    }
}

/** Version text for the System page. */
@Composable
internal fun versionText(): String = rememberBuild().name.let { if (it.isEmpty()) "" else "Version $it" }

@Composable
private fun Line(label: String, value: String) {
    val pal = LocalPalette.current
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        BasicText(label, style = monoStyle(pal.onGround.copy(alpha = 0.55f), 10, bold = true))
        BasicText(value, style = bodyStyle(pal.onGround, 14, medium = true), maxLines = 1)
    }
}

/**
 * Koma's mark: a capital H whose right shoulder is cut away and replaced by a dot, which also reads as a K. Drawn from shapes, so it does not
 * depend on any font. [sheen] (0 to 1), read while drawing, moves a soft rainbow band across the tile, like a hologram.
 */
@Composable
internal fun KomaMark(size: Dp, tile: Color, ink: Color, dot: Color, sheen: (() -> Float)? = null) {
    Canvas(Modifier.size(size)) {
        val s = this.size.minDimension
        val frame = Path().apply { addRoundRect(RoundRect(0f, 0f, s, s, CornerRadius(s * 0.3f))) }
        clipPath(frame) {
            drawRect(tile)
            val w = s * 0.13f
            drawLine(ink, Offset(s * 0.335f, s * 0.305f), Offset(s * 0.335f, s * 0.695f), w, StrokeCap.Round)
            val shape = Path().apply {
                moveTo(s * 0.335f, s * 0.497f)
                lineTo(s * 0.665f, s * 0.497f)
                lineTo(s * 0.665f, s * 0.695f)
            }
            drawPath(shape, ink, style = androidx.compose.ui.graphics.drawscope.Stroke(w, cap = StrokeCap.Round, join = androidx.compose.ui.graphics.StrokeJoin.Round))
            drawRoundRect(dot, Offset(s * 0.6f, s * 0.24f), androidx.compose.ui.geometry.Size(w, w), CornerRadius(s * 0.04f))
            if (sheen != null) {
                val at = (sheen() * 2f - 0.5f) * s
                drawRect(
                    Brush.linearGradient(
                        listOf(Color.Transparent, Color(0x33FFFFFF), Color(0x3300E5FF), Color(0x33FF4FD8), Color(0x33FFE066), Color.Transparent),
                        Offset(at - s * 0.5f, 0f), Offset(at + s * 0.5f, s * 0.6f),
                    ),
                )
            }
        }
    }
}

/**
 * The QR code for [text] in the theme's colours: deep [ink] modules with rounded corners on a pale [paper] of the same hue.
 * The two stay far apart in lightness, so it scans in any theme. It is drawn once into a picture off the main thread, so turning the
 * card only moves a picture instead of redrawing a thousand shapes every frame.
 */
@Composable
private fun QrCode(text: String, size: Dp, paper: Color, ink: Color) {
    val picture by produceState<ImageBitmap?>(null, text, paper, ink) {
        value = withContext(Dispatchers.Default) {
            val modules = Qr.encode(text) ?: return@withContext null
            val n = modules.size
            val px = 560
            val path = Path().apply {
                fun finder(x: Int, y: Int) = (x < 7 && y < 7) || (x >= n - 7 && y < 7) || (x < 7 && y >= n - 7)
                modules.forEachIndexed { y, row ->
                    row.forEachIndexed { x, dark ->
                        if (dark) addRoundRect(RoundRect(x + 0.03f, y + 0.03f, x + 0.97f, y + 0.97f, CornerRadius(if (finder(x, y)) 0.16f else 0.3f)))
                    }
                }
            }
            val img = ImageBitmap(px, px)
            CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, androidx.compose.ui.graphics.Canvas(img), androidx.compose.ui.geometry.Size(px.toFloat(), px.toFloat())) {
                drawRect(paper)
                // A quiet margin of four modules all round, as a scanner expects.
                val unit = px / (n + 8f)
                scale(unit, Offset.Zero) { translate(4f, 4f) { drawPath(path, ink) } }
            }
            img
        }
    }
    Box(Modifier.size(size).clip(KomaCorner(20.dp)).background(paper)) {
        picture?.let { Image(it, null, Modifier.fillMaxSize(), filterQuality = androidx.compose.ui.graphics.FilterQuality.Medium) }
    }
}

private fun open(ctx: Context, intent: Intent) {
    try { ctx.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (e: Exception) { }
}

private fun openUrl(ctx: Context, url: String) = open(ctx, Intent(Intent.ACTION_VIEW, Uri.parse(url)))

/** Opens a new email to the author. Subject and body go in the address itself, which every mail app reads. */
private fun mail(ctx: Context, subject: String, body: String = "") {
    val q = "?subject=" + Uri.encode(subject) + if (body.isEmpty()) "" else "&body=" + Uri.encode(body)
    open(ctx, Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:" + Uri.encode(Author.EMAIL, "@") + q)))
}

private fun saveContact(ctx: Context) {
    val web = ArrayList<ContentValues>()
    (listOf(Author.siteUrl, Author.githubUrl) + Author.social.map { it.second }).forEach { url ->
        web.add(ContentValues().apply {
            put(ContactsContract.Data.MIMETYPE, ContactsContract.CommonDataKinds.Website.CONTENT_ITEM_TYPE)
            put(ContactsContract.CommonDataKinds.Website.URL, url)
        })
    }
    open(
        ctx,
        Intent(ContactsContract.Intents.Insert.ACTION).setType(ContactsContract.RawContacts.CONTENT_TYPE)
            .putExtra(ContactsContract.Intents.Insert.NAME, Author.NAME)
            .putExtra(ContactsContract.Intents.Insert.EMAIL, Author.EMAIL)
            .putParcelableArrayListExtra(ContactsContract.Intents.Insert.DATA, web),
    )
}

private fun shareCard(ctx: Context) {
    val text = listOf(Author.NAME, Author.EMAIL, Author.siteUrl, Author.githubUrl).plus(Author.social.map { it.second }).joinToString("\n")
    open(ctx, Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), null))
}

/** One line of the card's back: an icon tile, the value and an arrow. Tap opens it, long press copies it. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun CardLine(glyph: String, value: String, tile: Color, onOpen: () -> Unit, onCopy: () -> Unit) {
    val pal = LocalPalette.current
    Row(
        Modifier.fillMaxWidth().clip(KomaCorner(14.dp)).background(pal.onGround.copy(alpha = 0.07f)).combinedClickable(onClick = onOpen, onLongClick = onCopy)
            .padding(start = 5.dp, end = 10.dp, top = 5.dp, bottom = 5.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(Modifier.size(28.dp).clip(KomaCorner(10.dp)).background(tile), contentAlignment = Alignment.Center) { Glyph(glyph, pal.ink, 15.dp, 2.2f) }
        BasicText(value, style = bodyStyle(pal.onGround, 14, medium = true), maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        Glyph("arrow", pal.onGround.copy(alpha = 0.4f), 14.dp, 2f)
    }
}

/**
 * The author's identity card: the mark on the front, tap to turn it over to the details, a QR code and the actions.
 * Both faces are built once and kept as cached layers, so turning the card only moves them. Everything takes the theme's colours.
 */
@Composable
private fun AuthorCard(state: HomeState) {
    val pal = state.palette
    val t = pal.tiles
    val ctx = LocalContext.current
    var back by remember { mutableStateOf(false) }
    var bigQr by remember { mutableStateOf(false) }
    val turn = animateFloatAsState(if (back) 180f else 0f, tween(480, easing = FastOutSlowInEasing), label = "flip")
    val density = LocalDensity.current.density
    val shape = remember { KomaCorner(28.dp) }
    val accent = t[0]
    val second = t[1 % t.size]
    val paper = lerp(accent, Color.White, 0.86f)
    val inkQr = lerp(accent, Color.Black, 0.82f)
    val qrText = Author.siteUrl
    val backdrop = Brush.linearGradient(listOf(lerp(pal.ground, accent, 0.2f), lerp(pal.ground, t[3 % t.size], 0.12f)))
    Box(Modifier.fillMaxWidth().height(248.dp)) {
        // Front: the mark, with a soft rainbow band that slides across as the card turns.
        Box(
            Modifier.fillMaxSize().zIndex(if (back) 0f else 1f)
                .graphicsLayer {
                    rotationY = turn.value; cameraDistance = 16f * density; alpha = if (turn.value <= 90f) 1f else 0f
                    this.shape = shape; clip = true; compositingStrategy = CompositingStrategy.Offscreen
                }
                .background(backdrop)
                .drawBehind {
                    // The mark as thin outlines, big and bleeding off the right edge, in a rainbow that slides as the card turns.
                    val u = size.height * 1.7f
                    val ox = size.width * 0.56f - 0.27f * u
                    val oy = size.height * 0.5f - 0.5f * u
                    val at = (turn.value / 180f * 1.6f - 0.3f) * size.width
                    val holo = Brush.linearGradient(
                        listOf(accent.copy(alpha = 0.25f), Color(0x4000E5FF), Color(0x40FF4FD8), Color(0x40FFE066), accent.copy(alpha = 0.25f)),
                        Offset(at, 0f), Offset(at + size.width * 0.9f, size.height),
                    )
                    val line = androidx.compose.ui.graphics.drawscope.Stroke(1.6f * density)
                    fun pill(x0: Float, y0: Float, x1: Float, y1: Float, r: Float) =
                        drawRoundRect(holo, Offset(ox + x0 * u, oy + y0 * u), androidx.compose.ui.geometry.Size((x1 - x0) * u, (y1 - y0) * u), CornerRadius(r * u), style = line)
                    pill(0.27f, 0.24f, 0.40f, 0.76f, 0.065f)
                    pill(0.27f, 0.43f, 0.73f, 0.56f, 0.065f)
                    pill(0.60f, 0.43f, 0.73f, 0.76f, 0.065f)
                    pill(0.60f, 0.24f, 0.73f, 0.37f, 0.04f)
                }
                .tap { back = true },
        ) {
            BasicText("KOMA", style = monoStyle(pal.onGround.copy(alpha = 0.6f), 10, bold = true), modifier = Modifier.align(Alignment.TopStart).padding(20.dp))
            BasicText("AUTHOR", style = monoStyle(pal.onGround.copy(alpha = 0.4f), 10, bold = true), modifier = Modifier.align(Alignment.TopEnd).padding(20.dp))
            Row(Modifier.align(Alignment.CenterStart).padding(start = 22.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                KomaMark(112.dp, lerp(accent, Color.Black, 0.82f), accent, second) { turn.value / 180f }
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    BasicText(Author.NAME, style = dispStyle(pal.onGround, 19), maxLines = 1)
                    BasicText(Author.SITE, style = monoStyle(pal.onGround.copy(alpha = 0.55f), 10, bold = true), maxLines = 1)
                }
            }
            Row(Modifier.align(Alignment.BottomStart).padding(20.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Glyph("refresh", pal.onGround.copy(alpha = 0.45f), 13.dp, 2f)
                BasicText("TAP TO TURN", style = monoStyle(pal.onGround.copy(alpha = 0.45f), 9, bold = true))
            }
        }
        // Back: the details, the QR code and the actions.
        Column(
            Modifier.fillMaxSize().zIndex(if (back) 1f else 0f)
                .graphicsLayer {
                    rotationY = turn.value + 180f; cameraDistance = 16f * density; alpha = if (turn.value > 90f) 1f else 0f
                    this.shape = shape; clip = true; compositingStrategy = CompositingStrategy.Offscreen
                }
                .background(backdrop).tap { back = false }.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    BasicText(Author.NAME, style = dispStyle(pal.onGround, 18), maxLines = 1, modifier = Modifier.padding(start = 2.dp, bottom = 2.dp))
                    CardLine("mail", Author.EMAIL, accent, { mail(ctx, "Hello") }, { copy(ctx, Author.EMAIL) })
                    CardLine("globe", Author.SITE, second, { openUrl(ctx, Author.siteUrl) }, { copy(ctx, Author.siteUrl) })
                    CardLine("code", Author.GITHUB.removePrefix("github.com/"), t[2 % t.size], { openUrl(ctx, Author.githubUrl) }, { copy(ctx, Author.githubUrl) })
                    Author.social.forEach { (label, url) -> CardLine("link", label, t[3 % t.size], { openUrl(ctx, url) }, { copy(ctx, url) }) }
                }
                Column(
                    Modifier.drawBehind {
                        // Squares inside squares round the code, drawn past its edges and cut off by the card.
                        val c = Offset(size.width / 2f, 104.dp.toPx() / 2f)
                        for (i in 1..7) {
                            val half = 52.dp.toPx() + i * 13.dp.toPx()
                            drawRoundRect(accent.copy(alpha = 0.16f - i * 0.016f), Offset(c.x - half, c.y - half), androidx.compose.ui.geometry.Size(half * 2, half * 2), CornerRadius(half * 0.3f), style = androidx.compose.ui.graphics.drawscope.Stroke(1.5f * density))
                        }
                    },
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Box(Modifier.tap { bigQr = true }) { QrCode(qrText, 104.dp, paper, inkQr) }
                    BasicText("SCAN TO VISIT", style = monoStyle(pal.onGround.copy(alpha = 0.5f), 8, bold = true))
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Pill("SAVE CONTACT", accent, pal.ink, Modifier.weight(1f), height = 42) { saveContact(ctx) }
                Pill("SHARE", pal.onGround.copy(alpha = 0.12f), pal.onGround, Modifier.weight(1f), height = 42) { shareCard(ctx) }
            }
        }
    }
    if (bigQr) Dialog(onDismissRequest = { bigQr = false }) {
        Column(
            Modifier.clip(KomaCorner(32.dp)).background(pal.ground).tap { bigQr = false }.padding(18.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            QrCode(qrText, 280.dp, paper, inkQr)
            BasicText("SCAN TO VISIT", style = monoStyle(pal.onGround.copy(alpha = 0.6f), 10, bold = true))
        }
    }
}

/** About Koma: the author's card, privacy, support and the build. */
@Composable
internal fun AboutPage(state: HomeState) {
    val pal = state.palette
    val t = pal.tiles
    val ctx = LocalContext.current
    val b = rememberBuild()
    val tag = "Koma ${b.name.ifEmpty { "?" }} (${b.code})"
    val device = "$tag\nAndroid ${android.os.Build.VERSION.RELEASE} (API ${android.os.Build.VERSION.SDK_INT})\n${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}"
    Page("About", "SETTINGS / SYSTEM", onBack = { state.settingsPage = "" }) {
        AuthorCard(state)
        Group("PRIVACY") {
            ListRow("Privacy policy", "", "lock", t[1 % t.size], onClick = { state.settingsPage = "privacy" })
            ListRow("Permissions", "", "info", t[2 % t.size], onClick = { state.settingsPage = "permissions" })
        }
        Group("SUPPORT") {
            ListRow("Send feedback", "", "mail", t[3 % t.size], onClick = { mail(ctx, "Feedback: $tag", "Hi,\n\n\n\n--\nSent from Koma\n$device") })
            ListRow("Report a bug", "", "flag", t[4 % t.size], onClick = { mail(ctx, "Bug report: $tag", "What happened:\n\n\nSteps to reproduce:\n1. \n2. \n3. \n\nWhat I expected:\n\n\nHow often it happens:\n\n\n--\nSent from Koma\n$device") })
        }
        Group("CREDITS") {
            GroupPad {
                Line("WEATHER", "Open-Meteo")
                Line("FONTS", "SIL Open Font License")
            }
        }
        Group("BUILD") {
            GroupPad {
                Line("VERSION", b.name.ifEmpty { "Unknown" })
                Line("BUILD", b.code.toString())
                Line("PACKAGE", ctx.packageName)
            }
        }
    }
}

private fun copy(ctx: Context, text: String) {
    try {
        ctx.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("koma", text))
        // Android 13 and later show their own "copied" confirmation, so Koma adds one only on older versions.
        if (android.os.Build.VERSION.SDK_INT < 33) Toast.makeText(ctx, "Copied", Toast.LENGTH_SHORT).show()
    } catch (e: Exception) {
    }
}

private class Perm(val name: String, val why: String, val optional: Boolean = false)

private val perms = listOf(
    Perm("Contacts", "Starred contacts, search and the Phone app."),
    Perm("Phone and call log", "Calling, the Phone app and the Recent calls tile."),
    Perm("Messages", "SMS and MMS in the Messages app."),
    Perm("Calendar", "The Calendar tile."),
    Perm("Approximate location", "The Weather place. Rounded coordinates only."),
    Perm("Camera and microphone", "Video calls and call recording."),
    Perm("Internet", "Weather, exchange rates and web search."),
    Perm("Alarms and notifications", "Alarms, timers and reminders."),
    Perm("Bluetooth and Wi-Fi state", "The Device and Bluetooth tiles."),
    Perm("Do not disturb", "Focus and Sleep can silence notifications."),
    Perm("Delete apps", "Uninstall from the app menu."),
    Perm("Usage access", "Screen time and app limits.", true),
    Perm("Notification access", "Now playing. Notification text is not read.", true),
    Perm("Accessibility service", "Focus Lock and gestures. It does not read the screen.", true),
    Perm("Display over other apps", "Alarm and call screens.", true),
    Perm("Battery optimisation", "Keeps alarms and timers on time.", true),
)

/** What each permission is for, and which ones are optional. */
@Composable
internal fun PermissionsPage(state: HomeState) {
    val pal = state.palette
    Page("Permissions", "SETTINGS / ABOUT", onBack = { state.settingsPage = "about" }) {
        BasicText("Asked only when a feature needs it. Refuse one and that feature stays empty.", style = bodyStyle(pal.onGround.copy(alpha = 0.8f), 14))
        Group("ASKED WHEN NEEDED") {
            perms.filter { !it.optional }.forEach { PermRow(it) }
        }
        Group("OPTIONAL, IN SYSTEM SETTINGS") {
            perms.filter { it.optional }.forEach { PermRow(it) }
        }
    }
}

@Composable
private fun PermRow(p: Perm) {
    val pal = LocalPalette.current
    GroupPad {
        BasicText(p.name, style = bodyStyle(pal.onGround, 15, medium = true))
        BasicText(p.why, style = bodyStyle(pal.onGround.copy(alpha = 0.7f), 13))
    }
}

private class PolicyPart(val glyph: String, val title: String, val intro: String? = null, val rows: List<Pair<String, String>> = emptyList(), val body: String? = null, val moreIntro: String? = null, val moreRows: List<Pair<String, String>> = emptyList())

private val policy = listOf(
    PolicyPart("phone", "On your phone", body = "Layout, settings, notes, tasks, reminders, messages, Focus history and fonts stay in Koma's private storage. Nothing is uploaded. Backups are off."),
    PolicyPart(
        "globe", "Sent from your phone", "Only when the feature is used.",
        listOf(
            "WEATHER" to "Rounded coordinates, or a place you search, go to Open-Meteo.",
            "CALCULATOR" to "Public services are asked for exchange rates.",
            "SUGGESTIONS" to "Off until you turn them on. Then what you type goes to Google.",
            "WEB SEARCH" to "Opens in your browser. That engine's policy applies.",
        ),
        "No name, account or device ID is sent. These services see your IP address, as any website does.",
    ),
    PolicyPart(
        "info", "Permissions", "Each is used only for its feature, asked when needed. Refuse or revoke any of them.",
        perms.filter { !it.optional }.map { it.name.uppercase() to it.why },
        moreIntro = "Optional, granted in system settings.", moreRows = perms.filter { it.optional }.map { it.name.uppercase() to it.why },
    ),
    PolicyPart("person", "Children", body = "Koma is not directed at children."),
    PolicyPart("mail", "Contact", body = "${Author.EMAIL}\nLast updated $POLICY_UPDATED."),
)

@Composable
private fun Chip(text: String, ink: Color) {
    Box(Modifier.clip(KomaCorner(8.dp)).background(ink.copy(alpha = 0.14f)).padding(horizontal = 9.dp, vertical = 5.dp)) {
        BasicText(text, style = monoStyle(ink, 9, bold = true), maxLines = 1)
    }
}

@Composable
private fun PolicyRow(k: String, v: String) {
    val pal = LocalPalette.current
    Column(Modifier.fillMaxWidth().clip(KomaCorner(14.dp)).background(pal.onGround.copy(alpha = 0.06f)).padding(horizontal = 12.dp, vertical = 9.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        BasicText(k, style = monoStyle(pal.onGround.copy(alpha = 0.5f), 9, bold = true))
        BasicText(v, style = bodyStyle(pal.onGround.copy(alpha = 0.9f), 14))
    }
}

/** The summary card and the policy as sections that open on tap; the first two start open. */
@Composable
private fun PolicySections(state: HomeState) {
    val pal = state.palette
    val t = pal.tiles
    var open by remember { mutableStateOf(setOf(0, 1)) }
    HeroBox(t[0]) {
        BasicText("YOUR DATA", style = monoStyle(pal.ink.copy(alpha = 0.7f), 10, bold = true))
        BasicText("Stays on your phone.", style = dispStyle(pal.ink, 30))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Chip("NO ACCOUNT", pal.ink)
            Chip("NO ADS", pal.ink)
            Chip("NO ANALYTICS", pal.ink)
        }
    }
    policy.forEachIndexed { i, p ->
        val on = i in open
        val turn by animateFloatAsState(if (on) 90f else 0f, tween(220, easing = FastOutSlowInEasing), label = "turn")
        Column(Modifier.fillMaxWidth().clip(KomaCorner(22.dp)).background(cardBg())) {
            Row(
                Modifier.fillMaxWidth().tap { open = if (on) open - i else open + i }.padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                GlyphIcon(p.glyph, 34.dp, t[(i + 1) % t.size], pal.ink, pal.onGround)
                Spacer(Modifier.width(12.dp))
                BasicText(p.title, style = bodyStyle(pal.onGround, 16, medium = true), modifier = Modifier.weight(1f))
                Box(Modifier.graphicsLayer { rotationZ = turn }) { Glyph("chev", pal.onGround.copy(alpha = 0.45f), 20.dp, 2f) }
            }
            AnimatedVisibility(on, enter = expandVertically(tween(240, easing = FastOutSlowInEasing)) + fadeIn(tween(200)), exit = shrinkVertically(tween(200, easing = FastOutSlowInEasing)) + fadeOut(tween(100))) {
                Column(Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    p.intro?.let { BasicText(it, style = bodyStyle(pal.onGround.copy(alpha = 0.6f), 13)) }
                    p.rows.forEach { (k, v) -> PolicyRow(k, v) }
                    p.moreIntro?.let { BasicText(it, style = bodyStyle(pal.onGround.copy(alpha = 0.6f), 13)) }
                    p.moreRows.forEach { (k, v) -> PolicyRow(k, v) }
                    p.body?.let { BasicText(it, style = bodyStyle(pal.onGround.copy(alpha = 0.85f), 14)) }
                }
            }
        }
    }
}

/** The privacy policy, readable inside the app. */
@Composable
internal fun PrivacyPage(state: HomeState) {
    Page("Privacy policy", "SETTINGS / ABOUT", onBack = { state.settingsPage = "about" }) {
        PolicySections(state)
    }
}

/** Shown once the tutorial is over and before Koma asks to become the home app. Koma does nothing until it is accepted; declining closes it. */
@Composable
internal fun PolicyGate(state: HomeState, onAccept: () -> Unit, onDecline: () -> Unit) {
    val pal = state.palette
    BackHandler(onBack = onDecline)
    Box(Modifier.fillMaxSize().background(pal.ground).tap { }) {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).statusBarsPadding().padding(horizontal = 20.dp).padding(top = 20.dp, bottom = 190.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            BasicText("PRIVACY POLICY", style = monoStyle(pal.onGround.copy(alpha = 0.55f), 11, bold = true))
            BasicText("Before you start", style = dispStyle(pal.onGround, 34))
            Spacer(Modifier.height(4.dp))
            PolicySections(state)
        }
        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth()) {
            Box(Modifier.fillMaxWidth().height(36.dp).background(Brush.verticalGradient(listOf(Color.Transparent, pal.ground))))
            Column(Modifier.background(pal.ground).navigationBarsPadding().padding(horizontal = 20.dp).padding(bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Pill("ACCEPT", pal.tiles[0], pal.ink, Modifier.fillMaxWidth(), height = 56) { onAccept() }
                Pill("DECLINE AND CLOSE", Color.Transparent, pal.onGround.copy(alpha = 0.7f), Modifier.fillMaxWidth(), height = 44) { onDecline() }
            }
        }
    }
}
