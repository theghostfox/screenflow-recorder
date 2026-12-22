package com.screenflow.recorder.data.model

import android.media.MediaFormat

enum class ResolutionPreset(val label: String, val shortSidePx: Int) {
    NATIVE("Original (Gerät)", 0),
    FHD_1080("1080p (Full HD)", 1080),
    HD_720("720p (HD)", 720),
    SD_480("480p (SD)", 480)
}

enum class FrameRateOption(val label: String, val fps: Int) {
    FPS_24("24 FPS", 24),
    FPS_30("30 FPS", 30),
    FPS_60("60 FPS", 60),
    FPS_90("90 FPS", 90),
    FPS_120("120 FPS", 120)
}

enum class VideoBitrateOption(val label: String, val bps: Int) {
    AUTO("Automatisch", 0),
    MBPS_4("4 Mbps (Kompakt)", 4_000_000),
    MBPS_8("8 Mbps (Standard)", 8_000_000),
    MBPS_12("12 Mbps (Hoch)", 12_000_000),
    MBPS_16("16 Mbps (Sehr hoch)", 16_000_000),
    MBPS_24("24 Mbps (Ultra)", 24_000_000),
    MBPS_32("32 Mbps (Pro)", 32_000_000)
}

enum class VideoCodecOption(val label: String, val mimeType: String) {
    H264("H.264 (AVC – kompatibel)", MediaFormat.MIMETYPE_VIDEO_AVC),
    H265("H.265 (HEVC – effizient)", MediaFormat.MIMETYPE_VIDEO_HEVC)
}

enum class OrientationOption(val label: String) {
    AUTO("Automatisch"),
    PORTRAIT("Hochformat"),
    LANDSCAPE("Querformat")
}

enum class AudioSourceOption(val label: String, val description: String) {
    NONE("Stumm", "Nur Bild ohne Ton aufnehmen"),
    MICROPHONE("Mikrofon", "Sprache und Umgebung über Mikrofon"),
    INTERNAL("Internes Audio", "System- & App-Sound (Android 10+)"),
    INTERNAL_AND_MIC("Intern + Mikrofon", "App-Sound und Kommentar gemischt")
}

enum class AudioBitrateOption(val label: String, val bps: Int) {
    KBPS_96("96 kbps", 96_000),
    KBPS_128("128 kbps", 128_000),
    KBPS_192("192 kbps", 192_000),
    KBPS_256("256 kbps", 256_000)
}

enum class AudioSampleRateOption(val label: String, val hz: Int) {
    HZ_44100("44,1 kHz", 44_100),
    HZ_48000("48 kHz", 48_000)
}

enum class CountdownOption(val label: String, val seconds: Int) {
    OFF("Aus", 0),
    SEC_3("3 Sekunden", 3),
    SEC_5("5 Sekunden", 5),
    SEC_10("10 Sekunden", 10)
}

enum class ThemeModeOption(val label: String) {
    SYSTEM("System"),
    LIGHT("Hell"),
    DARK("Dunkel")
}

data class RecorderSettings(
    val resolution: ResolutionPreset = ResolutionPreset.FHD_1080,
    val frameRate: FrameRateOption = FrameRateOption.FPS_60,
    val videoBitrate: VideoBitrateOption = VideoBitrateOption.AUTO,
    val videoCodec: VideoCodecOption = VideoCodecOption.H264,
    val orientation: OrientationOption = OrientationOption.AUTO,
    /** Beim Drehen eine neue Datei im passenden Format beginnen, statt das Bild zu verkleinern. */
    val newFileOnRotation: Boolean = false,
    val audioSource: AudioSourceOption = AudioSourceOption.INTERNAL,
    val audioBitrate: AudioBitrateOption = AudioBitrateOption.KBPS_192,
    val audioSampleRate: AudioSampleRateOption = AudioSampleRateOption.HZ_48000,
    val audioStereo: Boolean = true,
    val countdown: CountdownOption = CountdownOption.SEC_3,
    val showFloatingControls: Boolean = true,
    val shakeToStop: Boolean = false,
    val stopOnScreenOff: Boolean = false,
    val vibrateOnStartStop: Boolean = true,
    val filePrefix: String = "ScreenFlow",
    val themeMode: ThemeModeOption = ThemeModeOption.SYSTEM
) {
    val requiresRecordAudioPermission: Boolean
        get() = audioSource != AudioSourceOption.NONE

    val usesMicrophone: Boolean
        get() = audioSource == AudioSourceOption.MICROPHONE ||
            audioSource == AudioSourceOption.INTERNAL_AND_MIC

    val usesInternalAudio: Boolean
        get() = audioSource == AudioSourceOption.INTERNAL ||
            audioSource == AudioSourceOption.INTERNAL_AND_MIC
}
