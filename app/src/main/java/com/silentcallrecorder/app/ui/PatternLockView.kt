package com.silentcallrecorder.app.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import androidx.core.content.ContextCompat
import com.silentcallrecorder.app.R
import kotlin.math.hypot

class PatternLockView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    var onPatternComplete: ((String) -> Unit)? = null

    private val selectedDots = mutableListOf<Int>()
    private var currentX = -1f
    private var currentY = -1f
    private var isDrawing = false

    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.text_muted_silver)
        style = Paint.Style.FILL
    }

    private val activeDotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.accent_soft_teal)
        style = Paint.Style.FILL
    }

    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.border_subtle)
        style = Paint.Style.STROKE
        strokeWidth = 4f
    }

    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.accent_soft_teal)
        style = Paint.Style.STROKE
        strokeWidth = 8f
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val size = minOf(
            MeasureSpec.getSize(widthMeasureSpec),
            MeasureSpec.getSize(heightMeasureSpec)
        ).coerceAtLeast(300)
        setMeasuredDimension(size, size)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cellSize = width / 3f
        val dotRadius = cellSize * 0.10f
        val ringRadius = cellSize * 0.24f

        if (selectedDots.isNotEmpty()) {
            for (i in 0 until selectedDots.size - 1) {
                val (x1, y1) = getDotCenter(selectedDots[i], cellSize)
                val (x2, y2) = getDotCenter(selectedDots[i + 1], cellSize)
                canvas.drawLine(x1, y1, x2, y2, linePaint)
            }
            if (isDrawing && currentX >= 0f && currentY >= 0f) {
                val (lastX, lastY) = getDotCenter(selectedDots.last(), cellSize)
                canvas.drawLine(lastX, lastY, currentX, currentY, linePaint)
            }
        }

        for (index in 0 until 9) {
            val (cx, cy) = getDotCenter(index, cellSize)
            val isSelected = selectedDots.contains(index)
            canvas.drawCircle(cx, cy, ringRadius, ringPaint)
            canvas.drawCircle(cx, cy, dotRadius, if (isSelected) activeDotPaint else dotPaint)
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val cellSize = width / 3f
        val hitRadius = cellSize * 0.30f

        when (event.action) {
            MotionEvent.ACTION_DOWN -> {
                selectedDots.clear()
                isDrawing = true
                currentX = event.x
                currentY = event.y
                checkHit(event.x, event.y, cellSize, hitRadius)
                invalidate()
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                currentX = event.x
                currentY = event.y
                checkHit(event.x, event.y, cellSize, hitRadius)
                invalidate()
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                isDrawing = false
                if (selectedDots.isNotEmpty()) {
                    val sequence = selectedDots.joinToString("") { (it + 1).toString() }
                    onPatternComplete?.invoke(sequence)
                }
                selectedDots.clear()
                invalidate()
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    private fun checkHit(x: Float, y: Float, cellSize: Float, hitRadius: Float) {
        for (index in 0 until 9) {
            if (selectedDots.contains(index)) continue
            val (cx, cy) = getDotCenter(index, cellSize)
            if (hypot((x - cx).toDouble(), (y - cy).toDouble()) <= hitRadius) {
                selectedDots.add(index)
            }
        }
    }

    private fun getDotCenter(index: Int, cellSize: Float): Pair<Float, Float> {
        val row = index / 3
        val col = index % 3
        return Pair(col * cellSize + cellSize / 2f, row * cellSize + cellSize / 2f)
    }
}
