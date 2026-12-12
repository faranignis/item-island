package com.centrum.island

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.util.TypedValue
import android.view.GestureDetector
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewOutlineProvider
import android.view.animation.OvershootInterpolator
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
    private val ticks = ArrayList<() -> Unit>()
    private var ticking = false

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

    init {
        setBackgroundColor(Color.BLACK)
        clipToOutline = true
        outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) {
                outline.setRoundRect(0, 0, view.width, view.height, curR)
            }
        }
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

    private fun setSize(w: Int, h: Int, r: Float) {
        curW = w
        curH = h
        curR = if (r < 0f) 0f else r
        val lp = layoutParams
        if (lp != null) {
            lp.width = curW
            lp.height = curH
            layoutParams = lp
        }
        invalidateOutline()
    }

    private fun syncWindow(w: Int, h: Int) {
        host.resizeWindow(w + dp(28), h + dp(24), mode != Mode.IDLE)
    }

    // ---------------------------------------------------------------- Sink

    override fun onSubmit(l: Live) {
        if (l.persistent) {
            val prevTitle = lastTitle[l.key]
            val prevIncoming = wasIncoming[l.key] == true
            persistent[l.key] = l
            lastTitle[l.key] = l.title
            wasIncoming[l.key] = l.incoming
            if (l.kind == Kind.CALL) {
                if (l.incoming) {
                    expandedKey = l.key
                } else if (prevIncoming && expandedKey == l.key) {
                    expandedKey = null
                }
            } else if (l.kind == Kind.MEDIA && prevTitle != null && prevTitle != l.title && l.playing) {
                expandedKey = l.key
                scheduleCollapse(3500L)
            }
        } else {
            flash = l
            handler.removeCallbacks(clearFlash)
            handler.postDelayed(clearFlash, if (l.kind == Kind.NOTIF) 5000L else 3200L)
            buzz()
        }
        decide(true)
    }

    override fun onRemove(key: String) {
        persistent.remove(key)
        lastTitle.remove(key)
        wasIncoming.remove(key)
        if (expandedKey == key) expandedKey = null
        decide(true)
    }

    override fun onConfig() {
        lastSig = ""
        decide(false)
    }

    fun clearAll() {
        persistent.clear()
        lastTitle.clear()
        wasIncoming.clear()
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
            l.incoming + "|" + l.level + "|" + l.emoji + "|" + System.identityHashCode(l.art) + "|" +
            l.actions.size + cfg
    }

    private fun show(l: Live?, m: Mode, anim: Boolean) {
        val s = sig(l, m)
        if (s == lastSig) return
        lastSig = s
        val prev = mode
        mode = m
        shown = l
        ticks.clear()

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
                newW = compactW()
                newH = idleH()
                newR = newH / 2f
            }
            Mode.EXPANDED -> {
                val w = expandedW()
                val c = buildExpanded(l!!)
                c.measure(
                    MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
                )
                content = c
                newW = w
                newH = maxOf(c.measuredHeight, idleH())
                newR = minOf(dp(34).toFloat(), newH / 2f)
            }
        }
        transition(content, newW, newH, newR, prev, anim)
    }

    private fun transition(content: View?, w: Int, h: Int, r: Float, prev: Mode, anim: Boolean) {
        morph?.cancel()

        // ganti isi: yang lama memudar, yang baru muncul sedikit terlambat
        for (i in holder.childCount - 1 downTo 0) {
            val v = holder.getChildAt(i)
            v.animate().cancel()
            if (anim) {
                v.animate().alpha(0f).setDuration(110L).withEndAction { holder.removeView(v) }.start()
            } else {
                holder.removeView(v)
            }
        }
        if (content != null) {
            holder.addView(content, LayoutParams(w, h, Gravity.CENTER))
            if (anim) {
                content.alpha = 0f
                content.scaleX = 0.9f
                content.scaleY = 0.9f
                content.animate().alpha(1f).scaleX(1f).scaleY(1f)
                    .setStartDelay(120L).setDuration(280L).start()
            }
        }

        val startW = curW
        val startH = curH
        val startR = curR
        val hidden = mode == Mode.IDLE && !prefs.alwaysShow
        val targetAlpha = if (hidden) 0f else 1f

        // jendela dibesarkan dulu supaya animasi tidak terpotong
        syncWindow(maxOf(startW, w), maxOf(startH, h))

        if (!anim) {
            alpha = targetAlpha
            setSize(w, h, r)
            syncWindow(w, h)
            return
        }

        animate().cancel()
        animate().alpha(targetAlpha).setDuration(250L).start()

        val grow = w.toLong() * h >= startW.toLong() * startH
        val va = ValueAnimator.ofFloat(0f, 1f)
        va.duration = if (grow) 540L else 380L
        va.interpolator = if (grow) OvershootInterpolator(1.15f) else PathInterpolator(0.2f, 0f, 0f, 1f)
        va.addUpdateListener { a ->
            val t = a.animatedValue as Float
            setSize(
                (startW + (w - startW) * t).toInt(),
                (startH + (h - startH) * t).toInt(),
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
                    setSize(w, h, r)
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
                if (s != null) {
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

    private fun badge(symbol: String, bg: Int, sp: Float): TextView {
        val v = TextView(context)
        v.text = symbol
        v.gravity = Gravity.CENTER
        v.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
        v.setTextColor(Color.WHITE)
        v.includeFontPadding = false
        val g = GradientDrawable()
        g.shape = GradientDrawable.OVAL
        g.setColor(bg)
        v.background = g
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

    private fun ctrl(res: Int, padDp: Int, click: () -> Unit): ImageView {
        val v = ImageView(context)
        v.setImageResource(res)
        v.setColorFilter(Color.WHITE)
        v.scaleType = ImageView.ScaleType.FIT_CENTER
        v.setPadding(dp(padDp), dp(padDp / 2), dp(padDp), dp(padDp / 2))
        v.setOnClickListener { click() }
        return v
    }

    private fun timerView(key: String, color: Int, sp: Float): TextView {
        val v = txt(Util.clock(live(key)?.timerMs() ?: 0L), sp, color, true)
        v.fontFeatureSettings = "tnum"
        registerTick { v.text = Util.clock(live(key)?.timerMs() ?: 0L) }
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
                if (b != null) roundedImage(b, dp(7)) else badge("♪", Pal.PINK, 13f)
            }
            Kind.CALL -> badge("📞", Pal.GREEN, 12f)
            Kind.TIMER -> badge("⏱", Pal.ORANGE, 12f)
            else -> badge(if (l.emoji.isEmpty()) "•" else l.emoji, Pal.BLUE, 12f)
        }
        val llp = LayoutParams(dp(24), dp(24), Gravity.START or Gravity.CENTER_VERTICAL)
        llp.marginStart = dp(10)
        root.addView(left, llp)

        val right: View = when (l.kind) {
            Kind.MEDIA -> EqView(context, l.playing, Pal.PINK)
            Kind.CALL -> if (l.incoming) txt("•••", 13f, Pal.GREEN, true) else timerView(key, Pal.GREEN, 13f)
            Kind.TIMER -> timerView(key, Pal.ORANGE, 13f)
            else -> View(context)
        }
        val isMedia = l.kind == Kind.MEDIA
        val rlp = LayoutParams(
            if (isMedia) dp(20) else WC,
            if (isMedia) dp(16) else WC,
            Gravity.END or Gravity.CENTER_VERTICAL
        )
        rlp.marginEnd = dp(14)
        root.addView(right, rlp)
        return root
    }

    // ---------------------------------------------------------------- expanded

    private fun buildExpanded(l: Live): View = when (l.kind) {
        Kind.MEDIA -> mediaExpanded(l)
        Kind.CALL -> callExpanded(l)
        Kind.TIMER -> timerExpanded(l)
        Kind.CHARGING -> chargingExpanded(l)
        Kind.NOTIF -> notifExpanded(l)
        else -> simpleExpanded(l)
    }

    private fun mediaExpanded(l: Live): View {
        val key = l.key
        val root = vbox()
        root.setPadding(dp(20), dp(16), dp(20), dp(12))

        val top = hbox()
        val art = l.art ?: l.icon
        if (art != null) {
            top.addView(roundedImage(art, dp(12)), LinearLayout.LayoutParams(dp(58), dp(58)))
        } else {
            top.addView(badge("♪", Pal.SURFACE, 22f), LinearLayout.LayoutParams(dp(58), dp(58)))
        }
        val col = vbox()
        col.addView(txt(l.title, 16f, Pal.WHITE, true))
        val sub = txt(l.subtitle, 14f, Pal.GRAY)
        val sublp = LinearLayout.LayoutParams(MP, WC)
        sublp.topMargin = dp(3)
        col.addView(sub, sublp)
        val clp = LinearLayout.LayoutParams(0, WC, 1f)
        clp.marginStart = dp(12)
        clp.marginEnd = dp(8)
        top.addView(col, clp)
        top.addView(EqView(context, l.playing, Pal.PINK), LinearLayout.LayoutParams(dp(24), dp(20)))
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
            rlp.topMargin = dp(10)
            root.addView(row, rlp)
        }

        val ctrls = hbox()
        ctrls.gravity = Gravity.CENTER
        ctrls.addView(
            ctrl(android.R.drawable.ic_media_previous, 14) { live(key)?.onPrev?.invoke() },
            LinearLayout.LayoutParams(dp(64), dp(46))
        )
        ctrls.addView(
            ctrl(if (l.playing) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play, 10) {
                live(key)?.onToggle?.invoke()
            },
            LinearLayout.LayoutParams(dp(64), dp(50))
        )
        ctrls.addView(
            ctrl(android.R.drawable.ic_media_next, 14) { live(key)?.onNext?.invoke() },
            LinearLayout.LayoutParams(dp(64), dp(46))
        )
        val cl = LinearLayout.LayoutParams(MP, WC)
        cl.topMargin = dp(4)
        root.addView(ctrls, cl)
        return root
    }

    private fun callExpanded(l: Live): View {
        val key = l.key
        val root = vbox()
        root.setPadding(dp(20), dp(16), dp(20), dp(16))

        val top = hbox()
        top.addView(badge("📞", Pal.GREEN, 20f), LinearLayout.LayoutParams(dp(48), dp(48)))
        val col = vbox()
        col.addView(txt(l.title, 19f, Pal.WHITE, true))
        val sublp = LinearLayout.LayoutParams(MP, WC)
        sublp.topMargin = dp(4)
        if (l.incoming) {
            col.addView(txt(l.subtitle, 14f, Pal.GRAY), sublp)
        } else {
            col.addView(timerView(key, Pal.GREEN, 14f), sublp)
        }
        val clp = LinearLayout.LayoutParams(0, WC, 1f)
        clp.marginStart = dp(12)
        top.addView(col, clp)
        root.addView(top, LinearLayout.LayoutParams(MP, WC))

        val btns = hbox()
        if (l.incoming) {
            val a = LinearLayout.LayoutParams(0, dp(44), 1f)
            a.marginEnd = dp(8)
            btns.addView(pill("Tolak", Pal.RED) { live(key)?.decline?.invoke() }, a)
            val b = LinearLayout.LayoutParams(0, dp(44), 1f)
            b.marginStart = dp(8)
            btns.addView(pill("Terima", Pal.GREEN) { live(key)?.accept?.invoke() }, b)
        } else if (l.decline != null) {
            btns.addView(pill("Akhiri", Pal.RED) { live(key)?.decline?.invoke() }, LinearLayout.LayoutParams(MP, dp(44)))
        }
        if (btns.childCount > 0) {
            val lp = LinearLayout.LayoutParams(MP, WC)
            lp.topMargin = dp(14)
            root.addView(btns, lp)
        }
        return root
    }

    private fun timerExpanded(l: Live): View {
        val key = l.key
        val root = vbox()
        root.setPadding(dp(20), dp(16), dp(20), dp(16))

        val top = hbox()
        top.addView(badge("⏱", Pal.ORANGE, 20f), LinearLayout.LayoutParams(dp(48), dp(48)))
        val col = vbox()
        col.addView(txt(l.title.ifEmpty { "Timer" }, 14f, Pal.GRAY))
        val tlp = LinearLayout.LayoutParams(MP, WC)
        tlp.topMargin = dp(4)
        col.addView(timerView(key, Pal.ORANGE, 32f), tlp)
        val clp = LinearLayout.LayoutParams(0, WC, 1f)
        clp.marginStart = dp(14)
        top.addView(col, clp)
        root.addView(top, LinearLayout.LayoutParams(MP, WC))

        val ar = actionsRow(l)
        if (ar != null) {
            val lp = LinearLayout.LayoutParams(MP, WC)
            lp.topMargin = dp(14)
            root.addView(ar, lp)
        }
        return root
    }

    private fun chargingExpanded(l: Live): View {
        val root = hbox()
        root.setPadding(dp(20), dp(16), dp(22), dp(16))
        root.addView(badge("⚡", Pal.GREEN, 20f), LinearLayout.LayoutParams(dp(44), dp(44)))
        val col = vbox()
        col.addView(txt("Mengisi daya", 13f, Pal.GRAY))
        val plp = LinearLayout.LayoutParams(MP, WC)
        plp.topMargin = dp(4)
        col.addView(txt(l.level.toString() + "%", 26f, Pal.WHITE, true), plp)
        val clp = LinearLayout.LayoutParams(0, WC, 1f)
        clp.marginStart = dp(14)
        root.addView(col, clp)
        root.addView(BatteryView(context, l.level), LinearLayout.LayoutParams(dp(48), dp(24)))
        return root
    }

    private fun simpleExpanded(l: Live): View {
        val root = hbox()
        root.setPadding(dp(20), dp(16), dp(22), dp(16))
        val bg = if (l.kind == Kind.BLUETOOTH) Pal.BLUE else Pal.SURFACE
        root.addView(
            badge(if (l.emoji.isEmpty()) "•" else l.emoji, bg, 20f),
            LinearLayout.LayoutParams(dp(44), dp(44))
        )
        val col = vbox()
        col.addView(txt(l.subtitle, 13f, Pal.GRAY))
        val tlp = LinearLayout.LayoutParams(MP, WC)
        tlp.topMargin = dp(4)
        col.addView(txt(l.title, 20f, Pal.WHITE, true), tlp)
        val clp = LinearLayout.LayoutParams(0, WC, 1f)
        clp.marginStart = dp(14)
        root.addView(col, clp)
        return root
    }

    private fun notifExpanded(l: Live): View {
        val root = vbox()
        root.setPadding(dp(18), dp(14), dp(18), dp(14))

        val top = LinearLayout(context)
        top.orientation = LinearLayout.HORIZONTAL
        val ic = l.icon
        if (ic != null) {
            top.addView(roundedImage(ic, dp(10)), LinearLayout.LayoutParams(dp(42), dp(42)))
        } else {
            top.addView(badge("🔔", Pal.SURFACE, 18f), LinearLayout.LayoutParams(dp(42), dp(42)))
        }
        val col = vbox()
        col.addView(txt(l.appName, 12f, Pal.GRAY))
        val t = LinearLayout.LayoutParams(MP, WC)
        t.topMargin = dp(3)
        col.addView(txt(l.title, 15f, Pal.WHITE, true), t)
        if (l.subtitle.isNotEmpty()) {
            val s = LinearLayout.LayoutParams(MP, WC)
            s.topMargin = dp(2)
            col.addView(txt(l.subtitle, 14f, Pal.LIGHT, false, 2), s)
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
