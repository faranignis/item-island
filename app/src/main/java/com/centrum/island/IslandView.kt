package com.centrum.island

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.text.TextUtils
import android.util.TypedValue
import android.view.GestureDetector
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewOutlineProvider
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Pulau hitam yang berubah bentuk (morph) antara tiga keadaan:
 * IDLE (pil kecil), COMPACT (aktivitas di kiri & kanan kamera), EXPANDED (kartu penuh).
 */
class IslandView(
    ctx: Context,
    private val host: Host,
    private val prefs: Prefs
) : FrameLayout(ctx), IslandBus.Sink {

    interface Host {
        fun resizeWindow(w: Int, h: Int, touchable: Boolean)
        fun screenWidthPx(): Int
    }

    private enum class Mode { IDLE, COMPACT, EXPANDED }

    private val handler = Handler(Looper.getMainLooper())
    private val holder = FrameLayout(ctx)
    private val persistent = LinkedHashMap<String, Live>()
    private val lastTitle = HashMap<String, String>()
    private val wasIncoming = HashMap<String, Boolean>()
    private var flash: Live? = null
    private var expandedKey: String? = null
    private var mode = Mode.IDLE
    private var shown: Live? = null
    private var lastSig = ""
    private var curW = 0
    private var curH = 0
    private var curR = 0f
    private var morph: ValueAnimator? = null
    private val fade = PathInterpolator(0.25f, 0.1f, 0.25f, 1f)
    private val ticks = ArrayList<() -> Unit>()
    private var ticking = false
    private var faceView: FaceIdView? = null
    private val timerTotal = HashMap<String, Long>()

    private val clearFlash = Runnable {
        flash = null
        decide(true)
    }

    private val autoCollapse = Runnable {
        val k = expandedKey
        val l = if (k != null) persistent[k] else null
        if (l != null && l.kind == Kind.CALL && l.incoming) return@Runnable
        expandedKey = null
        decide(true)
    }

    private val tickRunnable = object : Runnable {
        override fun run() {
            for (t in ticks.toList()) t()
            if (ticks.isNotEmpty()) handler.postDelayed(this, 500L) else ticking = false
        }
    }

    private val detector = GestureDetector(ctx, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent): Boolean = true

        override fun onSingleTapUp(e: MotionEvent): Boolean {
            onTapped()
            return true
        }

        override fun onLongPress(e: MotionEvent) {
            if (mode == Mode.COMPACT) onTapped()
        }

        override fun onFling(e1: MotionEvent?, e2: MotionEvent, velocityX: Float, velocityY: Float): Boolean {
            if (velocityY < -700f && mode == Mode.EXPANDED) {
                collapse()
                return true
            }
            return false
        }
    })

    private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.argb(80, 255, 255, 255)
        strokeWidth = resources.displayMetrics.density
    }

    private val body = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK }
    private val shape = Path()
    private var curSmooth = 0f
    private var targetW = -1
    private var targetH = -1
    private var titleChangedAt = 0L
    private var flashOpened = false // notifikasi ringkas sudah diketuk jadi kartu

    /**
     * Kotak bersudut lengkung menerus (squircle). smooth 0 = sudut bulat biasa,
     * 1 = lengkungan mulai lebih awal seperti kartu iPhone.
     * View bisa lebih besar dari bentuknya saat animasi, jadi bentuk diletakkan di tengah.
     */
    private fun buildShape(inset: Float) {
        val l = (width - curW) / 2f + inset
        val t = inset
        val r = l + curW - inset * 2f
        val b = t + curH - inset * 2f
        val radius = maxOf(0f, curR - inset)
        val e = minOf(radius * (1f + 0.28f * curSmooth), (r - l) / 2f, (b - t) / 2f)
        // bila ruangnya sempit (pil), kembali ke lingkaran biasa
        val s = if (radius > 0f) ((e / radius - 1f) / 0.28f).coerceIn(0f, 1f) else 0f
        val c = e * (0.4477f - 0.1707f * s)
        shape.reset()
        shape.moveTo(l + e, t)
        shape.lineTo(r - e, t)
        shape.cubicTo(r - c, t, r, t + c, r, t + e)
        shape.lineTo(r, b - e)
        shape.cubicTo(r, b - c, r - c, b, r - e, b)
        shape.lineTo(l + e, b)
        shape.cubicTo(l + c, b, l, b - c, l, b - e)
        shape.lineTo(l, t + e)
        shape.cubicTo(l, t + c, l + c, t, l + e, t)
        shape.close()
    }

    override fun dispatchDraw(c: Canvas) {
        buildShape(0f)
        c.drawPath(shape, body)
        val save = c.save()
        c.clipPath(shape)
        super.dispatchDraw(c)
        c.restoreToCount(save)
        if (!prefs.outlineEnabled) return
        buildShape(edge.strokeWidth / 2f)
        c.drawPath(shape, edge)
    }

    init {
        setWillNotDraw(false)
        addView(holder, LayoutParams(MP, MP))
        curW = idleW()
        curH = idleH()
        curR = curH / 2f
    }

    // ---------------------------------------------------------------- ukuran

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density + 0.5f).toInt()

    fun idleW(): Int = dp(prefs.idleWidthDp)
    fun idleH(): Int = dp(prefs.idleHeightDp)
    private fun maxW(): Int = host.screenWidthPx() - dp(24)
    private fun compactW(): Int = minOf(idleW() + dp(96), maxW())
    private fun expandedW(): Int = minOf(maxW(), dp(400))

    fun newLayoutParams(): LayoutParams =
        LayoutParams(curW, curH, Gravity.TOP or Gravity.CENTER_HORIZONTAL)

    /** Ukuran view yang sebenarnya. Hanya dipanggil di awal dan akhir animasi. */
    private fun setBounds(w: Int, h: Int) {
        val lp = layoutParams ?: return
        if (lp.width == w && lp.height == h) return
        lp.width = w
        lp.height = h
        layoutParams = lp
    }

    /** Bentuk yang terlihat. Murah, aman dipanggil setiap frame. */
    private fun setShape(w: Int, h: Int, r: Float) {
        curW = w
        curH = h
        curR = if (r < 0f) 0f else r
        for (i in 0 until holder.childCount) centerChild(holder.getChildAt(i))
        invalidate()
    }

    private fun centerChild(v: View) {
        val h = v.layoutParams?.height ?: return
        v.translationY = (curH - h) / 2f
    }

    private fun syncWindow(w: Int, h: Int) {
        host.resizeWindow(maxOf(w, compactW()) + dp(28), h + dp(24), mode != Mode.IDLE)
    }

    // ---------------------------------------------------------------- Sink

    override fun onSubmit(l: Live) {
        if (l.persistent) {
            val prevTitle = lastTitle[l.key]
            val prevIncoming = wasIncoming[l.key] == true
            persistent[l.key] = l
            if (l.kind == Kind.TIMER && l.countDown) {
                timerTotal[l.key] = maxOf(timerTotal[l.key] ?: 0L, l.timerMs())
            }
            lastTitle[l.key] = l.title
            var newSong = false
            if (l.kind == Kind.MEDIA && prevTitle != l.title) {
                val now = SystemClock.uptimeMillis()
                newSong = prevTitle != null && now - titleChangedAt > 15000L
                titleChangedAt = now
            }
            wasIncoming[l.key] = l.incoming
            if (l.kind == Kind.CALL) {
                if (l.incoming) {
                    expandedKey = l.key
                } else if (prevIncoming && expandedKey == l.key) {
                    expandedKey = null
                }
            } else if (newSong && l.playing) {
                expandedKey = l.key
                scheduleCollapse(3500L)
            }
        } else {
            flash = l
            flashOpened = false
            handler.removeCallbacks(clearFlash)
            val ms = when {
                l.kind == Kind.NOTIF -> 5000L
                l.kind == Kind.FACEID -> if (l.level == 1) 1900L else 4000L
                else -> 3200L
            }
            handler.postDelayed(clearFlash, ms)
            // pindai -> berhasil: animasikan tampilan yang sama, jangan dibangun ulang
            if (l.kind == Kind.FACEID && l.level == 1) faceView?.succeed()
            buzz()
        }
        decide(true)
    }

    override fun onRemove(key: String) {
        persistent.remove(key)
        lastTitle.remove(key)
        wasIncoming.remove(key)
        timerTotal.remove(key)
        if (flash?.key == key) {
            flash = null
            handler.removeCallbacks(clearFlash)
        }
        if (expandedKey == key) expandedKey = null
        decide(true)
    }

    override fun onConfig() {
        lastSig = ""
        decide(false)
        invalidate()
    }

    fun clearAll() {
        persistent.clear()
        lastTitle.clear()
        wasIncoming.clear()
        timerTotal.clear()
        flash = null
        expandedKey = null
        handler.removeCallbacks(clearFlash)
        handler.removeCallbacks(autoCollapse)
        decide(true)
    }

    // ---------------------------------------------------------------- logika

    private fun live(key: String): Live? {
        val f = flash
        if (f != null && f.key == key) return f
        return persistent[key]
    }

    private fun topLive(): Live? = persistent.values.maxByOrNull { it.priority }

    private fun decide(anim: Boolean) {
        val f = flash
        val top = topLive()
        val ek = expandedKey
        val exp = if (ek != null) persistent[ek] else null
        when {
            exp != null && exp.kind == Kind.CALL && exp.incoming -> show(exp, Mode.EXPANDED, anim)
            f != null && f.kind == Kind.NOTIF && prefs.notifCompact && !flashOpened -> show(f, Mode.COMPACT, anim)
            f != null -> show(f, Mode.EXPANDED, anim)
            exp != null -> show(exp, Mode.EXPANDED, anim)
            top != null -> show(top, Mode.COMPACT, anim)
            else -> show(null, Mode.IDLE, anim)
        }
    }

    private fun sig(l: Live?, m: Mode): String {
        val cfg = "#" + idleW() + "x" + idleH() + prefs.alwaysShow + host.screenWidthPx()
        if (l == null) return "idle" + cfg
        return m.name + "|" + l.key + "|" + l.title + "|" + l.subtitle + "|" + l.playing + "|" +
            l.incoming + "|" + (if (l.kind == Kind.FACEID) 0 else l.level) + "|" + l.frozenMs + "|" + l.emoji + "|" + System.identityHashCode(l.art) + "|" +
            l.actions.size + cfg
    }

    private fun show(l: Live?, m: Mode, anim: Boolean) {
        val s = sig(l, m)
        if (s == lastSig) return
        lastSig = s
        val prev = mode
        val prevKey = shown?.key
        mode = m
        shown = l
        ticks.clear()
        if (l?.kind != Kind.FACEID) faceView = null

        var newW = 0
        var newH = 0
        var newR = 0f
        var content: View? = null
        when (m) {
            Mode.IDLE -> {
                newW = idleW()
                newH = idleH()
                newR = newH / 2f
            }
            Mode.COMPACT -> {
                content = buildCompact(l!!)
                newW = if (l.kind == Kind.NOTIF) minOf(idleW() + dp(64), maxW()) else compactW()
                newH = idleH()
                newR = newH / 2f
            }
            Mode.EXPANDED -> {
                val w = widthFor(l!!.kind)
                val c = buildExpanded(l)
                c.measure(
                    MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
                )
                content = c
                newW = w
                newH = maxOf(c.measuredHeight, idleH())
                newR = when (l.kind) {
                    Kind.NOTIF -> minOf(w * 0.13f, newH / 2f)
                    Kind.FACEID -> minOf(dp(38).toFloat(), newH / 2f)
                    else -> minOf(dp(42).toFloat(), newH / 2f)
                }
            }
        }
        // aktivitas & ukuran sama (mis. status putar berubah): ganti isi saja, tanpa denyut.
        // Morph yang sedang berjalan dibiarkan selesai, tidak diulang dari awal.
        if (anim && m == prev && l?.key == prevKey && newW == targetW && newH == targetH) {
            swapContent(content, newW, newH)
            return
        }
        targetW = newW
        targetH = newH
        transition(content, newW, newH, newR, prev, anim)
    }

    private fun swapContent(content: View?, w: Int, h: Int) {
        for (i in holder.childCount - 1 downTo 0) {
            holder.getChildAt(i).animate().cancel()
            holder.removeViewAt(i)
        }
        if (content != null) {
            holder.addView(content, LayoutParams(w, h, Gravity.TOP or Gravity.CENTER_HORIZONTAL))
            centerChild(content)
        }
    }

    private fun transition(content: View?, w: Int, h: Int, r: Float, prev: Mode, anim: Boolean) {
        morph?.cancel()

        // ganti isi: yang lama memudar, yang baru muncul menyusul dengan tumpang tindih
        for (i in holder.childCount - 1 downTo 0) {
            val v = holder.getChildAt(i)
            v.animate().cancel()
            if (anim) {
                v.animate().alpha(0f)
                    .setStartDelay(0L).setDuration(140L).setInterpolator(fade)
                    .withLayer().withEndAction { holder.removeView(v) }.start()
            } else {
                holder.removeView(v)
            }
        }
        if (content != null) {
            holder.addView(content, LayoutParams(w, h, Gravity.TOP or Gravity.CENTER_HORIZONTAL))
            centerChild(content)
            if (anim) {
                content.alpha = 0f
                val from = if (mode == Mode.EXPANDED) 0.92f else 1f
                content.scaleX = from
                content.scaleY = from
                content.animate().alpha(1f).scaleX(1f).scaleY(1f)
                    .setStartDelay(70L).setDuration(320L).setInterpolator(fade)
                    .withLayer().start()
            }
        }

        val startW = curW
        val startH = curH
        val startR = curR
        val startSmooth = curSmooth
        val smooth = if (mode == Mode.EXPANDED && shown?.kind == Kind.NOTIF) 1f else 0f
        val hidden = mode == Mode.IDLE && !prefs.alwaysShow
        val targetAlpha = if (hidden) 0f else 1f

        if (!anim) {
            alpha = targetAlpha
            curSmooth = smooth
            setBounds(w, h)
            setShape(w, h, r)
            syncWindow(w, h)
            return
        }

        // view & jendela dibesarkan sekali di awal (plus ruang untuk pantulan pegas)
        val boundW = maxOf(startW, w) + dp(16)
        val boundH = maxOf(startH, h) + dp(12)
        setBounds(boundW, boundH)
        syncWindow(boundW, boundH)

        animate().cancel()
        animate().alpha(targetAlpha).setDuration(250L).start()

        val grow = w.toLong() * h >= startW.toLong() * startH
        val va = ValueAnimator.ofFloat(0f, 1f)
        va.duration = if (grow) 600L else 480L
        // pantulan hanya saat kartu dibuka; kembali ke pil harus langsung diam
        va.interpolator = if (grow && mode == Mode.EXPANDED) Spring(0.82f, 14f, va.duration)
        else Spring(0.999f, 17f, va.duration)
        va.addUpdateListener { a ->
            val t = a.animatedValue as Float
            curSmooth = startSmooth + (smooth - startSmooth) * t.coerceIn(0f, 1f)
            setShape(
                minOf((startW + (w - startW) * t).toInt(), boundW),
                minOf((startH + (h - startH) * t).toInt(), boundH),
                startR + (r - startR) * t
            )
        }
        var cancelled = false
        va.addListener(object : AnimatorListenerAdapter() {
            override fun onAnimationCancel(animation: Animator) {
                cancelled = true
            }

            override fun onAnimationEnd(animation: Animator) {
                if (!cancelled) {
                    curSmooth = smooth
                    setShape(w, h, r)
                    setBounds(w, h)
                    syncWindow(w, h)
                }
            }
        })
        morph = va
        va.start()
    }

    // ---------------------------------------------------------------- interaksi

    override fun onTouchEvent(event: MotionEvent): Boolean {
        detector.onTouchEvent(event)
        return true
    }

    private fun onTapped() {
        when (mode) {
            Mode.COMPACT -> {
                val s = shown
                if (s != null && s.kind == Kind.NOTIF) {
                    // ringkas -> kartu penuh, waktu tampil dimulai lagi
                    flashOpened = true
                    handler.removeCallbacks(clearFlash)
                    handler.postDelayed(clearFlash, 5000L)
                } else if (s != null) {
                    expandedKey = s.key
                    scheduleCollapse(7000L)
                }
                decide(true)
            }
            Mode.EXPANDED -> {
                val s = shown
                collapse()
                s?.onTap?.invoke()
            }
            Mode.IDLE -> {}
        }
        buzz()
    }

    private fun collapse() {
        expandedKey = null
        flash = null
        handler.removeCallbacks(clearFlash)
        handler.removeCallbacks(autoCollapse)
        decide(true)
    }

    private fun scheduleCollapse(ms: Long) {
        handler.removeCallbacks(autoCollapse)
        handler.postDelayed(autoCollapse, ms)
    }

    private fun buzz() {
        try {
            performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        } catch (e: Exception) {
        }
    }

    private fun registerTick(f: () -> Unit) {
        ticks.add(f)
        if (!ticking) {
            ticking = true
            handler.postDelayed(tickRunnable, 500L)
        }
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        handler.removeCallbacksAndMessages(null)
        morph?.cancel()
        ticking = false
    }

    // ---------------------------------------------------------------- helper view

    private fun vbox(): LinearLayout {
        val v = LinearLayout(context)
        v.orientation = LinearLayout.VERTICAL
        return v
    }

    private fun hbox(): LinearLayout {
        val v = LinearLayout(context)
        v.orientation = LinearLayout.HORIZONTAL
        v.gravity = Gravity.CENTER_VERTICAL
        return v
    }

    private fun txt(t: String, sp: Float, color: Int, bold: Boolean = false, lines: Int = 1): TextView {
        val v = TextView(context)
        v.text = t
        v.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
        v.setTextColor(color)
        if (bold) v.typeface = Typeface.DEFAULT_BOLD
        v.maxLines = lines
        v.ellipsize = TextUtils.TruncateAt.END
        v.includeFontPadding = false
        return v
    }

    private fun roundedImage(bmp: Bitmap, radius: Int): ImageView {
        val iv = ImageView(context)
        iv.scaleType = ImageView.ScaleType.CENTER_CROP
        iv.setImageBitmap(bmp)
        iv.outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) {
                outline.setRoundRect(0, 0, view.width, view.height, radius.toFloat())
            }
        }
        iv.clipToOutline = true
        return iv
    }

    private fun pill(label: String, fill: Int, click: () -> Unit): TextView {
        val v = txt(label, 15f, Color.WHITE, true)
        v.gravity = Gravity.CENTER
        val g = GradientDrawable()
        g.cornerRadius = dp(22).toFloat()
        g.setColor(fill)
        v.background = g
        v.setPadding(dp(14), 0, dp(14), 0)
        v.setOnClickListener { click() }
        return v
    }

    private fun timerView(key: String, color: Int, sp: Float): TextView {
        val v = txt(Util.clock(live(key)?.timerMs() ?: 0L), sp, color, true)
        v.fontFeatureSettings = "tnum"
        registerTick { v.text = Util.clock(live(key)?.timerMs() ?: 0L) }
        return v
    }

    /** Cincin timer: hitung mundur menyusut, stopwatch berputar tiap menit. */
    private fun timerRing(key: String): View {
        val v = RingView(context, Pal.ORANGE) {
            val x = live(key)
            val total = timerTotal[key] ?: 0L
            when {
                x == null -> 0f
                !x.countDown -> (x.timerMs() % 60000L) / 60000f
                total <= 0L -> 1f
                else -> x.timerMs().toFloat() / total.toFloat()
            }
        }
        registerTick { v.invalidate() }
        return v
    }

    private fun actionsRow(l: Live): View? {
        if (l.actions.isEmpty()) return null
        val key = l.key
        val row = hbox()
        val n = minOf(l.actions.size, 2)
        for (i in 0 until n) {
            val a = l.actions[i]
            val b = pill(a.label, Pal.SURFACE) { live(key)?.actions?.getOrNull(i)?.action?.invoke() }
            val lp = LinearLayout.LayoutParams(0, dp(40), 1f)
            if (i > 0) lp.marginStart = dp(10)
            row.addView(b, lp)
        }
        return row
    }

    // ---------------------------------------------------------------- compact

    private fun buildCompact(l: Live): View {
        val key = l.key
        val root = FrameLayout(context)

        val left: View = when (l.kind) {
            Kind.MEDIA -> {
                val b = l.art ?: l.icon
                if (b != null) roundedImage(b, dp(7)) else IconView(context, IconView.Glyph.MUSIC, Pal.PINK)
            }
            Kind.CALL -> IconView(context, IconView.Glyph.PHONE, Pal.GREEN, 0, 0.75f)
            Kind.TIMER -> timerRing(key)
            Kind.NOTIF -> {
                val b = l.appIcon ?: l.icon
                if (b != null) roundedImage(b, dp(7)) else IconView(context, IconView.Glyph.BELL, Pal.WHITE)
            }
            else -> View(context)
        }
        val ls = if (l.kind == Kind.MEDIA || l.kind == Kind.NOTIF) 22 else 20
        val llp = LayoutParams(dp(ls), dp(ls), Gravity.START or Gravity.CENTER_VERTICAL)
        llp.marginStart = dp(11)

        // panggilan berlangsung: ikon + durasi di kiri, gelombang di kanan
        if (l.kind == Kind.CALL && !l.incoming) {
            val group = hbox()
            group.addView(left, LinearLayout.LayoutParams(dp(18), dp(18)))
            val tlp = LinearLayout.LayoutParams(WC, WC)
            tlp.marginStart = dp(5)
            group.addView(timerView(key, Pal.GREEN, 13f), tlp)
            val glp = LayoutParams(WC, WC, Gravity.START or Gravity.CENTER_VERTICAL)
            glp.marginStart = dp(12)
            root.addView(group, glp)
        } else {
            root.addView(left, llp)
        }

        var rw = WC
        var rh = WC
        val right: View = when (l.kind) {
            Kind.MEDIA -> {
                rw = dp(24)
                rh = dp(18)
                WaveView(context, l.playing, Util.accent(l.art, Pal.PINK))
            }
            Kind.CALL -> if (l.incoming) {
                txt("•••", 13f, Pal.GREEN, true)
            } else {
                rw = dp(30)
                rh = dp(16)
                WaveView(context, true, Pal.GREEN)
            }
            Kind.TIMER -> timerView(key, Pal.ORANGE, 14f)
            else -> View(context)
        }
        val rlp = LayoutParams(rw, rh, Gravity.END or Gravity.CENTER_VERTICAL)
        rlp.marginEnd = dp(14)
        root.addView(right, rlp)
        return root
    }

    // ---------------------------------------------------------------- expanded

    private fun buildExpanded(l: Live): View = when (l.kind) {
        Kind.MEDIA -> mediaExpanded(l)
        Kind.CALL -> callExpanded(l)
        Kind.TIMER -> timerExpanded(l)
        Kind.CHARGING -> batteryPill("Mengisi daya", l.level, Pal.GREEN)
        Kind.LOW_BATTERY -> batteryPill("Baterai lemah", l.level, Pal.RED)
        Kind.RINGER -> ringerPill(l)
        Kind.DND -> dndPill(l)
        Kind.BLUETOOTH -> bluetoothPill(l)
        Kind.NOTIF -> notifExpanded(l)
        Kind.FACEID -> faceTile(l)
    }

    /** Lebar kartu per fitur; pil pendek lebih sempit daripada kartu penuh. */
    private fun widthFor(k: Kind): Int = when (k) {
        Kind.FACEID -> dp(132)
        Kind.RINGER -> minOf(maxW(), maxOf(idleW() + dp(150), dp(260)))
        Kind.CHARGING, Kind.LOW_BATTERY, Kind.DND, Kind.BLUETOOTH -> minOf(maxW(), dp(330))
        else -> expandedW()
    }

    private fun place(row: LinearLayout, v: View, w: Int, h: Int, start: Int = 0) {
        val lp = LinearLayout.LayoutParams(w, h)
        lp.marginStart = start
        row.addView(v, lp)
    }

    /** Kolom teks yang mengisi sisa ruang: baris kecil abu-abu di atas, judul di bawah. */
    private fun addColumn(row: LinearLayout, caption: View?, main: View, start: Int = dp(12)) {
        val col = vbox()
        if (caption != null) col.addView(caption)
        val mlp = LinearLayout.LayoutParams(WC, WC)
        if (caption != null) mlp.topMargin = dp(3)
        col.addView(main, mlp)
        val clp = LinearLayout.LayoutParams(0, WC, 1f)
        clp.marginStart = start
        clp.marginEnd = dp(8)
        row.addView(col, clp)
    }

    private fun mediaExpanded(l: Live): View {
        val key = l.key
        val root = vbox()
        root.setPadding(dp(20), dp(18), dp(20), dp(12))

        val top = hbox()
        val art = l.art ?: l.icon
        val cover: View = if (art != null) roundedImage(art, dp(13))
        else IconView(context, IconView.Glyph.MUSIC, Pal.WHITE, Pal.SURFACE)
        place(top, cover, dp(56), dp(56))
        val col = vbox()
        col.addView(txt(l.title, 16f, Pal.WHITE, true))
        val sublp = LinearLayout.LayoutParams(MP, WC)
        sublp.topMargin = dp(4)
        col.addView(txt(l.subtitle, 15f, Pal.GRAY), sublp)
        val clp = LinearLayout.LayoutParams(0, WC, 1f)
        clp.marginStart = dp(14)
        clp.marginEnd = dp(8)
        top.addView(col, clp)
        place(top, WaveView(context, l.playing, Util.accent(l.art, Pal.PINK)), dp(30), dp(22))
        root.addView(top, LinearLayout.LayoutParams(MP, WC))

        if (l.duration > 0L) {
            val row = hbox()
            val el = txt(Util.mmss(l.currentPosition()), 11f, Pal.GRAY)
            val rm = txt("-" + Util.mmss(l.duration - l.currentPosition()), 11f, Pal.GRAY)
            rm.gravity = Gravity.END
            val pv = ProgressView(context) {
                val x = live(key)
                if (x == null || x.duration <= 0L) 0f else x.currentPosition().toFloat() / x.duration.toFloat()
            }
            row.addView(el, LinearLayout.LayoutParams(dp(38), WC))
            row.addView(pv, LinearLayout.LayoutParams(0, dp(16), 1f))
            row.addView(rm, LinearLayout.LayoutParams(dp(42), WC))
            registerTick {
                val x = live(key)
                if (x != null) {
                    el.text = Util.mmss(x.currentPosition())
                    rm.text = "-" + Util.mmss(x.duration - x.currentPosition())
                    pv.invalidate()
                }
            }
            val rlp = LinearLayout.LayoutParams(MP, WC)
            rlp.topMargin = dp(12)
            root.addView(row, rlp)
        }

        val ctrls = FrameLayout(context)
        val mid = hbox()
        mid.addView(ctrl(IconView.Glyph.PREV, 30) { live(key)?.onPrev?.invoke() },
            LinearLayout.LayoutParams(dp(68), dp(48)))
        mid.addView(
            ctrl(if (l.playing) IconView.Glyph.PAUSE else IconView.Glyph.PLAY, 28) { live(key)?.onToggle?.invoke() },
            LinearLayout.LayoutParams(dp(68), dp(48))
        )
        mid.addView(ctrl(IconView.Glyph.NEXT, 30) { live(key)?.onNext?.invoke() },
            LinearLayout.LayoutParams(dp(68), dp(48)))
        ctrls.addView(mid, LayoutParams(WC, WC, Gravity.CENTER))
        // pilih keluaran suara (speaker / headset)
        ctrls.addView(
            ctrl(IconView.Glyph.OUTPUT, 22) { openVolumePanel() },
            LayoutParams(dp(34), dp(48), Gravity.END or Gravity.CENTER_VERTICAL)
        )
        val cl = LinearLayout.LayoutParams(MP, WC)
        cl.topMargin = dp(6)
        root.addView(ctrls, cl)
        return root
    }

    private fun openVolumePanel() {
        try {
            val i = Intent(Settings.Panel.ACTION_VOLUME)
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(i)
        } catch (e: Exception) {
        }
    }

    private fun ctrl(glyph: IconView.Glyph, sizeDp: Int, click: () -> Unit): View {
        val box = FrameLayout(context)
        box.addView(IconView(context, glyph, Pal.WHITE), LayoutParams(dp(sizeDp), dp(sizeDp), Gravity.CENTER))
        box.setOnClickListener { click() }
        return box
    }

    private fun roundButton(glyph: IconView.Glyph, tint: Int, bg: Int, click: () -> Unit): View {
        val v = IconView(context, glyph, tint, bg, 0.48f)
        v.setOnClickListener { click() }
        return v
    }

    private fun avatar(l: Live): View {
        val ic = l.icon
        if (ic != null) return roundedImage(ic, dp(24))
        val v = txt(l.title.take(1).uppercase(), 20f, Pal.WHITE, true)
        v.gravity = Gravity.CENTER
        val g = GradientDrawable()
        g.shape = GradientDrawable.OVAL
        g.setColor(Pal.SURFACE)
        v.background = g
        return v
    }

    private fun callExpanded(l: Live): View {
        val key = l.key
        val row = hbox()
        row.setPadding(dp(16), dp(16), dp(16), dp(16))
        place(row, avatar(l), dp(48), dp(48))
        val caption = if (l.incoming) txt("panggilan masuk", 12f, Pal.GRAY) else timerView(key, Pal.GREEN, 13f)
        addColumn(row, caption, txt(l.title, 17f, Pal.WHITE, true))
        if (l.incoming) {
            place(row, roundButton(IconView.Glyph.PHONE_END, Pal.WHITE, Pal.RED) { live(key)?.decline?.invoke() }, dp(48), dp(48))
            place(row, roundButton(IconView.Glyph.PHONE, Pal.WHITE, Pal.GREEN) { live(key)?.accept?.invoke() }, dp(48), dp(48), dp(10))
        } else if (l.decline != null) {
            place(row, roundButton(IconView.Glyph.PHONE_END, Pal.WHITE, Pal.RED) { live(key)?.decline?.invoke() }, dp(48), dp(48))
        }
        return row
    }

    private fun timerExpanded(l: Live): View {
        val key = l.key
        val row = hbox()
        row.setPadding(dp(16), dp(14), dp(20), dp(14))

        // tombol jeda & batal jadi ikon bulat; aksi lain tetap berupa teks
        val pauseWords = listOf("pause", "jeda")
        val resumeWords = listOf("resume", "start", "lanjut", "mulai")
        val cancelWords = listOf("cancel", "stop", "delete", "batal", "berhenti", "hapus")
        fun find(words: List<String>): Int =
            l.actions.indexOfFirst { a -> words.any { a.label.lowercase().contains(it) } }

        val pause = find(pauseWords)
        val resume = if (pause < 0) find(resumeWords) else -1
        val toggle = if (pause >= 0) pause else resume
        val cancel = find(cancelWords)
        var used = 0
        if (toggle >= 0) {
            val g = if (pause >= 0) IconView.Glyph.PAUSE else IconView.Glyph.PLAY
            place(row, roundButton(g, Pal.ORANGE, Pal.ORANGE_DIM) { live(key)?.actions?.getOrNull(toggle)?.action?.invoke() }, dp(46), dp(46))
            used++
        }
        if (cancel >= 0) {
            place(row, roundButton(IconView.Glyph.CLOSE, Pal.WHITE, Pal.SURFACE) { live(key)?.actions?.getOrNull(cancel)?.action?.invoke() },
                dp(46), dp(46), if (used > 0) dp(10) else 0)
            used++
        }

        val space = View(context)
        row.addView(space, LinearLayout.LayoutParams(0, 1, 1f))
        val name = txt(l.title.ifEmpty { "Timer" }, 14f, Pal.ORANGE)
        name.maxWidth = dp(90)
        row.addView(name)
        val time = timerView(key, Pal.ORANGE, 36f)
        time.typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
        val tlp = LinearLayout.LayoutParams(WC, WC)
        tlp.marginStart = dp(8)
        row.addView(time, tlp)

        val others = l.actions.indices.filter { it != toggle && it != cancel }.take(2)
        if (others.isEmpty()) return row
        val root = vbox()
        root.addView(row, LinearLayout.LayoutParams(MP, WC))
        val extra = hbox()
        extra.setPadding(dp(16), 0, dp(16), dp(14))
        for ((n, i) in others.withIndex()) {
            val b = pill(l.actions[i].label, Pal.SURFACE) { live(key)?.actions?.getOrNull(i)?.action?.invoke() }
            val lp = LinearLayout.LayoutParams(0, dp(38), 1f)
            if (n > 0) lp.marginStart = dp(10)
            extra.addView(b, lp)
        }
        root.addView(extra, LinearLayout.LayoutParams(MP, WC))
        return root
    }

    private fun pillRow(left: Int = 14): LinearLayout {
        val row = hbox()
        row.setPadding(dp(left), dp(10), dp(18), dp(10))
        row.minimumHeight = maxOf(dp(46), idleH())
        return row
    }

    private fun batteryPill(label: String, level: Int, color: Int): View {
        val row = pillRow(20)
        row.addView(txt(label, 15f, Pal.WHITE, true), LinearLayout.LayoutParams(0, WC, 1f))
        row.addView(txt("$level%", 15f, color, true))
        place(row, BatteryView(context, level, color), dp(30), dp(15), dp(8))
        return row
    }

    private fun ringerPill(l: Live): View {
        val silent = l.emoji == "silent"
        val glyph = when (l.emoji) {
            "silent" -> IconView.Glyph.BELL_OFF
            "vibrate" -> IconView.Glyph.VIBRATE
            else -> IconView.Glyph.BELL
        }
        val row = pillRow(8)
        row.setPadding(dp(8), dp(7), dp(18), dp(7))
        row.minimumHeight = maxOf(dp(40), idleH())
        // kapsul merah (senyap) atau abu-abu di kiri
        val capsule = FrameLayout(context)
        val bg = GradientDrawable()
        bg.cornerRadius = dp(13).toFloat()
        bg.setColor(if (silent) Pal.RED else Pal.SURFACE)
        capsule.background = bg
        capsule.addView(IconView(context, glyph, Pal.WHITE), LayoutParams(dp(17), dp(17), Gravity.CENTER))
        place(row, capsule, dp(46), dp(26))
        row.addView(View(context), LinearLayout.LayoutParams(0, 1, 1f))
        row.addView(txt(l.title, 15f, if (silent) Pal.RED else Pal.WHITE, true))
        return row
    }

    private fun dndPill(l: Live): View {
        val row = pillRow(12)
        val circle = if (l.playing) Pal.WHITE else Pal.SURFACE
        place(row, IconView(context, IconView.Glyph.MOON, Pal.PURPLE, circle), dp(36), dp(36))
        addColumn(row, null, txt("Jangan Ganggu", 15f, Pal.WHITE, true))
        row.addView(txt(if (l.playing) "Aktif" else "Mati", 15f, if (l.playing) Pal.PURPLE_TEXT else Pal.GRAY, true))
        return row
    }

    private fun bluetoothPill(l: Live): View {
        val row = pillRow(18)
        place(row, IconView(context, IconView.Glyph.EARBUDS, Pal.LIGHT), dp(32), dp(32))
        addColumn(row, txt(l.subtitle, 12f, Pal.GRAY), txt(l.title, 16f, Pal.WHITE, true), dp(14))
        return row
    }

    private fun faceTile(l: Live): View {
        val box = FrameLayout(context)
        box.minimumHeight = dp(132)
        val face = FaceIdView(context)
        if (l.level == 1) face.succeed()
        faceView = face
        box.addView(face, LayoutParams(dp(92), dp(92), Gravity.CENTER))
        return box
    }

    private fun notifExpanded(l: Live): View {
        val root = vbox()
        root.setPadding(dp(24), dp(20), dp(24), dp(20))
        root.gravity = Gravity.CENTER_VERTICAL
        root.minimumHeight = (widthFor(Kind.NOTIF) * 0.4f).toInt()

        val top = hbox()
        val ic = l.icon
        val pic: View = if (ic != null) roundedImage(ic, dp(21))
        else IconView(context, IconView.Glyph.BELL, Pal.WHITE, Pal.SURFACE)
        place(top, pic, dp(42), dp(42))
        val col = vbox()
        col.addView(txt(l.appName, 12f, Pal.GRAY))
        val t = LinearLayout.LayoutParams(MP, WC)
        t.topMargin = dp(3)
        col.addView(txt(l.title, 15f, Pal.WHITE, true), t)
        if (l.subtitle.isNotEmpty()) {
            val s = LinearLayout.LayoutParams(MP, WC)
            s.topMargin = dp(2)
            col.addView(txt(l.subtitle, 14f, Pal.GRAY, false, 2), s)
        }
        val clp = LinearLayout.LayoutParams(0, WC, 1f)
        clp.marginStart = dp(12)
        top.addView(col, clp)
        root.addView(top, LinearLayout.LayoutParams(MP, WC))

        val ar = actionsRow(l)
        if (ar != null) {
            val lp = LinearLayout.LayoutParams(MP, WC)
            lp.topMargin = dp(12)
            root.addView(ar, lp)
        }
        return root
    }
}
