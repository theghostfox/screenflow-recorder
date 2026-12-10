package com.screenflow.recorder.engine

import android.annotation.SuppressLint
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioPlaybackCaptureConfiguration
import android.media.AudioRecord
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.media.MediaRecorder
import android.media.projection.MediaProjection
import android.os.Bundle
import android.util.Log
import android.view.Surface
import com.screenflow.recorder.data.model.AudioSourceOption
import com.screenflow.recorder.data.model.RecorderSettings
import com.screenflow.recorder.data.model.VideoCodecOption
import com.screenflow.recorder.util.RecordingMath
import com.screenflow.recorder.util.VideoDimensions
import java.io.FileDescriptor
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlin.concurrent.thread
import kotlin.math.max

/**
 * Hardware-beschleunigte Aufnahme-Pipeline auf Basis von MediaCodec + MediaMuxer.
 * Unterstuetzt:
 * - H.264 (AVC) und H.265 (HEVC)
 * - 4 Audiomodi: Stumm, Mikrofon, Internes Audio (AudioPlaybackCapture), Intern + Mikrofon (PCM-Mix)
 * - Nahtloses Pausieren & Fortsetzen mit sauberer Zeitstempel-Korrektur (PTS Offset)
 */
class MediaEncoderPipeline(
    private val mediaProjection: MediaProjection,
    private val outputFd: FileDescriptor,
    private val dimensions: VideoDimensions,
    private val densityDpi: Int,
    private val settings: RecorderSettings,
    private val onPipelineError: (String) -> Unit
) {
    private val isRunning = AtomicBoolean(false)
    private val isPaused = AtomicBoolean(false)

    private val pauseStartUs = AtomicLong(0L)
    private val totalPausedUs = AtomicLong(0L)

    private val muxerLock = Object()
    private var muxer: MediaMuxer? = null
    private var muxerStarted = false
    private var videoTrackIndex = -1
    private var audioTrackIndex = -1
    private var expectedTrackCount = 1

    private var videoCodec: MediaCodec? = null
    private var inputSurface: Surface? = null
    private var virtualDisplay: VirtualDisplay? = null

    private var audioCodec: MediaCodec? = null
    private var internalAudioRecord: AudioRecord? = null
    private var micAudioRecord: AudioRecord? = null

    private var videoDrainThread: Thread? = null
    private var audioCaptureThread: Thread? = null
    private var audioDrainThread: Thread? = null

    @Volatile
    private var firstVideoRawPtsUs: Long = -1L

    @Volatile
    private var lastVideoWrittenPtsUs: Long = -1L

    @Volatile
    private var lastAudioWrittenPtsUs: Long = -1L

    private var lastAudioInputPtsUs: Long = -1L

    private var startTimeUs: Long = 0L

    fun start() {
        if (!isRunning.compareAndSet(false, true)) return

        val recordAudio = settings.audioSource != AudioSourceOption.NONE
        expectedTrackCount = if (recordAudio) 2 else 1
        startTimeUs = System.nanoTime() / 1000L

        try {
            muxer = MediaMuxer(outputFd, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            setupVideoEncoder()
            if (recordAudio) {
                setupAudioPipeline()
            }

            virtualDisplay = mediaProjection.createVirtualDisplay(
                "ScreenFlowVirtualDisplay",
                dimensions.width,
                dimensions.height,
                densityDpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                inputSurface,
                null,
                null
            )

            videoDrainThread = thread(name = "SF-VideoDrain") { drainVideoLoop() }

            if (recordAudio) {
                audioDrainThread = thread(name = "SF-AudioDrain") { drainAudioLoop() }
                audioCaptureThread = thread(name = "SF-AudioCapture") { captureAudioLoop() }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Fehler beim Starten der Encoder-Pipeline", e)
            stop()
            onPipelineError("Aufnahme-Engine konnte nicht gestartet werden: ${e.localizedMessage}")
        }
    }

    fun pause() {
        if (!isRunning.get() || !isPaused.compareAndSet(false, true)) return
        pauseStartUs.set(System.nanoTime() / 1000L)
        runCatching {
            videoCodec?.setParameters(Bundle().apply {
                putInt(MediaCodec.PARAMETER_KEY_SUSPEND, 1)
            })
        }
    }

    fun resume() {
        if (!isRunning.get() || !isPaused.compareAndSet(true, false)) return
        val pausedDelta = (System.nanoTime() / 1000L) - pauseStartUs.get()
        if (pausedDelta > 0) {
            totalPausedUs.addAndGet(pausedDelta)
        }
        runCatching {
            videoCodec?.setParameters(Bundle().apply {
                putInt(MediaCodec.PARAMETER_KEY_SUSPEND, 0)
                putInt(MediaCodec.PARAMETER_KEY_REQUEST_SYNC_FRAME, 0)
            })
        }
    }

    fun stop() {
        if (!isRunning.compareAndSet(true, false)) {
            releaseAllQuietly()
            return
        }

        if (isPaused.getAndSet(false)) {
            runCatching {
                videoCodec?.setParameters(Bundle().apply {
                    putInt(MediaCodec.PARAMETER_KEY_SUSPEND, 0)
                })
            }
        }

        runCatching { videoCodec?.signalEndOfInputStream() }

        runCatching { audioCaptureThread?.join(1500) }
        runCatching { videoDrainThread?.join(2500) }
        runCatching { audioDrainThread?.join(2000) }

        releaseAllQuietly()
    }

    private fun setupVideoEncoder() {
        val isHevc = settings.videoCodec == VideoCodecOption.H265
        val mime = settings.videoCodec.mimeType
        val bitrate = RecordingMath.resolveVideoBitrate(
            dimensions = dimensions,
            fps = settings.frameRate.fps,
            option = settings.videoBitrate,
            isHevc = isHevc
        )

        val format = MediaFormat.createVideoFormat(mime, dimensions.width, dimensions.height).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
            setInteger(MediaFormat.KEY_BIT_RATE, bitrate)
            setInteger(MediaFormat.KEY_FRAME_RATE, settings.frameRate.fps)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
            setInteger(MediaFormat.KEY_REPEAT_PREVIOUS_FRAME_AFTER, 1_000_000 / settings.frameRate.fps)
        }

        val codec = try {
            MediaCodec.createEncoderByType(mime).also {
                it.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            }
        } catch (e: Exception) {
            // Fallback auf H.264, falls das Geraet keinen HEVC-Encoder in dieser Aufloesung bietet
            Log.w(TAG, "Fallback auf H.264 nach Codec-Fehler", e)
            val fallbackFormat = MediaFormat.createVideoFormat(
                MediaFormat.MIMETYPE_VIDEO_AVC,
                dimensions.width,
                dimensions.height
            ).apply {
                setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
                setInteger(MediaFormat.KEY_BIT_RATE, bitrate)
                setInteger(MediaFormat.KEY_FRAME_RATE, settings.frameRate.fps)
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
            }
            MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC).also {
                it.configure(fallbackFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            }
        }

        inputSurface = codec.createInputSurface()
        codec.start()
        videoCodec = codec
    }

    @SuppressLint("MissingPermission")
    private fun setupAudioPipeline() {
        val sampleRate = settings.audioSampleRate.hz
        val channelCount = if (settings.audioStereo) 2 else 1
        val channelMask = if (settings.audioStereo) {
            AudioFormat.CHANNEL_IN_STEREO
        } else {
            AudioFormat.CHANNEL_IN_MONO
        }
        val minBufBytes = max(
            AudioRecord.getMinBufferSize(sampleRate, channelMask, AudioFormat.ENCODING_PCM_16BIT),
            4096
        ) * 2

        val audioFormat = AudioFormat.Builder()
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setSampleRate(sampleRate)
            .setChannelMask(channelMask)
            .build()

        if (settings.usesInternalAudio) {
            val captureConfig = AudioPlaybackCaptureConfiguration.Builder(mediaProjection)
                .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
                .addMatchingUsage(AudioAttributes.USAGE_GAME)
                .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN)
                .build()

            internalAudioRecord = AudioRecord.Builder()
                .setAudioFormat(audioFormat)
                .setBufferSizeInBytes(minBufBytes)
                .setAudioPlaybackCaptureConfig(captureConfig)
                .build()
        }

        if (settings.usesMicrophone) {
            micAudioRecord = AudioRecord.Builder()
                .setAudioSource(MediaRecorder.AudioSource.MIC)
                .setAudioFormat(audioFormat)
                .setBufferSizeInBytes(minBufBytes)
                .build()
        }

        val aacFormat = MediaFormat.createAudioFormat(
            MediaFormat.MIMETYPE_AUDIO_AAC,
            sampleRate,
            channelCount
        ).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, settings.audioBitrate.bps)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, minBufBytes * 2)
        }

        audioCodec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC).apply {
            configure(aacFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            start()
        }

        internalAudioRecord?.startRecording()
        micAudioRecord?.startRecording()
    }

    private fun drainVideoLoop() {
        val codec = videoCodec ?: return
        val bufferInfo = MediaCodec.BufferInfo()
        var stopWaitCount = 0

        while (true) {
            val outIndex = try {
                codec.dequeueOutputBuffer(bufferInfo, 10_000L)
            } catch (e: IllegalStateException) {
                break
            }

            when {
                outIndex == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                    if (!isRunning.get()) {
                        stopWaitCount++
                        if (stopWaitCount > 60) break
                    }
                }
                outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    synchronized(muxerLock) {
                        if (videoTrackIndex == -1) {
                            videoTrackIndex = muxer?.addTrack(codec.outputFormat) ?: -1
                            maybeStartMuxerLocked()
                        }
                    }
                }
                outIndex >= 0 -> {
                    val encodedData = codec.getOutputBuffer(outIndex)
                    val isConfig = (bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0
                    val isEos = (bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0

                    if (!isConfig && encodedData != null && bufferInfo.size > 0 && !isPaused.get()) {
                        if (firstVideoRawPtsUs < 0) {
                            firstVideoRawPtsUs = bufferInfo.presentationTimeUs
                        }
                        var adjustedPts = (bufferInfo.presentationTimeUs - firstVideoRawPtsUs) - totalPausedUs.get()
                        if (adjustedPts < 0) adjustedPts = 0L
                        if (adjustedPts <= lastVideoWrittenPtsUs) {
                            adjustedPts = lastVideoWrittenPtsUs + 1L
                        }
                        lastVideoWrittenPtsUs = adjustedPts
                        bufferInfo.presentationTimeUs = adjustedPts

                        encodedData.position(bufferInfo.offset)
                        encodedData.limit(bufferInfo.offset + bufferInfo.size)

                        synchronized(muxerLock) {
                            if (muxerStarted && videoTrackIndex >= 0) {
                                muxer?.writeSampleData(videoTrackIndex, encodedData, bufferInfo)
                            }
                        }
                    }

                    codec.releaseOutputBuffer(outIndex, false)
                    if (isEos) break
                }
            }
        }
    }

    private fun captureAudioLoop() {
        val codec = audioCodec ?: return
        val samplesPerChunk = 1024 * (if (settings.audioStereo) 2 else 1)
        val internalBuf = ShortArray(samplesPerChunk)
        val micBuf = ShortArray(samplesPerChunk)

        while (isRunning.get()) {
            if (isPaused.get()) {
                // Verwerfe eingehendes Audio waehrend der Pause, damit Puffer nicht ueberlaufen
                internalAudioRecord?.read(internalBuf, 0, samplesPerChunk)
                micAudioRecord?.read(micBuf, 0, samplesPerChunk)
                continue
            }

            val pcmBytes: ByteArray? = when (settings.audioSource) {
                AudioSourceOption.INTERNAL -> {
                    val read = internalAudioRecord?.read(internalBuf, 0, samplesPerChunk) ?: 0
                    if (read > 0) RecordingMath.shortArrayToLeBytes(internalBuf, read) else null
                }
                AudioSourceOption.MICROPHONE -> {
                    val read = micAudioRecord?.read(micBuf, 0, samplesPerChunk) ?: 0
                    if (read > 0) RecordingMath.shortArrayToLeBytes(micBuf, read) else null
                }
                AudioSourceOption.INTERNAL_AND_MIC -> {
                    val readInt = internalAudioRecord?.read(internalBuf, 0, samplesPerChunk) ?: 0
                    val readMic = micAudioRecord?.read(micBuf, 0, samplesPerChunk) ?: 0
                    val count = max(readInt, readMic)
                    if (count > 0) {
                        if (readInt < count) internalBuf.fill(0, max(readInt, 0), count)
                        if (readMic < count) micBuf.fill(0, max(readMic, 0), count)
                        RecordingMath.mixPcm16(internalBuf, micBuf, count)
                    } else null
                }
                AudioSourceOption.NONE -> null
            }

            if (pcmBytes != null) {
                queueAudioBuffer(codec, pcmBytes, eos = false)
            }
        }

        // End-of-Stream an Audio-Encoder senden
        queueAudioBuffer(codec, ByteArray(0), eos = true)
    }

    private fun queueAudioBuffer(codec: MediaCodec, data: ByteArray, eos: Boolean) {
        val maxAttempts = if (eos) 15 else 1
        var inIndex = -1
        for (attempt in 0 until maxAttempts) {
            inIndex = try {
                codec.dequeueInputBuffer(10_000L)
            } catch (e: IllegalStateException) {
                return
            }
            if (inIndex >= 0) break
        }
        if (inIndex < 0) return

        val inputBuffer = codec.getInputBuffer(inIndex) ?: return
        inputBuffer.clear()
        val length = minOf(data.size, inputBuffer.remaining())
        if (length > 0) {
            inputBuffer.put(data, 0, length)
        }

        var ptsUs = ((System.nanoTime() / 1000L) - startTimeUs) - totalPausedUs.get()
        if (ptsUs < 0) ptsUs = 0L
        if (ptsUs <= lastAudioInputPtsUs) {
            ptsUs = lastAudioInputPtsUs + 1L
        }
        lastAudioInputPtsUs = ptsUs

        val flags = if (eos) MediaCodec.BUFFER_FLAG_END_OF_STREAM else 0
        runCatching {
            codec.queueInputBuffer(inIndex, 0, length, ptsUs, flags)
        }
    }

    private fun drainAudioLoop() {
        val codec = audioCodec ?: return
        val bufferInfo = MediaCodec.BufferInfo()
        var stopWaitCount = 0

        while (true) {
            val outIndex = try {
                codec.dequeueOutputBuffer(bufferInfo, 10_000L)
            } catch (e: IllegalStateException) {
                break
            }

            when {
                outIndex == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                    if (!isRunning.get()) {
                        stopWaitCount++
                        if (stopWaitCount > 60) break
                    }
                }
                outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    synchronized(muxerLock) {
                        if (audioTrackIndex == -1) {
                            audioTrackIndex = muxer?.addTrack(codec.outputFormat) ?: -1
                            maybeStartMuxerLocked()
                        }
                    }
                }
                outIndex >= 0 -> {
                    val encodedData = codec.getOutputBuffer(outIndex)
                    val isConfig = (bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0
                    val isEos = (bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0

                    if (!isConfig && encodedData != null && bufferInfo.size > 0) {
                        var pts = bufferInfo.presentationTimeUs
                        if (pts <= lastAudioWrittenPtsUs) {
                            pts = lastAudioWrittenPtsUs + 1L
                        }
                        lastAudioWrittenPtsUs = pts
                        bufferInfo.presentationTimeUs = pts

                        encodedData.position(bufferInfo.offset)
                        encodedData.limit(bufferInfo.offset + bufferInfo.size)

                        synchronized(muxerLock) {
                            if (muxerStarted && audioTrackIndex >= 0) {
                                muxer?.writeSampleData(audioTrackIndex, encodedData, bufferInfo)
                            }
                        }
                    }

                    codec.releaseOutputBuffer(outIndex, false)
                    if (isEos) break
                }
            }
        }
    }

    private fun maybeStartMuxerLocked() {
        if (muxerStarted) return
        val addedTracks = (if (videoTrackIndex >= 0) 1 else 0) + (if (audioTrackIndex >= 0) 1 else 0)
        if (addedTracks >= expectedTrackCount) {
            muxer?.start()
            muxerStarted = true
        }
    }

    private fun releaseAllQuietly() {
        runCatching { virtualDisplay?.release() }
        virtualDisplay = null

        runCatching { internalAudioRecord?.stop() }
        runCatching { internalAudioRecord?.release() }
        internalAudioRecord = null

        runCatching { micAudioRecord?.stop() }
        runCatching { micAudioRecord?.release() }
        micAudioRecord = null

        runCatching { videoCodec?.stop() }
        runCatching { videoCodec?.release() }
        videoCodec = null

        runCatching { inputSurface?.release() }
        inputSurface = null

        runCatching { audioCodec?.stop() }
        runCatching { audioCodec?.release() }
        audioCodec = null

        synchronized(muxerLock) {
            if (muxerStarted) {
                runCatching { muxer?.stop() }
            }
            runCatching { muxer?.release() }
            muxer = null
            muxerStarted = false
        }
    }

    companion object {
        private const val TAG = "MediaEncoderPipeline"
    }
}
