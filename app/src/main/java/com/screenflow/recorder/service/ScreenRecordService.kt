package com.screenflow.recorder.service

import android.Manifest
import android.app.Activity
import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.MediaStore
import android.util.Log
import android.view.WindowManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.screenflow.recorder.MainActivity
import com.screenflow.recorder.R
import com.screenflow.recorder.ScreenFlowApp
import com.screenflow.recorder.data.model.AudioSourceOption
import com.screenflow.recorder.data.model.RecorderSettings
import com.screenflow.recorder.data.model.RecordingPhase
import com.screenflow.recorder.data.repository.RecordingStateRepository
import com.screenflow.recorder.data.repository.RecordingsRepository
import com.screenflow.recorder.data.repository.SettingsRepository
import com.screenflow.recorder.engine.MediaEncoderPipeline
import com.screenflow.recorder.util.RecordingMath
import com.screenflow.recorder.util.ShakeDetector
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class ScreenRecordService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var settingsRepository: SettingsRepository

    private var mediaProjection: MediaProjection? = null
    private var encoderPipeline: MediaEncoderPipeline? = null
    private var outputUri: Uri? = null
    private var outputFileName: String? = null
    private var outputPfd: ParcelFileDescriptor? = null

    private var floatingOverlay: FloatingControlOverlay? = null
    private var shakeDetector: ShakeDetector? = null
    private var screenOffReceiver: BroadcastReceiver? = null

    private var countdownJob: Job? = null
    private var timerJob: Job? = null
    private var activeSettings: RecorderSettings = RecorderSettings()
    private var elapsedMillis: Long = 0L
    private var isPaused = false

    private val projectionCallback = object : MediaProjection.Callback() {
        override fun onStop() {
            // Wird u.a. ausgeloest, wenn der Nutzer ueber den Android-15-Statusleisten-Chip stoppt
            stopRecordingAndShutdown()
        }
    }

    override fun onCreate() {
        super.onCreate()
        settingsRepository = SettingsRepository(applicationContext)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> {
                val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED)
                val resultData = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(EXTRA_RESULT_DATA, Intent::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(EXTRA_RESULT_DATA)
                }

                if (resultCode != Activity.RESULT_OK || resultData == null) {
                    RecordingStateRepository.setIdle(error = "Bildschirmaufnahme wurde nicht freigegeben.")
                    stopSelf()
                    return START_NOT_STICKY
                }

                handleStartCommand(resultCode, resultData)
            }
            ACTION_PAUSE -> pauseRecording()
            ACTION_RESUME -> resumeRecording()
            ACTION_TOGGLE_PAUSE -> if (isPaused) resumeRecording() else pauseRecording()
            ACTION_STOP -> stopRecordingAndShutdown()
        }
        return START_NOT_STICKY
    }

    private fun handleStartCommand(resultCode: Int, resultData: Intent) {
        serviceScope.launch {
            val loadedSettings = settingsRepository.settingsFlow.first()
            val hasAudioPerm = ContextCompat.checkSelfPermission(
                this@ScreenRecordService,
                Manifest.permission.RECORD_AUDIO
            ) == PackageManager.PERMISSION_GRANTED

            // Sicherheits-Fallback, falls Audio-Modus aktiv, aber Mikrofonberechtigung entzogen wurde
            activeSettings = if (loadedSettings.requiresRecordAudioPermission && !hasAudioPerm) {
                loadedSettings.copy(audioSource = AudioSourceOption.NONE)
            } else {
                loadedSettings
            }

            // Pflicht fuer Android 14+: startForeground VOR getMediaProjection aufrufen!
            startForegroundWithTypes(
                notification = buildNotification(
                    title = getString(R.string.notification_title_recording),
                    text = "Vorbereitung...",
                    paused = false
                ),
                includeMicrophoneType = activeSettings.usesMicrophone && hasAudioPerm
            )

            val projectionManager = getSystemService(MediaProjectionManager::class.java)
            mediaProjection = try {
                projectionManager.getMediaProjection(resultCode, resultData)
            } catch (e: SecurityException) {
                Log.e(TAG, "MediaProjection abgelehnt", e)
                RecordingStateRepository.setIdle(error = "Zugriff auf Bildschirmaufnahme abgelehnt.")
                stopSelf()
                return@launch
            }

            mediaProjection?.registerCallback(projectionCallback, Handler(Looper.getMainLooper()))

            if (activeSettings.showFloatingControls) {
                floatingOverlay = FloatingControlOverlay(
                    context = this@ScreenRecordService,
                    onPauseResumeClick = { if (isPaused) resumeRecording() else pauseRecording() },
                    onStopClick = { stopRecordingAndShutdown() }
                ).also { it.show() }
            }

            val countdownSec = activeSettings.countdown.seconds
            if (countdownSec > 0) {
                countdownJob = serviceScope.launch {
                    for (sec in countdownSec downTo 1) {
                        RecordingStateRepository.setCountdown(sec)
                        floatingOverlay?.updateCountdown(sec)
                        updateNotification(
                            title = getString(R.string.notification_title_countdown, sec),
                            text = "Tippe auf Stopp zum Abbrechen",
                            paused = false
                        )
                        delay(1000L)
                    }
                    beginActualCapture()
                }
            } else {
                beginActualCapture()
            }
        }
    }

    private fun beginActualCapture() {
        val projection = mediaProjection ?: run {
            stopRecordingAndShutdown()
            return
        }

        val (screenW, screenH) = readDisplayBounds()
        val densityDpi = resources.configuration.densityDpi
        val dimensions = RecordingMath.calculateVideoDimensions(
            screenWidth = screenW,
            screenHeight = screenH,
            preset = activeSettings.resolution,
            orientation = activeSettings.orientation
        )

        val fileName = RecordingMath.buildFileName(activeSettings.filePrefix)
        val uri = createPendingMediaStoreVideo(fileName)
        val pfd = uri?.let { contentResolver.openFileDescriptor(it, "w") }

        if (uri == null || pfd == null) {
            RecordingStateRepository.setIdle(error = "Ausgabedatei konnte nicht in Movies/ScreenFlow angelegt werden.")
            stopRecordingAndShutdown()
            return
        }

        outputUri = uri
        outputFileName = fileName
        outputPfd = pfd
        elapsedMillis = 0L
        isPaused = false

        encoderPipeline = MediaEncoderPipeline(
            mediaProjection = projection,
            outputFd = pfd.fileDescriptor,
            dimensions = dimensions,
            densityDpi = densityDpi,
            settings = activeSettings,
            onPipelineError = { msg ->
                serviceScope.launch {
                    RecordingStateRepository.setIdle(error = msg)
                    stopRecordingAndShutdown()
                }
            }
        ).also { it.start() }

        if (activeSettings.vibrateOnStartStop) {
            vibrateShort()
        }

        if (activeSettings.shakeToStop) {
            shakeDetector = ShakeDetector(this) {
                serviceScope.launch { stopRecordingAndShutdown() }
            }.also { it.start() }
        }

        if (activeSettings.stopOnScreenOff) {
            registerScreenOffReceiver()
        }

        RecordingStateRepository.setRecording(0L)
        floatingOverlay?.updateState(0L, paused = false)
        startElapsedTimer()
    }

    private fun startElapsedTimer() {
        timerJob?.cancel()
        timerJob = serviceScope.launch {
            while (isActive) {
                delay(500L)
                if (!isPaused && RecordingStateRepository.state.value.phase == RecordingPhase.RECORDING) {
                    elapsedMillis += 500L
                    RecordingStateRepository.updateElapsed(elapsedMillis)
                    floatingOverlay?.updateState(elapsedMillis, paused = false)
                    updateNotification(
                        title = getString(R.string.notification_title_recording),
                        text = "${RecordingMath.formatDuration(elapsedMillis)} • ${activeSettings.resolution.label}",
                        paused = false
                    )
                }
            }
        }
    }

    private fun pauseRecording() {
        if (isPaused || encoderPipeline == null) return
        isPaused = true
        encoderPipeline?.pause()
        RecordingStateRepository.setPaused()
        floatingOverlay?.updateState(elapsedMillis, paused = true)
        updateNotification(
            title = getString(R.string.notification_title_paused),
            text = RecordingMath.formatDuration(elapsedMillis),
            paused = true
        )
    }

    private fun resumeRecording() {
        if (!isPaused || encoderPipeline == null) return
        isPaused = false
        encoderPipeline?.resume()
        RecordingStateRepository.setRecording(elapsedMillis)
        floatingOverlay?.updateState(elapsedMillis, paused = false)
        updateNotification(
            title = getString(R.string.notification_title_recording),
            text = "${RecordingMath.formatDuration(elapsedMillis)} • ${activeSettings.resolution.label}",
            paused = false
        )
    }

    private fun stopRecordingAndShutdown() {
        countdownJob?.cancel()
        timerJob?.cancel()
        shakeDetector?.stop()
        shakeDetector = null
        unregisterScreenOffReceiver()

        floatingOverlay?.hide()
        floatingOverlay = null

        val hadActivePipeline = encoderPipeline != null
        RecordingStateRepository.setStopping()

        serviceScope.launch(Dispatchers.IO) {
            runCatching { encoderPipeline?.stop() }
            encoderPipeline = null

            runCatching { outputPfd?.close() }
            outputPfd = null

            runCatching {
                mediaProjection?.unregisterCallback(projectionCallback)
                mediaProjection?.stop()
            }
            mediaProjection = null

            val savedUri = outputUri
            val savedName = outputFileName
            if (savedUri != null) {
                if (hadActivePipeline) {
                    finalizePendingMediaStoreVideo(savedUri)
                } else {
                    runCatching { contentResolver.delete(savedUri, null, null) }
                }
            }
            outputUri = null
            outputFileName = null

            if (hadActivePipeline && activeSettings.vibrateOnStartStop) {
                vibrateShort()
            }

            RecordingStateRepository.setIdle(
                savedUri = if (hadActivePipeline) savedUri else null,
                savedName = if (hadActivePipeline) savedName else null
            )

            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    private fun createPendingMediaStoreVideo(fileName: String): Uri? {
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, fileName)
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            put(MediaStore.Video.Media.RELATIVE_PATH, RecordingsRepository.RELATIVE_OUTPUT_DIR)
            put(MediaStore.Video.Media.IS_PENDING, 1)
        }
        return contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
    }

    private fun finalizePendingMediaStoreVideo(uri: Uri) {
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.IS_PENDING, 0)
        }
        runCatching {
            contentResolver.update(uri, values, null, null)
        }
    }

    private fun readDisplayBounds(): Pair<Int, Int> {
        val wm = getSystemService(WindowManager::class.java)
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bounds = wm.currentWindowMetrics.bounds
            bounds.width() to bounds.height()
        } else {
            val dm = resources.displayMetrics
            dm.widthPixels to dm.heightPixels
        }
    }

    private fun startForegroundWithTypes(notification: Notification, includeMicrophoneType: Boolean) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            var serviceType = ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
            if (includeMicrophoneType && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                serviceType = serviceType or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            }
            startForeground(NOTIFICATION_ID, notification, serviceType)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun updateNotification(title: String, text: String, paused: Boolean) {
        val manager = getSystemService(android.app.NotificationManager::class.java)
        manager.notify(NOTIFICATION_ID, buildNotification(title, text, paused))
    }

    private fun buildNotification(title: String, text: String, paused: Boolean): Notification {
        val openAppIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val pauseResumeAction = if (paused) ACTION_RESUME else ACTION_PAUSE
        val pauseResumeLabel = getString(if (paused) R.string.action_resume else R.string.action_pause)
        val pauseResumeIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, ScreenRecordService::class.java).setAction(pauseResumeAction),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val stopIntent = PendingIntent.getService(
            this,
            2,
            Intent(this, ScreenRecordService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        return NotificationCompat.Builder(this, ScreenFlowApp.CHANNEL_RECORDING)
            .setSmallIcon(R.drawable.ic_tile_record)
            .setContentTitle(title)
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openAppIntent)
            .addAction(0, pauseResumeLabel, pauseResumeIntent)
            .addAction(0, getString(R.string.action_stop), stopIntent)
            .build()
    }

    private fun registerScreenOffReceiver() {
        unregisterScreenOffReceiver()
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                if (intent?.action == Intent.ACTION_SCREEN_OFF) {
                    stopRecordingAndShutdown()
                }
            }
        }
        ContextCompat.registerReceiver(this, receiver, IntentFilter(Intent.ACTION_SCREEN_OFF), ContextCompat.RECEIVER_NOT_EXPORTED)
        screenOffReceiver = receiver
    }

    private fun unregisterScreenOffReceiver() {
        screenOffReceiver?.let {
            runCatching { unregisterReceiver(it) }
        }
        screenOffReceiver = null
    }

    private fun vibrateShort() {
        runCatching {
            val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                getSystemService(VibratorManager::class.java).defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                getSystemService(Vibrator::class.java)
            }
            vibrator?.vibrate(VibrationEffect.createOneShot(60L, VibrationEffect.DEFAULT_AMPLITUDE))
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        unregisterScreenOffReceiver()
        shakeDetector?.stop()
        floatingOverlay?.hide()
        serviceScope.cancel()
    }

    companion object {
        private const val TAG = "ScreenRecordService"
        private const val NOTIFICATION_ID = 4041

        const val ACTION_START = "com.screenflow.recorder.action.START"
        const val ACTION_PAUSE = "com.screenflow.recorder.action.PAUSE"
        const val ACTION_RESUME = "com.screenflow.recorder.action.RESUME"
        const val ACTION_TOGGLE_PAUSE = "com.screenflow.recorder.action.TOGGLE_PAUSE"
        const val ACTION_STOP = "com.screenflow.recorder.action.STOP"

        const val EXTRA_RESULT_CODE = "extra_result_code"
        const val EXTRA_RESULT_DATA = "extra_result_data"

        fun createStartIntent(context: Context, resultCode: Int, data: Intent): Intent {
            return Intent(context, ScreenRecordService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_RESULT_CODE, resultCode)
                putExtra(EXTRA_RESULT_DATA, data)
            }
        }

        fun createActionIntent(context: Context, action: String): Intent {
            return Intent(context, ScreenRecordService::class.java).setAction(action)
        }
    }
}
