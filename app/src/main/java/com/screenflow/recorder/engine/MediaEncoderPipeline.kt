package com.screenflow.recorder.engine

import android.annotation.SuppressLint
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
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread
import kotlin.math.abs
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
    private val settings: RecorderSettings,
    private val onPipelineError: (String) -> Unit
) {
    private val isRunning = AtomicBoolean(false)
    private val isPaused = AtomicBoolean(false)
    private val hasReportedError = AtomicBoolean(false)
    private val stopLock = Any()
    private var stopResult: Boolean? = null

    private val muxerLock = Any()
    private var muxer: MediaMuxer? = null
    private var muxerStarted = false
    private var videoTrackIndex = -1
    private var audioTrackIndex = -1
    private var expectedTrackCount = 1
    private var hasVideoSamples = false

    private var videoCodec: MediaCodec? = null
    private var inputSurface: Surface? = null

    private var audioCodec: MediaCodec? = null
    private var internalAudioRecord: AudioRecord? = null
    private var micAudioRecord: AudioRecord? = null

    private var videoDrainThread: Thread? = null
    private var audioCaptureThread: Thread? = null
    private var audioDrainThread: Thread? = null

    private val startTimeUs = nowUs()
    private val clock = RecordingClock(startTimeUs)

    /** Abstand der Encoder-Zeitstempel zur Systemuhr; bei den meisten Geraeten 0. */
    private var videoClockOffsetUs: Long? = null
    private var lastVideoWrittenPtsUs = -1L
    private var lastAudioWrittenPtsUs = -1L
    private var lastAudioInputPtsUs = -1L

    /**
     * Startet die Encoder und liefert die Flaeche, auf die das virtuelle Display zeichnen muss.
     * Wirft eine Exception, wenn das Geraet die Einstellungen nicht unterstuetzt; danach ist [stop] noetig.
     */
    fun start(): Surface {
        check(isRunning.compareAndSet(false, true)) { "Pipeline laeuft bereits" }

        val recordAudio = settings.audioSource != AudioSourceOption.NONE
        expectedTrackCount = if (recordAudio) 2 else 1

        muxer = MediaMuxer(outputFd, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        val surface = setupVideoEncoder()
        if (recordAudio) {
            setupAudioPipeline()
        }

        videoDrainThread = thread(name = "SF-VideoDrain") {
            runGuarded { drainLoop(videoCodec, ::onVideoFormat, ::writeVideoSample) }
        }
        if (recordAudio) {
            audioDrainThread = thread(name = "SF-AudioDrain") {
                runGuarded { drainLoop(audioCodec, ::onAudioFormat, ::writeAudioSample) }
            }
            audioCaptureThread = thread(name = "SF-AudioCapture") { runGuarded { captureAudioLoop() } }
        }
        return surface
    }

    fun pause() {
        if (!isRunning.get() || !isPaused.compareAndSet(false, true)) return
        clock.pause(nowUs())
        setVideoSuspended(true)
    }

    fun resume() {
        if (!isRunning.get() || !isPaused.compareAndSet(true, false)) return
        clock.resume(nowUs())
        setVideoSuspended(false)
        requestSyncFrame()
    }

    /**
     * Beendet die Aufnahme und schliesst die Datei ab. Mehrfache Aufrufe sind erlaubt; ein zweiter wartet
     * auf den ersten und liefert dessen Ergebnis.
     *
     * @return true, wenn eine abspielbare Datei entstanden ist
     */
    fun stop(): Boolean = synchronized(stopLock) {
        stopResult ?: finishRecording().also { stopResult = it }
    }

    private fun finishRecording(): Boolean {
        isRunning.set(false)
        if (isPaused.get()) setVideoSuspended(false)
        runCatching { videoCodec?.signalEndOfInputStream() }

        runCatching { audioCaptureThread?.join(1500) }
        runCatching { videoDrainThread?.join(2500) }
        runCatching { audioDrainThread?.join(2000) }

        releaseCodecs()
        return finishFile()
    }

    /** Ein Fehler in einem Encoder-Thread (z. B. Speicher voll) darf nicht die ganze App beenden. */
    private fun runGuarded(block: () -> Unit) {
        try {
            block()
        } catch (e: Exception) {
            // Nach dem Stopp sind Fehler freigegebener Codecs erwartbar
            if (!isRunning.get()) return
            Log.e(TAG, "Fehler in ${Thread.currentThread().name}", e)
            if (hasReportedError.compareAndSet(false, true)) {
                onPipelineError("Aufnahme wegen eines Fehlers beendet: ${e.localizedMessage ?: e.javaClass.simpleName}")
            }
        }
    }

    private fun setVideoSuspended(suspended: Boolean) = setVideoParameter(
        MediaCodec.PARAMETER_KEY_SUSPEND,
        if (suspended) 1 else 0
    )

    private fun requestSyncFrame() = setVideoParameter(MediaCodec.PARAMETER_KEY_REQUEST_SYNC_FRAME, 0)

    private fun setVideoParameter(key: String, value: Int) {
        runCatching { videoCodec?.setParameters(Bundle().apply { putInt(key, value) }) }
    }

    private fun setupVideoEncoder(): Surface {
        val isHevc = settings.videoCodec == VideoCodecOption.H265
        val mime = settings.videoCodec.mimeType
        val bitrate = RecordingMath.resolveVideoBitrate(
            dimensions = dimensions,
            fps = settings.frameRate.fps,
            option = settings.videoBitrate,
            isHevc = isHevc
        )

        val codec = try {
            createVideoEncoder(mime, bitrate)
        } catch (e: Exception) {
            if (!isHevc) throw e
            // Fallback auf H.264, falls das Geraet keinen HEVC-Encoder in dieser Aufloesung bietet
            Log.w(TAG, "Fallback auf H.264 nach Codec-Fehler", e)
            createVideoEncoder(MediaFormat.MIMETYPE_VIDEO_AVC, bitrate)
        }
        videoCodec = codec

        val surface = codec.createInputSurface()
        inputSurface = surface
        codec.start()
        return surface
    }

    private fun createVideoEncoder(mime: String, bitrate: Int): MediaCodec {
        val fps = settings.frameRate.fps
        val format = MediaFormat.createVideoFormat(mime, dimensions.width, dimensions.height).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
            setInteger(MediaFormat.KEY_BIT_RATE, bitrate)
            setInteger(MediaFormat.KEY_FRAME_RATE, fps)
            // KEY_FRAME_RATE ist nur ein Richtwert; erst dies begrenzt ein 120-Hz-Display auf z. B. 30 FPS
            setFloat(MediaFormat.KEY_MAX_FPS_TO_ENCODER, fps.toFloat())
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
            // Muss ein Long sein, sonst wird der Wert ignoriert
            setLong(MediaFormat.KEY_REPEAT_PREVIOUS_FRAME_AFTER, REPEAT_STILL_FRAME_AFTER_US)
        }
        val codec = MediaCodec.createEncoderByType(mime)
        try {
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        } catch (e: Exception) {
            codec.release()
            throw e
        }
        return codec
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

    private fun drainLoop(
        codec: MediaCodec?,
        onFormat: (MediaFormat) -> Unit,
        onSample: (ByteBuffer, MediaCodec.BufferInfo) -> Unit
    ) {
        if (codec == null) return
        val bufferInfo = MediaCodec.BufferInfo()
        var stopWaitCount = 0

        while (true) {
            val outIndex = codec.dequeueOutputBuffer(bufferInfo, 10_000L)
            when {
                outIndex == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                    if (!isRunning.get() && ++stopWaitCount > 60) return
                }
                outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> onFormat(codec.outputFormat)
                outIndex >= 0 -> {
                    val isConfig = (bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0
                    val isEos = (bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0
                    val encodedData = codec.getOutputBuffer(outIndex)
                    if (!isConfig && encodedData != null && bufferInfo.size > 0) {
                        encodedData.position(bufferInfo.offset)
                        encodedData.limit(bufferInfo.offset + bufferInfo.size)
                        onSample(encodedData, bufferInfo)
                    }
                    codec.releaseOutputBuffer(outIndex, false)
                    if (isEos) return
                }
            }
        }
    }

    private fun onVideoFormat(format: MediaFormat) = synchronized(muxerLock) {
        if (videoTrackIndex == -1) {
            videoTrackIndex = muxer?.addTrack(format) ?: -1
            maybeStartMuxerLocked()
        }
    }

    private fun onAudioFormat(format: MediaFormat) = synchronized(muxerLock) {
        if (audioTrackIndex == -1) {
            audioTrackIndex = muxer?.addTrack(format) ?: -1
            maybeStartMuxerLocked()
        }
    }

    private fun writeVideoSample(data: ByteBuffer, info: MediaCodec.BufferInfo) {
        val offsetUs = videoClockOffsetUs ?: run {
            // Manche Encoder zaehlen ab 0 statt in Systemzeit; dann am ersten Bild ausrichten
            val deviationUs = nowUs() - info.presentationTimeUs
            (if (abs(deviationUs) > MAX_CLOCK_DEVIATION_US) deviationUs else 0L).also { videoClockOffsetUs = it }
        }
        val mediaTimeUs = clock.toMediaTimeUs(info.presentationTimeUs + offsetUs) ?: return

        synchronized(muxerLock) {
            if (!muxerStarted) return
            // Ein Video muss mit einem Schluesselbild beginnen, sonst ist der Anfang verpixelt
            val isKeyFrame = (info.flags and MediaCodec.BUFFER_FLAG_KEY_FRAME) != 0
            if (!hasVideoSamples && !isKeyFrame) return
            lastVideoWrittenPtsUs = max(mediaTimeUs, lastVideoWrittenPtsUs + 1L)
            info.presentationTimeUs = lastVideoWrittenPtsUs
            muxer?.writeSampleData(videoTrackIndex, data, info)
            hasVideoSamples = true
        }
    }

    private fun writeAudioSample(data: ByteBuffer, info: MediaCodec.BufferInfo) {
        synchronized(muxerLock) {
            if (!muxerStarted) return
            lastAudioWrittenPtsUs = max(info.presentationTimeUs, lastAudioWrittenPtsUs + 1L)
            info.presentationTimeUs = lastAudioWrittenPtsUs
            muxer?.writeSampleData(audioTrackIndex, data, info)
        }
    }

    private fun captureAudioLoop() {
        val codec = audioCodec ?: return
        val samplesPerChunk = 1024 * (if (settings.audioStereo) 2 else 1)
        val chunkDurationMs = 1024L * 1000L / settings.audioSampleRate.hz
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
            } else {
                // Liefert die Tonquelle nichts, Stille schreiben: Ohne Tonspur wuerde das Video nie beginnen
                Thread.sleep(chunkDurationMs)
                queueAudioBuffer(codec, ByteArray(samplesPerChunk * 2), eos = false)
            }
        }

        // End-of-Stream an Audio-Encoder senden
        queueAudioBuffer(codec, ByteArray(0), eos = true)
    }

    private fun queueAudioBuffer(codec: MediaCodec, data: ByteArray, eos: Boolean) {
        val mediaTimeUs = clock.toMediaTimeUs(nowUs())
        if (mediaTimeUs == null && !eos) return
        val maxAttempts = if (eos) 15 else 1
        var inIndex = -1
        for (attempt in 0 until maxAttempts) {
            inIndex = codec.dequeueInputBuffer(10_000L)
            if (inIndex >= 0) break
        }
        if (inIndex < 0) return

        val inputBuffer = codec.getInputBuffer(inIndex) ?: return
        inputBuffer.clear()
        val length = minOf(data.size, inputBuffer.remaining())
        if (length > 0) {
            inputBuffer.put(data, 0, length)
        }

        val ptsUs = max(mediaTimeUs ?: 0L, lastAudioInputPtsUs + 1L)
        lastAudioInputPtsUs = ptsUs

        val flags = if (eos) MediaCodec.BUFFER_FLAG_END_OF_STREAM else 0
        codec.queueInputBuffer(inIndex, 0, length, ptsUs, flags)
    }

    private fun maybeStartMuxerLocked() {
        if (muxerStarted) return
        val addedTracks = (if (videoTrackIndex >= 0) 1 else 0) + (if (audioTrackIndex >= 0) 1 else 0)
        if (addedTracks >= expectedTrackCount) {
            muxer?.start()
            muxerStarted = true
            requestSyncFrame()
        }
    }

    private fun releaseCodecs() {
        for (record in listOfNotNull(internalAudioRecord, micAudioRecord)) {
            runCatching { record.stop() }
            runCatching { record.release() }
        }
        internalAudioRecord = null
        micAudioRecord = null

        for (codec in listOfNotNull(videoCodec, audioCodec)) {
            runCatching { codec.stop() }
            runCatching { codec.release() }
        }
        videoCodec = null
        audioCodec = null

        runCatching { inputSurface?.release() }
        inputSurface = null
    }

    private fun finishFile(): Boolean = synchronized(muxerLock) {
        val isPlayable = muxerStarted && try {
            muxer?.stop()
            hasVideoSamples
        } catch (e: Exception) {
            Log.e(TAG, "Datei konnte nicht abgeschlossen werden", e)
            false
        }
        runCatching { muxer?.release() }
        muxer = null
        muxerStarted = false
        isPlayable
    }

    companion object {
        private const val TAG = "MediaEncoderPipeline"
        private const val REPEAT_STILL_FRAME_AFTER_US = 100_000L
        private const val MAX_CLOCK_DEVIATION_US = 5_000_000L

        private fun nowUs(): Long = System.nanoTime() / 1000L
    }
}
