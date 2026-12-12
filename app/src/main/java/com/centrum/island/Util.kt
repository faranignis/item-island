package com.centrum.island

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.view.ViewGroup
import java.util.Locale

const val MP = ViewGroup.LayoutParams.MATCH_PARENT
const val WC = ViewGroup.LayoutParams.WRAP_CONTENT

object Pal {
    val WHITE: Int = Color.WHITE
    val GRAY: Int = Color.parseColor("#8E8E93")
    val LIGHT: Int = Color.parseColor("#D1D1D6")
    val SURFACE: Int = Color.parseColor("#2C2C2E")
    val GREEN: Int = Color.parseColor("#30D158")
    val RED: Int = Color.parseColor("#FF453A")
    val ORANGE: Int = Color.parseColor("#FF9F0A")
    val BLUE: Int = Color.parseColor("#0A84FF")
    val PINK: Int = Color.parseColor("#FF375F")
    val PURPLE: Int = Color.parseColor("#5E5CE6")
    val LIME: Int = Color.parseColor("#B6FF7A")
    val LIME_SOFT: Int = Color.parseColor("#8FCB68")
    val LIME_DIM: Int = Color.parseColor("#2F6B1F")
    val YELLOW: Int = Color.parseColor("#FFF04D")
    val PURPLE_TEXT: Int = Color.parseColor("#7D7AFF")
    val ORANGE_DIM: Int = Color.parseColor("#5C3D0A")
}

object Util {
    fun toBitmap(d: Drawable?, size: Int): Bitmap? {
        if (d == null) return null
        return try {
            val b = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            val c = Canvas(b)
            d.setBounds(0, 0, size, size)
            d.draw(c)
            b
        } catch (e: Exception) {
            null
        }
    }

    /** Warna rata-rata sampul album, dicerahkan supaya terbaca di latar hitam. */
    fun accent(b: Bitmap?, fallback: Int): Int {
        if (b == null) return fallback
        return try {
            val one = Bitmap.createScaledBitmap(b, 1, 1, true)
            val hsv = FloatArray(3)
            android.graphics.Color.colorToHSV(one.getPixel(0, 0), hsv)
            if (hsv[1] < 0.15f) return fallback
            hsv[1] = hsv[1].coerceAtLeast(0.45f)
            hsv[2] = hsv[2].coerceAtLeast(0.9f)
            android.graphics.Color.HSVToColor(hsv)
        } catch (e: Exception) {
            fallback
        }
    }

    /** 00:00 atau 0:00:00 */
    fun clock(ms: Long): String {
        val s = ms / 1000L
        val h = s / 3600L
        val m = (s % 3600L) / 60L
        val sec = s % 60L
        return if (h > 0L) String.format(Locale.US, "%d:%02d:%02d", h, m, sec)
        else String.format(Locale.US, "%02d:%02d", m, sec)
    }

    /** m:ss untuk durasi lagu */
    fun mmss(ms: Long): String {
        val s = (ms / 1000L).coerceAtLeast(0L)
        return String.format(Locale.US, "%d:%02d", s / 60L, s % 60L)
    }
}
