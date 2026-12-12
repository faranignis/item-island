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
