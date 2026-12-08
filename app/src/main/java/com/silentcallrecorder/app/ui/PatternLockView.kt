package com.silentcallrecorder.app.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PointF
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import com.silentcallrecorder.app.R

class PatternLockView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    var onPatternComplete: ((String) -> Unit)? = null

    private val dots = mutableListOf<PointF>()
    private val selectedIndices = mutableListOf<Int>()
    private var currentTouch = PointF()
    private var isDrawing = false

    private val dotIdlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = context.getColor(R.color.sky_primary_dark)
        style = Paint.Style.FILL
    }

    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = context.getColor(R.color.border_sky)
        style = Paint.Style.STROKE
        strokeWidth = 4f
    }

    private val dotActivePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = context.getColor(R.color.accent_yellow)
        style = Paint.Style.FILL
    }

    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = context.getColor(R.color.accent_yellow)
        strokeWidth = 10f
        strokeCap = Paint.Cap.ROUND
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        dots.clear()
        val padX = w / 6f
        val padY = h / 6f
        val stepX = (w - 2 * padX) / 2f
        val stepY = (h - 2 * padY) / 2f
        for (row in 0..2) {
            for (col in 0..2) {
                dots.add(PointF(padX + col * stepX, padY + row * stepY))
            }
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (selectedIndices.size > 1) {
            for (i in 0 until selectedIndices.size - 1) {
                val p1 = dots[selectedIndices[i]]
                val p2 = dots[selectedIndices[i + 1]]
                canvas.drawLine(p1.x, p1.y, p2.x, p2.y, linePaint)
            }
        }
        if (isDrawing && selectedIndices.isNotEmpty()) {
            val last = dots[selectedIndices.last()]
            canvas.drawLine(last.x, last.y, currentTouch.x, currentTouch.y, linePaint)
        }
        dots.forEachIndexed { idx, pt ->
            canvas.drawCircle(pt.x, pt.y, 34f, ringPaint)
            val paint = if (selectedIndices.contains(idx)) dotActivePaint else dotIdlePaint
            canvas.drawCircle(pt.x, pt.y, 18f, paint)
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        parent?.requestDisallowInterceptTouchEvent(true)
        currentTouch = PointF(event.x, event.y)
        when (event.action) {
            MotionEvent.ACTION_DOWN -> {
                selectedIndices.clear()
                isDrawing = true
                checkHit(event.x, event.y)
                invalidate()
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (isDrawing) {
                    checkHit(event.x, event.y)
                    invalidate()
                }
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (isDrawing) {
                    val result = selectedIndices.joinToString("-")
                    selectedIndices.clear()
                    isDrawing = false
                    invalidate()
                    if (result.isNotEmpty()) {
                        onPatternComplete?.invoke(result)
                    }
                }
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    private fun checkHit(x: Float, y: Float) {
        val hitRadius = 48f
        dots.forEachIndexed { index, pt ->
            val dx = x - pt.x
            val dy = y - pt.y
            if (!selectedIndices.contains(index) && (dx * dx + dy * dy) <= hitRadius * hitRadius) {
                selectedIndices.add(index)
            }
        }
    }
}
