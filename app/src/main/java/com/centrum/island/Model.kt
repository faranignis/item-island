package com.centrum.island

import android.graphics.Bitmap
import android.os.SystemClock

enum class Kind { MEDIA, CALL, TIMER, CHARGING, RINGER, BLUETOOTH, NOTIF, FACEID, DND, LOW_BATTERY }

class ActionItem(val label: String, val action: () -> Unit)

/** Satu "aktivitas" yang bisa ditampilkan di pulau. */
class Live(val key: String, val kind: Kind) {
    var title: String = ""
    var subtitle: String = ""
    var appName: String = ""
    var emoji: String = ""
    var icon: Bitmap? = null
    var appIcon: Bitmap? = null
    var art: Bitmap? = null

    // musik
    var playing: Boolean = false
    var position: Long = 0L
    var duration: Long = 0L
    var positionAt: Long = SystemClock.elapsedRealtime()
    var speed: Float = 1f

    // timer / panggilan (basis waktu epoch ms)
    var whenMs: Long = 0L
    var countDown: Boolean = false
    var incoming: Boolean = false

    // baterai (untuk FACEID: 0 = memindai, 1 = berhasil)
    var level: Int = 0

    // timer yang dijeda: nilai yang dibekukan, -1 = berjalan
    var frozenMs: Long = -1L

    var actions: List<ActionItem> = emptyList()
    var onTap: (() -> Unit)? = null
    var onToggle: (() -> Unit)? = null
    var onPrev: (() -> Unit)? = null
    var onNext: (() -> Unit)? = null
    var accept: (() -> Unit)? = null
    var decline: (() -> Unit)? = null

    /** Aktivitas yang tetap ada selama masih berlangsung (musik, telepon, timer). */
    val persistent: Boolean
        get() = kind == Kind.MEDIA || kind == Kind.CALL || kind == Kind.TIMER

    val priority: Int
        get() = when (kind) {
            Kind.CALL -> 3
            Kind.TIMER -> 2
            Kind.MEDIA -> 1
            else -> 0
        }

    fun currentPosition(): Long {
        val max = if (duration > 0L) duration else Long.MAX_VALUE
        if (!playing) return position.coerceIn(0L, max)
        val p = position + ((SystemClock.elapsedRealtime() - positionAt) * speed).toLong()
        return p.coerceIn(0L, max)
    }

    fun timerMs(): Long {
        if (frozenMs >= 0L) return frozenMs
        val now = System.currentTimeMillis()
        return if (countDown) (whenMs - now).coerceAtLeast(0L) else (now - whenMs).coerceAtLeast(0L)
    }
}
