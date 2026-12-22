package com.screenflow.recorder.data.repository

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.screenflow.recorder.data.model.AudioBitrateOption
import com.screenflow.recorder.data.model.AudioSampleRateOption
import com.screenflow.recorder.data.model.AudioSourceOption
import com.screenflow.recorder.data.model.CountdownOption
import com.screenflow.recorder.data.model.FrameRateOption
import com.screenflow.recorder.data.model.OrientationOption
import com.screenflow.recorder.data.model.RecorderSettings
import com.screenflow.recorder.data.model.ResolutionPreset
import com.screenflow.recorder.data.model.ThemeModeOption
import com.screenflow.recorder.data.model.VideoBitrateOption
import com.screenflow.recorder.data.model.VideoCodecOption
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.recorderDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "screenflow_settings"
)

class SettingsRepository(private val context: Context) {

    private object Keys {
        val RESOLUTION = stringPreferencesKey("resolution")
        val FRAME_RATE = stringPreferencesKey("frame_rate")
        val VIDEO_BITRATE = stringPreferencesKey("video_bitrate")
        val VIDEO_CODEC = stringPreferencesKey("video_codec")
        val ORIENTATION = stringPreferencesKey("orientation")
        val NEW_FILE_ON_ROTATION = booleanPreferencesKey("new_file_on_rotation")
        val AUDIO_SOURCE = stringPreferencesKey("audio_source")
        val AUDIO_BITRATE = stringPreferencesKey("audio_bitrate")
        val AUDIO_SAMPLE_RATE = stringPreferencesKey("audio_sample_rate")
        val AUDIO_STEREO = booleanPreferencesKey("audio_stereo")
        val COUNTDOWN = stringPreferencesKey("countdown")
        val SHOW_FLOATING = booleanPreferencesKey("show_floating")
        val SHAKE_TO_STOP = booleanPreferencesKey("shake_to_stop")
        val STOP_ON_SCREEN_OFF = booleanPreferencesKey("stop_on_screen_off")
        val VIBRATE = booleanPreferencesKey("vibrate")
        val FILE_PREFIX = stringPreferencesKey("file_prefix")
        val THEME_MODE = stringPreferencesKey("theme_mode")
    }

    val settingsFlow: Flow<RecorderSettings> = context.recorderDataStore.data.map { prefs ->
        RecorderSettings(
            resolution = enumOrDefault(prefs[Keys.RESOLUTION], ResolutionPreset.FHD_1080),
            frameRate = enumOrDefault(prefs[Keys.FRAME_RATE], FrameRateOption.FPS_60),
            videoBitrate = enumOrDefault(prefs[Keys.VIDEO_BITRATE], VideoBitrateOption.AUTO),
            videoCodec = enumOrDefault(prefs[Keys.VIDEO_CODEC], VideoCodecOption.H264),
            orientation = enumOrDefault(prefs[Keys.ORIENTATION], OrientationOption.AUTO),
            newFileOnRotation = prefs[Keys.NEW_FILE_ON_ROTATION] ?: false,
            audioSource = enumOrDefault(prefs[Keys.AUDIO_SOURCE], AudioSourceOption.INTERNAL),
            audioBitrate = enumOrDefault(prefs[Keys.AUDIO_BITRATE], AudioBitrateOption.KBPS_192),
            audioSampleRate = enumOrDefault(prefs[Keys.AUDIO_SAMPLE_RATE], AudioSampleRateOption.HZ_48000),
            audioStereo = prefs[Keys.AUDIO_STEREO] ?: true,
            countdown = enumOrDefault(prefs[Keys.COUNTDOWN], CountdownOption.SEC_3),
            showFloatingControls = prefs[Keys.SHOW_FLOATING] ?: true,
            shakeToStop = prefs[Keys.SHAKE_TO_STOP] ?: false,
            stopOnScreenOff = prefs[Keys.STOP_ON_SCREEN_OFF] ?: false,
            vibrateOnStartStop = prefs[Keys.VIBRATE] ?: true,
            filePrefix = prefs[Keys.FILE_PREFIX]?.takeIf { it.isNotBlank() } ?: "ScreenFlow",
            themeMode = enumOrDefault(prefs[Keys.THEME_MODE], ThemeModeOption.SYSTEM)
        )
    }

    suspend fun updateSettings(transform: (RecorderSettings) -> RecorderSettings) {
        context.recorderDataStore.edit { prefs ->
            val current = RecorderSettings(
                resolution = enumOrDefault(prefs[Keys.RESOLUTION], ResolutionPreset.FHD_1080),
                frameRate = enumOrDefault(prefs[Keys.FRAME_RATE], FrameRateOption.FPS_60),
                videoBitrate = enumOrDefault(prefs[Keys.VIDEO_BITRATE], VideoBitrateOption.AUTO),
                videoCodec = enumOrDefault(prefs[Keys.VIDEO_CODEC], VideoCodecOption.H264),
                orientation = enumOrDefault(prefs[Keys.ORIENTATION], OrientationOption.AUTO),
                newFileOnRotation = prefs[Keys.NEW_FILE_ON_ROTATION] ?: false,
                audioSource = enumOrDefault(prefs[Keys.AUDIO_SOURCE], AudioSourceOption.INTERNAL),
                audioBitrate = enumOrDefault(prefs[Keys.AUDIO_BITRATE], AudioBitrateOption.KBPS_192),
                audioSampleRate = enumOrDefault(prefs[Keys.AUDIO_SAMPLE_RATE], AudioSampleRateOption.HZ_48000),
                audioStereo = prefs[Keys.AUDIO_STEREO] ?: true,
                countdown = enumOrDefault(prefs[Keys.COUNTDOWN], CountdownOption.SEC_3),
                showFloatingControls = prefs[Keys.SHOW_FLOATING] ?: true,
                shakeToStop = prefs[Keys.SHAKE_TO_STOP] ?: false,
                stopOnScreenOff = prefs[Keys.STOP_ON_SCREEN_OFF] ?: false,
                vibrateOnStartStop = prefs[Keys.VIBRATE] ?: true,
                filePrefix = prefs[Keys.FILE_PREFIX]?.takeIf { it.isNotBlank() } ?: "ScreenFlow",
                themeMode = enumOrDefault(prefs[Keys.THEME_MODE], ThemeModeOption.SYSTEM)
            )
            val updated = transform(current)
            prefs[Keys.RESOLUTION] = updated.resolution.name
            prefs[Keys.FRAME_RATE] = updated.frameRate.name
            prefs[Keys.VIDEO_BITRATE] = updated.videoBitrate.name
            prefs[Keys.VIDEO_CODEC] = updated.videoCodec.name
            prefs[Keys.ORIENTATION] = updated.orientation.name
            prefs[Keys.NEW_FILE_ON_ROTATION] = updated.newFileOnRotation
            prefs[Keys.AUDIO_SOURCE] = updated.audioSource.name
            prefs[Keys.AUDIO_BITRATE] = updated.audioBitrate.name
            prefs[Keys.AUDIO_SAMPLE_RATE] = updated.audioSampleRate.name
            prefs[Keys.AUDIO_STEREO] = updated.audioStereo
            prefs[Keys.COUNTDOWN] = updated.countdown.name
            prefs[Keys.SHOW_FLOATING] = updated.showFloatingControls
            prefs[Keys.SHAKE_TO_STOP] = updated.shakeToStop
            prefs[Keys.STOP_ON_SCREEN_OFF] = updated.stopOnScreenOff
            prefs[Keys.VIBRATE] = updated.vibrateOnStartStop
            prefs[Keys.FILE_PREFIX] = updated.filePrefix.trim().ifBlank { "ScreenFlow" }
            prefs[Keys.THEME_MODE] = updated.themeMode.name
        }
    }

    suspend fun resetToDefaults() {
        context.recorderDataStore.edit { it.clear() }
    }

    private inline fun <reified T : Enum<T>> enumOrDefault(raw: String?, default: T): T {
        if (raw == null) return default
        return runCatching { enumValueOf<T>(raw) }.getOrDefault(default)
    }
}
