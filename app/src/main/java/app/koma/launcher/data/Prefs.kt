package app.koma.launcher.data

import android.content.SharedPreferences
import androidx.compose.runtime.mutableStateOf
import kotlin.reflect.KProperty

/** A setting that is both Compose state (so the UI follows it) and saved to SharedPreferences. */
class Pref<T : Any>(private val sp: SharedPreferences, private val key: String, private val default: T) {
    @Suppress("UNCHECKED_CAST")
    private fun read(): T = when (default) {
        is Boolean -> sp.getBoolean(key, default)
        is Int -> sp.getInt(key, default)
        is Long -> sp.getLong(key, default)
        is String -> sp.getString(key, default) ?: default
        else -> default
    } as T

    private val state = mutableStateOf(read())

    init {
        synchronized(all) { all.add(java.lang.ref.WeakReference(this)) }
    }

    /** Reads the saved value again, for when another window of Koma changed it. */
    fun reload() {
        val v = read()
        if (v != state.value) state.value = v
    }

    companion object {
        private val all = ArrayList<java.lang.ref.WeakReference<Pref<*>>>()

        /** Every setting follows what is saved. Used when a window comes back after another one (Koma settings, say) changed settings. */
        fun reloadAll() {
            val live = synchronized(all) {
                all.removeAll { it.get() == null }
                all.toList()
            }
            live.forEach { it.get()?.reload() }
        }
    }

    operator fun getValue(thisRef: Any?, property: KProperty<*>): T = state.value

    operator fun setValue(thisRef: Any?, property: KProperty<*>, value: T) {
        state.value = value
        val e = sp.edit()
        when (value) {
            is Boolean -> e.putBoolean(key, value)
            is Int -> e.putInt(key, value)
            is Long -> e.putLong(key, value)
            is String -> e.putString(key, value)
            else -> Unit
        }
        e.apply()
    }
}

/** Every user setting in one place. */
class Prefs(sp: SharedPreferences) {
    init {
        live = this
        migrateStyle(sp)
        migrateSwipe(sp)
    }

    /** Swipe up used to have its own search switch next to the gesture. The gesture is now the only control: the old switch becomes the gesture. */
    private fun migrateSwipe(sp: SharedPreferences) {
        if (sp.getBoolean("swipe_v2", false)) return
        val raw = sp.getString("home_gestures", "") ?: ""
        val e = sp.edit()
        if ("up" !in Gestures.parse(raw) && sp.getBoolean("home_search", true)) e.putString("home_gestures", Gestures.set(raw, "up", "search"))
        e.remove("home_search").putBoolean("swipe_v2", true).apply()
    }

    /**
     * Solid, glass and tinted glass became one style, "default", with three settings. Whatever look was chosen before is carried
     * over as the settings that make the same look; the drawer panel now follows the one style too.
     */
    private fun migrateStyle(sp: SharedPreferences) {
        if (sp.getBoolean("style_v2", false)) return
        val e = sp.edit()
        when (sp.getString("tile_style", "solid")) {
            "glass" -> e.putString("tile_style", "default").putInt("style_alpha", 42).putInt("style_tint", 0).putInt("style_border", 50)
            "tint" -> e.putString("tile_style", "default").putInt("style_alpha", 32).putInt("style_tint", 100).putInt("style_border", 90)
            "solid" -> e.putString("tile_style", "default").putInt("style_alpha", 0).putInt("style_tint", 100).putInt("style_border", 0)
        }
        e.remove("drawer_panel_style").putBoolean("style_v2", true).apply()
    }

    companion object {
        /** The settings the open launcher uses, so the timer's notification buttons can change them. */
        @Volatile var live: Prefs? = null
    }

    /** "classic" (the free grid) or "today" (clock on top, three cards, music strip and a dock). Each keeps its own tiles. */
    var homeType by Pref(sp, "home_type", "classic")
    /** The Today home keeps its own number of columns. Its tiles are square-celled like the classic home's. */
    var todayCols by Pref(sp, "today_cols", 4)
    /** The two apps the Today dock held before its buttons became components. Only read, to carry them over. */
    var dock1 by Pref(sp, "dock_1", "")
    var dock2 by Pref(sp, "dock_2", "")
    /** The Today header: "left" or "centre", the clock size ("s", "m", "l"), the weather ("chip", "line" or "off"), and the date and greeting lines. */
    var todayAlign by Pref(sp, "today_align", "left")
    var todaySize by Pref(sp, "today_size", "m")
    /** The header clock: "classic", "stack", "words", "date" or "ring". */
    var todayStyle by Pref(sp, "today_style", "classic")
    var todayWeather by Pref(sp, "today_weather", "chip")
    var todayDate by Pref(sp, "today_date", true)
    var todayGreeting by Pref(sp, "today_greeting", true)
    /** The music app the Today music strip opens when nothing is playing. */
    var todayMusic by Pref(sp, "today_music", "")
    /** Removing a component leaves an empty space of its size instead of pulling the ones below up. */
    var keepGaps by Pref(sp, "keep_gaps", true)
    /** Double tap on an empty part of the home screen locks the phone (needs Koma's accessibility service). */
    var doubleTapLock by Pref(sp, "double_tap_lock", false)
    var musicStyle by Pref(sp, "music_style", "tape")
    /** When the running timer ends (epoch ms), or 0 when no timer is set. */
    var timerEnd by Pref(sp, "timer_end", 0L)
    var timerLen by Pref(sp, "timer_len", 0L)
    var timerLeft by Pref(sp, "timer_left", 0L)
    /** Per-app pop-up settings for the app drawer, as JSON. See [Popups]. */
    var popups by Pref(sp, "app_popups", "{}")
    /** Gestures on empty parts of the home screen: name -> action, as JSON (see Gestures). */
    var homeGestures by Pref(sp, "home_gestures", "")

    /** Everything that makes up the look of the launcher, for saving as a preset. */
    fun lookSnapshot(): org.json.JSONObject = org.json.JSONObject()
        .put("palette_id", paletteId).put("theme_mode", themeMode).put("follow", follow).put("variant", variant)
        .put("custom_seed", customSeed).put("ground", ground).put("tile_style", tileStyle).put("style_alpha", styleAlpha).put("style_tint", styleTint).put("style_border", styleBorder).put("style_blur", styleBlur).put("style_grain", styleGrain).put("font", font)
        .put("music_style", musicStyle).put("clock_style", clockStyle).put("clock_seconds", clockSeconds).put("clock_font", clockFont)
        .put("clock_tone", clockTone).put("text_scale", textScale).put("icon_style", iconStyle)
        .put("icon_shape", iconShape).put("tile_badge", tileBadge).put("bt_icon", btIcon).put("icon_pack", iconPack).put("force_icons", forceIcons)
        .put("drawer_bg", drawerBg).put("drawer_height", drawerHeight).put("drawer_panel", drawerPanel).put("drawer_panel_style", drawerPanelStyle).put("drawer_panel_color", drawerPanelColor)
        .put("today_align", todayAlign).put("today_size", todaySize).put("today_style", todayStyle).put("today_weather", todayWeather).put("today_date", todayDate).put("today_greeting", todayGreeting)
        .put("drawer_koma", drawerKoma).put("drawer_headers", drawerHeaders).put("use_image_colours", useImageColours)
        .put("image_seeds", imageSeeds).put("main_seed", mainSeed).put("grid_cols", gridCols)
        .put("grid_rows", gridRows).put("folders", foldersJson)

    fun restoreLook(o: org.json.JSONObject) {
        fun s(k: String, f: (String) -> Unit) { if (o.has(k)) f(o.getString(k)) }
        fun i(k: String, f: (Int) -> Unit) { if (o.has(k)) f(o.getInt(k)) }
        fun b(k: String, f: (Boolean) -> Unit) { if (o.has(k)) f(o.getBoolean(k)) }
        s("palette_id") { paletteId = it }; s("theme_mode") { themeMode = it }; b("follow") { follow = it }
        s("variant") { variant = it }; i("custom_seed") { customSeed = it }; i("ground") { ground = it }
        s("tile_style") { tileStyle = when (it) { "solid", "glass", "tint" -> "default"; else -> it } }; i("style_alpha") { styleAlpha = it }; i("style_tint") { styleTint = it }; i("style_border") { styleBorder = it }; i("style_blur") { styleBlur = it }; i("style_grain") { styleGrain = it }; s("font") { font = it }; s("clock_style") { clockStyle = it }; s("music_style") { musicStyle = it }
        b("clock_seconds") { clockSeconds = it }; s("clock_font") { clockFont = it }; s("clock_tone") { clockTone = it }
        i("text_scale") { textScale = it }; s("icon_style") { iconStyle = it }; s("icon_shape") { iconShape = it }; s("tile_badge") { tileBadge = it }; s("bt_icon") { btIcon = it }
        s("icon_pack") { iconPack = it }; b("force_icons") { forceIcons = it }; i("drawer_bg") { drawerBg = it }
        i("drawer_height") { drawerHeight = it }; b("drawer_panel") { drawerPanel = it }; s("drawer_panel_style") { drawerPanelStyle = it }; i("drawer_panel_color") { drawerPanelColor = it }
        s("today_align") { todayAlign = it }; s("today_size") { todaySize = it }; s("today_style") { todayStyle = it }; s("today_weather") { todayWeather = it }; b("today_date") { todayDate = it }; b("today_greeting") { todayGreeting = it }
        s("drawer_koma") { drawerKoma = it }; b("drawer_headers") { drawerHeaders = it }; b("use_image_colours") { useImageColours = it }
        s("image_seeds") { imageSeeds = it }; i("main_seed") { mainSeed = it }; i("grid_cols") { gridCols = it }
        i("grid_rows") { gridRows = it }; s("folders") { foldersJson = it }
    }

    // Colour
    var paletteId by Pref(sp, "palette_id", "amber")
    // Light or dark: "system" follows the phone, otherwise "light" or "dark".
    var themeMode by Pref(sp, "theme_mode", "dark")
    // Home grid: columns across, and how many rows fit on one screen (tile height follows).
    var gridCols by Pref(sp, "grid_cols", 4)
    var gridRows by Pref(sp, "grid_rows", 8)
    var follow by Pref(sp, "follow", false)
    var variant by Pref(sp, "variant", "tonal")
    var customSeed by Pref(sp, "custom_seed", 0xFFF2A541.toInt())
    /** 0 solid, 1 dimmed wallpaper, 2 clear wallpaper. */
    var ground by Pref(sp, "ground", 0)
    // The one surface style for tiles, the app drawer and search: "default" (see the three settings below) or a material such as "metal" or "wood".
    var tileStyle by Pref(sp, "tile_style", "default")
    /** The default style: how see-through surfaces are, 0 to 90 percent. */
    var styleAlpha by Pref(sp, "style_alpha", 0)
    /** The default style: 0 is the page's own colour, 100 is the tile's colour. */
    var styleTint by Pref(sp, "style_tint", 100)
    /** The default style: strength of the soft edge line, 0 to 100. */
    var styleBorder by Pref(sp, "style_border", 0)
    /** The default style: liquid glass, a blurred wallpaper behind surfaces, 0 to 100. Needs transparency. */
    var styleBlur by Pref(sp, "style_blur", 0)
    /** The default style: fine grain over see-through surfaces, 0 to 100. */
    var styleGrain by Pref(sp, "style_grain", 0)
    /** The Phone app: the tab it opens on ("recents", "contacts" or "keypad"). */
    var phoneTab by Pref(sp, "phone_tab", "recents")
    /** Which screen edge the fast-scroll handle sits on in long lists: "right" or "left". */
    var sliderSide by Pref(sp, "slider_side", "right")
    /** The Phone app: contacts sorted by "first" or "last" name. */
    var phoneSort by Pref(sp, "phone_sort", "first")
    /** The Phone app: fold repeated calls from one number on one day into a single line. */
    var phoneGroup by Pref(sp, "phone_group", true)
    /** The call screen layout, as in the clock's ring screen: classic, quiet, tiles, split or orbit. */
    var callLayout by Pref(sp, "call_layout", "classic")
    /** The call screen: the accent colour, as an index into the palette's tiles, or -1 for the first. */
    /** Which SIM calls go out on: "ask" every time, "system" (let the phone choose), or a SIM's key. */
    var callSim by Pref(sp, "call_sim", "ask")
    var callAccent by Pref(sp, "call_accent", -1)
    /** The call screen: show what Koma knows about a number that is not a contact. */
    var callInfoCard by Pref(sp, "call_info_card", true)
    /** The call screen: turn the screen off when the phone is held to the ear. */
    var callProximity by Pref(sp, "call_proximity", true)
    /** Reject calls from numbers that hide their number. */
    var callBlockPrivate by Pref(sp, "call_block_private", false)
    /** Reject calls from numbers that are not in the contacts. */
    var callBlockUnknown by Pref(sp, "call_block_unknown", false)
    /** Reject calls the network itself marks as spam (a name like "Spam Alert"). */
    var callBlockSpam by Pref(sp, "call_block_spam", true)
    /** Answering from the notification while another app is open shows a small pill instead of the full call screen. */
    var callPill by Pref(sp, "call_pill", true)
    /** How much the keypad vibrates under a finger: off, light or strong. */
    var keyHaptic by Pref(sp, "key_haptic", "light")
    /** How video calls are started: "auto" (the carrier first, Google Meet when it cannot do video), "carrier" (never Meet) or "meet" (always Meet). */
    var videoVia by Pref(sp, "video_via", "auto")
    /** The quick decline messages, one per line. Empty means the built-in ones. */
    var callDeclines by Pref(sp, "call_declines", "")
    /** The "make Koma your Phone app" card on Recents was closed. */
    var phoneRoleHide by Pref(sp, "phone_role_hide", false)
    /** True when the default style lets the wallpaper show through. */
    val seeThrough: Boolean get() = tileStyle == "default" && styleAlpha > 0
    /** True when the default style is plain, opaque tile colour with no edge: the original solid look. */
    val plainStyle: Boolean get() = tileStyle == "default" && styleAlpha == 0 && styleTint >= 100 && styleBorder == 0

    // Type and clock
    var font by Pref(sp, "font", "default")
    var clockStyle by Pref(sp, "clock_style", "poster")
    var clockSeconds by Pref(sp, "clock_seconds", false)
    /** "system", "12" or "24". */
    var clockHour by Pref(sp, "clock_hour", "system")
    var alarmTone by Pref(sp, "alarm_tone", "")
    var timerTone by Pref(sp, "timer_tone", "")
    var ringVibrate by Pref(sp, "ring_vibrate", true)
    var defaultSnooze by Pref(sp, "default_snooze", 10)
    /** Minutes before an alarm that "turn off your upcoming alarm?" shows. 0 is off. */
    var alarmLead by Pref(sp, "alarm_lead", 30)
    /** Show the dim Focus and Bedtime pages for a few seconds when the screen goes off, like an always-on display. */
    var aod by Pref(sp, "clock_aod", false)
    /** Minutes before a focus routine starts that a heads-up shows. 0 is off. */
    var routineLead by Pref(sp, "routine_lead", 30)
    /** How many times one alarm may be snoozed before only stop is left. 0 turns snooze off. */
    var snoozeMax by Pref(sp, "snooze_max", 3)
    /** An unanswered alarm snoozes by itself after a minute, and stops once no snoozes are left. */
    var autoSnooze by Pref(sp, "auto_snooze", true)
    /** An unanswered timer closes by itself after a minute. */
    var autoStopTimer by Pref(sp, "auto_stop_timer", true)
    /** Look of the full screen alarm and timer: classic, quiet, tiles, split or orbit. */
    var ringStyle by Pref(sp, "ring_style", "classic")
    var notesGrid by Pref(sp, "notes_grid", true)
    /** How notes are ordered after pinned ones: "updated", "created" or "title". */
    var notesSort by Pref(sp, "notes_sort", "updated")
    // The app the clock tile opens ("package/activity"); empty = find the phone's clock app.
    var clockApp by Pref(sp, "clock_app", "")
    // Weather tile: "auto" | "c" | "f"; a chosen place as "lat|lon|Name" (empty = this phone's location).
    var weatherUnit by Pref(sp, "weather_unit", "auto")
    var weatherPlace by Pref(sp, "weather_place", "")
    var weatherPlace2 by Pref(sp, "weather_place2", "")
    /** Cities added in the Weather app, one "lat|lon|Name" per line, and which place it last showed. */
    var weatherSaved by Pref(sp, "weather_saved", "")
    var weatherSel by Pref(sp, "weather_sel", 0)
    var foldersJson by Pref(sp, "folders", "")
    var weatherHiLo by Pref(sp, "weather_hilo", true)
    var weatherCat by Pref(sp, "weather_cat", true)
    var weatherCity by Pref(sp, "weather_city", false)
    var textScale by Pref(sp, "text_scale", 100)

    // Icons
    var iconStyle by Pref(sp, "icon_style", "koma")
    var iconShape by Pref(sp, "icon_shape", "squircle")
    var iconPack by Pref(sp, "icon_pack", "")
    var tileBadge by Pref(sp, "tile_badge", "circle")
    /** How the app limit shows while a limited app is open: "line" along the top or a small "ring" in a corner. */
    var limitStyle by Pref(sp, "limit_style", "line")
    var btIcon by Pref(sp, "bt_icon", "outline")
    var forceIcons by Pref(sp, "force_icons", true)

    // Search
    var engine by Pref(sp, "engine", "google")
    var customEngine by Pref(sp, "custom_engine", "")
    /** Off until turned on: suggestions come from Google, so they need what is typed to be sent. */
    var webSuggestions by Pref(sp, "web_suggestions", false)
    /** The version of the privacy policy that was accepted; 0 before it is. */
    var policyAccepted by Pref(sp, "policy_accepted", 0)

    // Misc
    /** 0 dimmed wallpaper, 1 clear wallpaper, 2 solid colour. */
    var drawerBg by Pref(sp, "drawer_bg", 0)
    /** 0 compact, 1 tall, 2 full height (default). */
    var drawerHeight by Pref(sp, "drawer_height", 2)
    var drawerPanel by Pref(sp, "drawer_panel", true)

    /** Kept only so older saved looks can still be read. The panel follows the one style now. */
    var drawerPanelStyle by Pref(sp, "drawer_panel_style", "")
    /** Palette index for the drawer panel, or -1 for the page colour. Only styles that take a colour use it. */
    var drawerPanelColor by Pref(sp, "drawer_panel_color", -1)
    /** "none" with the panel off, else the one style. */
    val drawerPanelLook: String get() = if (drawerPanel) tileStyle else "none"
    var drawerSearch by Pref(sp, "drawer_search", true)
    var drawerHeaders by Pref(sp, "drawer_headers", true)
    /** "alpha", "za", "recent" or "newest". */
    var drawerSort by Pref(sp, "drawer_sort", "alpha")
    /** Where Koma Settings and Koma apps sit in the drawer: "top" or "bottom". */
    var drawerKoma by Pref(sp, "drawer_koma", "top")
    /** "same" follows the launcher font. */
    var clockFont by Pref(sp, "clock_font", "same")
    /** "solid", "dim", "fade" or "outline". */
    var clockTone by Pref(sp, "clock_tone", "solid")
    /** Colours taken from a picked image: "a,b,c" as ARGB ints. Used when the phone shares no wallpaper colours. */
    /** True once the user picks an image for colours: it then wins over what the phone shares. */
    var useImageColours by Pref(sp, "use_image_colours", false)
    var imageSeeds by Pref(sp, "image_seeds", "")
    /** Which wallpaper colour leads the theme: an index into the extracted colours, -1 for the first. */
    var mainSeed by Pref(sp, "main_seed", -1)
    /** Package of the last music player seen playing, so the Music tile can open it later. */
    var lastMusic by Pref(sp, "last_music", "")
    /** App keys hidden from the drawer and recents. They still show up in search. Separated by "|". */
    var hiddenApps by Pref(sp, "hidden_apps", "")
    var leftHanded by Pref(sp, "left_handed", false)
    var bags by Pref(sp, "bags", "")
    var hiddenCalendars by Pref(sp, "hidden_cals", "")
    /** Chosen colour per calendar account as "account=index|account=index", the index being a palette colour. */
    var calColors by Pref(sp, "cal_colors", "")
    /** How often the Calendar tile reads the phone's calendars, in minutes. */
    var calRefreshMin by Pref(sp, "cal_refresh_min", 60)
    var recent by Pref(sp, "recent", "")
    var quickStrict by Pref(sp, "quick_strict", false)
    var focusMinutes by Pref(sp, "focus_minutes", 25)
    var focusBag by Pref(sp, "focus_bag", "")
}
