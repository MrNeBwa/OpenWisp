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
import com.wispflow.app.ai.PipelineState
import com.wispflow.app.data.BubbleTheme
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
    fun onDragStart()
    fun onDragDelta(dx: Int, dy: Int, rawX: Float, rawY: Float)
    fun onDragEnd(rawX: Float, rawY: Float)
    fun onUserInteraction()
}

data class OverlayRenderConfig(
    val theme: BubbleTheme,
    val scale: Float,
    val opacity: Float,
    val isShrunk: Boolean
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
    private var statusTextView: TextView? = null
    private var streamingTextView: TextView? = null

    private var lastState: PipelineState = PipelineState.Idle
    private var lastConfig: OverlayRenderConfig = OverlayRenderConfig(
        theme = BubbleTheme.WISPR_LAVENDER,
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

    fun updateAmplitude(amp: Float) {
        if (lastState is PipelineState.Recording) {
            waveformPill.updateAmplitude(amp)
        }
    }

    fun updateElapsed(ms: Long) {
        val sec = (ms / 1000L).toInt()
        if (sec >= 1) {
            timerView?.visibility = VISIBLE
            timerView?.text = String.format("%d:%02d", sec / 60, sec % 60)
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

        // Fast-path during live LLM streaming: update status + text without re-inflating views
        if (state is PipelineState.Polishing &&
            prevState is PipelineState.Polishing &&
            streamingTextView != null
        ) {
            statusTextView?.text = state.status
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

        val palette = FlowPalette.forTheme(config.theme)
        alpha = if (state is PipelineState.Idle) {
            if (config.isShrunk) (config.opacity * 0.72f).coerceIn(0.35f, 0.9f) else config.opacity
        } else {
            1f
        }

        removeAllViews()
        timerView = null
        statusTextView = null
        streamingTextView = null

        when (state) {
            is PipelineState.Idle -> buildIdleBubble(palette, config)
            is PipelineState.Recording -> buildRecordingBar(state, palette, config)
            is PipelineState.Transcribing -> buildProcessingBar(state.status, null, palette, config)
            is PipelineState.Polishing -> buildProcessingBar(state.status, state.streamingText, palette, config)
            is PipelineState.Result -> {
                if (state.autoInserted && !expandedInsertedCard) {
                    buildCompactInsertedPill(state, palette)
                } else {
                    buildResultCard(state, palette, config)
                }
            }

            is PipelineState.SetupRequired -> buildSetupRequiredPill(state, palette)
            is PipelineState.Error -> buildErrorPill(state.message, palette)
        }
    }

    /**
     * Authentic Wispr Flow idle bubble: clean lavender/dark capsule with crisp waveform mark.
     * Supports Tap (hands-free), Hold (push-to-talk), and Drag (snap-to-edge / drag-to-X dismiss).
     */
    @SuppressLint("ClickableViewAccessibility")
    private fun buildIdleBubble(palette: FlowPalette, config: OverlayRenderConfig) {
        (bubbleGlyph.parent as? LinearLayout)?.removeView(bubbleGlyph)
        bubbleGlyph.configure(palette, config.isShrunk)
        bubbleGlyph.elevation = dp(8).toFloat()

        val w = if (config.isShrunk) scaledDp(24, config.scale) else scaledDp(54, config.scale)
        val h = if (config.isShrunk) scaledDp(24, config.scale) else scaledDp(44, config.scale)
        bubbleGlyph.layoutParams = LayoutParams(w, h)

        bubbleGlyph.setOnTouchListener { _, event ->
            handleIdleBubbleTouch(event)
        }
        addView(bubbleGlyph)
    }

    /**
     * Minimal Wispr Flow Android recording layout:
     *   Optional quiet timer pill (only visible after 1s)
     *   [ X ]   [  ·ı|ı|ı|·  ]   [ ✓ ]
     */
    private fun buildRecordingBar(
        state: PipelineState.Recording,
        palette: FlowPalette,
        config: OverlayRenderConfig
    ) {
        val wrapper = LinearLayout(context).apply {
            orientation = VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT)
        }

        // Minimal timer badge (hidden until 1s elapsed — no mode selector during dictation)
        val tv = TextView(context).apply {
            text = "0:00"
            visibility = GONE
            background = roundedDrawable("#D9141418", "#2BFFFFFF", dp(10), dp(1))
            setTextColor(Color.parseColor("#E4E4E7"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
            typeface = Typeface.MONOSPACE
            setPadding(dp(9), dp(3), dp(9), dp(3))
            layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(6)
            }
        }
        timerView = tv
        wrapper.addView(tv)

        // Main 3-piece Wispr Flow recording row: [X]  [waveform]  [✓]
        val barRow = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT)
        }

        val btnSize = scaledDp(46, config.scale.coerceAtLeast(0.85f))
        val pillW = scaledDp(116, config.scale.coerceAtLeast(0.85f))

        if (!state.pushToTalk) {
            val cancelBtn = FlowCircleIconButton(context, CircleGlyph.CROSS).apply {
                configure(palette.cancelFill, palette.cancelIcon, palette.bubbleStroke)
                elevation = dp(8).toFloat()
                layoutParams = LayoutParams(btnSize, btnSize).apply { marginEnd = dp(8) }
                setOnClickListener { callbacks.onCancel() }
            }
            barRow.addView(cancelBtn)
        }

        (waveformPill.parent as? LinearLayout)?.removeView(waveformPill)
        waveformPill.configure(palette)
        waveformPill.elevation = dp(8).toFloat()
        waveformPill.layoutParams = LayoutParams(pillW, btnSize)
        if (!state.pushToTalk) {
            attachDragOrTap(waveformPill) { callbacks.onStopRecording() }
        }
        barRow.addView(waveformPill)

        if (!state.pushToTalk) {
            val confirmBtn = FlowCircleIconButton(context, CircleGlyph.CHECK).apply {
                configure(palette.confirmFill, palette.confirmIcon, Color.parseColor("#22000000"))
                elevation = dp(8).toFloat()
                layoutParams = LayoutParams(btnSize, btnSize).apply { marginStart = dp(8) }
                setOnClickListener { callbacks.onStopRecording() }
            }
            barRow.addView(confirmBtn)
        }

        wrapper.addView(barRow)

        if (state.partialText.isNotBlank()) {
            val partialTv = TextView(context).apply {
                text = state.partialText
                setTextColor(Color.parseColor("#E4E4E7"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
                background = roundedDrawable("#E816161B", "#33FFFFFF", dp(12), dp(1))
                setPadding(dp(10), dp(6), dp(10), dp(6))
                layoutParams = LayoutParams(dp(230), LayoutParams.WRAP_CONTENT).apply {
                    topMargin = dp(6)
                }
            }
            wrapper.addView(partialTv)
        }

        addView(wrapper)
    }

    private fun buildProcessingBar(
        status: String,
        streaming: String?,
        palette: FlowPalette,
        config: OverlayRenderConfig
    ) {
        val wrapper = LinearLayout(context).apply {
            orientation = VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT)
        }

        val pillRow = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = roundedDrawable("#F2141418", "#44E4CCF7", dp(24), dp(1))
            elevation = dp(10).toFloat()
            setPadding(dp(8), dp(6), dp(10), dp(6))
            layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT)
        }

        (waveformPill.parent as? LinearLayout)?.removeView(waveformPill)
        waveformPill.configure(palette)
        waveformPill.layoutParams = LayoutParams(dp(64), dp(30)).apply { marginEnd = dp(10) }
        pillRow.addView(waveformPill)

        val statusTv = TextView(context).apply {
            text = status
            setTextColor(Color.parseColor("#F3F3F5"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            maxLines = 1
        }
        statusTextView = statusTv
        pillRow.addView(statusTv)

        val cancelBtn = FlowCircleIconButton(context, CircleGlyph.CROSS).apply {
            configure(Color.parseColor("#24242E"), Color.parseColor("#E4E4E7"))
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
                background = roundedDrawable("#EE141418", "#33FFFFFF", dp(14), dp(1))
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

    /**
     * Compact non-intrusive Wispr Flow pill shown when text was inserted directly into the chat box.
     */
    private fun buildCompactInsertedPill(result: PipelineState.Result, palette: FlowPalette) {
        val pill = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = roundedDrawable("#F2141418", "#55E4CCF7", dp(22), dp(1))
            elevation = dp(10).toFloat()
            setPadding(dp(12), dp(7), dp(8), dp(7))
            layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT)
        }

        val secLabel = if (result.totalProcessingMs > 0) {
            String.format(" · %.1f с", result.totalProcessingMs / 1000.0)
        } else ""

        val tv = TextView(context).apply {
            text = "✓ Вставлено$secLabel"
            setTextColor(palette.accent)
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
            configure(palette.bubbleFill, palette.bubbleIcon)
            layoutParams = LayoutParams(dp(28), dp(28)).apply { marginStart = dp(8) }
            setOnClickListener { callbacks.onStartRecording(pushToTalk = false) }
        }
        pill.addView(againBtn)

        val closeBtn = FlowCircleIconButton(context, CircleGlyph.CROSS).apply {
            configure(Color.parseColor("#272730"), Color.parseColor("#A1A1AA"))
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
        config: OverlayRenderConfig
    ) {
        val card = LinearLayout(context).apply {
            orientation = VERTICAL
            background = roundedDrawable(palette.cardFill, palette.cardStroke, dp(22), dp(1))
            elevation = dp(14).toFloat()
            setPadding(dp(14), dp(12), dp(14), dp(12))
            layoutParams = LayoutParams(dp(304), LayoutParams.WRAP_CONTENT)
        }

        // Draggable header
        val header = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val speedStr = if (result.totalProcessingMs > 0) {
            String.format("%.1fс • %s", result.totalProcessingMs / 1000.0, result.backendSummary)
        } else {
            result.backendSummary
        }
        val statusStr = when {
            result.autoInserted -> "Вставлено"
            result.autoCopied -> "В буфере"
            else -> "Готово"
        }

        val titleTv = TextView(context).apply {
            text = "$statusStr · $speedStr"
            setTextColor(palette.accent)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            layoutParams = LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f)
        }
        header.addView(titleTv)

        val closeBtn = FlowCircleIconButton(context, CircleGlyph.CROSS).apply {
            configure(Color.parseColor("#272730"), Color.parseColor("#A1A1AA"))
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
                text = if (showRawOriginal) "Скрыть исходник" else "Показать исходник"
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
                    background = roundedDrawable("#1CFFFFFF", "#1FFFFFFF", dp(10), dp(1))
                    setPadding(dp(9), dp(6), dp(9), dp(6))
                    layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                        topMargin = dp(4)
                    }
                }
                card.addView(rawTv)
            }
        }

        // Bottom actions (no mode selector after dictation)
        val actions = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(10)
            }
        }

        val insertBtn = pillActionButton("Вставить", palette.primaryBtnFill, palette.primaryBtnText).apply {
            layoutParams = LayoutParams(0, dp(36), 1.05f).apply { marginEnd = dp(6) }
            setOnClickListener { callbacks.onInsertText(result.polishedText) }
        }
        actions.addView(insertBtn)

        val copyBtn = pillActionButton("Копировать", palette.chipFill, palette.cardTextPrimary).apply {
            layoutParams = LayoutParams(0, dp(36), 1.15f).apply { marginEnd = dp(6) }
            setOnClickListener { callbacks.onCopyText(result.polishedText) }
        }
        actions.addView(copyBtn)

        val learnBtn = pillActionButton("В стиль", palette.chipFill, palette.accent).apply {
            layoutParams = LayoutParams(0, dp(36), 0.85f).apply { marginEnd = dp(6) }
            setOnClickListener {
                callbacks.onAddSampleToStyle(result.polishedText)
                text = "✓"
            }
        }
        actions.addView(learnBtn)

        val againBtn = FlowCircleIconButton(context, CircleGlyph.WAVE).apply {
            configure(palette.bubbleFill, palette.bubbleIcon)
            layoutParams = LayoutParams(dp(36), dp(36))
            setOnClickListener { callbacks.onStartRecording(pushToTalk = false) }
        }
        actions.addView(againBtn)

        card.addView(actions)
        addView(card)
    }

    private fun buildSetupRequiredPill(state: PipelineState.SetupRequired, palette: FlowPalette) {
        buildMessageActionPill(
            message = state.reason,
            fillHex = "#F416161C",
            strokeHex = "#55E4CCF7",
            messageColor = palette.cardTextPrimary,
            primaryLabel = "Models",
            onPrimaryClick = { callbacks.onOpenApp() },
            palette = palette
        )
    }

    private fun buildErrorPill(message: String, palette: FlowPalette) {
        buildMessageActionPill(
            message = message,
            fillHex = "#F41A1315",
            strokeHex = "#88E57373",
            messageColor = Color.parseColor("#F5C2C2"),
            primaryLabel = "Повторить",
            onPrimaryClick = { callbacks.onStartRecording(pushToTalk = false) },
            palette = palette,
            secondaryLabel = "Открыть",
            onSecondaryClick = { callbacks.onOpenApp() }
        )
    }

    private fun buildMessageActionPill(
        message: String,
        fillHex: String,
        strokeHex: String,
        messageColor: Int,
        primaryLabel: String,
        onPrimaryClick: () -> Unit,
        palette: FlowPalette,
        secondaryLabel: String? = null,
        onSecondaryClick: (() -> Unit)? = null
    ) {
        val card = LinearLayout(context).apply {
            orientation = VERTICAL
            background = roundedDrawable(fillHex, strokeHex, dp(18), dp(1))
            elevation = dp(10).toFloat()
            setPadding(dp(12), dp(10), dp(12), dp(10))
            layoutParams = LayoutParams(dp(264), LayoutParams.WRAP_CONTENT)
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

        val primaryBtn = pillActionButton(primaryLabel, palette.bubbleFill, palette.bubbleIcon).apply {
            layoutParams = LayoutParams(0, dp(34), 1f).apply { marginEnd = dp(6) }
            setOnClickListener { onPrimaryClick() }
        }
        row.addView(primaryBtn)

        if (secondaryLabel != null && onSecondaryClick != null) {
            val secondaryBtn = pillActionButton(secondaryLabel, palette.chipFill, palette.cardTextPrimary).apply {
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

    private fun pillActionButton(label: String, bgColor: Int, textColor: Int): TextView {
        return TextView(context).apply {
            text = label
            setTextColor(textColor)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            gravity = Gravity.CENTER
            background = roundedDrawable(bgColor, Color.TRANSPARENT, dp(14), 0)
        }
    }

    private fun roundedDrawable(fillHex: String, strokeHex: String, radiusPx: Int, strokeWidthPx: Int): GradientDrawable {
        return roundedDrawable(Color.parseColor(fillHex), Color.parseColor(strokeHex), radiusPx, strokeWidthPx)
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
