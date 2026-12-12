package com.example.mylauncher

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View

/**
 * Полоска жестов как на iPhone: 134x5 pt, белая, полностью скруглённая.
 * Свайп вверх по ней вызывает onSwipeUp.
 */
class HomeIndicatorView(ctx: Context) : View(ctx) {

    var onSwipeUp: (() -> Unit)? = null

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(235, 255, 255, 255)
    }
    private val rect = RectF()
    private var downY = 0f

    override fun onDraw(canvas: Canvas) {
        rect.set(0f, 0f, width.toFloat(), height.toFloat())
        val r = height / 2f
        canvas.drawRoundRect(rect, r, r, paint)
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downY = e.rawY
                alpha = 0.6f
                return true
            }
            MotionEvent.ACTION_UP -> {
                alpha = 1f
                if (downY - e.rawY > 60f * resources.displayMetrics.density) onSwipeUp?.invoke()
            }
            MotionEvent.ACTION_CANCEL -> alpha = 1f
        }
        return true
    }
}
