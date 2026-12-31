package com.github.kr328.clash.design.surge6

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

/**
 * Hardware-accelerated native Android Canvas view rendering:
 *  - Continuous intertwined US-stock K-line candles (green up / red down)
 *  - Pre-warmed 240-bar EMA calculator so curves span full width from frame 1
 *  - Red/Green/Yellow Vegas Tunnel: EMA 12 (yellow), EMA 144 (green), EMA 169 (red)
 *    with directional translucent ribbon fill
 *  - Subtle bottom volume histogram & right-axis glowing live rate pill
 *  - Interactive touch crosshair tooltip showing OHLC + EMA 12 / 144 / 169
 *
 * Intentionally contains zero green/red numeric header readouts above the chart.
 */
class VegasKlineView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    data class Bar(
        val open: Float,
        val high: Float,
        val low: Float,
        val close: Float,
        val volume: Float,
        val timeMs: Long
    ) {
        val isBull: Boolean get() = close >= open
    }

    private val density = context.resources.displayMetrics.density
    private val rng = Random(System.currentTimeMillis())
    private val timeFmt = SimpleDateFormat("HH:mm:ss", Locale.getDefault())

    private val visibleCount = 32
    private val warmupBars = 240
    private val bars = ArrayList<Bar>(warmupBars + visibleCount + 64)

    private var isDarkMode = false
    private var isRunning = true
    private var hoverVisibleIndex: Int = -1

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val dashGridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1f * density
        pathEffect = DashPathEffect(floatArrayOf(3f * density, 4f * density), 0f)
    }
    private val dashLivePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.1f * density
        pathEffect = DashPathEffect(floatArrayOf(2.5f * density, 3f * density), 0f)
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 9.5f * density
        isFakeBoldText = true
    }
    private val tipTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 10.5f * density
    }
    private val rectTmp = RectF()

    init {
        seedInitialBars()
    }

    fun setThemeDark(dark: Boolean) {
        if (isDarkMode != dark) {
            isDarkMode = dark
            invalidate()
        }
    }

    fun setRunning(running: Boolean) {
        if (isRunning != running) {
            isRunning = running
            invalidate()
        }
    }

    fun pushTrafficSample(uploadMBps: Float, downloadMBps: Float, timestampMs: Long) {
        val prev = bars.last()
        val open = prev.close
        val momentum = (uploadMBps - downloadMBps * 0.22f) * 0.65f
        val revert = (14.4f - open) * 0.14f
        val noise = (rng.nextFloat() - 0.5f) * 3.6f
        val close = (open + revert + momentum + noise).coerceIn(5.5f, 24.5f)
        val high = (max(open, close) + 0.4f + rng.nextFloat() * 1.9f).coerceAtMost(26.5f)
        val low = (min(open, close) - 0.4f - rng.nextFloat() * 1.9f).coerceAtLeast(3.8f)
        bars.add(
            Bar(
                open = open,
                high = high,
                low = low,
                close = close,
                volume = (uploadMBps + downloadMBps).coerceIn(1f, 64f),
                timeMs = timestampMs
            )
        )
        val maxKeep = warmupBars + visibleCount + 60
        if (bars.size > maxKeep) {
            bars.removeAt(0)
        }
        invalidate()
    }

    private fun seedInitialBars() {
        val now = System.currentTimeMillis()
        val total = warmupBars + visibleCount
        var prev = 14.2f
        for (i in total downTo 1) {
            val open = prev
            val wave = (sin(i / 26.0) * 2.6 + cos(i / 14.0) * 1.1).toFloat()
            val target = 14.4f + wave
            val move = (target - open) * 0.16f + (rng.nextFloat() - 0.5f) * 4.4f
            val close = (open + move).coerceIn(5.5f, 24.5f)
            val high = (max(open, close) + 0.45f + rng.nextFloat() * 2.0f).coerceAtMost(26.5f)
            val low = (min(open, close) - 0.45f - rng.nextFloat() * 2.0f).coerceAtLeast(3.8f)
            val vol = 7.5f + rng.nextFloat() * 17.5f
            bars.add(Bar(open, high, low, close, vol, now - i * 1000L))
            prev = close
        }
    }

    private fun computeEma(period: Int): FloatArray {
        val k = 2f / (period + 1f)
        val out = FloatArray(bars.size)
        var ema = if (bars.isNotEmpty()) bars[0].close else 0f
        for (i in bars.indices) {
            val v = bars[i].close
            ema = if (i == 0) v else v * k + ema * (1f - k)
            out[i] = ema
        }
        return out
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val rightAxisW = 44f * density
        val plotW = (width - rightAxisW).coerceAtLeast(1f)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                if (event.x in 0f..plotW) {
                    val idx = floor((event.x / plotW) * visibleCount).toInt().coerceIn(0, visibleCount - 1)
                    if (hoverVisibleIndex != idx) {
                        hoverVisibleIndex = idx
                        invalidate()
                    }
                }
                parent?.requestDisallowInterceptTouchEvent(true)
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                hoverVisibleIndex = -1
                invalidate()
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (bars.isEmpty() || width < 40 || height < 60) return

        val ema12All = computeEma(12)
        val ema144All = computeEma(144)
        val ema169All = computeEma(169)

        val startIdx = max(0, bars.size - visibleCount)
        val count = bars.size - startIdx
        val visBars = bars.subList(startIdx, bars.size)
        val ema12 = ema12All.copyOfRange(startIdx, bars.size)
        val ema144 = ema144All.copyOfRange(startIdx, bars.size)
        val ema169 = ema169All.copyOfRange(startIdx, bars.size)

        val rightAxisW = 44f * density
        val plotW = width - rightAxisW
        val padTop = 12f * density
        val padBottom = 8f * density
        val volZoneH = min(38f * density, height * 0.14f)
        val usableH = max(80f * density, height - padTop - padBottom - volZoneH - 8f * density)

        var minP = visBars[0].low
        var maxP = visBars[0].high
        for (i in 0 until count) {
            minP = min(minP, min(visBars[i].low, min(ema12[i], min(ema144[i], ema169[i]))))
            maxP = max(maxP, max(visBars[i].high, max(ema12[i], max(ema144[i], ema169[i]))))
        }
        val margin = max(0.8f, (maxP - minP) * 0.12f)
        minP = max(0f, minP - margin)
        maxP += margin
        val span = (maxP - minP).coerceAtLeast(0.1f)

        fun priceToY(p: Float): Float = padTop + (1f - (p - minP) / span) * usableH

        val upColor = if (isDarkMode) Color.parseColor("#34D399") else Color.parseColor("#22C55E")
        val downColor = if (isDarkMode) Color.parseColor("#F87171") else Color.parseColor("#EF4444")
        val mutedColor = if (isDarkMode) Color.argb(110, 255, 255, 255) else Color.argb(110, 17, 24, 39)
        val gridColor = if (isDarkMode) Color.argb(20, 255, 255, 255) else Color.argb(19, 17, 24, 39)
        val axisColor = if (isDarkMode) Color.argb(118, 245, 247, 250) else Color.argb(118, 17, 24, 39)

        // Red / Green / Yellow Vegas Tunnel colors
        val ema12Color = if (isDarkMode) Color.parseColor("#F2FACC15") else Color.parseColor("#F2EAB308")
        val ema144Color = if (isDarkMode) Color.parseColor("#EB4ADE80") else Color.parseColor("#E016A34A")
        val ema169Color = if (isDarkMode) Color.parseColor("#EBF87171") else Color.parseColor("#E0DC2626")
        val isBullTunnel = ema144.last() >= ema169.last()
        val tunnelFill = if (isBullTunnel) {
            if (isDarkMode) Color.argb(34, 74, 222, 128) else Color.argb(28, 34, 197, 94)
        } else {
            if (isDarkMode) Color.argb(34, 248, 113, 113) else Color.argb(26, 239, 68, 68)
        }

        val last = visBars.last()
        val lastY = priceToY(last.close)
        val lastColor = if (isRunning) (if (last.isBull) upColor else downColor) else mutedColor

        // 1. Horizontal grid + right Y-axis labels (16dp clearance from live pill)
        dashGridPaint.color = gridColor
        textPaint.color = axisColor
        textPaint.textAlign = Paint.Align.LEFT
        val gridSteps = 4
        for (i in 0..gridSteps) {
            val valP = minP + (span * i) / gridSteps
            val gy = priceToY(valP)
            canvas.drawLine(0f, gy, plotW, gy, dashGridPaint)
            if (abs(gy - lastY) > 16f * density) {
                val fm = textPaint.fontMetrics
                canvas.drawText(String.format(Locale.US, "%.1f", valP), plotW + 6f * density, gy - (fm.ascent + fm.descent) / 2f, textPaint)
            }
        }

        val step = plotW / count
        val bodyW = (step * 0.64f).coerceIn(3.4f * density, 7.8f * density)
        val rx = min(1.6f * density, bodyW / 3f)

        // 2. Subtle bottom volume bars
        var maxVol = 10f
        for (b in visBars) {
            if (b.volume > maxVol) maxVol = b.volume
        }
        val volBaseY = height - padBottom
        for (i in 0 until count) {
            val b = visBars[i]
            val cx = i * step + step * 0.5f
            val vh = max(2f * density, (b.volume / maxVol) * volZoneH)
            val baseC = if (isRunning) (if (b.isBull) upColor else downColor) else mutedColor
            val alpha = if (hoverVisibleIndex == i) 108 else 42
            fillPaint.color = Color.argb(alpha, Color.red(baseC), Color.green(baseC), Color.blue(baseC))
            canvas.drawRect(cx - bodyW / 2f, volBaseY - vh, cx + bodyW / 2f, volBaseY, fillPaint)
        }

        // 3. Vegas Tunnel directional ribbon fill (between EMA 144 green & EMA 169 red)
        val ribbon = Path()
        for (i in 0 until count) {
            val x = i * step + step * 0.5f
            val y = priceToY(ema144[i])
            if (i == 0) ribbon.moveTo(x, y) else ribbon.lineTo(x, y)
        }
        for (i in count - 1 downTo 0) {
            ribbon.lineTo(i * step + step * 0.5f, priceToY(ema169[i]))
        }
        ribbon.close()
        fillPaint.color = tunnelFill
        canvas.drawPath(ribbon, fillPaint)

        // 4. Intertwined continuous US-stock candlesticks
        for (i in 0 until count) {
            val b = visBars[i]
            val cx = i * step + step * 0.5f
            val c = if (isRunning) (if (b.isBull) upColor else downColor) else mutedColor

            if (hoverVisibleIndex == i) {
                fillPaint.color = if (isDarkMode) Color.argb(17, 255, 255, 255) else Color.argb(13, 17, 24, 39)
                canvas.drawRect(i * step, padTop - 4f * density, (i + 1) * step, volBaseY, fillPaint)
                dashLivePaint.color = if (isDarkMode) Color.argb(72, 245, 247, 250) else Color.argb(62, 17, 24, 39)
                canvas.drawLine(cx, padTop, cx, volBaseY, dashLivePaint)
            }

            linePaint.color = c
            linePaint.strokeWidth = 1.25f * density
            canvas.drawLine(cx, priceToY(b.high), cx, priceToY(b.low), linePaint)

            val yOpen = priceToY(b.open)
            val yClose = priceToY(b.close)
            val top = min(yOpen, yClose)
            val hBody = max(2.4f * density, abs(yClose - yOpen))
            fillPaint.color = c
            rectTmp.set(cx - bodyW / 2f, top, cx + bodyW / 2f, top + hBody)
            canvas.drawRoundRect(rectTmp, rx, rx, fillPaint)
        }

        // 5. Vegas Tunnel curves: red 169, green 144, yellow 12
        drawSmoothCurve(canvas, ema169, step, ::priceToY, ema169Color, 1.55f * density)
        drawSmoothCurve(canvas, ema144, step, ::priceToY, ema144Color, 1.55f * density)
        drawSmoothCurve(canvas, ema12, step, ::priceToY, ema12Color, 1.65f * density)

        // 6. Live horizontal dashed line + right-axis rate pill
        dashLivePaint.color = Color.argb(200, Color.red(lastColor), Color.green(lastColor), Color.blue(lastColor))
        canvas.drawLine(0f, lastY, plotW, lastY, dashLivePaint)

        val tagH = 16f * density
        rectTmp.set(plotW + 2f * density, lastY - tagH / 2f, width - 2f * density, lastY + tagH / 2f)
        fillPaint.color = lastColor
        canvas.drawRoundRect(rectTmp, 4.5f * density, 4.5f * density, fillPaint)

        textPaint.color = Color.WHITE
        textPaint.textAlign = Paint.Align.CENTER
        val fm = textPaint.fontMetrics
        canvas.drawText(
            String.format(Locale.US, "%.1f", last.close),
            rectTmp.centerX(),
            rectTmp.centerY() - (fm.ascent + fm.descent) / 2f,
            textPaint
        )

        // 7. Interactive crosshair tooltip (OHLC + Yellow EMA12 / Green 144 / Red 169)
        if (hoverVisibleIndex in 0 until count) {
            drawCrosshairTooltip(
                canvas,
                visBars[hoverVisibleIndex],
                ema12[hoverVisibleIndex],
                ema144[hoverVisibleIndex],
                ema169[hoverVisibleIndex]
            )
        }
    }

    private fun drawSmoothCurve(
        canvas: Canvas,
        values: FloatArray,
        step: Float,
        toY: (Float) -> Float,
        color: Int,
        strokeWidth: Float
    ) {
        if (values.size < 2) return
        val path = Path()
        for (i in values.indices) {
            val x = i * step + step * 0.5f
            val y = toY(values[i])
            if (i == 0) {
                path.moveTo(x, y)
            } else {
                val px = (i - 1) * step + step * 0.5f
                val py = toY(values[i - 1])
                path.quadTo(px, py, (px + x) * 0.5f, (py + y) * 0.5f)
            }
        }
        path.lineTo((values.size - 1) * step + step * 0.5f, toY(values.last()))
        linePaint.color = color
        linePaint.strokeWidth = strokeWidth
        canvas.drawPath(path, linePaint)
    }

    private fun drawCrosshairTooltip(
        canvas: Canvas,
        b: Bar,
        e12: Float,
        e144: Float,
        e169: Float
    ) {
        val line1 = String.format(
            Locale.US,
            "%s · OHLC %.1f / %.1f / %.1f / %.1f",
            timeFmt.format(Date(b.timeMs)),
            b.open, b.high, b.low, b.close
        )
        val seg1 = String.format(Locale.US, "EMA12 %.1f", e12)
        val seg2 = String.format(Locale.US, " · 144 %.1f", e144)
        val seg3 = String.format(Locale.US, " · 169 %.1f", e169)

        tipTextPaint.isFakeBoldText = false
        val w1 = tipTextPaint.measureText(line1)
        tipTextPaint.isFakeBoldText = true
        val w2 = tipTextPaint.measureText(seg1 + seg2 + seg3)
        val boxW = max(w1, w2) + 18f * density
        val boxH = 38f * density

        val left = 6f * density
        val top = 6f * density
        rectTmp.set(left, top, left + boxW, top + boxH)
        fillPaint.color = if (isDarkMode) Color.argb(236, 245, 247, 250) else Color.argb(226, 17, 24, 39)
        canvas.drawRoundRect(rectTmp, 10f * density, 10f * density, fillPaint)

        tipTextPaint.isFakeBoldText = false
        tipTextPaint.color = if (isDarkMode) Color.argb(190, 15, 23, 42) else Color.argb(200, 255, 255, 255)
        canvas.drawText(line1, left + 9f * density, top + 15f * density, tipTextPaint)

        tipTextPaint.isFakeBoldText = true
        var tx = left + 9f * density
        val ty = top + 30f * density
        tipTextPaint.color = if (isDarkMode) Color.parseColor("#CA8A04") else Color.parseColor("#FACC15")
        canvas.drawText(seg1, tx, ty, tipTextPaint)
        tx += tipTextPaint.measureText(seg1)

        tipTextPaint.color = if (isDarkMode) Color.parseColor("#16A34A") else Color.parseColor("#4ADE80")
        canvas.drawText(seg2, tx, ty, tipTextPaint)
        tx += tipTextPaint.measureText(seg2)

        tipTextPaint.color = if (isDarkMode) Color.parseColor("#DC2626") else Color.parseColor("#F87171")
        canvas.drawText(seg3, tx, ty, tipTextPaint)
    }
}
