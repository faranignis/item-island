package com.centrum.island

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView

class MainActivity : Activity() {

    private lateinit var prefs: Prefs
    private lateinit var previewBox: FrameLayout
    private lateinit var island: IslandView
    private lateinit var a11yStatus: TextView
    private lateinit var notifStatus: TextView

    private val bg = Color.parseColor("#0B0B0D")
    private val card = Color.parseColor("#1C1C1E")

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density + 0.5f).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        setContentView(buildUi())
    }

    override fun onResume() {
        super.onResume()
        refreshStatus()
    }

    // ---------------------------------------------------------------- UI

    private fun label(t: String, sp: Float, color: Int, bold: Boolean = false): TextView {
        val v = TextView(this)
        v.text = t
        v.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
        v.setTextColor(color)
        if (bold) v.typeface = Typeface.DEFAULT_BOLD
        return v
    }

    private fun cardBox(): LinearLayout {
        val b = LinearLayout(this)
        b.orientation = LinearLayout.VERTICAL
        val g = GradientDrawable()
        g.setColor(card)
        g.cornerRadius = dp(20).toFloat()
        b.background = g
        b.setPadding(dp(16), dp(14), dp(16), dp(14))
        return b
    }

    private fun btn(t: String, fill: Int = Color.parseColor("#2C2C2E"), click: () -> Unit): Button {
        val b = Button(this)
        b.text = t
        b.isAllCaps = false
        b.setTextColor(Color.WHITE)
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        val g = GradientDrawable()
        g.setColor(fill)
        g.cornerRadius = dp(14).toFloat()
        b.background = g
        b.setOnClickListener { click() }
        return b
    }

    private fun gap(h: Int): View {
        val v = View(this)
        v.layoutParams = LinearLayout.LayoutParams(MP, dp(h))
        return v
    }

    private fun buildUi(): View {
        val scroll = ScrollView(this)
        scroll.setBackgroundColor(bg)
        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setPadding(dp(18), dp(40), dp(18), dp(32))
        scroll.addView(root, FrameLayout.LayoutParams(MP, WC))

        root.addView(label("Centrum", 30f, Color.WHITE, true))
        root.addView(label("Dynamic Island untuk Android 10 – 16", 14f, Pal.GRAY))
        root.addView(gap(16))

        // ---- pratinjau
        previewBox = FrameLayout(this)
        val pg = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(Color.parseColor("#2B2F4A"), Color.parseColor("#101018"))
        )
        pg.cornerRadius = dp(28).toFloat()
        previewBox.background = pg
        root.addView(previewBox, LinearLayout.LayoutParams(MP, dp(230)))

        island = IslandView(this, object : IslandView.Host {
            override fun resizeWindow(w: Int, h: Int, touchable: Boolean) {}
            override fun screenWidthPx(): Int {
                val w = previewBox.width
                return if (w > 0) w else resources.displayMetrics.widthPixels
            }
        }, prefs)
        val ilp = island.newLayoutParams()
        ilp.topMargin = dp(prefs.offsetYDp)
        previewBox.addView(island, ilp)
        previewBox.post { island.onConfig() }

        root.addView(gap(10))
        root.addView(label("Coba tampilannya (ketuk pulau untuk membuka/menutup):", 12f, Pal.GRAY))
        root.addView(gap(6))
        root.addView(demoRow(
            btn("🎵 Musik") { demoMusic() },
            btn("📞 Telepon") { demoCall() },
            btn("⏱ Timer") { demoTimer() }
        ))
        root.addView(demoRow(
            btn("⚡ Pengisian") { demoCharging() },
            btn("🔕 Senyap") { demoRinger() },
            btn("🎧 Bluetooth") { demoBluetooth() }
        ))
        root.addView(demoRow(
            btn("💬 Notifikasi") { demoNotif() },
            btn("🙂 Face ID") { demoFace() },
            btn("🌙 Fokus") { demoDnd() }
        ))
        root.addView(demoRow(
            btn("🪫 Lemah") { demoLowBattery() },
            btn("✕ Bersihkan", Color.parseColor("#3A1D1D")) { island.clearAll() },
            View(this)
        ))

        // ---- izin
        root.addView(gap(18))
        root.addView(label("Aktifkan", 18f, Color.WHITE, true))
        root.addView(gap(8))

        val c1 = cardBox()
        a11yStatus = label("", 13f, Pal.GRAY)
        c1.addView(label("1. Layanan aksesibilitas", 15f, Color.WHITE, true))
        c1.addView(a11yStatus)
        c1.addView(label("Dipakai hanya untuk menggambar pulau di atas layar.", 12f, Pal.GRAY))
        c1.addView(btn("Buka pengaturan aksesibilitas", Pal.BLUE) {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        })
        root.addView(c1, LinearLayout.LayoutParams(MP, WC))
        root.addView(gap(10))

        val c2 = cardBox()
        notifStatus = label("", 13f, Pal.GRAY)
        c2.addView(label("2. Akses notifikasi", 15f, Color.WHITE, true))
        c2.addView(notifStatus)
        c2.addView(label("Untuk musik, panggilan, timer, dan notifikasi.", 12f, Pal.GRAY))
        c2.addView(btn("Buka akses notifikasi", Pal.BLUE) {
            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        })
        root.addView(c2, LinearLayout.LayoutParams(MP, WC))
        root.addView(gap(10))

        val c3 = cardBox()
        c3.addView(label("3. Bluetooth & setelan terbatas", 15f, Color.WHITE, true))
        c3.addView(label(
            "Jika tombol di pengaturan abu-abu (APK dipasang manual), buka Info Aplikasi lalu pilih ⋮ → Izinkan setelan terbatas.",
            12f, Pal.GRAY
        ))
        c3.addView(btn("Buka info aplikasi") {
            val i = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
            i.data = Uri.parse("package:" + packageName)
            startActivity(i)
        })
        c3.addView(btn("Izinkan Bluetooth (nama perangkat)") {
            if (Build.VERSION.SDK_INT >= 31) {
                requestPermissions(arrayOf(Manifest.permission.BLUETOOTH_CONNECT), 1)
            }
        })
        root.addView(c3, LinearLayout.LayoutParams(MP, WC))

        // ---- bentuk
        root.addView(gap(18))
        root.addView(label("Bentuk & posisi", 18f, Color.WHITE, true))
        root.addView(gap(8))
        val c4 = cardBox()
        slider(c4, "Lebar pil", 70, 220, prefs.idleWidthDp) { prefs.idleWidthDp = it; onShapeChanged() }
        slider(c4, "Tinggi pil", 22, 50, prefs.idleHeightDp) { prefs.idleHeightDp = it; onShapeChanged() }
        slider(c4, "Jarak dari atas", 0, 60, prefs.offsetYDp) { prefs.offsetYDp = it; onShapeChanged() }
        root.addView(c4, LinearLayout.LayoutParams(MP, WC))

        // ---- fitur
        root.addView(gap(18))
        root.addView(label("Fitur", 18f, Color.WHITE, true))
        root.addView(gap(8))
        val c5 = cardBox()
        toggle(c5, "Selalu tampilkan pil", prefs.alwaysShow) { prefs.alwaysShow = it }
        toggle(c5, "Outline tipis (untuk wallpaper gelap)", prefs.outlineEnabled) { prefs.outlineEnabled = it }
        toggle(c5, "Musik", prefs.mediaEnabled) { prefs.mediaEnabled = it }
        toggle(c5, "Panggilan telepon", prefs.callEnabled) { prefs.callEnabled = it }
        toggle(c5, "Timer & stopwatch", prefs.timerEnabled) { prefs.timerEnabled = it }
        toggle(c5, "Pengisian daya & baterai lemah", prefs.chargingEnabled) { prefs.chargingEnabled = it }
        toggle(c5, "Mode dering / senyap", prefs.ringerEnabled) { prefs.ringerEnabled = it }
        toggle(c5, "Bluetooth tersambung", prefs.btEnabled) { prefs.btEnabled = it }
        toggle(c5, "Animasi Face ID saat buka kunci", prefs.faceEnabled) { prefs.faceEnabled = it }
        toggle(c5, "Jangan Ganggu", prefs.dndEnabled) { prefs.dndEnabled = it }
        toggle(c5, "Notifikasi", prefs.notifEnabled) { prefs.notifEnabled = it }
        toggle(c5, "Notifikasi ringkas (ikon aplikasi saja)", prefs.notifCompact) { prefs.notifCompact = it }
        root.addView(c5, LinearLayout.LayoutParams(MP, WC))

        root.addView(gap(14))
        root.addView(label(
            "Tips HyperOS/MIUI: set Hemat Baterai → Tanpa batasan, dan aktifkan Mulai otomatis untuk Centrum supaya layanan tidak dimatikan sistem.",
            12f, Pal.GRAY
        ))
        return scroll
    }

    private fun demoRow(a: View, b: View, c: View): View {
        val r = LinearLayout(this)
        r.orientation = LinearLayout.HORIZONTAL
        for (v in listOf(a, b, c)) {
            val lp = LinearLayout.LayoutParams(0, dp(46), 1f)
            lp.setMargins(dp(3), dp(3), dp(3), dp(3))
            r.addView(v, lp)
        }
        return r
    }

    private fun slider(parent: LinearLayout, name: String, min: Int, max: Int, value: Int, onChange: (Int) -> Unit) {
        val tv = label(name + ": " + value + " dp", 13f, Color.WHITE)
        val sb = SeekBar(this)
        sb.max = max - min
        sb.progress = value - min
        sb.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) {
                val v = p + min
                tv.text = name + ": " + v + " dp"
                if (fromUser) onChange(v)
            }

            override fun onStartTrackingTouch(s: SeekBar?) {}
            override fun onStopTrackingTouch(s: SeekBar?) {}
        })
        parent.addView(tv)
        parent.addView(sb, LinearLayout.LayoutParams(MP, WC))
    }

    private fun toggle(parent: LinearLayout, name: String, value: Boolean, onChange: (Boolean) -> Unit) {
        val s = Switch(this)
        s.text = name
        s.setTextColor(Color.WHITE)
        s.isChecked = value
        s.setOnCheckedChangeListener { _, checked ->
            onChange(checked)
            island.onConfig()
            IslandBus.configChanged()
        }
        parent.addView(s, LinearLayout.LayoutParams(MP, dp(46)))
    }

    private fun onShapeChanged() {
        val lp = island.layoutParams as? FrameLayout.LayoutParams
        if (lp != null) {
            lp.topMargin = dp(prefs.offsetYDp)
            island.layoutParams = lp
        }
        island.onConfig()
        IslandBus.configChanged()
    }

    private fun refreshStatus() {
        val enabledA11y = Settings.Secure.getString(contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
        val a = enabledA11y != null && enabledA11y.contains(packageName + "/")
        a11yStatus.text = if (a) "✓ Aktif" else "✗ Belum aktif"
        a11yStatus.setTextColor(if (a) Pal.GREEN else Pal.ORANGE)

        val enabledNotif = Settings.Secure.getString(contentResolver, "enabled_notification_listeners")
        val n = enabledNotif != null && enabledNotif.contains(packageName)
        notifStatus.text = if (n) "✓ Aktif" else "✗ Belum aktif"
        notifStatus.setTextColor(if (n) Pal.GREEN else Pal.ORANGE)
    }

    // ---------------------------------------------------------------- demo

    private fun demoArt(c1: String, c2: String): Bitmap {
        val b = Bitmap.createBitmap(192, 192, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.shader = LinearGradient(0f, 0f, 192f, 192f, Color.parseColor(c1), Color.parseColor(c2), Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, 192f, 192f, p)
        return b
    }

    private fun demoMusic() {
        val songs = listOf(
            Triple("Midnight City", "M83", demoArt("#FF375F", "#5E5CE6")),
            Triple("Blinding Lights", "The Weeknd", demoArt("#FF9F0A", "#FF375F"))
        )
        val l = Live("media", Kind.MEDIA)
        var idx = 0
        fun load() {
            l.title = songs[idx].first
            l.subtitle = songs[idx].second
            l.art = songs[idx].third
            l.duration = 243000L
            l.position = 62000L
            l.positionAt = SystemClock.elapsedRealtime()
        }
        load()
        l.playing = true
        l.onToggle = {
            val p = l.currentPosition()
            l.playing = !l.playing
            l.position = p
            l.positionAt = SystemClock.elapsedRealtime()
            island.onSubmit(l)
        }
        l.onNext = {
            idx = (idx + 1) % songs.size
            load()
            island.onSubmit(l)
        }
        l.onPrev = {
            idx = (idx + songs.size - 1) % songs.size
            load()
            island.onSubmit(l)
        }
        island.onSubmit(l)
    }

    private fun demoCall() {
        val l = Live("call", Kind.CALL)
        l.title = "Rina"
        l.subtitle = "Panggilan masuk"
        l.incoming = true
        l.accept = {
            l.incoming = false
            l.subtitle = ""
            l.whenMs = System.currentTimeMillis()
            island.onSubmit(l)
        }
        l.decline = { island.onRemove("call") }
        island.onSubmit(l)
    }

    private fun demoTimer() {
        val l = Live("timer:demo", Kind.TIMER)
        l.title = "Timer"
        l.countDown = true
        l.whenMs = System.currentTimeMillis() + 5L * 60L * 1000L
        fun actions() {
            val paused = l.frozenMs >= 0L
            l.actions = listOf(
                ActionItem(if (paused) "Lanjut" else "Jeda") {
                    if (l.frozenMs >= 0L) {
                        l.whenMs = System.currentTimeMillis() + l.frozenMs
                        l.frozenMs = -1L
                    } else {
                        l.frozenMs = l.timerMs()
                    }
                    actions()
                    island.onSubmit(l)
                },
                ActionItem("Batal") { island.onRemove("timer:demo") }
            )
        }
        actions()
        island.onSubmit(l)
    }

    private fun demoFace() {
        val l = Live("faceid", Kind.FACEID)
        island.onSubmit(l)
        island.postDelayed({
            val ok = Live("faceid", Kind.FACEID)
            ok.level = 1
            island.onSubmit(ok)
        }, 1700L)
    }

    private fun demoDnd() {
        val l = Live("dnd", Kind.DND)
        l.playing = true
        island.onSubmit(l)
    }

    private fun demoLowBattery() {
        val l = Live("lowbattery", Kind.LOW_BATTERY)
        l.level = 20
        island.onSubmit(l)
    }

    private fun demoCharging() {
        val l = Live("charging", Kind.CHARGING)
        l.level = 82
        l.title = "Mengisi daya"
        island.onSubmit(l)
    }

    private fun demoRinger() {
        val l = Live("ringer", Kind.RINGER)
        l.title = "Senyap"
        l.subtitle = "Mode dering"
        l.emoji = "silent"
        island.onSubmit(l)
    }

    private fun demoBluetooth() {
        val l = Live("bt", Kind.BLUETOOTH)
        l.title = "Headset Centrum"
        l.subtitle = "Tersambung"
        island.onSubmit(l)
    }

    private fun demoNotif() {
        val l = Live("notif", Kind.NOTIF)
        l.appName = "Pesan"
        l.appIcon = Util.toBitmap(packageManager.getApplicationIcon(packageName), 96)
        l.title = "Rina"
        l.subtitle = "Besok jadi ketemu jam 3 sore di kafe biasa?"
        island.onSubmit(l)
    }
}
