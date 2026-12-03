package com.clearway.tv

import android.util.Log
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.MonthDay
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.random.Random

private val DateFmt = DateTimeFormatter.ofPattern("EEEE, MMMM d", Locale.US)

private fun timeFormatter(use24h: Boolean, showAmPm: Boolean): DateTimeFormatter = DateTimeFormatter.ofPattern(
    when {
        use24h -> "HH:mm"
        showAmPm -> "h:mm a"
        else -> "h:mm"
    },
    Locale.US,
)

internal fun textStyle(
    size: TextUnit,
    color: Color,
    family: FontFamily = FONT_FAMILY,
    lineHeight: TextUnit = TextUnit.Unspecified,
    letterSpacing: TextUnit = TextUnit.Unspecified,
    tabular: Boolean = false,
    align: TextAlign = TextAlign.Unspecified,
) = TextStyle(
    color = color,
    fontSize = size,
    fontWeight = FontWeight.Medium,
    fontFamily = family,
    lineHeight = lineHeight,
    letterSpacing = letterSpacing,
    fontFeatureSettings = if (tabular) "tnum" else null,
    lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None),
    textAlign = align,
)

@Composable
fun HomeScreen(
    tiles: List<Tile>,
    resumeTick: Int,
    visible: Boolean,
    onTile: (Tile) -> Unit,
    onPowerOff: () -> Unit,
) {
    val context = LocalContext.current
    val ownerName = UserConfig.ownerName
    val weatherVersion = UserConfig.weatherVersion
    val leftCount = tiles.count { it.action is TileAction.Hdmi || it.action is TileAction.App }
    val utilityCount = (tiles.size - leftCount) + 1
    val dockMetrics = remember(leftCount, utilityCount) { dockMetricsFor(leftCount.coerceAtLeast(1), utilityCount) }

    LaunchedEffect(Unit) {
        if (!UserConfig.setupCompleted && !Prefs.initialSetupPrompted) {
            Prefs.initialSetupPrompted = true
            androidx.compose.runtime.withFrameNanos { }
            SetupState.open()
        }
    }

    LaunchedEffect(UserConfig.setupCompleted, SetupState.isOpen) {
        if (UserConfig.setupCompleted && !Prefs.welcomeTipsShown && !SetupState.isOpen) {
            delay(350L)
            if (UserConfig.setupCompleted && !Prefs.welcomeTipsShown && !SetupState.isOpen) {
                WelcomeTipsState.open()
            }
        }
    }

    var greeting by remember { mutableStateOf(Greeting.next(context, ownerName)) }
    var wordOfDay by remember { mutableStateOf(WordOfDayRepo.cached(context)) }

    LaunchedEffect(ownerName) {
        greeting = Greeting.next(context, ownerName)
    }

    LaunchedEffect(resumeTick, Prefs.wordOfTheDay) {
        if (!Prefs.wordOfTheDay) return@LaunchedEffect
        while (true) {
            WordOfDayRepo.fetch(context)?.let { wordOfDay = it }
            delay(3 * 60 * 60_000L)
        }
    }

    LaunchedEffect(visible, ownerName) {
        while (visible) {
            val seconds = Random.nextInt(GREETING_ROTATE_MIN_SECONDS, GREETING_ROTATE_MAX_SECONDS + 1)
            delay(seconds * 1000L)
            greeting = Greeting.next(context, ownerName)
        }
    }

    LaunchedEffect(dockMetrics) {
        PillLensState.dockWidthDp = dockMetrics.dockWidth.value
        GlassShadows.prepare(context.applicationContext, dockMetrics.dockWidth.value, dockMetrics.cellWidth.value)
    }

    LaunchedEffect(weatherVersion) {
        WeatherExtras.run(context.applicationContext)
    }

    LaunchedEffect(Unit) {
        coroutineScope {
            launch { OnThisDay.run(context.applicationContext) }
            launch { CalendarFeed.run(context.applicationContext) }
        }
    }

    val birthday = remember(resumeTick, ownerName, UserConfig.birthdayMonthDay, UserConfig.birthYear) { birthdayGreeting() }

    val night = rememberNight(resumeTick, visible)
    val photoDef = Theme.photo
    LaunchedEffect(night.stage, photoDef) { if (photoDef == null) BackgroundCache.ensure(context, night.stage) }
    LaunchedEffect(photoDef) { if (photoDef == null) BackgroundCache.preloadRest(context) }
    val cwId = Theme.colorway.id
    val dayBg = BackgroundCache.get(cwId, NightStage.DAY)
    val earlyBg = BackgroundCache.get(cwId, NightStage.EARLY)
    val deepBg = BackgroundCache.get(cwId, NightStage.DEEP)

    val fromId = Theme.fromId
    val cwFade = remember { Animatable(1f) }
    LaunchedEffect(fromId) {
        if (fromId != null) {
            cwFade.snapTo(0f)
            cwFade.animateTo(1f, tween(NIGHT_FADE_MS))
            Theme.endFade(context)
        }
    }

    LaunchedEffect(photoDef?.id, dockMetrics.dockWidth) {
        if (photoDef != null) {
            PillLensState.dockWidthDp = dockMetrics.dockWidth.value
            PhotoBg.rebakeDockIfNeeded(context, photoDef)
            PhotoBg.run(context, photoDef)
        }
    }
    val pendingPhoto = PhotoBg.pending
    LaunchedEffect(pendingPhoto) {
        val f = pendingPhoto ?: return@LaunchedEffect
        PhotoBg.beginFade(f)
        try {
            repeat(2) { androidx.compose.runtime.withFrameNanos { } }
            var last = 0L
            var p = 0.004f
            while (p < 1f) {
                androidx.compose.runtime.withFrameNanos { n ->
                    if (last != 0L) p += minOf(n - last, 50_000_000L) / (NIGHT_FADE_MS * 1_000_000f)
                    last = n
                }
                PhotoBg.setFade(p.coerceAtMost(1f))
            }
        } finally {
            withContext(NonCancellable) { PhotoBg.commit(f) }
        }
    }

    val fromPhoto = fromId?.let { photoThemeById(it) } != null
    val prevDay = fromId?.let { BackgroundCache.get(it, NightStage.DAY) }
    val prevEarly = fromId?.let { BackgroundCache.get(it, NightStage.EARLY) }
    val prevDeep = fromId?.let { BackgroundCache.get(it, NightStage.DEEP) }

    CompositionLocalProvider(LocalNight provides night) {
        Box(Modifier.fillMaxSize()) {
            Background(dayBg, earlyBg, deepBg, prevDay, prevEarly, prevDeep, cwFade.asState(), night)
            if (photoDef != null || fromPhoto) {
                PhotoLayer(night) {
                    when {
                        photoDef != null && fromId != null && !fromPhoto -> cwFade.value
                        photoDef == null && fromPhoto -> 1f - cwFade.value
                        else -> 1f
                    }
                }
            }

            Bouncer(
                active = visible && photoDef == null && !KeyCombos.settingsOpen && !CalAgenda.isOpen && !SetupState.isOpen && !AppsSheetState.isOpen && !WelcomeTipsState.isOpen,
                baseAlpha = { night.bouncerBaseAlpha() },
                tint = { night.accent() },
            )

            Box(
                Modifier.fillMaxSize().graphicsLayer {
                    alpha = homeVisibility()
                    compositingStrategy = CompositingStrategy.ModulateAlpha
                },
            ) {
                DateWeatherLine(resumeTick, weatherVersion)
                Clock(resumeTick)
                RotatingLine(birthday ?: greeting, if (Prefs.wordOfTheDay && photoDef == null) wordOfDay else null, visible)

                WifiIndicator(Modifier.align(Alignment.BottomEnd).padding(end = WIFI_MARGIN, bottom = WIFI_MARGIN))
                CornerToast(Modifier.align(Alignment.TopStart).padding(start = CORNER_TOAST_LEFT, top = CORNER_TOAST_TOP))
                StandbyToast(Modifier.align(Alignment.BottomCenter).padding(bottom = STANDBY_TOAST_BOTTOM))

                Column(
                    Modifier.align(Alignment.TopEnd).padding(end = CAL_PILL_RIGHT, top = CAL_PILL_TOP),
                    horizontalAlignment = Alignment.End,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(Modifier.onGloballyPositioned { PhotoGlass.cal = it.boundsInRoot().toPillRect(); TopPills.cal = PhotoGlass.cal }) {
                        CalendarPill()
                    }
                    Box(Modifier.onGloballyPositioned { TopPills.setup = it.boundsInRoot().toPillRect() }) {
                        SetupPillView()
                    }
                }
                TopPillHighlight()

                val sheetBusy by remember { derivedStateOf { sheetAnimatingOrOpen() } }
                Dock(
                    tiles = tiles,
                    metrics = dockMetrics,
                    onTile = onTile,
                    onPowerOff = onPowerOff,
                    iconStyle = Prefs.iconStyle,
                    resumeTick = resumeTick,
                    sheetOpen = sheetBusy,
                    topPillVisible = CalPill.visible || SetupPill.visible,
                    modifier = Modifier.align(Alignment.TopCenter).offset(y = DOCK_TOP_Y),
                )
            }

            AgendaHost()
            SettingsHost()
            SetupHost()
            AppsHost()
            WelcomeTipsHost()
        }
    }
}

private fun androidx.compose.ui.geometry.Rect.toPillRect(): android.graphics.RectF? =
    if (width < 2f || height < 2f) null else android.graphics.RectF(left, top, right, bottom)

@Volatile private var clockLensLogged = false

private fun birthdayGreeting(): String? {
    val today = LocalDate.now()
    val md = UserConfig.birthdayMonthDay ?: return null
    if (MonthDay.from(today) != md) return null
    val name = UserConfig.ownerName.trim()
    val age = UserConfig.birthYear?.let { today.year - it }?.takeIf { it in 1..150 }
    return when {
        name.isNotEmpty() && age != null -> "Happy birthday, $name \u2014 $age today"
        name.isNotEmpty() -> "Happy birthday, $name"
        age != null -> "Happy birthday \u2014 $age today"
        else -> "Happy birthday"
    }
}

@Composable
private fun PhotoLayer(night: NightUi, layerAlpha: () -> Float) {
    Box(Modifier.fillMaxSize()) {
        Box(
            Modifier.fillMaxSize().graphicsLayer { }.drawBehind {
                val la = layerAlpha()
                if (la <= 0f) return@drawBehind
                val dst = IntSize(size.width.roundToInt(), size.height.roundToInt())
                PhotoBg.cur?.let { drawImage(it.image, dstSize = dst, alpha = la, filterQuality = FilterQuality.None) }
                PhotoBg.nxt?.let { drawImage(it.image, dstSize = dst, alpha = PhotoBg.t * la, filterQuality = FilterQuality.None) }
            },
        )
        Box(
            Modifier.fillMaxSize().graphicsLayer { }.drawBehind {
                val hv = homeVisibility()
                val cur = PhotoBg.cur
                if (cur == null || layerAlpha() < 0.999f || hv <= 0.001f) return@drawBehind
                val nx = PhotoBg.nxt
                val ft = if (nx != null) PhotoBg.t else 1f
                val sx = size.width / cur.bitmap.width
                val sy = size.height / cur.bitmap.height
                cur.dockPatch?.let { p ->
                    drawImage(
                        p.image,
                        dstOffset = IntOffset((p.x * sx).roundToInt(), (p.y * sy).roundToInt()),
                        dstSize = IntSize((p.bitmap.width * sx).roundToInt(), (p.bitmap.height * sy).roundToInt()),
                        alpha = (if (nx != null) 1f - ft else 1f) * hv,
                        filterQuality = FilterQuality.None,
                    )
                }
                nx?.dockPatch?.let { p ->
                    val nsx = size.width / nx.bitmap.width
                    val nsy = size.height / nx.bitmap.height
                    drawImage(
                        p.image,
                        dstOffset = IntOffset((p.x * nsx).roundToInt(), (p.y * nsy).roundToInt()),
                        dstSize = IntSize((p.bitmap.width * nsx).roundToInt(), (p.bitmap.height * nsy).roundToInt()),
                        alpha = ft * hv,
                        filterQuality = FilterQuality.None,
                    )
                }
                if (hv >= 0.99f) {
                    val d = size.width / 960f
                    drawIntoCanvas { c -> PhotoGlass.cal?.let { PhotoBg.drawTopPill(c.nativeCanvas, cur, it, d, nx, ft, hv) } }
                }
            },
        )
        Box(
            Modifier.fillMaxSize().graphicsLayer { }.drawBehind {
                PillLensState.version.intValue
                val hv = homeVisibility()
                val cur = PhotoBg.cur
                if (cur == null || layerAlpha() < 0.999f || hv < 0.99f) return@drawBehind
                val nx = PhotoBg.nxt
                val ft = if (nx != null) PhotoBg.t else 1f
                drawIntoCanvas { c ->
                    PhotoBg.drawPillWarp(c.nativeCanvas, cur.bitmap, size.width, nx?.bitmap, ft, hv)
                    val th = TopPills.hl
                    if (th.placed && th.a.value > 0.5f) {
                        th.liveRect(density, TopPills.live)
                        PhotoBg.drawTopPill(c.nativeCanvas, cur, TopPills.live, size.width / 960f, nx, ft, hv)
                    }
                }
            },
        )
        Box(
            Modifier.fillMaxSize().graphicsLayer { }.drawBehind {
                val dim = night.photoDim()
                if (dim < 0.999f) drawRect(Color.Black, alpha = (1f - dim) * layerAlpha())
            },
        )
    }
}

@Composable
private fun Background(
    day: ImageBitmap?, early: ImageBitmap?, deep: ImageBitmap?,
    prevDay: ImageBitmap?, prevEarly: ImageBitmap?, prevDeep: ImageBitmap?,
    cwFade: State<Float>, night: NightUi,
) {
    val dayFade = animateFloatAsState(if (day != null) 1f else 0f, tween(BG_FADE_MS), label = "bgFade")
    val earlyFade = animateFloatAsState(if (early != null) 1f else 0f, tween(BG_FADE_MS), label = "bgEarlyFade")
    val deepFade = animateFloatAsState(if (deep != null) 1f else 0f, tween(BG_FADE_MS), label = "bgDeepFade")
    val cw = Theme.colorway
    val dayBase = Theme.palette.base
    val earlyBase = remember(cw.id) { stageBase(NightStage.EARLY, cw) }
    val deepBase = remember(cw.id) { stageBase(NightStage.DEEP, cw) }
    Box(Modifier.fillMaxSize()) {
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    compositingStrategy = CompositingStrategy.Offscreen
                    alpha = if (night.a1() >= 0.999f || night.a2() >= 0.999f) 0f else 1f
                }
                .drawBehind {
                    drawRect(dayBase)
                    val dst = IntSize(size.width.roundToInt(), size.height.roundToInt())
                    if (prevDay != null && cwFade.value < 1f) drawImage(prevDay, dstSize = dst, filterQuality = FilterQuality.None)
                    if (day != null) drawImage(day, dstSize = dst, alpha = dayFade.value * cwFade.value, filterQuality = FilterQuality.None)
                },
        )
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    compositingStrategy = CompositingStrategy.Offscreen
                    alpha = if (night.a2() >= 0.999f) 0f else night.a1()
                }
                .drawBehind {
                    drawRect(earlyBase)
                    val dst = IntSize(size.width.roundToInt(), size.height.roundToInt())
                    if (prevEarly != null && cwFade.value < 1f) drawImage(prevEarly, dstSize = dst, filterQuality = FilterQuality.None)
                    if (early != null) drawImage(early, dstSize = dst, alpha = earlyFade.value * cwFade.value, filterQuality = FilterQuality.None)
                },
        )
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    compositingStrategy = CompositingStrategy.Offscreen
                    alpha = night.a2()
                }
                .drawBehind {
                    drawRect(deepBase)
                    val dst = IntSize(size.width.roundToInt(), size.height.roundToInt())
                    if (prevDeep != null && cwFade.value < 1f) drawImage(prevDeep, dstSize = dst, filterQuality = FilterQuality.None)
                    if (deep != null) drawImage(deep, dstSize = dst, alpha = deepFade.value * cwFade.value, filterQuality = FilterQuality.None)
                },
        )
    }
}

@Composable
private fun rememberMinuteTime(resumeTick: Int): State<LocalDateTime> {
    val time = remember { mutableStateOf(LocalDateTime.now()) }
    LaunchedEffect(resumeTick) {
        while (true) {
            time.value = LocalDateTime.now()
            delay(60_000L - System.currentTimeMillis() % 60_000L + 50L)
        }
    }
    return time
}

@Composable
private fun Clock(resumeTick: Int) {
    val now by rememberMinuteTime(resumeTick)
    val night = LocalNight.current
    val use24h = UserConfig.use24HourClock
    val showAmPm = UserConfig.showAmPm
    val fmt = remember(use24h, showAmPm) { timeFormatter(use24h, showAmPm) }
    val text = now.format(fmt)
    val style = Prefs.clockStyle
    val clockSp = CLOCK_SP
    val glass = style != ClockStyle.SOLID
    val style0 = textStyle(
        clockSp, TEXT_PRIMARY, DISPLAY_FONT_FAMILY, lineHeight = clockSp,
        letterSpacing = CLOCK_LETTER_SPACING * (clockSp.value / CLOCK_SP.value), tabular = true, align = TextAlign.Center,
    )
    if (!glass) {
        BasicText(
            text,
            Modifier.fillMaxWidth().offset(y = CLOCK_TOP),
            style = style0,
            maxLines = 1,
            softWrap = false,
            color = { night.t1() },
        )
        return
    }
    val context = LocalContext.current.applicationContext
    val density = LocalDensity.current
    val sizePx = with(density) { clockSp.toPx() }
    val spacingEm = CLOCK_LETTER_SPACING.value / CLOCK_SP.value
    val step by remember(night) { derivedStateOf { night.blendKey() } }
    val color = night.t1AtKey(step)
    if (style != ClockStyle.FULL_GLASS) SideEffect { ClockLensState.clear() }
    var origin by remember { mutableStateOf(Offset.Zero) }
    val cache = remember { java.util.concurrent.ConcurrentHashMap<String, Pair<GlassClockRender, ImageBitmap>>() }
    val lensFrame by remember { derivedStateOf { if (Theme.photo != null) PhotoBg.lensFrame() else null } }
    val clockTopPx = with(density) { CLOCK_TOP.toPx() }
    fun keyFor(t: String, f: PhotoFrame? = lensFrame) =
        "$t|$style|$step|$sizePx" + (if (f != null && origin != Offset.Zero) "|lens${System.identityHashCode(f)}|${origin.x.roundToInt()},${origin.y.roundToInt()}" else "")
    val key = keyFor(text)
    val nextKey = keyFor(now.plusMinutes(1).format(fmt))
    var stagedKey by remember { mutableStateOf("") }
    var shown by remember { mutableStateOf<Pair<GlassClockRender, ImageBitmap>?>(null) }
    suspend fun ensure(k: String, t: String, f: PhotoFrame? = lensFrame): Pair<GlassClockRender, ImageBitmap> =
        cache[k] ?: withContext(GlyphRenderDispatcher) {
            val t0 = android.os.SystemClock.elapsedRealtime()
            val lens = if (f != null && origin != Offset.Zero) ClockLens(f.bitmap, origin.x, clockTopPx + origin.y, night.photoDimAtKey(step), CLOCK_LENS_PEAK_DP * density.density, CLOCK_LENS_BEZEL_DP * density.density) else null
            val r = GlassClock.render(context, t, sizePx, spacingEm, color, style, lens)
            r.bitmap.prepareToDraw()
            if (lens != null && !clockLensLogged) { clockLensLogged = true; Log.i("Clearway", "[clock] lens render ${android.os.SystemClock.elapsedRealtime() - t0}ms") }
            (r to r.bitmap.asImageBitmap()).also { cache[k] = it }
        }
    LaunchedEffect(key) {
        shown = ensure(key, text)
        cache.keys.removeAll { it != key && it != nextKey && it != stagedKey }
    }
    val pendingPhoto = PhotoBg.pending
    LaunchedEffect(pendingPhoto) {
        if (pendingPhoto == null || Theme.photo == null) return@LaunchedEffect
        val k = keyFor(text, pendingPhoto)
        stagedKey = k
        ensure(k, text, pendingPhoto)
    }
    LaunchedEffect(nextKey) {
        delay(CLOCK_PRERENDER_DELAY_MS)
        ensure(nextKey, now.plusMinutes(1).format(fmt))
    }
    val rendered = cache[key] ?: shown ?: remember { val r = GlassClock.render(context, text, sizePx, spacingEm, color, style); r to r.bitmap.asImageBitmap() }
    BasicText(
        text,
        Modifier.fillMaxWidth().offset(y = CLOCK_TOP).drawBehind {
            val r = rendered.first
            drawImage(rendered.second, Offset(origin.x - r.originX, origin.y - r.baselineY))
            if (style == ClockStyle.FULL_GLASS) ClockLensState.set(r.glyphPath, r.glyphBounds, origin.x, origin.y + CLOCK_TOP.toPx())
        },
        style = style0,
        maxLines = 1,
        softWrap = false,
        color = { Color.Transparent },
        onTextLayout = { l ->
            val o = Offset(l.getLineLeft(0), l.getLineBaseline(0))
            if (o != origin) origin = o
        },
    )
}

private fun weatherIcon(summary: String) = when (summary) {
    "Clear", "Mostly clear" -> R.drawable.ic_wx_sun
    "Partly cloudy" -> R.drawable.ic_wx_partly
    "Fog" -> R.drawable.ic_wx_fog
    "Drizzle", "Rain", "Showers" -> R.drawable.ic_wx_rain
    "Snow", "Snow showers" -> R.drawable.ic_wx_snow
    "Thunderstorms" -> R.drawable.ic_wx_bolt
    else -> R.drawable.ic_wx_cloud
}

@Composable
private fun DateWeatherLine(resumeTick: Int, weatherVersion: Int) {
    val context = LocalContext.current
    val now by rememberMinuteTime(resumeTick)
    val night = LocalNight.current
    var weather by remember(weatherVersion) { mutableStateOf(WeatherRepo.cached(context)) }
    LaunchedEffect(resumeTick, weatherVersion) {
        if (UserConfig.weatherLat == null || UserConfig.weatherLon == null) {
            weather = null
            return@LaunchedEffect
        }
        while (true) {
            WeatherRepo.fetch(context)?.let { weather = it }
            delay(30 * 60_000L)
        }
    }
    val dateStyle = textStyle(DATE_SP, TEXT_SECONDARY, lineHeight = DATE_SP * 1.3f, tabular = true)
    val photo = Theme.photo != null
    Row(
        Modifier.fillMaxWidth().offset(y = DATE_TOP).height(DATE_LINE_HEIGHT),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (photo) HaloText(now.format(DateFmt), night)
        else BasicText(now.format(DateFmt), style = dateStyle, maxLines = 1, softWrap = false, color = { night.t2() })
        weather?.let { w ->
            if (photo) Box(Modifier.padding(horizontal = DATE_SEPARATOR_MARGIN)) { HaloText("\u00B7", night) }
            else BasicText("\u00B7", Modifier.padding(horizontal = DATE_SEPARATOR_MARGIN), style = dateStyle, color = { night.t2() })
            val icon = painterResource(weatherIcon(w.summary))
            val moonIcon = painterResource(remember(now.toLocalDate()) { Moon.tonight().iconRes })
            Spacer(
                Modifier.size(WEATHER_ICON_SIZE).drawBehind {
                    val n = night.nightMix()
                    val tint = ColorFilter.tint(night.accent())
                    if (n < 1f) with(icon) { draw(size, alpha = 1f - n, colorFilter = tint) }
                    if (n > 0f) with(moonIcon) { draw(size, alpha = n, colorFilter = tint) }
                },
            )
            Spacer(Modifier.size(WEATHER_ICON_GAP))
            if (photo) HaloText("${w.temp}\u00B0", night)
            else BasicText("${w.temp}\u00B0", style = textStyle(DATE_SP, TEXT_PRIMARY, lineHeight = DATE_SP * 1.3f, tabular = true), maxLines = 1, color = { night.t2() })
        }
    }
}

@Composable
private fun HaloText(text: String, night: NightUi) {
    val ctx = LocalContext.current.applicationContext
    val density = LocalDensity.current
    val spec = remember(density) { with(density) { LineSpec(DATE_SP.toPx(), (DATE_SP * 1.3f).toPx(), 4000, 0, PHOTO_DATE_ALPHA_DAY, true) } }
    val entry = remember(text) { LineEntry("date", "date", text) }
    LaunchedEffect(entry, spec) { LineImages.ensure(ctx, entry, spec) }
    val img = LineImages.peek(entry, spec)
    if (img == null) {
        BasicText(text, style = textStyle(DATE_SP, TEXT_SECONDARY, lineHeight = DATE_SP * 1.3f, tabular = true), maxLines = 1, softWrap = false, color = { Color.Transparent })
        return
    }
    Spacer(
        Modifier.size(with(density) { img.textW.toDp() }, with(density) { img.h.toDp() }).drawBehind {
            img.halo?.let { drawImage(it, Offset(-img.haloPad.toFloat(), -img.haloPad.toFloat())) }
            val k = 1f - night.nightMix() * (1f - PHOTO_DATE_ALPHA_NIGHT / PHOTO_DATE_ALPHA_DAY)
            drawImage(img.image, Offset.Zero, alpha = k, colorFilter = ColorFilter.tint(night.t1()))
        },
    )
}

internal fun Color.scaled(f: Float) = copy(alpha = (alpha * f).coerceIn(0f, 1f))

private fun Modifier.fadeLayer(visibility: () -> Float) = graphicsLayer {
    val v = visibility()
    alpha = maxOf(v, ROTATE_HIDDEN_ALPHA)
    translationY = ROTATE_DRIFT.toPx() * (1f - v)
    compositingStrategy = CompositingStrategy.ModulateAlpha
}

@Composable
private fun RotatingLine(greeting: String, word: WordOfDay?, visible: Boolean) {
    val night = LocalNight.current
    val wx by WeatherExtras.items.collectAsState()
    val otd by OnThisDay.item.collectAsState()
    val avail = buildLineEntries(greeting, word, wx, otd)
    if (avail.isEmpty()) return
    val availNow = rememberUpdatedState(avail)
    val density = LocalDensity.current
    val spec = with(density) {
        val tp = ROTATE_LINE_SP.toPx()
        LineSpec(
            tp, tp * ROTATE_LINE_LINE_HEIGHT, ROTATE_LINE_MAX_WIDTH.roundToPx(),
            (ALERT_DOT_SIZE + ALERT_DOT_GLOW_PAD * 2 + (ROTATE_ITEM_GAP - ALERT_DOT_GLOW_PAD).coerceAtLeast(0.dp)).roundToPx(),
        )
    }
    val specNow = rememberUpdatedState(spec)
    val appCtx = LocalContext.current.applicationContext
    val entries = avail.values.toList()
    LaunchedEffect(entries, spec) { LineImages.prefetch(appCtx, entries, spec) }
    val start = remember {
        val p = if (ROTATE_LINE_ORDER[LineCursor.pos] in avail) LineCursor.pos else nextLinePos(LineCursor.pos, avail).coerceAtLeast(0)
        LineCursor.pos = p
        avail[ROTATE_LINE_ORDER[p]] ?: avail.values.first()
    }
    var slotA by remember { mutableStateOf(start) }
    var slotB by remember { mutableStateOf(start) }
    var showB by remember { mutableStateOf(false) }
    LaunchedEffect(visible) {
        while (visible) {
            delay(ROTATE_LINE_SECONDS * 1000L)
            val c = availNow.value
            val np = nextLinePos(LineCursor.pos, c)
            if (np < 0) continue
            LineCursor.pos = np
            val next = c[ROTATE_LINE_ORDER[np]] ?: continue
            val shown = if (showB) slotB else slotA
            if (next.key == shown.key) continue
            LineImages.ensure(appCtx, next, specNow.value)
            if (showB) slotA = next else slotB = next
            showB = !showB
        }
    }
    LaunchedEffect(visible, showB) {
        if (!visible) return@LaunchedEffect
        delay(ROTATE_PRESTAGE_DELAY_MS)
        val c = availNow.value
        val np = nextLinePos(LineCursor.pos, c)
        if (np < 0) return@LaunchedEffect
        val up = c[ROTATE_LINE_ORDER[np]] ?: return@LaunchedEffect
        LineImages.ensure(appCtx, up, specNow.value)
        if (showB) { if (slotA != up) slotA = up } else { if (slotB != up) slotB = up }
    }
    val p = animateFloatAsState(if (showB) 1f else 0f, tween(ROTATE_FADE_MS), label = "rotate")
    val fallback = avail.values.first()
    val a = avail[slotA.key]?.takeIf { LineImages.peek(it, spec) != null } ?: if (slotA.key in avail) slotA else fallback
    val b = avail[slotB.key]?.takeIf { LineImages.peek(it, spec) != null } ?: if (slotB.key in avail) slotB else fallback

    Box(Modifier.fillMaxWidth().offset(y = ROTATE_LINE_TOP)) {
        Box(Modifier.fillMaxWidth().fadeLayer { 1f - p.value }) {
            Crossfade(a, Modifier.fillMaxWidth(), animationSpec = if (showB) snap() else tween(ROTATE_GREETING_FADE_MS), label = "rotateA") { LineContent(it, spec, night) }
        }
        Box(Modifier.fillMaxWidth().fadeLayer { p.value }) {
            Crossfade(b, Modifier.fillMaxWidth(), animationSpec = if (!showB) snap() else tween(ROTATE_GREETING_FADE_MS), label = "rotateB") { LineContent(it, spec, night) }
        }
    }
}

@Composable
private fun LineContent(e: LineEntry, spec: LineSpec, night: NightUi) {
    val img = LineImages.peek(e, spec) ?: return
    val density = LocalDensity.current
    val lead = if (e.amber) spec.dotExtraPx else 0
    val glowPx = with(density) { (ALERT_DOT_SIZE + ALERT_DOT_GLOW_PAD * 2).toPx() }
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
        Spacer(
            Modifier.size(with(density) { (lead + img.textW).toDp() }, with(density) { img.h.toDp() }).drawBehind {
                if (e.amber) {
                    val c = night.amber()
                    val r = ALERT_DOT_SIZE.toPx() / 2f
                    val centre = Offset(glowPx / 2f, spec.lineHPx / 2f)
                    drawCircle(c.copy(alpha = ALERT_DOT_GLOW_ALPHA), r * 1.8f, centre)
                    drawCircle(c, r, centre)
                }
                if (Theme.photo != null) img.halo?.let { drawImage(it, Offset(lead.toFloat() - img.haloPad, -img.haloPad.toFloat())) }
                drawImage(img.image, Offset(lead.toFloat(), 0f), colorFilter = ColorFilter.tint(night.t1()))
            },
        )
    }
}

private class CellSpec(
    val id: String,
    val label: String,
    val art: TileIconArt,
    val glyphWidth: Dp,
    val glyphHeight: Dp,
    val offsetY: Dp,
    val x: Dp,
    val width: Dp,
)

private object DockWarm { var done = false }

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun Dock(
    tiles: List<Tile>,
    metrics: DockMetrics,
    onTile: (Tile) -> Unit,
    onPowerOff: () -> Unit,
    iconStyle: IconStyle,
    resumeTick: Int,
    sheetOpen: Boolean,
    topPillVisible: Boolean,
    modifier: Modifier,
) {
    val night = LocalNight.current
    val context = LocalContext.current
    val customVer = TileIcons.customIconsVersion
    val powerSize = dockGlyph(ICON_GLYPH_SIZE * POWER_GLYPH_SCALE, metrics.powerWidth)
    val boxHeight = maxOf(powerSize, tiles.maxOfOrNull { dockGlyph(it.glyphHeight, metrics.cellWidth) } ?: powerSize)
    val boxWidth = maxOf(powerSize, tiles.maxOfOrNull { dockGlyph(it.glyphWidth, metrics.cellWidth) } ?: powerSize)
    val tileCount = tiles.size
    val leftCount = tiles.count { it.action is TileAction.Hdmi || it.action is TileAction.App }
    val rightX = if (leftCount > 0) DOCK_INSET + (metrics.cellWidth + metrics.cellGap) * leftCount - metrics.cellGap + metrics.split else DOCK_INSET

    val cells = remember(tiles, metrics, customVer) {
        List(tileCount + 1) { i ->
            when {
                i < leftCount -> {
                    val t = tiles[i]
                    CellSpec(
                        t.id, t.label, TileIcons.resolve(context, t.iconKey, t.action, t.appIconGlass),
                        dockGlyph(t.glyphWidth, metrics.cellWidth), dockGlyph(t.glyphHeight, metrics.cellWidth),
                        t.iconOffsetY, DOCK_INSET + (metrics.cellWidth + metrics.cellGap) * i, metrics.cellWidth,
                    )
                }
                i < tileCount -> {
                    val t = tiles[i]
                    val rIdx = i - leftCount
                    CellSpec(
                        t.id, t.label, TileIcons.resolve(context, t.iconKey, t.action, t.appIconGlass),
                        dockGlyph(t.glyphWidth, metrics.powerWidth), dockGlyph(t.glyphHeight, metrics.powerWidth),
                        t.iconOffsetY, rightX + (metrics.powerWidth + metrics.cellGap) * rIdx, metrics.powerWidth,
                    )
                }
                else -> {
                    val rIdx = tileCount - leftCount
                    CellSpec(
                        "power", POWER_LABEL, TileIconArt.VectorRes(R.drawable.ic_dock_power_bold),
                        powerSize, powerSize, POWER_DY, rightX + (metrics.powerWidth + metrics.cellGap) * rIdx, metrics.powerWidth,
                    )
                }
            }
        }
    }
    val cellsNow = rememberUpdatedState(cells)
    val powerIndex = tileCount
    val requesters = remember(tileCount) { List(tileCount + 1) { FocusRequester() } }
    var armed by remember { mutableStateOf(false) }
    val initialIndex = remember { InputMonitor.lastInputTileIndex(context, tiles).coerceIn(0, cells.lastIndex) }
    var lastFocused by remember { mutableIntStateOf(initialIndex) }
    val armedP = animateFloatAsState(if (armed) 1f else 0f, tween(ARMED_ANIM_MS), label = "armed")

    LaunchedEffect(Unit) {
        if (DockWarm.done || !DOCK_WARM_ENABLED) return@LaunchedEffect
        delay(DOCK_WARM_DELAY_MS)
        if (sheetOpen || CalAgenda.isOpen) return@LaunchedEffect
        DockWarm.done = true
        val j = lastFocused.coerceIn(0, requesters.lastIndex)
        val k = if (j + 1 < requesters.size) j + 1 else (j - 1).coerceAtLeast(0)
        runCatching { requesters[k].requestFocus() }
        delay(DOCK_WARM_MOVE_MS)
        runCatching { requesters[j].requestFocus() }
    }

    val pillX = remember { Animatable(cells[initialIndex].x.value + cells[initialIndex].width.value / 2f) }
    val pillW = remember { Animatable(cells[initialIndex].width.value) }
    LaunchedEffect(cells) {
        val idx = lastFocused.coerceIn(0, cells.lastIndex)
        if (idx != lastFocused) lastFocused = idx
        val c = cells[idx]
        pillX.snapTo(c.x.value + c.width.value / 2f)
        pillW.snapTo(c.width.value)
    }
    LaunchedEffect(Unit) {
        val spec = spring<Float>(PILL_SPRING_DAMPING, PILL_SPRING_STIFFNESS, 0.05f)
        snapshotFlow { lastFocused }.collectLatest { i ->
            val list = cellsNow.value
            val c = list[i.coerceIn(0, list.lastIndex)]
            coroutineScope {
                launch { pillX.animateTo(c.x.value + c.width.value / 2f, spec) }
                launch { pillW.animateTo(c.width.value, spec) }
            }
        }
    }
    LaunchedEffect(armed) {
        if (armed) {
            delay(POWER_ARM_SECONDS * 1000L)
            armed = false
        }
    }
    LaunchedEffect(resumeTick, tileCount) {
        if (sheetOpen || CalAgenda.isOpen) return@LaunchedEffect
        val i = InputMonitor.lastInputTileIndex(context, tiles).coerceIn(0, requesters.lastIndex)
        runCatching { requesters[i].requestFocus() }
    }
    val wasOpen = remember { booleanArrayOf(false) }
    LaunchedEffect(sheetOpen) {
        if (wasOpen[0] && !sheetOpen && !CalPill.focused && !SetupPill.focused) {
            val idx = lastFocused.coerceIn(0, requesters.lastIndex)
            runCatching { requesters[idx].requestFocus() }
        }
        wasOpen[0] = sheetOpen
    }
    LaunchedEffect(CalPill.returnTick) {
        if (CalPill.returnTick > 0) {
            val idx = lastFocused.coerceIn(0, requesters.lastIndex)
            runCatching { requesters[idx].requestFocus() }
        }
    }
    val topFocusP = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        snapshotFlow { CalPill.focused || SetupPill.focused }.collect { topFocusP.animateTo(if (it) 1f else 0f, tween(FOCUS_ANIM_MS)) }
    }

    val sleepMin = Standby.sleepRemainingMinutes
    val sleepLabel = if (sleepMin > 0) String.format(SLEEP_LABEL_FORMAT, fmtMinutes(sleepMin)) else null

    var feedback by remember { mutableStateOf<Pair<Int, String>?>(null) }
    LaunchedEffect(feedback) { if (feedback != null) { delay(DOCK_LONG_PRESS_FEEDBACK_MS); feedback = null } }

    Box(modifier.size(metrics.dockWidth, DOCK_HEIGHT)) {
        Box(Modifier.fillMaxSize().graphicsLayer { alpha = night.dockGlassAlpha() }.dockGlass())

        if (leftCount > 0) {
            val lastCell = cells[leftCount - 1]
            Box(
                Modifier
                    .offset(
                        x = lastCell.x + lastCell.width + metrics.split / 2 - 0.5.dp,
                        y = (DOCK_HEIGHT - DIVIDER_HEIGHT) / 2,
                    )
                    .size(1.dp, DIVIDER_HEIGHT)
                    .background(Color.White.copy(alpha = DIVIDER_ALPHA)),
            )
        }

        Box(
            Modifier
                .offset(y = DOCK_INSET)
                .size(metrics.cellWidth, DOCK_CELL_HEIGHT)
                .graphicsLayer {
                    val x = pillX.value
                    val w = pillW.value
                    val stretch = min(abs(pillX.velocity) * PILL_STRETCH_PER_SPEED, PILL_STRETCH_MAX)
                    translationX = (x - metrics.cellWidth.value / 2f) * density
                    val ps = min(Prefs.pillScale, dockPillCap())
                    scaleX = (w / metrics.cellWidth.value) * (1f + stretch) * ps
                    scaleY = (1f - stretch * 0.4f) * ps
                    alpha = 1f - topFocusP.value
                    compositingStrategy = CompositingStrategy.ModulateAlpha
                    val nextW = w * (1f + stretch) * ps
                    val dockW = metrics.dockWidth.value
                    val warpAlpha = if (abs(pillX.velocity) > 65f) 0f else alpha
                    val changed = kotlin.math.abs(PillLensState.cx - x) > 0.05f ||
                        kotlin.math.abs(PillLensState.width - nextW) > 0.05f ||
                        kotlin.math.abs(PillLensState.heightScale - scaleY) > 0.001f ||
                        kotlin.math.abs(PillLensState.alpha - warpAlpha) > 0.005f ||
                        kotlin.math.abs(PillLensState.dockWidthDp - dockW) > 0.1f
                    if (changed) {
                        PillLensState.cx = x
                        PillLensState.width = nextW
                        PillLensState.heightScale = scaleY
                        PillLensState.alpha = warpAlpha
                        PillLensState.dockWidthDp = dockW
                        PillLensState.version.intValue = ++PillLensState.ticks
                    }
                }
                .pillGlass(armedP) { night.accent() },
        )

        cells.forEachIndexed { i, cell ->
            val isPower = i == powerIndex
            val action = tiles.getOrNull(i)?.action
            DockCell(
                isPower = isPower,
                cell = cell,
                label = if (feedback?.first == i) feedback!!.second else if (isPower && armed) POWER_ARMED_LABEL else if (isPower && sleepLabel != null) sleepLabel else cell.label,
                labelPinned = feedback?.first == i,
                labelMint = isPower && !armed && sleepLabel != null && feedback?.first != i,
                sleepShort = if (isPower && !armed && sleepMin > 0) fmtMinutes(sleepMin) else null,
                consoleOn = action is TileAction.Hdmi && InputMonitor.consoleOn[cell.label] == true,
                requester = requesters[i],
                up = if (!topPillVisible) FocusRequester.Cancel else if (CalPill.visible) CalPill.requester else SetupPill.requester,
                left = if (i == 0) FocusRequester.Cancel else requesters[i - 1],
                right = if (isPower) FocusRequester.Cancel else requesters[i + 1],
                armedP = if (isPower) armedP else null,
                armed = isPower && armed,
                utility = i >= leftCount,
                boxHeight = boxHeight,
                boxWidth = boxWidth,
                iconStyle = iconStyle,
                onFocused = {
                    lastFocused = i
                },
                onBlurred = {
                    if (isPower) armed = false
                    if (feedback?.first == i) feedback = null
                },
                onBounds = when (action) {
                    is TileAction.OpenApps -> { r -> SheetOrigins.apps = r }
                    is TileAction.OpenSettings -> { r -> SheetOrigins.settings = r }
                    else -> null
                },
                onLongPress = {
                    when {
                        isPower -> Standby.cycleSleepTimer()
                        action is TileAction.Hdmi -> feedback = i to dockHdmiLongPress(tiles[i], onTile)
                        action is TileAction.OpenSettings -> KeyCombos.openSettings()
                    }
                },
                onClick = {
                    if (!isPower) {
                        onTile(tiles[i])
                    } else if (armed) {
                        armed = false
                        onPowerOff()
                    } else {
                        armed = true
                    }
                },
            )
        }
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun DockCell(
    isPower: Boolean,
    cell: CellSpec,
    label: String,
    labelPinned: Boolean,
    labelMint: Boolean,
    sleepShort: String?,
    consoleOn: Boolean,
    requester: FocusRequester,
    up: FocusRequester,
    left: FocusRequester,
    right: FocusRequester,
    armedP: State<Float>?,
    armed: Boolean,
    utility: Boolean,
    boxHeight: Dp,
    boxWidth: Dp,
    iconStyle: IconStyle,
    onFocused: () -> Unit,
    onBlurred: () -> Unit,
    onBounds: ((android.graphics.RectF?) -> Unit)? = null,
    onLongPress: () -> Unit,
    onClick: () -> Unit,
) {
    val night = LocalNight.current
    var focused by remember { mutableStateOf(false) }
    val focusP = animateFloatAsState(if (focused) 1f else 0f, tween(FOCUS_ANIM_MS), label = "focus")
    val alwaysShowLabels = Prefs.alwaysShowDockLabels
    var labelHidden by remember { mutableStateOf(false) }
    LaunchedEffect(focused, armed, labelPinned, alwaysShowLabels) {
        labelHidden = false
        if (focused && !armed && !labelPinned && !alwaysShowLabels) { delay(DOCK_LABEL_HIDE_MS); labelHidden = true }
    }
    val labelShow = alwaysShowLabels || (focused && !labelHidden)
    val labelP = animateFloatAsState(if (labelShow) 1f else 0f, tween(if (labelShow) FOCUS_ANIM_MS else DOCK_LABEL_HIDE_ANIM_MS), label = "label")
    val interaction = remember { MutableInteractionSource() }
    val dotP = animateFloatAsState(if (consoleOn) 1f else 0f, tween(CONSOLE_DOT_FADE_MS), label = "consoleDot")
    val labelStyle = remember { textStyle(CELL_LABEL_SP, TEXT_PRIMARY, lineHeight = CELL_LABEL_SP * 1.2f, letterSpacing = (-0.2).sp, align = TextAlign.Center) }
    val measurer = androidx.compose.ui.text.rememberTextMeasurer()
    val labelWidthPx = remember(label, labelStyle) { measurer.measure(label, labelStyle, softWrap = false, maxLines = 1).size.width }
    var longFired by remember { mutableStateOf(false) }
    var pressCancelled by remember { mutableStateOf(false) }

    val density = LocalDensity.current
    val context = LocalContext.current
    val step by remember(night) { derivedStateOf { night.blendKey() } }
    val art = cell.art
    val appSource by produceState<AppIconSource?>(
        initialValue = (art as? TileIconArt.AppBitmap)?.initialSource,
        art,
    ) {
        if (art !is TileIconArt.AppBitmap) { value = null; return@produceState }
        if (value != null) return@produceState
        value = withContext(GlyphRenderDispatcher) {
            if (art.glass) TileIcons.loadAppIconSource(context, art.packageName)
            else TileIcons.loadAppIconBitmap(context, art.packageName)?.let { AppIconSource(it, null) }
        }
    }
    val isAppBitmap = art is TileIconArt.AppBitmap
    val isAppGlass = art is TileIconArt.AppBitmap && art.glass && iconStyle != IconStyle.SOLID
    val isFullColorApp = isAppBitmap && !isAppGlass

    val drawPainter: Painter = when (art) {
        is TileIconArt.VectorRes -> painterResource(art.resId)
        is TileIconArt.CustomBitmap -> remember(art.cacheKey) { BitmapPainter(art.bitmap.asImageBitmap()) }
        is TileIconArt.AppBitmap -> {
            val src = appSource
            if (src != null) {
                remember(art.cacheKey, src) {
                    val bmp = if (art.glass && src.adaptiveFg != null) src.adaptiveFg else src.fullSquare
                    BitmapPainter(bmp.asImageBitmap())
                }
            } else {
                painterResource(R.drawable.ic_cw_apps)
            }
        }
    }
    val renderPainter: Painter = when (art) {
        is TileIconArt.VectorRes -> painterResource(art.resId)
        is TileIconArt.CustomBitmap -> remember(art.cacheKey) { BitmapPainter(art.bitmap.asImageBitmap()) }
        is TileIconArt.AppBitmap -> drawPainter
    }

    val glyphSize = with(density) { fittedSize(drawPainter, cell.glyphWidth.toPx(), cell.glyphHeight.toPx()) }

    val styled by produceState<StyledGlyph?>(null, art, appSource, iconStyle, step, glyphSize) {
        if (isFullColorApp || iconStyle == IconStyle.SOLID) { value = null; return@produceState }
        if (art is TileIconArt.AppBitmap && appSource == null) { value = null; return@produceState }
        androidx.compose.runtime.withFrameNanos { }
        val color = night.t1AtKey(step)
        val src = appSource
        value = withContext(GlyphRenderDispatcher) {
            if (art is TileIconArt.AppBitmap && art.glass && src != null) renderAppGlassGlyph(src, glyphSize, color, focused = false)
            else renderStyledGlyph(renderPainter, glyphSize, color, iconStyle)
        }
    }
    val styledFocus by produceState<StyledGlyph?>(null, art, appSource, iconStyle, step, glyphSize) {
        if (isFullColorApp || iconStyle != IconStyle.GLASS) { value = null; return@produceState }
        if (art is TileIconArt.AppBitmap && appSource == null) { value = null; return@produceState }
        androidx.compose.runtime.withFrameNanos { }
        val color = night.t1AtKey(step)
        val src = appSource
        value = withContext(GlyphRenderDispatcher) {
            if (art is TileIconArt.AppBitmap && art.glass && src != null) renderAppGlassGlyph(src, glyphSize, color, focused = true)
            else renderStyledGlyph(renderPainter, glyphSize, color, iconStyle, focused = true)
        }
    }

    val lineHPx = with(density) { (CELL_LABEL_SP * 1.2f).toPx() }
    val gapPx = with(density) { GLYPH_LABEL_GAP.toPx() }
    val liftPx = (lineHPx + gapPx) / 2f
    val labelTopDp = with(density) { ((DOCK_CELL_HEIGHT.toPx() - (boxHeight.toPx() + gapPx + lineHPx)) / 2f + boxHeight.toPx() + gapPx).toDp() }
    val sleepStyle = remember { textStyle(DOCK_SLEEP_SHORT_SP, TEXT_PRIMARY, lineHeight = DOCK_SLEEP_SHORT_SP * 1.15f, tabular = true, align = TextAlign.Center) }

    Box(
        Modifier
            .offset(x = cell.x, y = DOCK_INSET)
            .size(cell.width, DOCK_CELL_HEIGHT)
            .then(if (onBounds != null) Modifier.onGloballyPositioned { onBounds(it.boundsInRoot().toPillRect()) } else Modifier)
            .drawBehind {
                val d = dotP.value
                if (d > 0f) {
                    val c = night.accent()
                    val fp = labelP.value
                    val r = CONSOLE_DOT_SIZE.toPx() / 2f
                    val labelTop = (size.height - (boxHeight.toPx() + gapPx + lineHPx)) / 2f + boxHeight.toPx() + gapPx
                    if (fp < 1f) {
                        val centre = Offset(size.width / 2f, minOf(size.height / 2f + boxHeight.toPx() / 2f + DOCK_DOT_ICON_GAP.toPx() + r, size.height - DOCK_DOT_EDGE_MIN.toPx() - r))
                        val a = d * (1f - fp)
                        drawCircle(c.copy(alpha = c.alpha * CONSOLE_DOT_GLOW_ALPHA * a), r * CONSOLE_DOT_GLOW_SCALE, centre)
                        drawCircle(c.copy(alpha = c.alpha * a), r, centre)
                    }
                    if (fp > 0f) {
                        val group = CONSOLE_DOT_SIZE.toPx() + CONSOLE_DOT_BESIDE_GAP.toPx() + labelWidthPx
                        val centre = Offset((size.width - group) / 2f + r, labelTop + lineHPx / 2f + CONSOLE_DOT_BESIDE_NUDGE.toPx())
                        val a = d * fp
                        drawCircle(c.copy(alpha = c.alpha * CONSOLE_DOT_GLOW_ALPHA * a), r * CONSOLE_DOT_GLOW_SCALE, centre)
                        drawCircle(c.copy(alpha = c.alpha * a), r, centre)
                    }
                }
            }
            .focusRequester(requester)
            .focusProperties {
                this.left = left
                this.right = right
                this.up = up
                down = FocusRequester.Cancel
            }
            .onFocusChanged {
                focused = it.isFocused
                if (it.isFocused) onFocused() else onBlurred()
            }
            .onPreviewKeyEvent { e ->
                val k = e.nativeKeyEvent
                val select = k.keyCode == android.view.KeyEvent.KEYCODE_DPAD_CENTER || k.keyCode == android.view.KeyEvent.KEYCODE_ENTER
                if (!select || k.action != android.view.KeyEvent.ACTION_DOWN) return@onPreviewKeyEvent false
                if (k.repeatCount == 0) {
                    longFired = false
                    pressCancelled = isPower && Standby.sleepRemainingMinutes > 0
                } else if (!longFired && k.eventTime - k.downTime >= SLEEP_LONG_PRESS_MS) {
                    longFired = true
                    onLongPress()
                }
                longFired
            }
            .clickable(interactionSource = interaction, indication = null, onClick = {
                if (longFired) { longFired = false; pressCancelled = false }
                else if (pressCancelled) {
                    pressCancelled = false
                    if (isPower && Standby.sleepRemainingMinutes > 0) Standby.cancelSleepTimer()
                } else onClick()
            }),
    ) {
        Box(
            Modifier
                .align(Alignment.Center)
                .size(boxWidth, boxHeight)
                .offset(y = cell.offsetY)
                .graphicsLayer { translationY = -liftPx * labelP.value }
                .fittedGlyph(
                    painter = drawPainter,
                    fitW = cell.glyphWidth,
                    fitH = cell.glyphHeight,
                    fullColor = isFullColorApp,
                    solid = iconStyle == IconStyle.SOLID,
                    styled = styled,
                    styledFocus = styledFocus,
                    focus = { focusP.value },
                    armed = { armedP?.value ?: 0f },
                    alphaScale = { if (utility) DOCK_UTILITY_ALPHA_SCALE + (DOCK_UTILITY_FOCUS_ALPHA_SCALE - DOCK_UTILITY_ALPHA_SCALE) * focusP.value else 1f },
                ) {
                    val c = night.t1()
                    val a = armedP?.value ?: 0f
                    if (a > 0f) lerp(c, Theme.palette.armedGlyph, a) else c
                },
        )
        BasicText(
            label,
            modifier = Modifier.align(Alignment.TopCenter).offset(y = labelTopDp).padding(horizontal = 4.dp).graphicsLayer {
                translationX = (CONSOLE_DOT_SIZE + CONSOLE_DOT_BESIDE_GAP).toPx() / 2f * dotP.value
                val s = DOCK_LABEL_HIDE_SCALE + (1f - DOCK_LABEL_HIDE_SCALE) * labelP.value
                scaleX = s; scaleY = s
            },
            style = labelStyle,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
            color = {
                val c = if (labelMint) night.accent() else night.t1()
                val restAlpha = if (alwaysShowLabels) 0.50f + (DOCK_LABEL_ALPHA - 0.50f) * focusP.value else DOCK_LABEL_ALPHA
                val base = if (labelMint) 1f else restAlpha + (1f - restAlpha) * (armedP?.value ?: 0f)
                c.copy(alpha = c.alpha * base * labelP.value)
            },
        )
        if (sleepShort != null) {
            BasicText(
                sleepShort,
                modifier = Modifier.align(Alignment.TopCenter).offset(y = minOf(DOCK_CELL_HEIGHT / 2 + boxHeight / 2 + DOCK_DOT_ICON_GAP - 1.dp, DOCK_CELL_HEIGHT - DOCK_DOT_EDGE_MIN - 14.dp)),
                style = sleepStyle.copy(fontWeight = FontWeight.SemiBold),
                maxLines = 1,
                softWrap = false,
                color = { night.accent().let { c -> c.copy(alpha = c.alpha * (1f - labelP.value)) } },
            )
        }
    }
}

private fun Modifier.fittedGlyph(
    painter: Painter, fitW: Dp, fitH: Dp, fullColor: Boolean, solid: Boolean, styled: StyledGlyph?, styledFocus: StyledGlyph?,
    focus: () -> Float, armed: () -> Float, alphaScale: () -> Float, color: () -> Color,
): Modifier = drawBehind {
    val fit = fittedSize(painter, fitW.toPx(), fitH.toPx())
    val dx = (size.width - fit.width) / 2f
    val dy = (size.height - fit.height) / 2f
    val k = alphaScale()
    val f = focus()
    if (fullColor) {
        val a = (0.78f + 0.22f * f) * k
        translate(dx, dy) { with(painter) { draw(fit, alpha = a) } }
        return@drawBehind
    }
    if (solid) {
        translate(dx, dy) { with(painter) { draw(fit, alpha = k, colorFilter = ColorFilter.tint(color())) } }
        return@drawBehind
    }
    if (styled != null) drawImage(styled.image, Offset(kotlin.math.round(dx) - styled.pad, kotlin.math.round(dy) - styled.pad), alpha = k * (if (styledFocus != null) 1f - f else 1f))
    if (styledFocus != null) {
        if (f > 0f) drawImage(styledFocus.image, Offset(kotlin.math.round(dx) - styledFocus.pad, kotlin.math.round(dy) - styledFocus.pad), alpha = k * f)
    } else if (f > 0f) translate(dx, dy) { with(painter) { draw(fit, alpha = f * k, colorFilter = ColorFilter.tint(color())) } }
    val a = armed()
    if (a > 0f) translate(dx, dy) { with(painter) { draw(fit, alpha = a, colorFilter = ColorFilter.tint(ARMED_GLYPH)) } }
}

private fun dockHdmiLongPress(tile: Tile, onTile: (Tile) -> Unit): String {
    val on = InputMonitor.consoleOn[tile.label] == true
    return if (!on && HDMI_LONG_PRESS_ON_VIA_SWITCH) { onTile(tile); DOCK_TURNING_ON_LABEL } else DOCK_NOT_SUPPORTED_LABEL
}
