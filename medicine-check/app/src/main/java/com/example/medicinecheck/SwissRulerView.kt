package com.example.medicinecheck

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.util.AttributeSet
import android.view.View

/**
 * Clean Swiss-style precision progress scale inspired by high-craft hardware gauges.
 * Vertical tick marks transition from deep ink (completed) to light gray (remaining),
 * punctuated by a single neon-volt indicator knob with a crisp dark rim.
 */
class SwissRulerView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private var progressFraction: Float = 0f

    private val density = resources.displayMetrics.density
    private fun dp(v: Float) = v * density

    private val activeTickPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#1A1A18")
        strokeWidth = dp(1.8f)
        strokeCap = Paint.Cap.ROUND
    }

    private val inactiveTickPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#D8D8D0")
        strokeWidth = dp(1.6f)
        strokeCap = Paint.Cap.ROUND
    }

    private val knobFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#C6EE2E")
        style = Paint.Style.FILL
    }

    private val knobStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#1A1A18")
        style = Paint.Style.STROKE
        strokeWidth = dp(2.0f)
    }

    private val knobHaloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#33C6EE2E")
        style = Paint.Style.FILL
    }

    fun setProgress(completed: Int, total: Int) {
        progressFraction = if (total <= 0) 0f else (completed.toFloat() / total.toFloat()).coerceIn(0f, 1f)
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val desiredHeight = dp(38f).toInt()
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val height = resolveSize(desiredHeight, heightMeasureSpec)
        setMeasuredDimension(width, height)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val padH = dp(12f)
        val left = padH
        val right = width - padH
        val span = (right - left).coerceAtLeast(1f)
        val centerY = height / 2f

        val tickCount = 30
        val knobX = left + span * progressFraction

        for (i in 0..tickCount) {
            val fraction = i.toFloat() / tickCount
            val x = left + span * fraction
            // Skip ticks directly underneath the indicator knob so the knob breathes cleanly
            if (kotlin.math.abs(x - knobX) < dp(9f)) continue

            val isMajor = i % 5 == 0
            val halfH = if (isMajor) dp(11f) else dp(6.5f)
            val paint = if (fraction <= progressFraction + 0.001f) activeTickPaint else inactiveTickPaint
            canvas.drawLine(x, centerY - halfH, x, centerY + halfH, paint)
        }

        // Single Neon Volt knob with soft halo and crisp ink rim
        canvas.drawCircle(knobX, centerY, dp(10.5f), knobHaloPaint)
        canvas.drawCircle(knobX, centerY, dp(7.5f), knobFillPaint)
        canvas.drawCircle(knobX, centerY, dp(7.5f), knobStrokePaint)
    }
}
