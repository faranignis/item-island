package com.centrum.island

import android.animation.TimeInterpolator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
import android.graphics.RectF
import android.os.SystemClock
import android.view.View
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.sqrt

/** Ikon vektor yang digambar sendiri di grid 24 x 24, dengan lingkaran latar opsional. */
class IconView(
    ctx: Context,
    private val glyph: Glyph,
    private val tint: Int,
    private val circle: Int = 0,
    private val scale: Float = if (circle != 0) 0.56f else 1f
) : View(ctx) {

    enum class Glyph {
        PHONE, PHONE_END, PAUSE, PLAY, NEXT, PREV, CLOSE, MOON,
        BELL, BELL_OFF, VIBRATE, EARBUDS, OUTPUT, MUSIC, BOLT
    }

    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private val rect = RectF()

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val s = minOf(w, h)
        if (circle != 0) {
            p.style = Paint.Style.FILL
            p.color = circle
            c.drawCircle(w / 2f, h / 2f, s / 2f, p)
        }
        val g = s * scale
        c.save()
        c.translate((w - g) / 2f, (h - g) / 2f)
        c.scale(g / 24f, g / 24f)
        p.color = tint
        p.style = Paint.Style.FILL
        p.strokeCap = Paint.Cap.ROUND
        p.strokeJoin = Paint.Join.ROUND
        path.reset()
        when (glyph) {
            Glyph.PHONE -> phone(c)
            Glyph.PHONE_END -> {
                c.rotate(135f, 12f, 12f)
                phone(c)
            }
            Glyph.PAUSE -> {
                c.drawRoundRect(5f, 3f, 10f, 21f, 1.6f, 1.6f, p)
                c.drawRoundRect(14f, 3f, 19f, 21f, 1.6f, 1.6f, p)
            }
            Glyph.PLAY -> triangle(c, 6f, 3f, 21f, 12f, 21f)
            Glyph.NEXT -> {
                triangle(c, 1f, 5f, 12.5f, 12f, 19f)
                triangle(c, 12f, 5f, 23.5f, 12f, 19f)
            }
            Glyph.PREV -> {
                c.scale(-1f, 1f, 12f, 12f)
                triangle(c, 1f, 5f, 12.5f, 12f, 19f)
                triangle(c, 12f, 5f, 23.5f, 12f, 19f)
            }
            Glyph.CLOSE -> {
                stroke(2.8f)
                c.drawLine(5f, 5f, 19f, 19f, p)
                c.drawLine(19f, 5f, 5f, 19f, p)
            }
            Glyph.MOON -> {
                path.addCircle(11f, 13f, 10f, Path.Direction.CW)
                val bite = Path()
                bite.addCircle(17.5f, 7.5f, 8.5f, Path.Direction.CW)
                path.op(bite, Path.Op.DIFFERENCE)
                c.drawPath(path, p)
            }
            Glyph.BELL -> bell(c)
            Glyph.BELL_OFF -> {
                bell(c)
                stroke(4.5f)
                p.color = if (circle != 0) circle else Color.BLACK
                c.drawLine(3f, 2f, 21f, 22f, p)
                stroke(2f)
                p.color = tint
                c.drawLine(3f, 2f, 21f, 22f, p)
            }
            Glyph.VIBRATE -> {
                c.drawRoundRect(7f, 3f, 17f, 21f, 2.5f, 2.5f, p)
                stroke(2f)
                c.drawLine(3.5f, 8f, 3.5f, 16f, p)
                c.drawLine(20.5f, 8f, 20.5f, 16f, p)
            }
            Glyph.EARBUDS -> {
                c.drawCircle(6.5f, 7f, 4.5f, p)
                c.drawRoundRect(7.5f, 7f, 11f, 21f, 1.7f, 1.7f, p)
                c.drawCircle(17.5f, 7f, 4.5f, p)
                c.drawRoundRect(13f, 7f, 16.5f, 21f, 1.7f, 1.7f, p)
            }
            Glyph.OUTPUT -> {
                stroke(1.8f)
                rect.set(2f, 2f, 22f, 22f)
                c.drawArc(rect, 135f, 270f, false, p)
                rect.set(6.5f, 6.5f, 17.5f, 17.5f)
                c.drawArc(rect, 135f, 270f, false, p)
                p.style = Paint.Style.FILL
                path.moveTo(12f, 13f)
                path.lineTo(18f, 22f)
                path.lineTo(6f, 22f)
                path.close()
                c.drawPath(path, p)
            }
            Glyph.MUSIC -> {
                c.drawCircle(7f, 18f, 3.6f, p)
                c.drawCircle(18f, 16f, 3.6f, p)
                stroke(2.2f)
                c.drawLine(9.6f, 18f, 9.6f, 5f, p)
                c.drawLine(20.6f, 16f, 20.6f, 3f, p)
                c.drawLine(9.6f, 5f, 20.6f, 3f, p)
            }
            Glyph.BOLT -> {
                path.moveTo(14f, 1f)
                path.lineTo(4f, 14f)
                path.lineTo(11f, 14f)
                path.lineTo(10f, 23f)
                path.lineTo(20f, 10f)
                path.lineTo(13f, 10f)
                path.close()
                c.drawPath(path, p)
            }
        }
        c.restore()
    }

    private fun stroke(width: Float) {
        p.style = Paint.Style.STROKE
        p.strokeWidth = width
    }

    private fun triangle(c: Canvas, left: Float, top: Float, right: Float, mid: Float, bottom: Float) {
        path.reset()
        path.moveTo(left, top)
        path.lineTo(right, mid)
        path.lineTo(left, bottom)
        path.close()
        c.drawPath(path, p)
    }

    private fun phone(c: Canvas) {
        path.moveTo(6.6f, 10.8f)
        path.cubicTo(8.0f, 13.6f, 10.4f, 15.9f, 13.2f, 17.4f)
        path.lineTo(15.4f, 15.2f)
        path.cubicTo(15.7f, 14.9f, 16.1f, 14.8f, 16.4f, 15.0f)
        path.cubicTo(17.5f, 15.4f, 18.7f, 15.6f, 20.0f, 15.6f)
        path.cubicTo(20.6f, 15.6f, 21.0f, 16.0f, 21.0f, 16.6f)
        path.lineTo(21.0f, 20.0f)
        path.cubicTo(21.0f, 20.6f, 20.6f, 21.0f, 20.0f, 21.0f)
        path.cubicTo(10.6f, 21.0f, 3.0f, 13.4f, 3.0f, 4.0f)
        path.cubicTo(3.0f, 3.4f, 3.4f, 3.0f, 4.0f, 3.0f)
        path.lineTo(7.5f, 3.0f)
        path.cubicTo(8.1f, 3.0f, 8.5f, 3.4f, 8.5f, 4.0f)
        path.cubicTo(8.5f, 5.3f, 8.7f, 6.5f, 9.1f, 7.6f)
        path.cubicTo(9.2f, 7.9f, 9.1f, 8.3f, 8.9f, 8.6f)
        path.close()
        c.drawPath(path, p)
    }

    private fun bell(c: Canvas) {
        path.reset()
        path.moveTo(12f, 3f)
        path.cubicTo(8f, 3f, 6f, 6f, 6f, 10f)
        path.lineTo(6f, 14f)
        path.lineTo(3.5f, 18f)
        path.lineTo(20.5f, 18f)
        path.lineTo(18f, 14f)
        path.lineTo(18f, 10f)
        path.cubicTo(18f, 6f, 16f, 3f, 12f, 3f)
        path.close()
        p.style = Paint.Style.FILL
        c.drawPath(path, p)
        c.drawCircle(12f, 20.5f, 2.2f, p)
    }
}

/** Gelombang suara tipis seperti di gambar; bergerak saat aktif. */
class WaveView(ctx: Context, private val active: Boolean, barColor: Int) : View(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)

    init {
        p.color = barColor
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val d = resources.displayMetrics.density
        val bar = 2f * d
        val step = 3.4f * d
        val n = maxOf(1, ((w + step - bar) / step).toInt())
        val t = SystemClock.uptimeMillis() / 160.0
        for (i in 0 until n) {
            val envelope = 0.35f + 0.65f * sin(Math.PI * (i + 0.5) / n).toFloat()
            val f = if (active) {
                envelope * (0.2f + 0.8f * abs(sin(t + i * 2.3) * cos(t * 0.6 + i * 0.9)).toFloat())
            } else 0.12f
            val bh = maxOf(bar, h * f)
            val x = i * step
            c.drawRoundRect(x, (h - bh) / 2f, x + bar, (h + bh) / 2f, bar / 2f, bar / 2f, p)
        }
        if (active) postInvalidateOnAnimation()
    }
}

/** Kurva pegas teredam: mulai lembut, lalu memantul tipis sebelum diam. */
class Spring(private val damping: Float, private val freq: Float, durationMs: Long) : TimeInterpolator {
    private val seconds = durationMs / 1000f
    private val end = raw(seconds)

    private fun raw(t: Float): Float {
        val decay = damping * freq
        val wd = freq * sqrt(1f - damping * damping)
        return 1f - exp(-decay * t) * (cos(wd * t) + decay / wd * sin(wd * t))
    }

    override fun getInterpolation(input: Float): Float = raw(input * seconds) / end
}

/** Bar progres lagu. */
class ProgressView(ctx: Context, private val frac: () -> Float) : View(ctx) {
    private val track = Paint(Paint.ANTI_ALIAS_FLAG)
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()

    init {
        track.color = Color.argb(55, 255, 255, 255)
        fill.color = Color.argb(190, 255, 255, 255)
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

/** Garis tebal dengan titik ujung dan penanda posisi yang bercahaya (gaya peta kereta). */
class TrackView(ctx: Context, private val frac: () -> Float) : View(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()

    override fun onDraw(c: Canvas) {
        val d = resources.displayMetrics.density
        val th = 18f * d
        val cy = height / 2f
        val f = frac().coerceIn(0f, 1f)
        val first = th / 2f
        val last = width - th / 2f
        val x = first + (last - first) * f

        p.color = Pal.LIME_DIM
        rect.set(0f, cy - th / 2f, width.toFloat(), cy + th / 2f)
        c.drawRoundRect(rect, th / 2f, th / 2f, p)
        p.color = Pal.LIME
        rect.set(0f, cy - th / 2f, x + th / 2f, cy + th / 2f)
        c.drawRoundRect(rect, th / 2f, th / 2f, p)

        p.color = Color.BLACK
        c.drawCircle(first, cy, 4f * d, p)
        c.drawCircle(last, cy, 4f * d, p)

        p.color = Pal.LIME
        p.alpha = 90
        c.drawCircle(x, cy, 12f * d, p)
        p.alpha = 255
        c.drawCircle(x, cy, 10f * d, p)
        p.color = Color.WHITE
        c.drawCircle(x, cy, 6f * d, p)

        if (f < 1f) postInvalidateOnAnimation()
    }
}

/** Baterai berbentuk kapsul dengan isi sesuai persentase. */
class BatteryView(ctx: Context, private val level: Int, private val color: Int) : View(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val clip = Path()
    private val rect = RectF()

    override fun onDraw(c: Canvas) {
        val nub = width * 0.09f
        val body = width - nub
        val r = height * 0.32f
        p.color = color
        p.alpha = 90
        rect.set(0f, 0f, body - nub * 0.4f, height.toFloat())
        c.drawRoundRect(rect, r, r, p)
        c.save()
        clip.reset()
        clip.addRoundRect(rect, r, r, Path.Direction.CW)
        c.clipPath(clip)
        p.alpha = 255
        c.drawRect(0f, 0f, rect.width() * level.coerceIn(0, 100) / 100f, height.toFloat(), p)
        c.restore()
        p.alpha = 90
        rect.set(body, height * 0.32f, width.toFloat(), height * 0.68f)
        c.drawRoundRect(rect, nub / 2f, nub / 2f, p)
    }
}

/** Cincin kecil penunjuk sisa timer. */
class RingView(ctx: Context, private val color: Int, private val frac: () -> Float) : View(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()

    override fun onDraw(c: Canvas) {
        val sw = minOf(width, height) * 0.14f
        rect.set(sw / 2f, sw / 2f, width - sw / 2f, height - sw / 2f)
        p.style = Paint.Style.STROKE
        p.strokeWidth = sw
        p.strokeCap = Paint.Cap.ROUND
        p.color = color
        p.alpha = 70
        c.drawOval(rect, p)
        p.alpha = 255
        c.drawArc(rect, -90f, 360f * frac().coerceIn(0f, 1f), false, p)
    }
}

/**
 * Animasi ala Face ID: bingkai sudut + wajah -> cincin berputar -> centang.
 * Hanya visual; pengenalan wajah / buka kunci tetap dilakukan oleh Android.
 */
class FaceIdView(ctx: Context) : View(ctx) {
    private val green = Color.parseColor("#30D158")
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()
    private val path = Path()
    private val part = Path()
    private val born = SystemClock.uptimeMillis()
    private var okAt = 0L

    init {
        p.style = Paint.Style.STROKE
        p.strokeCap = Paint.Cap.ROUND
        p.strokeJoin = Paint.Join.ROUND
    }

    fun succeed() {
        if (okAt != 0L) return
        // beri waktu minimal supaya animasi pindai sempat terlihat
        okAt = maxOf(SystemClock.uptimeMillis(), born + 650L)
        invalidate()
    }

    override fun onDraw(c: Canvas) {
        val now = SystemClock.uptimeMillis()
        val s = minOf(width, height).toFloat()
        c.save()
        c.translate((width - s) / 2f, (height - s) / 2f)
        c.scale(s / 100f, s / 100f)
        val done = okAt != 0L && now >= okAt
        if (done) drawSuccess(c, now - okAt) else drawScan(c, now - born)
        c.restore()
        if (!done || now - okAt < 600L) postInvalidateOnAnimation()
    }

    private fun drawScan(c: Canvas, t: Long) {
        p.color = green
        p.strokeWidth = 5f
        // fase 1: wajah di dalam bingkai, fase 2: cincin berputar
        val spin = ((t - 700L) / 250f).coerceIn(0f, 1f)
        if (spin < 1f) {
            p.alpha = (255 * (1f - spin)).toInt()
            val pop = (t / 220f).coerceIn(0f, 1f)
            c.save()
            c.scale(0.8f + 0.2f * pop, 0.8f + 0.2f * pop, 50f, 50f)
            corners(c)
            face(c, sin(t / 180.0).toFloat() * 3f)
            c.restore()
        }
        if (spin > 0f) {
            p.alpha = (255 * spin).toInt()
            val a = (t * 0.36f) % 360f
            for (i in 0 until 3) {
                val tilt = abs(cos(t / 260.0 + i * 1.05)).toFloat()
                c.save()
                c.rotate(i * 60f + a * 0.5f, 50f, 50f)
                rect.set(12f, 50f - 38f * tilt, 88f, 50f + 38f * tilt)
                c.drawArc(rect, a + i * 120f, 250f, false, p)
                c.restore()
            }
        }
    }

    private fun drawSuccess(c: Canvas, t: Long) {
        p.color = green
        p.alpha = 255
        p.strokeWidth = 6f
        val ring = (t / 300f).coerceIn(0f, 1f)
        rect.set(14f, 14f, 86f, 86f)
        c.drawArc(rect, -90f, 360f * ring, false, p)
        val tick = ((t - 180L) / 260f).coerceIn(0f, 1f)
        if (tick > 0f) {
            path.reset()
            path.moveTo(33f, 51f)
            path.lineTo(45f, 63f)
            path.lineTo(68f, 39f)
            val pm = PathMeasure(path, false)
            part.reset()
            pm.getSegment(0f, pm.length * tick, part, true)
            c.drawPath(part, p)
        }
    }

    private fun corners(c: Canvas) {
        for (i in 0 until 4) {
            c.save()
            c.rotate(i * 90f, 50f, 50f)
            path.reset()
            path.moveTo(15f, 34f)
            path.lineTo(15f, 27f)
            path.quadTo(15f, 15f, 27f, 15f)
            path.lineTo(34f, 15f)
            c.drawPath(path, p)
            c.restore()
        }
    }

    private fun face(c: Canvas, dx: Float) {
        c.save()
        c.translate(dx, 0f)
        c.drawLine(35f, 36f, 35f, 43f, p)
        c.drawLine(65f, 36f, 65f, 43f, p)
        path.reset()
        path.moveTo(51f, 36f)
        path.lineTo(51f, 54f)
        path.lineTo(46f, 56f)
        c.drawPath(path, p)
        path.reset()
        path.moveTo(35f, 66f)
        path.quadTo(50f, 77f, 65f, 66f)
        c.drawPath(path, p)
        c.restore()
    }
}
