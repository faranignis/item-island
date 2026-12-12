package com.centrum.island

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.os.SystemClock
import android.view.View
import kotlin.math.abs
import kotlin.math.sin

/** Batang equalizer kecil yang bergoyang saat musik diputar. */
class EqView(ctx: Context, private val active: Boolean, barColor: Int) : View(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)

    init {
        p.color = barColor
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val n = 4
        val bar = w / (n * 2f - 1f)
        val t = SystemClock.uptimeMillis() / 170.0
        for (i in 0 until n) {
            val f = if (active) 0.3f + 0.7f * abs(sin(t + i * 1.7)).toFloat() else 0.2f
            val bh = h * f
            val x = i * bar * 2f
            c.drawRoundRect(x, (h - bh) / 2f, x + bar, (h + bh) / 2f, bar / 2f, bar / 2f, p)
        }
        if (active) postInvalidateOnAnimation()
    }
}

/** Bar progres lagu. */
class ProgressView(ctx: Context, private val frac: () -> Float) : View(ctx) {
    private val track = Paint(Paint.ANTI_ALIAS_FLAG)
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()

    init {
        track.color = Color.argb(70, 255, 255, 255)
        fill.color = Color.WHITE
    }

    override fun onDraw(c: Canvas) {
        val th = resources.displayMetrics.density * 5f
        val top = (height - th) / 2f
        rect.set(0f, top, width.toFloat(), top + th)
        c.drawRoundRect(rect, th / 2f, th / 2f, track)
        val f = frac().coerceIn(0f, 1f)
        rect.set(0f, top, width * f, top + th)
        c.drawRoundRect(rect, th / 2f, th / 2f, fill)
    }
}

/** Ikon baterai dengan isi sesuai persentase. */
class BatteryView(ctx: Context, private val level: Int) : View(ctx) {
    private val outline = Paint(Paint.ANTI_ALIAS_FLAG)
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()

    init {
        outline.style = Paint.Style.STROKE
        outline.color = Color.argb(140, 255, 255, 255)
        fill.color = Color.parseColor("#30D158")
    }

    override fun onDraw(c: Canvas) {
        val d = resources.displayMetrics.density
        outline.strokeWidth = 1.6f * d
        val nub = 3f * d
        val body = width - nub
        val r = 6f * d
        rect.set(outline.strokeWidth / 2f, outline.strokeWidth / 2f, body - outline.strokeWidth / 2f, height - outline.strokeWidth / 2f)
        c.drawRoundRect(rect, r, r, outline)
        val pad = 3f * d
        val f = (level.coerceIn(0, 100)) / 100f
        rect.set(pad, pad, pad + (body - pad * 2f) * f, height - pad)
        c.drawRoundRect(rect, r - 2f * d, r - 2f * d, fill)
        rect.set(body, height * 0.35f, width.toFloat(), height * 0.65f)
        c.drawRoundRect(rect, 1.5f * d, 1.5f * d, fill)
    }
}
