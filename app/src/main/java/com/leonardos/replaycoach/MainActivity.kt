package com.leonardos.replaycoach

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Surface
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.core.content.edit
import androidx.core.net.toUri
import com.leonardos.replaycoach.core.ClipExporter
import com.leonardos.replaycoach.core.PipelineStats
import com.leonardos.replaycoach.core.ReplaySessionController
import com.leonardos.replaycoach.core.SessionState
import com.leonardos.replaycoach.core.SessionConfig
import com.leonardos.replaycoach.library.ReplayClip
import com.leonardos.replaycoach.library.ReplayLibraryRepository
import com.leonardos.replaycoach.media.H264DelayedReplayPipeline

import com.leonardos.replaycoach.ui.AppDestination
import com.leonardos.replaycoach.ui.ReplayCameraSurface
import com.leonardos.replaycoach.ui.ReplayCoachApp
import com.leonardos.replaycoach.ui.ReplayCoachScreen
import com.leonardos.replaycoach.ui.ReplayDialogState
import com.leonardos.replaycoach.ui.ReplayScreenState
import com.leonardos.replaycoach.ui.UiNotification
import com.leonardos.replaycoach.ui.CameraOption
import com.leonardos.replaycoach.ui.theme.ReplayCoachBrands
import com.leonardos.replaycoach.ui.theme.ReplayCoachTheme
import java.util.concurrent.Executors

class MainActivity : ComponentActivity(), ReplaySessionController.Listener {
    companion object {
        private const val PREFERENCES = "replaycoach_preferences"
        private const val KEY_DELAY_MS = "delay_ms"
        private const val KEY_LATEST_CLIP_URI = "latest_clip_uri"
        private const val KEY_PRIVACY_NOTICE_SHOWN = "privacy_notice_shown"
        private const val KEY_CAMERA_ID = "camera_id"
        private const val KEY_AUDIO_ENABLED = "audio_enabled"
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private val libraryExecutor = Executors.newSingleThreadExecutor()
    private lateinit var controller: ReplaySessionController
    private lateinit var preferences: SharedPreferences
    private lateinit var libraryRepository: ReplayLibraryRepository

    private var sessionState by mutableStateOf(SessionState.IDLE)
    private var selectedDelayMs by mutableLongStateOf(20_000L)
    private var pipelineStats by mutableStateOf(PipelineStats.empty())
    private var measuredFps by mutableLongStateOf(0L)
    private var surfaceReady by mutableStateOf(false)
    private var savingClip by mutableStateOf(false)
    private var latestClipUri by mutableStateOf<Uri?>(null)
    private var dialogState by mutableStateOf<ReplayDialogState?>(null)
    private var destination by mutableStateOf<AppDestination>(AppDestination.Home)
    private var clips by mutableStateOf<List<ReplayClip>>(emptyList())
    private var clipsLoading by mutableStateOf(false)
    private var notification by mutableStateOf<UiNotification?>(null)
    private var recordingRemainingMs by mutableLongStateOf(0L)
    private var selectedCameraId by mutableStateOf<String?>(null)
    private var audioEnabled by mutableStateOf(false)
    private var cameraOptions by mutableStateOf<List<CameraOption>>(emptyList())

    private var replaySurface: Surface? = null
    private var lastEncodedFrames = 0L
    private var notificationId = 0L
    private var refreshPending = false
    private var recordingDeadlineMs = 0L

    private val recordingTicker = object : Runnable {
        override fun run() {
            if (controller.state() != SessionState.RECORDING) return
            val remaining = (recordingDeadlineMs - SystemClock.elapsedRealtime()).coerceAtLeast(0L)
            recordingRemainingMs = remaining
            if (remaining == 0L) {
                if (!finishRecording()) mainHandler.postDelayed(this, 200)
            } else {
                mainHandler.postDelayed(this, minOf(100L, remaining))
            }
        }
    }

    private val cameraPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) startPreview()
        else dialogState = ReplayDialogState.Error(
            title = getString(R.string.camera_required_title),
            message = getString(R.string.camera_required_message),
        )
    }

    private val statsTicker = object : Runnable {
        override fun run() {
            val stats = controller.stats()
            measuredFps = (stats.encodedFrames - lastEncodedFrames).coerceAtLeast(0)
            lastEncodedFrames = stats.encodedFrames
            pipelineStats = stats
            mainHandler.postDelayed(this, 1_000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        preferences = getSharedPreferences(PREFERENCES, MODE_PRIVATE)
        libraryRepository = ReplayLibraryRepository(this)
        controller = ReplaySessionController(H264DelayedReplayPipeline(this), this)
        restorePreferences()
        refreshCameraOptions()
        if (!preferences.getBoolean(KEY_PRIVACY_NOTICE_SHOWN, false)) {
            dialogState = ReplayDialogState.Privacy
        }

        setContent {
            ReplayCoachTheme {
                ReplayCoachApp(
                    destination = destination,
                    clips = clips,
                    clipsLoading = clipsLoading,
                    notification = notification,
                    onNavigate = ::navigateTo,
                    onRefreshClips = ::refreshClips,
                    onShareClip = ::shareClip,
                    onRenameClip = ::renameClip,
                    onDeleteClip = ::deleteClip,
                    onNotificationConsumed = { notification = null },
                    onNotificationAction = ::openLatestClip,
                    cameraOptions = cameraOptions,
                    selectedCameraId = selectedCameraId,
                    audioEnabled = audioEnabled,
                    onCameraSelected = ::selectCamera,
                    onAudioEnabledChanged = ::updateAudioEnabled,
                    liveContent = { LiveReplayContent() },
                )
            }
        }
        refreshClips()
    }

    private val audioPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) updateAudioEnabled(true)
        else Toast.makeText(this, "Permesso microfono non concesso", Toast.LENGTH_SHORT).show()
    }

    override fun onStart() {
        super.onStart()
        mainHandler.removeCallbacks(statsTicker)
        mainHandler.post(statsTicker)
        val surface = replaySurface
        if (
            destination == AppDestination.Live &&
            surface != null && surface.isValid &&
            (controller.state() == SessionState.IDLE || controller.state() == SessionState.ERROR)
        ) {
            startPreview()
        }
    }

    override fun onStop() {
        mainHandler.removeCallbacks(statsTicker)
        mainHandler.removeCallbacks(recordingTicker)
        controller.stop()
        super.onStop()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (
            ::controller.isInitialized &&
            destination == AppDestination.Live &&
            sessionState != SessionState.IDLE &&
            sessionState != SessionState.ERROR
        ) {
            controller.stop()
            mainHandler.postDelayed({ startPreview() }, 500)
        }
    }

    override fun onDestroy() {
        mainHandler.removeCallbacks(statsTicker)
        controller.stop()
        libraryExecutor.shutdownNow()
        super.onDestroy()
    }

    @Composable
    private fun LiveReplayContent() {
        ReplayCoachScreen(
            state = ReplayScreenState(
                sessionState = sessionState,
                selectedDurationMs = selectedDelayMs,
                recordingRemainingMs = recordingRemainingMs,
                savingClip = savingClip,
                hasSavedClip = latestClipUri != null,
                surfaceReady = surfaceReady,
                stats = pipelineStats,
                measuredFps = measuredFps,
            ),
            dialog = dialogState,
            onStartStop = ::handleStartStop,
            onDurationSelected = ::selectDuration,
            onSave = ::saveReplayClip,
            onDiscard = ::discardReplay,
            onShare = ::shareLatestClip,
            onDismissDialog = { dialogState = null },
            onConfirmPrivacy = ::confirmPrivacyNotice,
            cameraOptions = cameraOptions,
            selectedCameraId = selectedCameraId,
            audioEnabled = audioEnabled,
            onCameraSelected = ::selectCamera,
            onAudioClick = ::toggleAudio,
            videoContent = {
                ReplayCameraSurface(
                    keepScreenOn = sessionState == SessionState.RECORDING
                        || sessionState == SessionState.REPLAYING
                        || sessionState == SessionState.REVIEW_READY,
                    onSurfaceReady = ::onReplaySurfaceReady,
                    onSurfaceDestroyed = ::onReplaySurfaceDestroyed,
                    modifier = Modifier.fillMaxSize(),
                )
            },
        )
    }

    private fun navigateTo(target: AppDestination) {
        if (destination == AppDestination.Live && target != AppDestination.Live) controller.stop()
        destination = target
        if (target == AppDestination.Home || target == AppDestination.Library) refreshClips()
    }

    /**
     * Flusso utente: preview live → registrazione temporizzata → replay → salva o scarta.
     */
    private fun handleStartStop() {
        val state = controller.state()
        when (state) {
            SessionState.IDLE, SessionState.ERROR -> startPreview()
            SessionState.PREVIEW -> startRecording()
            SessionState.RECORDING -> if (!finishRecording()) {
                Toast.makeText(this, R.string.replay_preparing, Toast.LENGTH_SHORT).show()
            }
            else -> Unit
        }
    }

    private fun startRecording() {
        if (!controller.startRecording()) {
            Toast.makeText(this, R.string.camera_not_ready, Toast.LENGTH_SHORT).show()
            return
        }
        recordingDeadlineMs = SystemClock.elapsedRealtime() + selectedDelayMs
        recordingRemainingMs = selectedDelayMs
        mainHandler.removeCallbacks(recordingTicker)
        mainHandler.post(recordingTicker)
    }

    private fun finishRecording(): Boolean {
        if (!controller.finishRecordingAndReplay()) {
            return false
        }
        mainHandler.removeCallbacks(recordingTicker)
        recordingRemainingMs = 0L
        return true
    }

    /** Imposta la durata della prossima registrazione. */
    private fun selectDuration(durationMs: Long) {
        selectedDelayMs = durationMs
        preferences.edit { putLong(KEY_DELAY_MS, durationMs) }
    }

    /** Avvia la pipeline a latenza zero per mostrare il feed in tempo reale. */
    private fun startPreview() {
        val surface = replaySurface
        if (surface == null || !surface.isValid) {
            Toast.makeText(this, R.string.surface_not_ready, Toast.LENGTH_SHORT).show()
            return
        }
        if (checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            if (controller.state() == SessionState.IDLE || controller.state() == SessionState.ERROR) {
                controller.start(surface, SessionConfig.production(0, selectedCameraId, audioEnabled))
            }
        } else cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
    }

    override fun onStateChanged(state: SessionState) {
        mainHandler.post {
            sessionState = state
            if (state != SessionState.RECORDING) {
                mainHandler.removeCallbacks(recordingTicker)
                recordingRemainingMs = 0L
            }
        }
    }

    override fun onError(message: String) {
        mainHandler.post {
            sessionState = SessionState.ERROR
            mainHandler.removeCallbacks(recordingTicker)
            recordingRemainingMs = 0L
            dialogState = ReplayDialogState.Error(
                title = getString(R.string.replay_unavailable),
                message = message,
            )
        }
    }

    private fun saveReplayClip() {
        savingClip = true
        controller.saveLastClip(object : ClipExporter.Callback {
            override fun onSaved(contentUri: String) {
                preferences.edit { putString(KEY_LATEST_CLIP_URI, contentUri) }
                mainHandler.post {
                    if (isDestroyed) return@post
                    savingClip = false
                    latestClipUri = contentUri.toUri()
                    showNotification(getString(R.string.clip_saved_snackbar), getString(R.string.open))
                    refreshClips()
                }
            }

            override fun onFailure(message: String) {
                mainHandler.post {
                    if (isDestroyed) return@post
                    savingClip = false
                    dialogState = ReplayDialogState.Error(
                        title = getString(R.string.clip_not_saved),
                        message = message,
                    )
                }
            }
        })
    }

    private fun discardReplay() {
        controller.discardReplay()
    }

    private fun shareLatestClip() {
        val uri = latestClipUri
        if (uri == null) {
            Toast.makeText(this, R.string.save_first, Toast.LENGTH_SHORT).show()
            return
        }
        shareUri(uri)
    }

    private fun shareClip(clip: ReplayClip) = shareUri(clip.uri)

    private fun shareUri(uri: Uri) {
        val share = Intent(Intent.ACTION_SEND)
            .setType("video/mp4")
            .putExtra(Intent.EXTRA_STREAM, uri)
        share.clipData = ClipData.newRawUri(getString(R.string.clip_label), uri)
        share.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        try {
            startActivity(Intent.createChooser(share, getString(R.string.share_chooser)))
            dialogState = null
        } catch (_: ActivityNotFoundException) {
            handleUnavailableClip(uri)
        } catch (_: SecurityException) {
            handleUnavailableClip(uri)
        }
    }

    private fun refreshClips() {
        if (clipsLoading) {
            refreshPending = true
            return
        }
        clipsLoading = true
        libraryExecutor.execute {
            val loaded = runCatching(libraryRepository::loadClips).getOrDefault(emptyList())
            mainHandler.post {
                if (isDestroyed) return@post
                clips = loaded
                clipsLoading = false
                if (refreshPending) {
                    refreshPending = false
                    refreshClips()
                }
            }
        }
    }

    private fun handleUnavailableClip(uri: Uri) {
        if (latestClipUri == uri) invalidateLatestClip()
        else showNotification(getString(R.string.clip_unavailable))
    }

    private fun openLatestClip() {
        val uri = latestClipUri ?: return
        val clip = clips.firstOrNull { it.uri == uri } ?: ReplayClip(
            uri, getString(R.string.clip_label), selectedDelayMs, 0,
            System.currentTimeMillis(), 0, 0,
        )
        navigateTo(AppDestination.Player(clip))
    }

    private fun renameClip(clip: ReplayClip, name: String) {
        libraryExecutor.execute {
            val success = runCatching { libraryRepository.rename(clip, name) }.getOrDefault(false)
            mainHandler.post {
                showNotification(getString(if (success) R.string.clip_renamed else R.string.operation_failed))
                if (success) navigateTo(AppDestination.Library)
            }
        }
    }

    private fun deleteClip(clip: ReplayClip) {
        libraryExecutor.execute {
            val success = runCatching { libraryRepository.delete(clip) }.getOrDefault(false)
            mainHandler.post {
                if (success && latestClipUri == clip.uri) invalidateLatestClip(silent = true)
                showNotification(getString(if (success) R.string.clip_deleted else R.string.operation_failed))
                if (success) navigateTo(AppDestination.Library)
            }
        }
    }

    private fun showNotification(message: String, action: String? = null) {
        notification = UiNotification(++notificationId, message, action)
    }

    private fun invalidateLatestClip(silent: Boolean = false) {
        latestClipUri = null
        preferences.edit { remove(KEY_LATEST_CLIP_URI) }
        if (!silent) Toast.makeText(this, R.string.clip_unavailable, Toast.LENGTH_LONG).show()
    }

    private fun restorePreferences() {
        selectedDelayMs = preferences.getLong(KEY_DELAY_MS, 20_000L)
            .takeIf { it in setOf(10_000L, 20_000L, 30_000L, 60_000L) } ?: 20_000L
        latestClipUri = preferences.getString(KEY_LATEST_CLIP_URI, null)?.toUri()
        selectedCameraId = preferences.getString(KEY_CAMERA_ID, null)
        audioEnabled = preferences.getBoolean(KEY_AUDIO_ENABLED, false)
    }

    private fun selectCamera(cameraId: String?) {
        if (selectedCameraId == cameraId) return
        selectedCameraId = cameraId
        preferences.edit { putString(KEY_CAMERA_ID, cameraId) }
        if (destination == AppDestination.Live) {
            controller.stop()
            startPreview()
        }
    }

    private fun updateAudioEnabled(enabled: Boolean) {
        audioEnabled = enabled
        preferences.edit { putBoolean(KEY_AUDIO_ENABLED, enabled) }
    }

    private fun toggleAudio() {
        if (audioEnabled) {
            updateAudioEnabled(false)
        } else if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            updateAudioEnabled(true)
        } else {
            audioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    private fun refreshCameraOptions() {
        val manager = getSystemService(CameraManager::class.java)
        cameraOptions = runCatching {
            manager.cameraIdList.map { id ->
                val characteristics = manager.getCameraCharacteristics(id)
                val label = when (characteristics.get(CameraCharacteristics.LENS_FACING)) {
                    CameraCharacteristics.LENS_FACING_BACK -> "Posteriore"
                    CameraCharacteristics.LENS_FACING_FRONT -> "Anteriore"
                    CameraCharacteristics.LENS_FACING_EXTERNAL -> "Esterna / USB"
                    else -> "Fotocamera $id"
                }
                CameraOption(id, "$label · $id")
            }
        }.getOrDefault(emptyList())
        if (selectedCameraId != null && cameraOptions.none { it.id == selectedCameraId }) {
            selectedCameraId = null
            preferences.edit { remove(KEY_CAMERA_ID) }
        }
    }

    private fun confirmPrivacyNotice() {
        preferences.edit { putBoolean(KEY_PRIVACY_NOTICE_SHOWN, true) }
        dialogState = null
    }

    private fun onReplaySurfaceReady(surface: Surface) {
        replaySurface = surface
        surfaceReady = surface.isValid
        // Avvia automaticamente la preview quando la surface è pronta
        if (surfaceReady && (controller.state() == SessionState.IDLE || controller.state() == SessionState.ERROR)) {
            startPreview()
        }
    }

    private fun onReplaySurfaceDestroyed() {
        controller.stop()
        mainHandler.removeCallbacks(recordingTicker)
        recordingRemainingMs = 0L
        replaySurface = null
        surfaceReady = false
    }
}

