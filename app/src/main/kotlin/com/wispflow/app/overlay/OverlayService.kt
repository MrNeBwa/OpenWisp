package com.wispflow.app.overlay

import android.Manifest
import android.animation.ValueAnimator
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.graphics.PixelFormat
import android.os.Build
import android.os.IBinder
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.widget.Toast
import androidx.annotation.StringRes
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.wispflow.app.MainActivity
import com.wispflow.app.R
import com.wispflow.app.WispApplication
import com.wispflow.app.ai.DictationMode
import com.wispflow.app.ai.PipelineState
import com.wispflow.app.data.LocaleHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.hypot

class OverlayService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var windowManager: WindowManager
    private var pillView: OverlayPillView? = null
    private var layoutParams: WindowManager.LayoutParams? = null

    // Bottom-center drag-to-dismiss target
    private var trashView: DismissTrashTargetView? = null
    private var trashAttached = false

    private val isShrunkFlow = MutableStateFlow(false)
    private val configRevisionFlow = MutableStateFlow(0)
    private var shrinkTimerJob: Job? = null
    private var autoDismissToastJob: Job? = null
    private var snapAnimator: ValueAnimator? = null

    private val app: WispApplication
        get() = application as WispApplication

    private fun localizedResContext(): Context {
        return LocaleHelper.localizedContext(this, app.settingsRepository.current.appLocale)
    }

    private fun str(@StringRes id: Int): String = localizedResContext().getString(id)

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (_isRunning.value) {
            startForegroundSafely()
            configRevisionFlow.update { it + 1 }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }

        if (!hasRequiredPermissions(this)) {
            Toast.makeText(
                this,
                str(R.string.err_missing_permissions),
                Toast.LENGTH_LONG
            ).show()
            stopSelf()
            return START_NOT_STICKY
        }

        startForegroundSafely()
        ensureOverlayAttached()
        _isRunning.value = true

        if (intent?.action == ACTION_TOGGLE_RECORD) {
            val st = app.pipeline.state.value
            if (st is PipelineState.Recording) {
                app.pipeline.stopRecordingAndProcess()
            } else {
                app.pipeline.startRecording(pushToTalk = false)
            }
        }

        return START_STICKY
    }

    override fun onDestroy() {
        _isRunning.value = false
        snapAnimator?.cancel()
        shrinkTimerJob?.cancel()
        autoDismissToastJob?.cancel()
        app.pipeline.cancel()
        hideTrashTarget()
        detachOverlay()
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun startForegroundSafely() {
        val resCtx = localizedResContext()
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = NotificationChannel(
            CHANNEL_ID,
            resCtx.getString(R.string.notif_channel_name),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = resCtx.getString(R.string.notif_channel_desc)
            setShowBadge(false)
        }
        nm.createNotificationChannel(channel)

        val openIntent = PendingIntent.getActivity(
            this,
            1,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val dictateIntent = PendingIntent.getService(
            this,
            3,
            Intent(this, OverlayService::class.java).apply { action = ACTION_TOGGLE_RECORD },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val stopIntent = PendingIntent.getService(
            this,
            2,
            Intent(this, OverlayService::class.java).apply { action = ACTION_STOP },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val notification: Notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_wisp_tile)
            .setContentTitle(resCtx.getString(R.string.notif_overlay_title))
            .setContentText(resCtx.getString(R.string.notif_overlay_text))
            .setContentIntent(openIntent)
            .setOngoing(true)
            .addAction(0, resCtx.getString(R.string.notif_action_dictate), dictateIntent)
            .addAction(0, resCtx.getString(R.string.notif_action_stop), stopIntent)
            .build()

        val fgType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
        } else {
            0
        }
        ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, fgType)
    }

    private fun ensureOverlayAttached() {
        if (pillView != null) return

        val saved = app.settingsRepository.current
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = saved.overlayX.coerceAtLeast(0)
            y = saved.overlayY.coerceAtLeast(96)
        }
        layoutParams = params

        val view = OverlayPillView(
            context = this,
            callbacks = object : OverlayCallbacks {
                override fun onStartRecording(pushToTalk: Boolean) {
                    hapticTap(strong = pushToTalk)
                    wakeFromShrink()
                    autoDismissToastJob?.cancel()
                    app.pipeline.startRecording(pushToTalk = pushToTalk)
                }

                override fun onStopRecording() {
                    hapticTap(strong = false)
                    app.pipeline.stopRecordingAndProcess()
                }

                override fun onCancel() {
                    hapticTap(strong = false)
                    app.pipeline.cancel()
                    scheduleIdleShrink()
                }

                override fun onDismissResult() {
                    autoDismissToastJob?.cancel()
                    app.pipeline.dismissResult()
                    scheduleIdleShrink()
                }

                override fun onCopyText(text: String) {
                    hapticTap(strong = false)
                    app.pipeline.copyToClipboard(text)
                    Toast.makeText(this@OverlayService, str(R.string.overlay_copied_short), Toast.LENGTH_SHORT).show()
                }

                override fun onInsertText(text: String) {
                    hapticTap(strong = false)
                    val ok = app.pipeline.insertNow(text)
                    if (ok) {
                        Toast.makeText(this@OverlayService, str(R.string.overlay_inserted_toast), Toast.LENGTH_SHORT).show()
                        app.pipeline.dismissResult()
                    } else {
                        Toast.makeText(
                            this@OverlayService,
                            str(R.string.overlay_accessibility_hint),
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                }

                override fun onAddSampleToStyle(text: String) {
                    hapticTap(strong = false)
                    app.settingsRepository.addPersonalSample(text)
                    Toast.makeText(this@OverlayService, str(R.string.toast_saved_to_style), Toast.LENGTH_SHORT).show()
                }

                override fun onOpenApp() {
                    startActivity(
                        Intent(this@OverlayService, MainActivity::class.java).apply {
                            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
                        }
                    )
                }

                override fun onOpenModels() {
                    app.pipeline.dismissResult()
                    startActivity(
                        Intent(this@OverlayService, MainActivity::class.java).apply {
                            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
                            putExtra(MainActivity.EXTRA_OPEN_TAB, MainActivity.TAB_MODELS)
                        }
                    )
                }

                override fun onSwitchToLiveMode() {
                    hapticTap(strong = false)
                    app.settingsRepository.update { it.copy(dictationMode = DictationMode.LIVE_SYSTEM) }
                    app.pipeline.dismissResult()
                    app.pipeline.startRecording(pushToTalk = false)
                }

                override fun onToggleQuickLanguage() {
                    hapticTap(strong = false)
                    val updated = app.settingsRepository.update { s ->
                        val nextLang = if (s.language.equals("de", ignoreCase = true)) "en" else "de"
                        s.copy(language = nextLang)
                    }
                    app.pipeline.updateLiveRecordingLanguage(updated.language)
                }

                override fun onDragStart() {
                    snapAnimator?.cancel()
                    wakeFromShrink()
                    showTrashTarget()
                }

                override fun onDragDelta(dx: Int, dy: Int, rawX: Float, rawY: Float) {
                    val lp = layoutParams ?: return
                    val v = pillView ?: return
                    val dm = resources.displayMetrics
                    val maxX = (dm.widthPixels - v.width).coerceAtLeast(0)
                    val maxY = (dm.heightPixels - v.height).coerceAtLeast(100)
                    lp.x = (lp.x + dx).coerceIn(0, maxX)
                    lp.y = (lp.y + dy).coerceIn(48, maxY)
                    updateLayoutSafely(v, lp)
                    if (trashAttached) {
                        trashView?.setDropHovered(isInTrashZone(rawX, rawY))
                    }
                }

                override fun onDragEnd(rawX: Float, rawY: Float) {
                    val dismissed = trashAttached && rawX >= 0f && isInTrashZone(rawX, rawY)
                    hideTrashTarget()
                    if (dismissed) {
                        hapticTap(strong = true)
                        stopSelf()
                        return
                    }
                    if (app.pipeline.state.value is PipelineState.Idle) {
                        snapToNearestEdge()
                        scheduleIdleShrink()
                    } else {
                        persistCurrentPosition()
                    }
                }

                override fun onUserInteraction() {
                    wakeFromShrink()
                    autoDismissToastJob?.cancel()
                }
            }
        )

        pillView = view
        view.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            clampOverlayIntoScreen()
        }
        windowManager.addView(view, params)
        scheduleIdleShrink()

        // Reactively render state, theme, locale, shrink state, config changes, and text-field visibility
        serviceScope.launch {
            var lastWasIdle = true
            var lastNotifLocale = saved.appLocale
            combine(
                app.pipeline.state,
                app.settingsRepository.settings,
                isShrunkFlow,
                WispAccessibilityService.isEditableFocused,
                configRevisionFlow
            ) { st, settings, shrunk, editableFocused, configRev ->
                RenderTuple(st, settings, shrunk, editableFocused, configRev)
            }.collect { (st, settings, shrunk, editableFocused, configRev) ->
                if (settings.appLocale != lastNotifLocale) {
                    lastNotifLocale = settings.appLocale
                    startForegroundSafely()
                }
                val shouldShow = when {
                    st !is PipelineState.Idle -> true
                    !settings.showOnlyInTextFields -> true
                    !WispAccessibilityService.isConnected.value -> true
                    else -> editableFocused
                }
                pillView?.visibility = if (shouldShow) View.VISIBLE else View.GONE

                val config = OverlayRenderConfig(
                    appTheme = settings.appTheme,
                    scale = settings.bubbleScale,
                    opacity = settings.bubbleOpacity,
                    isShrunk = shrunk && settings.autoShrinkBubble && st is PipelineState.Idle,
                    dictationLanguage = settings.language,
                    appLocale = settings.appLocale,
                    configRevision = configRev
                )
                pillView?.render(st, config)

                val isIdleNow = st is PipelineState.Idle
                if (lastWasIdle && !isIdleNow) {
                    positionExpandedOverlay()
                } else if (!lastWasIdle && isIdleNow) {
                    restoreIdleBubblePosition(settings.overlayX, settings.overlayY)
                } else {
                    clampOverlayIntoScreen()
                }
                lastWasIdle = isIdleNow

                if (st is PipelineState.Result && st.autoInserted) {
                    scheduleAutoDismissToast()
                } else if (st is PipelineState.Idle) {
                    autoDismissToastJob?.cancel()
                    scheduleIdleShrink()
                } else {
                    shrinkTimerJob?.cancel()
                    isShrunkFlow.value = false
                }
            }
        }

        // Smooth 30fps real 9-band spectrum / RMS waveform animation loop
        serviceScope.launch {
            while (isActive) {
                when (val st = app.pipeline.state.value) {
                    is PipelineState.Recording -> {
                        if (st.isLiveSystem) {
                            pillView?.updateAmplitude(app.pipeline.amplitude.value)
                        } else {
                            pillView?.updateSpectrumBands(app.pipeline.spectrumBands.value)
                        }
                        pillView?.updateElapsed(app.pipeline.elapsedMs.value)
                        delay(33L)
                    }

                    is PipelineState.Transcribing,
                    is PipelineState.Polishing -> {
                        pillView?.tickProcessingAnimation()
                        delay(45L)
                    }

                    else -> delay(200L)
                }
            }
        }
    }

    private fun wakeFromShrink() {
        shrinkTimerJob?.cancel()
        if (isShrunkFlow.value) {
            isShrunkFlow.value = false
        }
    }

    private fun scheduleIdleShrink() {
        shrinkTimerJob?.cancel()
        if (!app.settingsRepository.current.autoShrinkBubble) {
            isShrunkFlow.value = false
            return
        }
        shrinkTimerJob = serviceScope.launch {
            delay(6000L)
            if (app.pipeline.state.value is PipelineState.Idle) {
                isShrunkFlow.value = true
            }
        }
    }

    private fun scheduleAutoDismissToast() {
        autoDismissToastJob?.cancel()
        autoDismissToastJob = serviceScope.launch {
            delay(5000L)
            val st = app.pipeline.state.value
            if (st is PipelineState.Result && st.autoInserted) {
                app.pipeline.dismissResult()
            }
        }
    }

    private fun showTrashTarget() {
        if (trashAttached) return
        val density = resources.displayMetrics.density
        val sizePx = (64 * density).toInt()
        val view = DismissTrashTargetView(this).apply {
            alpha = 0f
            animate().alpha(1f).setDuration(150).start()
        }
        val params = WindowManager.LayoutParams(
            sizePx,
            sizePx,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            y = (56 * density).toInt()
        }
        trashView = view
        try {
            windowManager.addView(view, params)
            trashAttached = true
        } catch (_: Exception) {
        }
    }

    private fun hideTrashTarget() {
        if (!trashAttached) return
        trashView?.let {
            try {
                windowManager.removeView(it)
            } catch (_: Exception) {
            }
        }
        trashView = null
        trashAttached = false
    }

    private fun isInTrashZone(rawX: Float, rawY: Float): Boolean {
        val dm = resources.displayMetrics
        val targetX = dm.widthPixels / 2f
        val targetY = dm.heightPixels - 88f * dm.density
        val radius = 78f * dm.density
        return hypot(rawX - targetX, rawY - targetY) <= radius
    }

    private fun snapToNearestEdge() {
        val v = pillView ?: return
        val lp = layoutParams ?: return
        val dm = resources.displayMetrics
        val margin = (10 * dm.density).toInt()
        val center = lp.x + v.width / 2
        val targetX = if (center < dm.widthPixels / 2) {
            margin
        } else {
            (dm.widthPixels - v.width - margin).coerceAtLeast(margin)
        }

        snapAnimator?.cancel()
        val startX = lp.x
        snapAnimator = ValueAnimator.ofInt(startX, targetX).apply {
            duration = 210L
            interpolator = DecelerateInterpolator()
            addUpdateListener { anim ->
                lp.x = anim.animatedValue as Int
                updateLayoutSafely(v, lp)
            }
            start()
        }
        app.settingsRepository.update { it.copy(overlayX = targetX, overlayY = lp.y) }
    }

    private fun persistCurrentPosition() {
        val lp = layoutParams ?: return
        app.settingsRepository.update { it.copy(overlayX = lp.x, overlayY = lp.y) }
    }

    private fun positionExpandedOverlay() {
        val v = pillView ?: return
        val lp = layoutParams ?: return
        val dm = resources.displayMetrics
        val wSpec = View.MeasureSpec.makeMeasureSpec(dm.widthPixels, View.MeasureSpec.AT_MOST)
        val hSpec = View.MeasureSpec.makeMeasureSpec(dm.heightPixels, View.MeasureSpec.AT_MOST)
        v.measure(wSpec, hSpec)
        val measuredW = v.measuredWidth
        val measuredH = v.measuredHeight
        val margin = (14 * dm.density).toInt()
        val centeredX = ((dm.widthPixels - measuredW) / 2).coerceAtLeast(margin)
        val maxY = (dm.heightPixels - measuredH - (36 * dm.density).toInt()).coerceAtLeast(96)
        lp.x = centeredX
        lp.y = lp.y.coerceIn(84, maxY)
        updateLayoutSafely(v, lp)
    }

    private fun restoreIdleBubblePosition(savedX: Int, savedY: Int) {
        val v = pillView ?: return
        val lp = layoutParams ?: return
        val dm = resources.displayMetrics
        val wSpec = View.MeasureSpec.makeMeasureSpec(dm.widthPixels, View.MeasureSpec.AT_MOST)
        val hSpec = View.MeasureSpec.makeMeasureSpec(dm.heightPixels, View.MeasureSpec.AT_MOST)
        v.measure(wSpec, hSpec)
        val margin = (10 * dm.density).toInt()
        val maxX = (dm.widthPixels - v.measuredWidth - margin).coerceAtLeast(margin)
        val maxY = (dm.heightPixels - v.measuredHeight - (24 * dm.density).toInt()).coerceAtLeast(96)
        lp.x = savedX.coerceIn(margin, maxX)
        lp.y = savedY.coerceIn(72, maxY)
        updateLayoutSafely(v, lp)
    }

    private fun clampOverlayIntoScreen() {
        val v = pillView ?: return
        val lp = layoutParams ?: return
        val dm = resources.displayMetrics
        val wSpec = View.MeasureSpec.makeMeasureSpec(dm.widthPixels, View.MeasureSpec.AT_MOST)
        val hSpec = View.MeasureSpec.makeMeasureSpec(dm.heightPixels, View.MeasureSpec.AT_MOST)
        v.measure(wSpec, hSpec)
        val actualW = maxOf(v.width, v.measuredWidth)
        val actualH = maxOf(v.height, v.measuredHeight)
        val margin = (10 * dm.density).toInt()
        val maxX = (dm.widthPixels - actualW - margin).coerceAtLeast(margin)
        val maxY = (dm.heightPixels - actualH - (24 * dm.density).toInt()).coerceAtLeast(96)
        val nx = lp.x.coerceIn(margin, maxX)
        val ny = lp.y.coerceIn(72, maxY)
        if (nx != lp.x || ny != lp.y) {
            lp.x = nx
            lp.y = ny
            updateLayoutSafely(v, lp)
        }
    }

    private fun updateLayoutSafely(view: View, params: WindowManager.LayoutParams) {
        try {
            windowManager.updateViewLayout(view, params)
        } catch (_: Exception) {
        }
    }

    private fun detachOverlay() {
        pillView?.let {
            try {
                windowManager.removeView(it)
            } catch (_: Exception) {
            }
        }
        pillView = null
        layoutParams = null
    }

    private fun hapticTap(strong: Boolean) {
        try {
            val duration = if (strong) 26L else 14L
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vm = getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager
                vm.defaultVibrator.vibrate(VibrationEffect.createOneShot(duration, VibrationEffect.DEFAULT_AMPLITUDE))
            } else {
                @Suppress("DEPRECATION")
                val vib = getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
                vib.vibrate(VibrationEffect.createOneShot(duration, VibrationEffect.DEFAULT_AMPLITUDE))
            }
        } catch (_: Exception) {
        }
    }

    private data class RenderTuple<A, B, C, D, E>(val a: A, val b: B, val c: C, val d: D, val e: E)

    companion object {
        private const val CHANNEL_ID = "wispflow_overlay"
        private const val NOTIFICATION_ID = 7701
        const val ACTION_START = "com.wispflow.app.action.START_OVERLAY"
        const val ACTION_STOP = "com.wispflow.app.action.STOP_OVERLAY"
        const val ACTION_TOGGLE_RECORD = "com.wispflow.app.action.TOGGLE_RECORD"

        private val _isRunning = MutableStateFlow(false)
        val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()

        fun hasRequiredPermissions(context: Context): Boolean {
            val micOk = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.RECORD_AUDIO
            ) == PackageManager.PERMISSION_GRANTED
            val overlayOk = Settings.canDrawOverlays(context)
            return micOk && overlayOk
        }

        fun start(context: Context) {
            val intent = Intent(context, OverlayService::class.java).apply { action = ACTION_START }
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            val intent = Intent(context, OverlayService::class.java).apply { action = ACTION_STOP }
            context.startService(intent)
        }
    }
}
