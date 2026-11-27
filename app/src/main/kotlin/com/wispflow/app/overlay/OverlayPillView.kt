package com.wispflow.app.overlay

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.annotation.StringRes
import androidx.compose.ui.graphics.toArgb
import com.wispflow.app.R
import com.wispflow.app.ai.PipelineState
import com.wispflow.app.data.AppThemeId
import com.wispflow.app.data.LocaleHelper
import com.wispflow.app.ui.components.localizePipelineError
import com.wispflow.app.ui.components.localizedPipelineStatusRes
import com.wispflow.app.ui.theme.OpenWispPalettes
import java.util.Locale
import kotlin.math.abs

interface OverlayCallbacks {
    fun onStartRecording(pushToTalk: Boolean)
    fun onStopRecording()
    fun onCancel()
    fun onDismissResult()
    fun onCopyText(text: String)
    fun onInsertText(text: String)
    fun onAddSampleToStyle(text: String)
    fun onOpenApp()
    fun onOpenModels()
    fun onSwitchToLiveMode()
    fun onToggleQuickLanguage()
    fun onDragStart()
    fun onDragDelta(dx: Int, dy: Int, rawX: Float, rawY: Float)
    fun onDragEnd(rawX: Float, rawY: Float)
    fun onUserInteraction()
}

data class OverlayRenderConfig(
    val appTheme: AppThemeId,
    val scale: Float,
    val opacity: Float,
    val isShrunk: Boolean,
    val dictationLanguage: String = "en",
    val appLocale: String = "system",
    val configRevision: Int = 0
)

@SuppressLint("ViewConstructor")
class OverlayPillView(
    context: Context,
    private val callbacks: OverlayCallbacks
) : LinearLayout(context) {

    private val density = resources.displayMetrics.density
    private val mainHandler = Handler(Looper.getMainLooper())
    private fun dp(v: Int): Int = (v * density).toInt()
    private fun scaledDp(v: Int, scale: Float): Int = (v * density * scale).toInt()

    private val bubbleGlyph = FlowBubbleGlyphView(context)
    private val waveformPill = FlowWaveformPillView(context)
    private var timerView: TextView? = null
    private var partialCaptionView: TextView? = null
    private var statusTextView: TextView? = null
    private var streamingTextView: TextView? = null

    private var lastState: PipelineState = PipelineState.Idle
    private var lastConfig: OverlayRenderConfig = OverlayRenderConfig(
        appTheme = AppThemeId.OBSIDIAN,
        scale = 0.85f,
        opacity = 0.90f,
        isShrunk = false
    )
    private var showRawOriginal = false
    private var expandedInsertedCard = false

    // Gesture state for Tap / Hold (Push-to-Talk) / Drag
    private var downRawX = 0f
    private var downRawY = 0f
    private var lastRawX = 0f
    private var lastRawY = 0f
    private var isDragging = false
    private var isHoldingPtt = false
    private val touchSlopPx = dp(8)
    private val pttHoldRunnable = Runnable {
        if (!isDragging && lastState is PipelineState.Idle) {
            isHoldingPtt = true
            callbacks.onStartRecording(pushToTalk = true)
        }
    }

    init {
        orientation = VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        setPadding(dp(2), dp(2), dp(2), dp(2))
        render(PipelineState.Idle, lastConfig)
    }

    override fun onDetachedFromWindow() {
        mainHandler.removeCallbacks(pttHoldRunnable)
        super.onDetachedFromWindow()
    }

    fun updateSpectrumBands(bands: FloatArray) {
        if (lastState is PipelineState.Recording) {
            waveformPill.updateSpectrumBands(bands)
        }
    }

    fun updateAmplitude(amp: Float) {
        if (lastState is PipelineState.Recording) {
            waveformPill.updateAmplitude(amp)
        }
    }

    fun updateElapsed(ms: Long) {
        val sec = (ms / 1000L).toInt()
        if (sec >= 1) {
            timerView?.visibility = VISIBLE
            timerView?.text = String.format(Locale.US, "%d:%02d", sec / 60, sec % 60)
        }
    }

    fun tickProcessingAnimation() {
        if (lastState is PipelineState.Transcribing || lastState is PipelineState.Polishing) {
            waveformPill.tickProcessing()
        }
    }

    fun render(state: PipelineState, config: OverlayRenderConfig) {
        val prevState = lastState
        val prevConfig = lastConfig
        lastState = state
        lastConfig = config

        val resCtx = LocaleHelper.localizedContext(context, config.appLocale)

        // Fast-path during live system speech partial streaming (no view re-inflation)
        if (state is PipelineState.Recording &&
            prevState is PipelineState.Recording &&
            state.pushToTalk == prevState.pushToTalk &&
            state.isLiveSystem == prevState.isLiveSystem &&
            prevConfig == config &&
            partialCaptionView != null
        ) {
            if (state.partialText.isBlank()) {
                partialCaptionView?.visibility = GONE
            } else {
                partialCaptionView?.visibility = VISIBLE
                partialCaptionView?.text = state.partialText
            }
            return
        }

        // Fast-path during Transcribing status updates
        if (state is PipelineState.Transcribing &&
            prevState is PipelineState.Transcribing &&
            prevConfig == config &&
            statusTextView != null
        ) {
            statusTextView?.text = localizeStatus(resCtx, state.status)
            return
        }

        // Fast-path during live LLM streaming
        if (state is PipelineState.Polishing &&
            prevState is PipelineState.Polishing &&
            prevConfig == config &&
            streamingTextView != null
        ) {
            statusTextView?.text = localizeStatus(resCtx, state.status)
            if (state.streamingText.isBlank()) {
                streamingTextView?.visibility = GONE
            } else {
                streamingTextView?.visibility = VISIBLE
                streamingTextView?.text = state.streamingText
            }
            return
        }

        if (prevState::class != state::class) {
            showRawOriginal = false
            expandedInsertedCard = false
        }

        // Skip full rebuild if idle config is identical
        if (state is PipelineState.Idle &&
            prevState is PipelineState.Idle &&
            prevConfig == config &&
            childCount > 0
        ) {
            return
        }

        val palette = FlowPalette.fromTheme(config.appTheme, context)
        val wispPalette = OpenWispPalettes.resolve(config.appTheme, context)
        alpha = if (state is PipelineState.Idle) {
            if (config.isShrunk) (config.opacity * 0.72f).coerceIn(0.35f, 0.9f) else config.opacity
        } else {
            1f
        }

        removeAllViews()
        timerView = null
        partialCaptionView = null
        statusTextView = null
        streamingTextView = null

        when (state) {
            is PipelineState.Idle -> buildIdleBubble(palette, config)
            is PipelineState.Recording -> buildRecordingBar(state, palette, config, resCtx)
            is PipelineState.Transcribing -> buildProcessingBar(
                status = localizeStatus(resCtx, state.status),
                streaming = null,
                palette = palette
            )
            is PipelineState.Polishing -> buildProcessingBar(
                status = localizeStatus(resCtx, state.status),
                streaming = state.streamingText,
                palette = palette
            )
            is PipelineState.Result -> {
                if (state.autoInserted && !expandedInsertedCard) {
                    buildCompactInsertedPill(state, palette, resCtx)
                } else {
                    buildResultCard(state, palette, config, resCtx)
                }
            }

            is PipelineState.SetupRequired -> buildSetupRequiredPill(palette, resCtx)
            is PipelineState.Error -> buildErrorPill(
                message = localizePipelineError(resCtx, state.message),
                dangerColor = wispPalette.danger.toArgb(),
                palette = palette,
                resCtx = resCtx
            )
        }
    }

    private fun localizeStatus(resCtx: Context, rawStatus: String): String {
        @StringRes val resId = localizedPipelineStatusRes(rawStatus)
        return if (resId != null) resCtx.getString(resId) else rawStatus
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun buildIdleBubble(palette: FlowPalette, config: OverlayRenderConfig) {
        (bubbleGlyph.parent as? LinearLayout)?.removeView(bubbleGlyph)
        bubbleGlyph.configure(palette, config.isShrunk)
        bubbleGlyph.elevation = dp(4).toFloat()

        val w = if (config.isShrunk) scaledDp(24, config.scale) else scaledDp(54, config.scale)
        val h = if (config.isShrunk) scaledDp(24, config.scale) else scaledDp(44, config.scale)
        bubbleGlyph.layoutParams = LayoutParams(w, h)

        bubbleGlyph.setOnTouchListener { _, event ->
            handleIdleBubbleTouch(event)
        }
        addView(bubbleGlyph)
    }

    /**
     * Dynamic-Island-inspired recording layout:
     *   [0:04]  [EN | DE]
     *   [ X ]   [  9-band live waveform  ]   [ ✓ ]
     *   Optional live streaming caption bubble (LIVE_SYSTEM mode)
     */
    private fun buildRecordingBar(
        state: PipelineState.Recording,
        palette: FlowPalette,
        config: OverlayRenderConfig,
        resCtx: Context
    ) {
        val wrapper = LinearLayout(context).apply {
            orientation = VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT)
        }

        // Top compact row: optional timer + 1-tap EN | DE quick toggle chip
        val topMetaRow = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(6)
            }
        }

        val tv = TextView(context).apply {
            text = "0:00"
            visibility = GONE
            background = roundedDrawable(palette.cardFill, palette.cardStroke, dp(10), dp(1))
            setTextColor(palette.cardTextPrimary)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            typeface = Typeface.MONOSPACE
            setPadding(dp(8), dp(3), dp(8), dp(3))
            layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
                marginEnd = dp(6)
            }
        }
        timerView = tv
        topMetaRow.addView(tv)

        if (!state.pushToTalk) {
            topMetaRow.addView(buildQuickLanguageChip(config.dictationLanguage, palette, resCtx))
        }
        wrapper.addView(topMetaRow)

        // Main 3-piece recording row: [X]  [9-band waveform]  [✓]
        val barRow = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT)
        }

        val btnSize = scaledDp(44, config.scale.coerceAtLeast(0.85f))
        val pillW = scaledDp(120, config.scale.coerceAtLeast(0.85f))

        if (!state.pushToTalk) {
            val cancelBtn = FlowCircleIconButton(context, CircleGlyph.CROSS).apply {
                configure(palette.cancelFill, palette.cancelIcon, palette.cardStroke)
                elevation = dp(4).toFloat()
                layoutParams = LayoutParams(btnSize, btnSize).apply { marginEnd = dp(8) }
                setOnClickListener { callbacks.onCancel() }
            }
            barRow.addView(cancelBtn)
        }

        (waveformPill.parent as? LinearLayout)?.removeView(waveformPill)
        waveformPill.setOnTouchListener(null)
        waveformPill.configure(palette)
        waveformPill.elevation = dp(4).toFloat()
        waveformPill.layoutParams = LayoutParams(pillW, btnSize)
        if (!state.pushToTalk) {
            attachDragOrTap(waveformPill) { callbacks.onStopRecording() }
        }
        barRow.addView(waveformPill)

        if (!state.pushToTalk) {
            val confirmBtn = FlowCircleIconButton(context, CircleGlyph.CHECK).apply {
                configure(palette.confirmFill, palette.confirmIcon, palette.cardStroke)
                elevation = dp(4).toFloat()
                layoutParams = LayoutParams(btnSize, btnSize).apply { marginStart = dp(8) }
                setOnClickListener { callbacks.onStopRecording() }
            }
            barRow.addView(confirmBtn)
        }

        wrapper.addView(barRow)

        // Live streaming partial caption bubble (primarily active in LIVE_SYSTEM mode)
        val partialTv = TextView(context).apply {
            text = state.partialText
            visibility = if (state.partialText.isBlank()) GONE else VISIBLE
            setTextColor(palette.cardTextPrimary)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            maxLines = 3
            ellipsize = TextUtils.TruncateAt.END
            background = roundedDrawable(palette.cardFill, palette.cardStroke, dp(14), dp(1))
            elevation = dp(4).toFloat()
            setPadding(dp(12), dp(7), dp(12), dp(7))
            layoutParams = LayoutParams(dp(248), LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(6)
            }
        }
        partialCaptionView = partialTv
        wrapper.addView(partialTv)

        addView(wrapper)
    }

    private fun buildQuickLanguageChip(currentLang: String, palette: FlowPalette, resCtx: Context): View {
        val isDe = currentLang.equals("de", ignoreCase = true)
        val isEn = currentLang.equals("en", ignoreCase = true)

        val chip = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = roundedDrawable(palette.cardFill, palette.cardStroke, dp(12), dp(1))
            setPadding(dp(3), dp(2), dp(3), dp(2))
            setOnClickListener { callbacks.onToggleQuickLanguage() }
        }

        val enView = TextView(context).apply {
            text = resCtx.getString(R.string.home_lang_short_en)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
            typeface = Typeface.create("sans-serif-medium", if (isEn) Typeface.BOLD else Typeface.NORMAL)
            setTextColor(if (isEn) palette.chipSelectedText else palette.cardTextSecondary)
            background = if (isEn) {
                roundedDrawable(palette.chipSelectedFill, Color.TRANSPARENT, dp(9), 0)
            } else {
                null
            }
            setPadding(dp(7), dp(2), dp(7), dp(2))
        }

        val deView = TextView(context).apply {
            text = resCtx.getString(R.string.home_lang_short_de)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
            typeface = Typeface.create("sans-serif-medium", if (isDe) Typeface.BOLD else Typeface.NORMAL)
            setTextColor(if (isDe) palette.chipSelectedText else palette.cardTextSecondary)
            background = if (isDe) {
                roundedDrawable(palette.chipSelectedFill, Color.TRANSPARENT, dp(9), 0)
            } else {
                null
            }
            setPadding(dp(7), dp(2), dp(7), dp(2))
        }

        chip.addView(enView)
        chip.addView(deView)
        return chip
    }

    private fun buildProcessingBar(
        status: String,
        streaming: String?,
        palette: FlowPalette
    ) {
        val wrapper = LinearLayout(context).apply {
            orientation = VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT)
        }

        val pillRow = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = roundedDrawable(palette.cardFill, palette.cardStroke, dp(24), dp(1))
            elevation = dp(6).toFloat()
            setPadding(dp(8), dp(6), dp(10), dp(6))
            layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT)
        }

        (waveformPill.parent as? LinearLayout)?.removeView(waveformPill)
        waveformPill.setOnTouchListener(null)
        waveformPill.configure(palette)
        waveformPill.layoutParams = LayoutParams(dp(64), dp(30)).apply { marginEnd = dp(10) }
        pillRow.addView(waveformPill)

        val statusTv = TextView(context).apply {
            text = status
            setTextColor(palette.cardTextPrimary)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            maxLines = 1
        }
        statusTextView = statusTv
        pillRow.addView(statusTv)

        val cancelBtn = FlowCircleIconButton(context, CircleGlyph.CROSS).apply {
            configure(palette.chipFill, palette.cardTextPrimary, palette.cardStroke)
            layoutParams = LayoutParams(dp(26), dp(26)).apply { marginStart = dp(10) }
            setOnClickListener { callbacks.onCancel() }
        }
        pillRow.addView(cancelBtn)

        attachDragOnly(pillRow)
        wrapper.addView(pillRow)

        if (streaming != null) {
            val streamTv = TextView(context).apply {
                text = streaming
                visibility = if (streaming.isBlank()) GONE else VISIBLE
                setTextColor(palette.cardTextPrimary)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
                maxLines = 4
                ellipsize = TextUtils.TruncateAt.END
                background = roundedDrawable(palette.cardFill, palette.cardStroke, dp(14), dp(1))
                setPadding(dp(12), dp(8), dp(12), dp(8))
                layoutParams = LayoutParams(dp(264), LayoutParams.WRAP_CONTENT).apply {
                    topMargin = dp(6)
                }
            }
            streamingTextView = streamTv
            wrapper.addView(streamTv)
        }

        addView(wrapper)
    }

    private fun buildCompactInsertedPill(
        result: PipelineState.Result,
        palette: FlowPalette,
        resCtx: Context
    ) {
        val pill = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = roundedDrawable(palette.cardFill, palette.cardStroke, dp(22), dp(1))
            elevation = dp(6).toFloat()
            setPadding(dp(12), dp(7), dp(8), dp(7))
            layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT)
        }

        val secLabel = if (result.totalProcessingMs > 0) {
            " · " + resCtx.getString(R.string.history_duration_sec, result.totalProcessingMs / 1000.0)
        } else {
            ""
        }

        val tv = TextView(context).apply {
            text = "✓ ${resCtx.getString(R.string.status_inserted)}$secLabel"
            setTextColor(palette.cardTextPrimary)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        }
        tv.setOnClickListener {
            expandedInsertedCard = true
            callbacks.onUserInteraction()
            render(result, lastConfig)
        }
        pill.addView(tv)

        val againBtn = FlowCircleIconButton(context, CircleGlyph.WAVE).apply {
            configure(palette.bubbleFill, palette.bubbleIcon, palette.bubbleStroke)
            layoutParams = LayoutParams(dp(28), dp(28)).apply { marginStart = dp(8) }
            setOnClickListener { callbacks.onStartRecording(pushToTalk = false) }
        }
        pill.addView(againBtn)

        val closeBtn = FlowCircleIconButton(context, CircleGlyph.CROSS).apply {
            configure(palette.chipFill, palette.cardTextSecondary)
            layoutParams = LayoutParams(dp(26), dp(26)).apply { marginStart = dp(6) }
            setOnClickListener { callbacks.onDismissResult() }
        }
        pill.addView(closeBtn)

        attachDragOnly(pill)
        addView(pill)
    }

    private fun buildResultCard(
        result: PipelineState.Result,
        palette: FlowPalette,
        config: OverlayRenderConfig,
        resCtx: Context
    ) {
        val card = LinearLayout(context).apply {
            orientation = VERTICAL
            background = roundedDrawable(palette.cardFill, palette.cardStroke, dp(20), dp(1))
            elevation = dp(8).toFloat()
            setPadding(dp(14), dp(12), dp(14), dp(12))
            layoutParams = LayoutParams(dp(304), LayoutParams.WRAP_CONTENT)
        }

        // Draggable header
        val header = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val speedStr = if (result.totalProcessingMs > 0) {
            val dur = resCtx.getString(R.string.history_duration_sec, result.totalProcessingMs / 1000.0)
            "$dur · ${result.backendSummary}"
        } else {
            result.backendSummary
        }
        val statusStr = when {
            result.autoInserted -> resCtx.getString(R.string.status_inserted)
            result.autoCopied -> resCtx.getString(R.string.overlay_clipboard_short)
            else -> resCtx.getString(R.string.status_ready)
        }

        val titleTv = TextView(context).apply {
            text = "$statusStr · $speedStr"
            setTextColor(palette.cardTextSecondary)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            layoutParams = LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f)
        }
        header.addView(titleTv)

        val closeBtn = FlowCircleIconButton(context, CircleGlyph.CROSS).apply {
            configure(palette.chipFill, palette.cardTextSecondary)
            layoutParams = LayoutParams(dp(26), dp(26)).apply { marginStart = dp(6) }
            setOnClickListener { callbacks.onDismissResult() }
        }
        header.addView(closeBtn)
        attachDragOnly(header)
        card.addView(header)

        // Polished text
        val textScroll = ScrollView(context).apply {
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(8)
            }
        }
        val polishedTv = TextView(context).apply {
            text = result.polishedText
            setTextColor(palette.cardTextPrimary)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            setLineSpacing(dp(2).toFloat(), 1.06f)
            maxLines = 7
        }
        textScroll.addView(polishedTv)
        card.addView(textScroll)

        // Raw transcript toggle
        if (result.rawText.trim() != result.polishedText.trim()) {
            val rawToggle = TextView(context).apply {
                text = resCtx.getString(
                    if (showRawOriginal) R.string.history_hide_raw else R.string.history_show_raw
                )
                setTextColor(palette.cardTextSecondary)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
                setPadding(0, dp(8), 0, dp(2))
                setOnClickListener {
                    showRawOriginal = !showRawOriginal
                    render(result, config)
                }
            }
            card.addView(rawToggle)

            if (showRawOriginal) {
                val rawTv = TextView(context).apply {
                    text = result.rawText
                    setTextColor(palette.cardTextSecondary)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                    background = roundedDrawable(palette.chipFill, palette.cardStroke, dp(10), dp(1))
                    setPadding(dp(9), dp(6), dp(9), dp(6))
                    layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                        topMargin = dp(4)
                    }
                }
                card.addView(rawTv)
            }
        }

        // Bottom actions
        val actions = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(10)
            }
        }

        val insertBtn = pillActionButton(
            label = resCtx.getString(R.string.action_insert),
            bgColor = palette.primaryBtnFill,
            textColor = palette.primaryBtnText,
            strokeColor = Color.TRANSPARENT
        ).apply {
            layoutParams = LayoutParams(0, dp(36), 1.05f).apply { marginEnd = dp(6) }
            setOnClickListener { callbacks.onInsertText(result.polishedText) }
        }
        actions.addView(insertBtn)

        val copyBtn = pillActionButton(
            label = resCtx.getString(R.string.action_copy),
            bgColor = palette.chipFill,
            textColor = palette.cardTextPrimary,
            strokeColor = palette.cardStroke
        ).apply {
            layoutParams = LayoutParams(0, dp(36), 1.05f).apply { marginEnd = dp(6) }
            setOnClickListener { callbacks.onCopyText(result.polishedText) }
        }
        actions.addView(copyBtn)

        val learnBtn = pillActionButton(
            label = resCtx.getString(R.string.nav_style),
            bgColor = palette.chipFill,
            textColor = palette.accent,
            strokeColor = palette.cardStroke
        ).apply {
            layoutParams = LayoutParams(0, dp(36), 0.85f).apply { marginEnd = dp(6) }
            setOnClickListener {
                callbacks.onAddSampleToStyle(result.polishedText)
                text = "✓"
            }
        }
        actions.addView(learnBtn)

        val againBtn = FlowCircleIconButton(context, CircleGlyph.WAVE).apply {
            configure(palette.bubbleFill, palette.bubbleIcon, palette.bubbleStroke)
            layoutParams = LayoutParams(dp(36), dp(36))
            setOnClickListener { callbacks.onStartRecording(pushToTalk = false) }
        }
        actions.addView(againBtn)

        card.addView(actions)
        addView(card)
    }

    private fun buildSetupRequiredPill(palette: FlowPalette, resCtx: Context) {
        buildMessageActionPill(
            message = resCtx.getString(R.string.overlay_setup_needed),
            fillColor = palette.cardFill,
            strokeColor = palette.cardStroke,
            messageColor = palette.cardTextPrimary,
            primaryLabel = resCtx.getString(R.string.overlay_btn_download),
            onPrimaryClick = { callbacks.onOpenModels() },
            palette = palette,
            secondaryLabel = resCtx.getString(R.string.overlay_btn_use_live),
            onSecondaryClick = { callbacks.onSwitchToLiveMode() }
        )
    }

    private fun buildErrorPill(
        message: String,
        dangerColor: Int,
        palette: FlowPalette,
        resCtx: Context
    ) {
        buildMessageActionPill(
            message = message,
            fillColor = palette.cardFill,
            strokeColor = dangerColor,
            messageColor = dangerColor,
            primaryLabel = resCtx.getString(R.string.overlay_btn_retry),
            onPrimaryClick = { callbacks.onStartRecording(pushToTalk = false) },
            palette = palette,
            secondaryLabel = resCtx.getString(R.string.overlay_btn_open),
            onSecondaryClick = { callbacks.onOpenApp() }
        )
    }

    private fun buildMessageActionPill(
        message: String,
        fillColor: Int,
        strokeColor: Int,
        messageColor: Int,
        primaryLabel: String,
        onPrimaryClick: () -> Unit,
        palette: FlowPalette,
        secondaryLabel: String? = null,
        onSecondaryClick: (() -> Unit)? = null
    ) {
        val card = LinearLayout(context).apply {
            orientation = VERTICAL
            background = roundedDrawable(fillColor, strokeColor, dp(18), dp(1))
            elevation = dp(6).toFloat()
            setPadding(dp(12), dp(10), dp(12), dp(10))
            layoutParams = LayoutParams(dp(272), LayoutParams.WRAP_CONTENT)
        }

        val msgTv = TextView(context).apply {
            text = message
            setTextColor(messageColor)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
        }
        card.addView(msgTv)

        val row = LinearLayout(context).apply {
            orientation = HORIZONTAL
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(8)
            }
        }

        val primaryBtn = pillActionButton(
            label = primaryLabel,
            bgColor = palette.primaryBtnFill,
            textColor = palette.primaryBtnText,
            strokeColor = Color.TRANSPARENT
        ).apply {
            layoutParams = LayoutParams(0, dp(34), 1.1f).apply { marginEnd = dp(6) }
            setOnClickListener { onPrimaryClick() }
        }
        row.addView(primaryBtn)

        if (secondaryLabel != null && onSecondaryClick != null) {
            val secondaryBtn = pillActionButton(
                label = secondaryLabel,
                bgColor = palette.chipFill,
                textColor = palette.cardTextPrimary,
                strokeColor = palette.cardStroke
            ).apply {
                layoutParams = LayoutParams(0, dp(34), 1f).apply { marginEnd = dp(6) }
                setOnClickListener { onSecondaryClick() }
            }
            row.addView(secondaryBtn)
        }

        val closeBtn = FlowCircleIconButton(context, CircleGlyph.CROSS).apply {
            configure(palette.chipFill, palette.cardTextSecondary)
            layoutParams = LayoutParams(dp(34), dp(34))
            setOnClickListener { callbacks.onDismissResult() }
        }
        row.addView(closeBtn)

        card.addView(row)
        attachDragOnly(card)
        addView(card)
    }

    private fun pillActionButton(
        label: String,
        bgColor: Int,
        textColor: Int,
        strokeColor: Int
    ): TextView {
        return TextView(context).apply {
            text = label
            setTextColor(textColor)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            gravity = Gravity.CENTER
            setPadding(dp(8), 0, dp(8), 0)
            background = roundedDrawable(bgColor, strokeColor, dp(14), if (strokeColor != Color.TRANSPARENT) dp(1) else 0)
        }
    }

    private fun roundedDrawable(fillColor: Int, strokeColor: Int, radiusPx: Int, strokeWidthPx: Int): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radiusPx.toFloat()
            setColor(fillColor)
            if (strokeWidthPx > 0 && strokeColor != Color.TRANSPARENT) {
                setStroke(strokeWidthPx, strokeColor)
            }
        }
    }

    private fun handleIdleBubbleTouch(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                callbacks.onUserInteraction()
                downRawX = event.rawX
                downRawY = event.rawY
                lastRawX = event.rawX
                lastRawY = event.rawY
                isDragging = false
                isHoldingPtt = false
                mainHandler.removeCallbacks(pttHoldRunnable)
                mainHandler.postDelayed(pttHoldRunnable, 320L)
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                if (isHoldingPtt) return true
                val totalDx = event.rawX - downRawX
                val totalDy = event.rawY - downRawY
                if (!isDragging && (abs(totalDx) > touchSlopPx || abs(totalDy) > touchSlopPx)) {
                    isDragging = true
                    mainHandler.removeCallbacks(pttHoldRunnable)
                    callbacks.onDragStart()
                }
                if (isDragging) {
                    val dx = (event.rawX - lastRawX).toInt()
                    val dy = (event.rawY - lastRawY).toInt()
                    lastRawX = event.rawX
                    lastRawY = event.rawY
                    if (dx != 0 || dy != 0) {
                        callbacks.onDragDelta(dx, dy, event.rawX, event.rawY)
                    }
                }
                return true
            }

            MotionEvent.ACTION_UP -> {
                mainHandler.removeCallbacks(pttHoldRunnable)
                when {
                    isHoldingPtt -> {
                        isHoldingPtt = false
                        callbacks.onStopRecording()
                    }

                    isDragging -> {
                        isDragging = false
                        callbacks.onDragEnd(event.rawX, event.rawY)
                    }

                    else -> {
                        callbacks.onStartRecording(pushToTalk = false)
                    }
                }
                return true
            }

            MotionEvent.ACTION_CANCEL -> {
                mainHandler.removeCallbacks(pttHoldRunnable)
                if (isHoldingPtt) {
                    isHoldingPtt = false
                    callbacks.onCancel()
                }
                if (isDragging) {
                    isDragging = false
                    callbacks.onDragEnd(-1f, -1f)
                }
                return true
            }
        }
        return false
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun attachDragOrTap(view: View, onTap: () -> Unit) {
        view.setOnTouchListener { _, event ->
            handleSimpleDrag(event, onTap)
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun attachDragOnly(view: View) {
        view.setOnTouchListener { _, event ->
            handleSimpleDrag(event, null)
        }
    }

    private fun handleSimpleDrag(event: MotionEvent, onTap: (() -> Unit)?): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                callbacks.onUserInteraction()
                downRawX = event.rawX
                downRawY = event.rawY
                lastRawX = event.rawX
                lastRawY = event.rawY
                isDragging = false
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                val totalDx = event.rawX - downRawX
                val totalDy = event.rawY - downRawY
                if (!isDragging && (abs(totalDx) > touchSlopPx || abs(totalDy) > touchSlopPx)) {
                    isDragging = true
                }
                if (isDragging) {
                    val dx = (event.rawX - lastRawX).toInt()
                    val dy = (event.rawY - lastRawY).toInt()
                    lastRawX = event.rawX
                    lastRawY = event.rawY
                    if (dx != 0 || dy != 0) {
                        callbacks.onDragDelta(dx, dy, event.rawX, event.rawY)
                    }
                }
                return true
            }

            MotionEvent.ACTION_UP -> {
                if (isDragging) {
                    isDragging = false
                    callbacks.onDragEnd(-1f, -1f)
                } else {
                    onTap?.invoke()
                }
                return true
            }

            MotionEvent.ACTION_CANCEL -> {
                isDragging = false
                return true
            }
        }
        return false
    }
}
