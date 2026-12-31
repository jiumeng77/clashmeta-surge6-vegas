package com.github.kr328.clash.design.surge6

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.util.AttributeSet
import android.view.View

/**
 * Soft ambient aurora background rendered natively with hardware RadialGradients
 * so the unified frosted-glass panel on top reads smoothly on Android 5.0+ (no RenderEffect crash).
 */
class AuroraGlassBackgroundView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private var isDarkMode = false
    private val orbPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val veilPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    fun setThemeDark(dark: Boolean) {
        if (isDarkMode != dark) {
            isDarkMode = dark
            invalidate()
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        // Base canvas
        canvas.drawColor(
            if (isDarkMode) Color.parseColor("#060911") else Color.parseColor("#EBF0F8")
        )

        // Orb 1: Sky blue (top-left)
        drawOrb(
            canvas,
            w * 0.14f,
            h * 0.08f,
            w * 0.68f,
            if (isDarkMode) Color.argb(82, 56, 189, 248) else Color.argb(128, 56, 189, 248)
        )

        // Orb 2: Emerald (mid-right)
        drawOrb(
            canvas,
            w * 0.92f,
            h * 0.36f,
            w * 0.62f,
            if (isDarkMode) Color.argb(66, 34, 197, 94) else Color.argb(92, 52, 211, 153)
        )

        // Orb 3: Soft indigo (lower-left)
        drawOrb(
            canvas,
            w * 0.08f,
            h * 0.78f,
            w * 0.72f,
            if (isDarkMode) Color.argb(92, 99, 102, 241) else Color.argb(104, 129, 140, 248)
        )

        // Unified frosted glass veil
        veilPaint.color = if (isDarkMode) {
            Color.argb(132, 20, 24, 34)
        } else {
            Color.argb(126, 255, 255, 255)
        }
        canvas.drawRect(0f, 0f, w, h, veilPaint)
    }

    private fun drawOrb(canvas: Canvas, cx: Float, cy: Float, radius: Float, color: Int) {
        orbPaint.shader = RadialGradient(
            cx, cy, radius,
            color,
            Color.TRANSPARENT,
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(cx, cy, radius, orbPaint)
    }
}
