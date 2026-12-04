package com.clearway.tv

import android.content.Context
import android.os.SystemClock
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class ThemeChoice(val id: String, val name: String, val colorway: Colorway?, val photo: PhotoThemeDef?)

val THEME_CHOICES: List<ThemeChoice> =
    COLORWAYS.map { ThemeChoice(it.id, it.name, it, null) } + PHOTO_THEMES.map { ThemeChoice(it.id, it.name, null, it) }

object Theme {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val memo = HashMap<String, ThemePalette>()

    val colorway: Colorway get() = colorwayById(Prefs.colorway)
    val photo: PhotoThemeDef? get() = photoThemeById(Prefs.colorway)
    val palette: ThemePalette get() = (if (photo != null) PhotoBg.palette else null) ?: paletteOf(colorway)

    fun paletteOf(cw: Colorway): ThemePalette = memo.getOrPut(cw.id) { paletteFor(cw) }

    var applying by mutableStateOf(false)
        private set

    var fromId by mutableStateOf<String?>(null)
        private set

    fun endFade(context: Context) {
        fromId = null
        if (photo != null) {
            BackgroundCache.evictAll()
            return
        }
        PhotoBg.clear()
        BackgroundCache.evictExcept(colorway.id)
        val app = context.applicationContext
        scope.launch { BackgroundCache.prune(app, colorway.id) }
    }

    fun apply(context: Context, choice: ThemeChoice) {
        choice.photo?.let { applyPhoto(context, it) } ?: apply(context, choice.colorway!!)
    }

    private fun applyPhoto(context: Context, def: PhotoThemeDef) {
        if (applying || def.id == Prefs.colorway) return
        applying = true
        val app = context.applicationContext
        scope.launch {
            try {
                val t0 = SystemClock.elapsedRealtime()
                val man = withContext(Dispatchers.IO) { PhotoManifest.load(app, def) }
                val now = System.currentTimeMillis()
                val (bucketId, pool, _) = PhotoBg.activeSlot(app, def, man, now)
                val order = PhotoBg.freshOrder(pool)
                val frame = withContext(GlyphRenderDispatcher) { PhotoBg.decode(app, def, man, man.photos[order[0]], order[0]) }
                val prev = Prefs.colorway
                fromId = prev
                PhotoBg.saveOrder(order, 0, now, bucketId)
                if (photoThemeById(prev) == null) { PhotoBg.clear(); PhotoBg.install(frame) } else PhotoBg.request(frame)
                Prefs.colorway = def.id
                Log.i("Clearway", "[theme] ${def.id} applied in ${SystemClock.elapsedRealtime() - t0}ms")
            } catch (e: Throwable) {
                Log.w("Clearway", "[theme] apply ${def.id} failed: $e")
            } finally {
                applying = false
            }
        }
    }

    fun apply(context: Context, cw: Colorway) {
        if (applying || cw.id == Prefs.colorway) return
        applying = true
        val app = context.applicationContext
        scope.launch {
            try {
                val t0 = SystemClock.elapsedRealtime()
                val stage = currentNightStage(app)
                BackgroundCache.prepare(app, cw, stage)
                fromId = Prefs.colorway
                Prefs.colorway = cw.id
                for (s in NightStage.values()) if (s != stage) BackgroundCache.prepare(app, cw, s)
                Log.i("Clearway", "[theme] ${cw.id} applied in ${SystemClock.elapsedRealtime() - t0}ms")
            } catch (e: Throwable) {
                Log.w("Clearway", "[theme] apply ${cw.id} failed: $e")
            } finally {
                applying = false
            }
        }
    }
}
