package com.centrum.island

import android.content.Context

class Prefs(ctx: Context) {
    private val sp = ctx.applicationContext.getSharedPreferences("centrum", Context.MODE_PRIVATE)

    private fun i(k: String, d: Int): Int = sp.getInt(k, d)
    private fun b(k: String, d: Boolean): Boolean = sp.getBoolean(k, d)
    private fun putI(k: String, v: Int) { sp.edit().putInt(k, v).apply() }
    private fun putB(k: String, v: Boolean) { sp.edit().putBoolean(k, v).apply() }

    // Bentuk & posisi pulau (dalam dp)
    var idleWidthDp: Int
        get() = i("idleW", 118)
        set(v) { putI("idleW", v) }

    var idleHeightDp: Int
        get() = i("idleH", 34)
        set(v) { putI("idleH", v) }

    var offsetYDp: Int
        get() = i("offY", 10)
        set(v) { putI("offY", v) }

    // Tampilkan pil hitam terus-menerus (berguna di HP tanpa lubang kamera di tengah)
    var alwaysShow: Boolean
        get() = b("always", true)
        set(v) { putB("always", v) }

    // Garis tepi tipis supaya pulau tetap terlihat di wallpaper gelap
    var outlineEnabled: Boolean
        get() = b("outline", true)
        set(v) { putB("outline", v) }

    // Model notifikasi: true = ringkas (ikon aplikasi saja), false = kartu penuh
    var notifCompact: Boolean
        get() = b("notifCompact", false)
        set(v) { putB("notifCompact", v) }

    var mediaEnabled: Boolean
        get() = b("media", true)
        set(v) { putB("media", v) }

    var callEnabled: Boolean
        get() = b("call", true)
        set(v) { putB("call", v) }

    var timerEnabled: Boolean
        get() = b("timer", true)
        set(v) { putB("timer", v) }

    var chargingEnabled: Boolean
        get() = b("charging", true)
        set(v) { putB("charging", v) }

    var ringerEnabled: Boolean
        get() = b("ringer", true)
        set(v) { putB("ringer", v) }

    var btEnabled: Boolean
        get() = b("bt", true)
        set(v) { putB("bt", v) }

    var faceEnabled: Boolean
        get() = b("face", true)
        set(v) { putB("face", v) }

    var dndEnabled: Boolean
        get() = b("dnd", true)
        set(v) { putB("dnd", v) }

    var notifEnabled: Boolean
        get() = b("notif", true)
        set(v) { putB("notif", v) }
}
