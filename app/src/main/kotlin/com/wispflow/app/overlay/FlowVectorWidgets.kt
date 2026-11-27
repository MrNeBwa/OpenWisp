package com.wispflow.app.overlay

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.View
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.sin

/**
 * Minimalist OpenWisp floating capsule glyph:
 * - Normal idle: matte squircle capsule with hairline stroke and crisp 5-bar waveform mark
 * - Auto-shrunk: sleek unobtrusive edge dot with 3-bar micro-mark
 */
class FlowBubbleGlyphView(context: Context) : View(context) {
    private val density = resources.displayMetrics.density
    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.1f * density
    }
    private val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val rect = RectF()
    private val barRect = RectF()

    private var palette: FlowPalette = FlowPalette.FlowbarDark
    private var isShrunk: Boolean = false
    private val idleBarHeights = floatArrayOf(0.32f, 0.56f, 0.86f, 0.50f, 0.72f)

    fun configure(palette: FlowPalette, shrunk: Boolean) {
        this.palette = palette
        this.isShrunk = shrunk
        bgPaint.color = palette.bubbleFill
        strokePaint.color = palette.bubbleStroke
        barPaint.color = palette.bubbleIcon
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val pad = strokePaint.strokeWidth
        rect.set(pad, pad, w - pad, h - pad)
        val radius = min(rect.width(), rect.height()) / 2f
        canvas.drawRoundRect(rect, radius, radius, bgPaint)
        canvas.drawRoundRect(rect, radius, radius, strokePaint)

        if (isShrunk) {
            val cx = w / 2f
            val cy = h / 2f
            val bw = (w * 0.10f).coerceAtLeast(1.8f * density)
            val gap = bw * 1.15f
            val heights = floatArrayOf(h * 0.24f, h * 0.42f, h * 0.24f)
            for (i in 0 until 3) {
                val x = cx + (i - 1) * (bw + gap) - bw / 2f
                val bh = heights[i]
                barRect.set(x, cy - bh / 2f, x + bw, cy + bh / 2f)
                canvas.drawRoundRect(barRect, bw / 2f, bw / 2f, barPaint)
            }
            return
        }

        val barCount = idleBarHeights.size
        val contentW = w * 0.52f
        val contentH = h * 0.52f
        val bw = (contentW / (barCount * 1.9f)).coerceAtLeast(2.4f * density)
        val gap = (contentW - bw * barCount) / (barCount - 1)
        val startX = (w - contentW) / 2f
        val cy = h / 2f

        for (i in 0 until barCount) {
            val bh = (contentH * idleBarHeights[i]).coerceAtLeast(bw)
            val left = startX + i * (bw + gap)
            barRect.set(left, cy - bh / 2f, left + bw, cy + bh / 2f)
            canvas.drawRoundRect(barRect, bw / 2f, bw / 2f, barPaint)
        }
    }
}

enum class CircleGlyph { CROSS, CHECK, WAVE }

/**
 * Crisp geometric circular button for tactile [X], [✓], and [WAVE] actions.
 */
class FlowCircleIconButton(
    context: Context,
    private val glyph: CircleGlyph
) : View(context) {
    private val density = resources.displayMetrics.density
    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1f * density
    }
    private val iconPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        strokeWidth = 2.0f * density
    }
    private val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val checkPath = Path()
    private val barRect = RectF()

    fun configure(fillColor: Int, iconColor: Int, strokeColor: Int = Color.TRANSPARENT) {
        bgPaint.color = fillColor
        iconPaint.color = iconColor
        barPaint.color = iconColor
        strokePaint.color = strokeColor
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cx = width / 2f
        val cy = height / 2f
        val r = min(width, height) / 2f - strokePaint.strokeWidth
        if (r <= 0f) return

        canvas.drawCircle(cx, cy, r, bgPaint)
        if (strokePaint.color != Color.TRANSPARENT) {
            canvas.drawCircle(cx, cy, r, strokePaint)
        }

        val s = r * 0.34f
        when (glyph) {
            CircleGlyph.CROSS -> {
                canvas.drawLine(cx - s, cy - s, cx + s, cy + s, iconPaint)
                canvas.drawLine(cx + s, cy - s, cx - s, cy + s, iconPaint)
            }

            CircleGlyph.CHECK -> {
                checkPath.reset()
                checkPath.moveTo(cx - s * 1.15f, cy + s * 0.05f)
                checkPath.lineTo(cx - s * 0.25f, cy + s * 0.92f)
                checkPath.lineTo(cx + s * 1.25f, cy - s * 0.80f)
                canvas.drawPath(checkPath, iconPaint)
            }

            CircleGlyph.WAVE -> {
                val heights = floatArrayOf(0.45f, 0.95f, 0.65f)
                val bw = (r * 0.18f).coerceAtLeast(2f * density)
                val gap = bw * 0.9f
                for (i in 0 until 3) {
                    val left = cx + (i - 1) * (bw + gap) - bw / 2f
                    val bh = (r * 0.85f * heights[i]).coerceAtLeast(bw)
                    barRect.set(left, cy - bh / 2f, left + bw, cy + bh / 2f)
                    canvas.drawRoundRect(barRect, bw / 2f, bw / 2f, barPaint)
                }
            }
        }
    }
}

/**
 * Dynamic-Island-inspired 9-band waveform capsule:
 * - Local/Cloud recording: driven directly by real 9-band spectral energy ([updateSpectrumBands])
 * - Live System recording: driven smoothly by RMS amplitude ([updateAmplitude])
 * - Processing: traveling sine pulse across bars ([tickProcessing])
 */
class FlowWaveformPillView(context: Context) : View(context) {
    private val density = resources.displayMetrics.density
    private val barCount = 9
    private val bars = FloatArray(barCount) { 0.16f }
    private var phase = 0f

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1f * density
    }
    private val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val pillRect = RectF()
    private val barRect = RectF()

    fun configure(palette: FlowPalette) {
        bgPaint.color = palette.bubbleFill
        strokePaint.color = palette.bubbleStroke
        barPaint.color = palette.bubbleIcon
        invalidate()
    }

    fun updateSpectrumBands(bands: FloatArray) {
        if (bands.isEmpty()) return
        for (i in 0 until barCount) {
            val srcIdx = if (bands.size == barCount) i else ((i * bands.size) / barCount).coerceIn(0, bands.lastIndex)
            val target = (0.14f + bands[srcIdx].coerceIn(0f, 1f) * 0.82f).coerceIn(0.14f, 0.96f)
            val prev = bars[i]
            val blend = if (target > prev) 0.58f else 0.34f
            bars[i] = prev + (target - prev) * blend
        }
        invalidate()
    }

    fun updateAmplitude(amp: Float) {
        val clamped = amp.coerceIn(0.04f, 1f)
        phase += 0.34f
        val mid = (barCount - 1) / 2f
        for (i in 0 until barCount) {
            val envelope = 1f - (abs(i - mid) / (mid + 0.9f)) * 0.55f
            val ripple = (sin(phase + i * 0.78f) * 0.5f + 0.5f)
            val target = (0.14f + clamped * (0.42f + 0.58f * ripple) * envelope).coerceIn(0.14f, 0.94f)
            bars[i] = bars[i] * 0.52f + target * 0.48f
        }
        invalidate()
    }

    fun tickProcessing() {
        phase += 0.25f
        for (i in 0 until barCount) {
            val wave = (sin(phase - i * 0.52f) * 0.5f + 0.5f)
            bars[i] = 0.16f + 0.56f * wave * wave
        }
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val pad = strokePaint.strokeWidth
        pillRect.set(pad, pad, w - pad, h - pad)
        val r = pillRect.height() / 2f
        canvas.drawRoundRect(pillRect, r, r, bgPaint)
        canvas.drawRoundRect(pillRect, r, r, strokePaint)

        val innerW = w * 0.70f
        val maxBarH = h * 0.56f
        val bw = (innerW / (barCount * 2.0f)).coerceAtLeast(2.2f * density)
        val gap = (innerW - bw * barCount) / (barCount - 1)
        val startX = (w - innerW) / 2f
        val cy = h / 2f

        for (i in 0 until barCount) {
            val bh = (maxBarH * bars[i]).coerceAtLeast(bw)
            val left = startX + i * (bw + gap)
            barRect.set(left, cy - bh / 2f, left + bw, cy + bh / 2f)
            canvas.drawRoundRect(barRect, bw / 2f, bw / 2f, barPaint)
        }
    }
}

/**
 * Bottom-center circular dismiss drop target shown only while dragging the idle floating pill.
 */
class DismissTrashTargetView(context: Context) : View(context) {
    private val density = resources.displayMetrics.density
    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.5f * density
    }
    private val crossPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeWidth = 2.2f * density
        color = Color.WHITE
    }

    private var dropHovered = false

    fun setDropHovered(active: Boolean) {
        if (dropHovered != active) {
            dropHovered = active
            animate().scaleX(if (active) 1.18f else 1f).scaleY(if (active) 1.18f else 1f).setDuration(120).start()
            invalidate()
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cx = width / 2f
        val cy = height / 2f
        val r = min(width, height) / 2f - 4f * density
        if (r <= 0f) return

        bgPaint.color = if (dropHovered) Color.parseColor("#E6EF4444") else Color.parseColor("#CC18181B")
        strokePaint.color = if (dropHovered) Color.parseColor("#FCA5A5") else Color.parseColor("#66FFFFFF")
        canvas.drawCircle(cx, cy, r, bgPaint)
        canvas.drawCircle(cx, cy, r, strokePaint)

        val s = r * 0.30f
        canvas.drawLine(cx - s, cy - s, cx + s, cy + s, crossPaint)
        canvas.drawLine(cx + s, cy - s, cx - s, cy + s, crossPaint)
    }
}
