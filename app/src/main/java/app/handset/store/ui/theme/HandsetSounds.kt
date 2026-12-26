package app.handset.store.ui.theme

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Build
import android.os.SystemClock
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

enum class HandsetSoundEvent {
    CLICK,
    DIAL_TICK,
    DOCK_SWITCH,
    PULL_REFRESH,
    SEARCH_ACTIVATE,
    SCREENSHOT_SCROLL,
    CAROUSEL_SCROLL,
    ROW_SCROLL,
    PLAN_ADD,
    DOWNLOAD_START,
    DOWNLOAD_END,
    UPDATE_AVAILABLE,
    APP_INSTALL,
    INSTALL_BLOCKED,
    RADAR_PING,
    APK_DELETE,
    APP_UNINSTALL,
    VOLUME_ADJUST,
    LOCK,
    PRINT,
    CHIME,
}

val LocalHandsetSounds = staticCompositionLocalOf<HandsetSounds?> { null }

private const val SAMPLE_RATE = 44_100
private const val BOOST = 3.2

/** The voice every cue is played in. */
enum class SoundStyle(val id: String, val label: String, val detail: String) {
    BUBBLE("bubble", "Water drops", "Soft and rounded"),
    SPARKLE("sparkle", "Sparkle", "Bright, airy pops"),
    PIANO("piano", "Soft piano", "Warm and mellow"),
    TAP("tap", "Tap", "Dry clicks");

    companion object {
        fun fromId(id: String?): SoundStyle = entries.firstOrNull { it.id == id } ?: BUBBLE
    }
}

/** One note at [hz], fading over [lengthMs], starting at [atMs]. */
private class Note(val hz: Int, val lengthMs: Int, val atMs: Int = 0, val level: Double = 0.24)

// A G major pentatonic set in a soft middle register, so cues heard together still agree.
private const val D4 = 294
private const val G4 = 392
private const val B4 = 494
private const val D5 = 587
private const val E5 = 659
private const val G5 = 784
private const val A5 = 880
private const val B5 = 988
private const val D6 = 1175
private const val G6 = 1568

/** The whole sound set: one note for a tap and a few for a chime. Computed in memory, so no audio files are bundled. */
private fun notesFor(event: HandsetSoundEvent): List<Note> = when (event) {
    HandsetSoundEvent.CLICK -> listOf(Note(G6, 26, level = 0.11), Note(G5, 34, level = 0.07))
    HandsetSoundEvent.DIAL_TICK, HandsetSoundEvent.ROW_SCROLL, HandsetSoundEvent.SCREENSHOT_SCROLL ->
        listOf(Note(G6, 9, level = 0.045))
    HandsetSoundEvent.CAROUSEL_SCROLL -> listOf(Note(D6, 12, level = 0.06))
    HandsetSoundEvent.VOLUME_ADJUST -> listOf(Note(D6, 90, level = 0.2))
    HandsetSoundEvent.DOCK_SWITCH -> listOf(Note(D5, 70, level = 0.1), Note(A5, 120, atMs = 16, level = 0.12))
    HandsetSoundEvent.PULL_REFRESH -> listOf(Note(D5, 130, level = 0.16), Note(A5, 220, atMs = 60, level = 0.14))
    HandsetSoundEvent.SEARCH_ACTIVATE -> listOf(Note(G5, 90, level = 0.13), Note(D6, 160, atMs = 34, level = 0.11))
    HandsetSoundEvent.PLAN_ADD -> listOf(Note(B5, 90, level = 0.14), Note(D6, 180, atMs = 45, level = 0.13))
    HandsetSoundEvent.DOWNLOAD_START -> listOf(Note(G4, 180), Note(D5, 300, atMs = 80, level = 0.2))
    HandsetSoundEvent.DOWNLOAD_END -> listOf(Note(D5, 200, level = 0.2), Note(G5, 260, atMs = 80, level = 0.2), Note(B5, 460, atMs = 160, level = 0.2))
    HandsetSoundEvent.UPDATE_AVAILABLE -> listOf(Note(B4, 260), Note(E5, 420, atMs = 120, level = 0.2))
    HandsetSoundEvent.APP_INSTALL, HandsetSoundEvent.CHIME -> listOf(
        Note(G4, 420, level = 0.2),
        Note(D5, 440, atMs = 75, level = 0.2),
        Note(G5, 500, atMs = 150, level = 0.19),
        Note(B5, 650, atMs = 225, level = 0.17),
    )
    HandsetSoundEvent.INSTALL_BLOCKED -> listOf(Note(E5, 160, level = 0.18), Note(B4, 300, atMs = 110, level = 0.2))
    HandsetSoundEvent.RADAR_PING -> listOf(Note(A5, 260, level = 0.15), Note(E5, 340, atMs = 120, level = 0.11))
    HandsetSoundEvent.APK_DELETE -> listOf(Note(A5, 90, level = 0.14), Note(D5, 200, atMs = 55, level = 0.14))
    HandsetSoundEvent.APP_UNINSTALL -> listOf(Note(G5, 120, level = 0.16), Note(D4, 300, atMs = 75, level = 0.18))
    HandsetSoundEvent.LOCK -> listOf(Note(D5, 60, level = 0.14), Note(G5, 130, atMs = 36, level = 0.13))
    HandsetSoundEvent.PRINT -> listOf(Note(D6, 16, level = 0.08))
}

/** The samples for one cue. Public to the module so a test can check every style. */
internal fun renderCue(style: SoundStyle, event: HandsetSoundEvent): ShortArray {
    val notes = notesFor(event)
    val stretch = if (style == SoundStyle.PIANO) 1.4 else 1.0
    val totalMs = notes.maxOf { it.atMs + (it.lengthMs * stretch).toInt() }
    val dry = DoubleArray(SAMPLE_RATE * totalMs / 1000)
    val noise = java.util.Random(1)
    notes.forEach { note ->
        val start = SAMPLE_RATE * note.atMs / 1000
        val length = (SAMPLE_RATE * note.lengthMs * stretch / 1000).toInt()
        val attack = SAMPLE_RATE * 3 / 1000
        val release = minOf(SAMPLE_RATE * 8 / 1000, length / 3)
        var phase = 0.0
        var hiss = 0.0
        for (i in 0 until minOf(length, dry.size - start)) {
            val progress = i.toDouble() / length
            val t = i.toDouble() / SAMPLE_RATE
            // Eased in and out so no note starts or ends with a click.
            val edge = minOf(1.0, i.toDouble() / attack, (length - i).toDouble() / release)
            val sample = when (style) {
                SoundStyle.SPARKLE -> {
                    // A tiny upward pop, a detuned twin for shimmer and a bell overtone that fades first.
                    phase += 2 * PI * note.hz * (1 - 0.2 * exp(-t / 0.006)) / SAMPLE_RATE
                    (sin(phase) + 0.4 * sin(phase * 1.005) + 0.3 * sin(phase * 4) * exp(-16 * progress)) *
                        0.8 * exp(-5.0 * progress)
                }
                SoundStyle.BUBBLE -> {
                    // The pitch bends up as it starts, which is what makes it sound like water.
                    val glide = minOf(0.012, note.lengthMs / 4000.0)
                    phase += 2 * PI * note.hz * (1 - 0.45 * exp(-t / glide)) / SAMPLE_RATE
                    (sin(phase) + 0.1 * sin(2 * phase)) * exp(-6.0 * progress)
                }
                SoundStyle.PIANO -> {
                    val wave = 2 * PI * note.hz * t
                    sin(wave + 1.2 * exp(-t / 0.08) * sin(wave)) * exp(-4.5 * progress)
                }
                SoundStyle.TAP -> {
                    hiss += 0.35 * (noise.nextDouble() * 2 - 1 - hiss)
                    hiss * 1.6 * exp(-t / 0.0025) + 0.8 * sin(2 * PI * note.hz * t) * exp(-t / 0.018)
                }
            }
            dry[start + i] += sample * note.level * edge
        }
    }
    // Two quiet reflections give Sparkle its air. Ticks are too short to want them.
    val echo = if (style == SoundStyle.SPARKLE && totalMs >= 40) SAMPLE_RATE * 55 / 1000 else 0
    val mix = DoubleArray(dry.size + 2 * echo)
    dry.forEachIndexed { i, value ->
        mix[i] += value
        if (echo > 0) {
            mix[i + echo] += value * 0.22
            mix[i + 2 * echo] += value * 0.09
        }
    }
    // Raise the whole set, but never past full scale.
    val peak = mix.maxOfOrNull { kotlin.math.abs(it) } ?: 0.0
    val gain = if (peak > 0) minOf(BOOST, 0.95 / peak) else 1.0
    return ShortArray(mix.size) { (mix[it] * gain * Short.MAX_VALUE).toInt().toShort() }
}

private val scrollEvents = setOf(
    HandsetSoundEvent.DIAL_TICK,
    HandsetSoundEvent.ROW_SCROLL,
    HandsetSoundEvent.SCREENSHOT_SCROLL,
    HandsetSoundEvent.CAROUSEL_SCROLL,
)

/** Plays the app's feedback sounds, honouring the user settings and the ringer mode. */
class HandsetSounds(context: Context) {
    private val audio = context.applicationContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    private val silentHost = "robolectric".equals(Build.FINGERPRINT, ignoreCase = true)

    // A single worker keeps track creation and playback ordered and off the main thread.
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default.limitedParallelism(1))
    private val tracks = HashMap<HandsetSoundEvent, AudioTrack>()
    private val lastPlayed = LongArray(HandsetSoundEvent.entries.size)
    private var lastCueAt = 0L

    @Volatile var enabled: Boolean = true
    @Volatile var style: SoundStyle = SoundStyle.BUBBLE
        set(value) {
            if (field == value) return
            field = value
            // Cached tracks hold the old voice.
            scope.launch {
                tracks.values.forEach { runCatching { it.release() } }
                tracks.clear()
            }
        }
    @Volatile var volume: Float = 1f
    @Volatile var respectSilent: Boolean = true
    @Volatile var scrollTicksEnabled: Boolean = true

    fun play(event: HandsetSoundEvent, preview: Boolean = false) {
        if (silentHost) return
        val level = volume.coerceIn(0f, 1f)
        if (level <= 0.01f) return
        if (!preview) {
            if (!enabled) return
            if (event in scrollEvents && !scrollTicksEnabled) return
            if (respectSilent && audio?.ringerMode != AudioManager.RINGER_MODE_NORMAL) return
        }
        scope.launch {
            val now = SystemClock.elapsedRealtime()
            val gap = if (event in scrollEvents) 100L else 70L
            // Previews are throttled too: dragging the volume bar would otherwise restart the sound nonstop.
            if (now - lastPlayed[event.ordinal] < gap) return@launch
            if (!preview) {
                // A tap that follows a richer cue in the same gesture would only muddy it.
                if (event == HandsetSoundEvent.CLICK && now - lastCueAt < 140L) return@launch
            }
            lastPlayed[event.ordinal] = now
            if (event != HandsetSoundEvent.CLICK && event !in scrollEvents) lastCueAt = now
            runCatching {
                val track = tracks.getOrPut(event) { newTrack(renderCue(style, event)) }
                track.setVolume(level)
                track.stop()
                track.reloadStaticData()
                track.play()
            }
        }
    }

    private fun newTrack(samples: ShortArray): AudioTrack = AudioTrack.Builder()
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build(),
        )
        .setAudioFormat(
            AudioFormat.Builder()
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setSampleRate(SAMPLE_RATE)
                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                .build(),
        )
        .setTransferMode(AudioTrack.MODE_STATIC)
        .setBufferSizeInBytes(samples.size * 2)
        .build()
        .also { it.write(samples, 0, samples.size) }

    fun tap() = play(HandsetSoundEvent.CLICK)
    fun toggle() = play(HandsetSoundEvent.PLAN_ADD)
    fun lock() = play(HandsetSoundEvent.LOCK)
    fun print() = play(HandsetSoundEvent.PRINT)
    fun chime() = play(HandsetSoundEvent.CHIME)

    fun release() {
        scope.launch {
            tracks.values.forEach { runCatching { it.release() } }
            tracks.clear()
            scope.cancel()
        }
    }
}

/** Plays [event] each time [position] changes while the user is scrolling. */
@Composable
private fun TickOnChange(source: Any, event: HandsetSoundEvent, position: () -> Long?) {
    val sounds by rememberUpdatedState(LocalHandsetSounds.current)
    LaunchedEffect(source) {
        snapshotFlow(position)
            .distinctUntilChanged()
            .drop(1)
            .collect { if (it != null) sounds?.play(event) }
    }
}

@Composable
fun ScrollTickEffect(listState: LazyListState, stepPx: Int = 180) =
    TickOnChange(listState, HandsetSoundEvent.ROW_SCROLL) {
        if (!listState.isScrollInProgress) null
        else (listState.firstVisibleItemIndex.toLong() shl 20) or (listState.firstVisibleItemScrollOffset / stepPx).toLong()
    }

@Composable
fun ScrollTickEffect(gridState: LazyGridState, stepPx: Int = 180) =
    TickOnChange(gridState, HandsetSoundEvent.ROW_SCROLL) {
        if (!gridState.isScrollInProgress) null
        else (gridState.firstVisibleItemIndex.toLong() shl 20) or (gridState.firstVisibleItemScrollOffset / stepPx).toLong()
    }

@Composable
fun ScrollTickEffect(scrollState: ScrollState, stepPx: Int = 180) =
    TickOnChange(scrollState, HandsetSoundEvent.DIAL_TICK) {
        if (!scrollState.isScrollInProgress) null else (scrollState.value / stepPx).toLong()
    }
