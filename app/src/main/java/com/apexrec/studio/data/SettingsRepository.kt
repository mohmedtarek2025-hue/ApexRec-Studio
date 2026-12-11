package com.apexrec.studio.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

val Context.apexDataStore: DataStore<Preferences> by preferencesDataStore(name = "apex_rec_prefs")

enum class ResolutionOption(val label: String, val shortEdge: Int) {
    HD_720("720p HD", 720),
    FHD_1080("1080p FHD", 1080),
    NATIVE("دقة الشاشة الأصلية", 0)
}

enum class VideoCodecOption(val label: String, val mimeType: String) {
    H264("H.264 (AVC)", "video/avc"),
    HEVC("H.265 (HEVC)", "video/hevc")
}

enum class AudioMode(val label: String) {
    INTERNAL("الصوت الداخلي"),
    MIC("الميكروفون"),
    BOTH("داخلي + مايك"),
    MUTE("صامت")
}

enum class AccentOption(val key: String, val label: String, val colorLong: Long) {
    CINEMA_RED("RED", "أحمر سينمائي", 0xFFFF2A3B),
    CYBER_CYAN("CYAN", "سماوي نيون", 0xFF00E5FF),
    ROYAL_PURPLE("PURPLE", "بنفسجي حاد", 0xFFA855F7),
    MATRIX_GREEN("GREEN", "أخضر نيون", 0xFF00E676)
}

enum class EdgeButtonItem(val id: String, val label: String, val badge: String) {
    RECORD("RECORD", "تسجيل / إيقاف", "●"),
    PAUSE("PAUSE", "إيقاف مؤقت", "❚❚"),
    OVERDRIVE("OVERDRIVE", "الأداء الفائق", "⚡"),
    AUDIO("AUDIO", "تبديل الصوت", "♫"),
    BRUSH("BRUSH", "فرشاة الرسم", "✎"),
    PILL("PILL", "كبسولة علوية", "▬"),
    OPEN_APP("OPEN_APP", "فتح الاستوديو", "◈")
}

data class ApexSettings(
    // Video Engine
    val resolution: ResolutionOption = ResolutionOption.FHD_1080,
    val fps: Int = 60,
    val bitrateMbps: Int = 14,
    val codec: VideoCodecOption = VideoCodecOption.H264,
    val overdriveMode: Boolean = false,
    val singleAppCapture: Boolean = false,
    val countdownSeconds: Int = 3,
    val autoStopMinutes: Int = 0, // 0 = Unlimited

    // Audio Mixer
    val audioMode: AudioMode = AudioMode.INTERNAL,
    val internalVolume: Int = 100, // 0..200%
    val micVolume: Int = 100,      // 0..200%
    val stereoAudio: Boolean = true,
    val noiseReduction: Boolean = true,
    val echoCancellation: Boolean = true,
    val smartAudioDucking: Boolean = true,

    // Edge Panel & Dynamic Top Pill
    val edgePanelEnabled: Boolean = false,
    val edgeSideRight: Boolean = true,
    val edgeStealthHide: Boolean = true,
    val edgeOpacity: Float = 0.75f,
    val edgeButtons: Set<String> = setOf(
        EdgeButtonItem.RECORD.id,
        EdgeButtonItem.PAUSE.id,
        EdgeButtonItem.OVERDRIVE.id,
        EdgeButtonItem.AUDIO.id,
        EdgeButtonItem.BRUSH.id,
        EdgeButtonItem.OPEN_APP.id
    ),
    val dynamicPillEnabled: Boolean = false,
    val pillTelemetryEnabled: Boolean = true,
    val pillStealthHide: Boolean = false,

    // Custom Triggers & Shortcuts
    val shakeToStop: Boolean = true,
    val shakeSensitivity: Float = 0.55f,
    val volumeComboEnabled: Boolean = false,
    val proximityWaveEnabled: Boolean = false,
    val stopOnScreenOff: Boolean = false,
    val autoDnd: Boolean = false,

    // System & Theme
    val accentKey: String = AccentOption.CINEMA_RED.key,
    val useDynamicColor: Boolean = false,
    val pureBlackAmoled: Boolean = true
) {
    fun effectiveBitrateMbps(): Int = if (overdriveMode) 48 else bitrateMbps
    fun effectiveFps(): Int = if (overdriveMode) 120 else fps
    fun effectiveResolution(): ResolutionOption = if (overdriveMode) ResolutionOption.NATIVE else resolution
    fun accentColorLong(): Long = AccentOption.entries.firstOrNull { it.key == accentKey }?.colorLong
        ?: AccentOption.CINEMA_RED.colorLong
}

class SettingsRepository(private val context: Context) {

    private object Keys {
        val RESOLUTION = stringPreferencesKey("resolution")
        val FPS = intPreferencesKey("fps")
        val BITRATE = intPreferencesKey("bitrate_mbps")
        val CODEC = stringPreferencesKey("codec")
        val OVERDRIVE = booleanPreferencesKey("overdrive_mode")
        val SINGLE_APP = booleanPreferencesKey("single_app")
        val COUNTDOWN = intPreferencesKey("countdown")
        val AUTO_STOP_MIN = intPreferencesKey("auto_stop_min")

        val AUDIO_MODE = stringPreferencesKey("audio_mode")
        val INTERNAL_VOL = intPreferencesKey("internal_vol")
        val MIC_VOL = intPreferencesKey("mic_vol")
        val STEREO = booleanPreferencesKey("stereo_audio")
        val NOISE_RED = booleanPreferencesKey("noise_reduction")
        val ECHO_CANCEL = booleanPreferencesKey("echo_cancellation")
        val SMART_DUCK = booleanPreferencesKey("smart_audio_ducking")

        val EDGE_ENABLED = booleanPreferencesKey("edge_enabled")
        val EDGE_RIGHT = booleanPreferencesKey("edge_right")
        val EDGE_STEALTH = booleanPreferencesKey("edge_stealth")
        val EDGE_OPACITY = floatPreferencesKey("edge_opacity")
        val EDGE_BUTTONS = stringSetPreferencesKey("edge_buttons")
        val DYNAMIC_PILL = booleanPreferencesKey("dynamic_pill")
        val PILL_TELEMETRY = booleanPreferencesKey("pill_telemetry")
        val PILL_STEALTH = booleanPreferencesKey("pill_stealth")

        val SHAKE_STOP = booleanPreferencesKey("shake_stop")
        val SHAKE_SENS = floatPreferencesKey("shake_sens")
        val VOL_COMBO = booleanPreferencesKey("vol_combo")
        val PROX_WAVE = booleanPreferencesKey("prox_wave")
        val SCREEN_OFF_STOP = booleanPreferencesKey("screen_off_stop")
        val AUTO_DND = booleanPreferencesKey("auto_dnd")

        val ACCENT = stringPreferencesKey("accent_key")
        val DYNAMIC_COLOR = booleanPreferencesKey("dynamic_color")
        val PURE_BLACK = booleanPreferencesKey("pure_black")
    }

    val settingsFlow: Flow<ApexSettings> = context.apexDataStore.data.map { p ->
        val default = ApexSettings()
        ApexSettings(
            resolution = runCatching { ResolutionOption.valueOf(p[Keys.RESOLUTION] ?: default.resolution.name) }
                .getOrDefault(default.resolution),
            fps = p[Keys.FPS] ?: default.fps,
            bitrateMbps = p[Keys.BITRATE] ?: default.bitrateMbps,
            codec = runCatching { VideoCodecOption.valueOf(p[Keys.CODEC] ?: default.codec.name) }
                .getOrDefault(default.codec),
            overdriveMode = p[Keys.OVERDRIVE] ?: default.overdriveMode,
            singleAppCapture = p[Keys.SINGLE_APP] ?: default.singleAppCapture,
            countdownSeconds = p[Keys.COUNTDOWN] ?: default.countdownSeconds,
            autoStopMinutes = p[Keys.AUTO_STOP_MIN] ?: default.autoStopMinutes,

            audioMode = runCatching { AudioMode.valueOf(p[Keys.AUDIO_MODE] ?: default.audioMode.name) }
                .getOrDefault(default.audioMode),
            internalVolume = p[Keys.INTERNAL_VOL] ?: default.internalVolume,
            micVolume = p[Keys.MIC_VOL] ?: default.micVolume,
            stereoAudio = p[Keys.STEREO] ?: default.stereoAudio,
            noiseReduction = p[Keys.NOISE_RED] ?: default.noiseReduction,
            echoCancellation = p[Keys.ECHO_CANCEL] ?: default.echoCancellation,
            smartAudioDucking = p[Keys.SMART_DUCK] ?: default.smartAudioDucking,

            edgePanelEnabled = p[Keys.EDGE_ENABLED] ?: default.edgePanelEnabled,
            edgeSideRight = p[Keys.EDGE_RIGHT] ?: default.edgeSideRight,
            edgeStealthHide = p[Keys.EDGE_STEALTH] ?: default.edgeStealthHide,
            edgeOpacity = p[Keys.EDGE_OPACITY] ?: default.edgeOpacity,
            edgeButtons = p[Keys.EDGE_BUTTONS] ?: default.edgeButtons,
            dynamicPillEnabled = p[Keys.DYNAMIC_PILL] ?: default.dynamicPillEnabled,
            pillTelemetryEnabled = p[Keys.PILL_TELEMETRY] ?: default.pillTelemetryEnabled,
            pillStealthHide = p[Keys.PILL_STEALTH] ?: default.pillStealthHide,

            shakeToStop = p[Keys.SHAKE_STOP] ?: default.shakeToStop,
            shakeSensitivity = p[Keys.SHAKE_SENS] ?: default.shakeSensitivity,
            volumeComboEnabled = p[Keys.VOL_COMBO] ?: default.volumeComboEnabled,
            proximityWaveEnabled = p[Keys.PROX_WAVE] ?: default.proximityWaveEnabled,
            stopOnScreenOff = p[Keys.SCREEN_OFF_STOP] ?: default.stopOnScreenOff,
            autoDnd = p[Keys.AUTO_DND] ?: default.autoDnd,

            accentKey = p[Keys.ACCENT] ?: default.accentKey,
            useDynamicColor = p[Keys.DYNAMIC_COLOR] ?: default.useDynamicColor,
            pureBlackAmoled = p[Keys.PURE_BLACK] ?: default.pureBlackAmoled
        )
    }

    suspend fun getSnapshot(): ApexSettings = settingsFlow.first()

    suspend fun update(transform: (ApexSettings) -> ApexSettings) {
        val current = getSnapshot()
        val updated = transform(current)
        context.apexDataStore.edit { p ->
            p[Keys.RESOLUTION] = updated.resolution.name
            p[Keys.FPS] = updated.fps
            p[Keys.BITRATE] = updated.bitrateMbps
            p[Keys.CODEC] = updated.codec.name
            p[Keys.OVERDRIVE] = updated.overdriveMode
            p[Keys.SINGLE_APP] = updated.singleAppCapture
            p[Keys.COUNTDOWN] = updated.countdownSeconds
            p[Keys.AUTO_STOP_MIN] = updated.autoStopMinutes

            p[Keys.AUDIO_MODE] = updated.audioMode.name
            p[Keys.INTERNAL_VOL] = updated.internalVolume
            p[Keys.MIC_VOL] = updated.micVolume
            p[Keys.STEREO] = updated.stereoAudio
            p[Keys.NOISE_RED] = updated.noiseReduction
            p[Keys.ECHO_CANCEL] = updated.echoCancellation
            p[Keys.SMART_DUCK] = updated.smartAudioDucking

            p[Keys.EDGE_ENABLED] = updated.edgePanelEnabled
            p[Keys.EDGE_RIGHT] = updated.edgeSideRight
            p[Keys.EDGE_STEALTH] = updated.edgeStealthHide
            p[Keys.EDGE_OPACITY] = updated.edgeOpacity
            p[Keys.EDGE_BUTTONS] = updated.edgeButtons
            p[Keys.DYNAMIC_PILL] = updated.dynamicPillEnabled
            p[Keys.PILL_TELEMETRY] = updated.pillTelemetryEnabled
            p[Keys.PILL_STEALTH] = updated.pillStealthHide

            p[Keys.SHAKE_STOP] = updated.shakeToStop
            p[Keys.SHAKE_SENS] = updated.shakeSensitivity
            p[Keys.VOL_COMBO] = updated.volumeComboEnabled
            p[Keys.PROX_WAVE] = updated.proximityWaveEnabled
            p[Keys.SCREEN_OFF_STOP] = updated.stopOnScreenOff
            p[Keys.AUTO_DND] = updated.autoDnd

            p[Keys.ACCENT] = updated.accentKey
            p[Keys.DYNAMIC_COLOR] = updated.useDynamicColor
            p[Keys.PURE_BLACK] = updated.pureBlackAmoled
        }
    }

    suspend fun applyPreset(presetId: String) {
        update { s ->
            when (presetId) {
                "GAMING" -> s.copy(
                    overdriveMode = false,
                    resolution = ResolutionOption.FHD_1080,
                    fps = 90,
                    bitrateMbps = 20,
                    codec = VideoCodecOption.H264,
                    audioMode = AudioMode.INTERNAL
                )
                "OVERDRIVE" -> s.copy(
                    overdriveMode = true,
                    resolution = ResolutionOption.NATIVE,
                    fps = 120,
                    bitrateMbps = 48,
                    codec = VideoCodecOption.HEVC,
                    audioMode = AudioMode.INTERNAL
                )
                "STANDARD" -> s.copy(
                    overdriveMode = false,
                    resolution = ResolutionOption.FHD_1080,
                    fps = 60,
                    bitrateMbps = 14,
                    codec = VideoCodecOption.H264
                )
                "LITE" -> s.copy(
                    overdriveMode = false,
                    resolution = ResolutionOption.HD_720,
                    fps = 30,
                    bitrateMbps = 6,
                    codec = VideoCodecOption.H264
                )
                else -> s
            }
        }
    }
}
