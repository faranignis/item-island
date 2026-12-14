package com.centrum.island

import android.accessibilityservice.AccessibilityService
import android.app.KeyguardManager
import android.app.NotificationManager
import android.bluetooth.BluetoothClass
import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.graphics.PixelFormat
import android.media.AudioManager
import android.os.BatteryManager
import android.os.Build
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.widget.FrameLayout

/**
 * Menggambar pulau di jendela TYPE_ACCESSIBILITY_OVERLAY, jadi tidak butuh
 * izin "tampil di atas aplikasi lain" dan tetap terlihat di atas status bar.
 */
class IslandAccessibilityService : AccessibilityService(), IslandView.Host {

    private lateinit var prefs: Prefs
    private lateinit var wm: WindowManager
    private lateinit var lp: WindowManager.LayoutParams
    private var root: FrameLayout? = null
    private var island: IslandView? = null
    private var attached = false
    private var receiversOn = false

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density + 0.5f).toInt()

    override fun onServiceConnected() {
        super.onServiceConnected()
        prefs = Prefs(this)
        wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        attach()
        registerReceivers()
    }

    private fun attach() {
        if (attached) return
        val r = FrameLayout(this)
        val v = IslandView(this, this, prefs)
        r.addView(v, v.newLayoutParams())

        val w = v.idleW() + dp(28)
        val h = v.idleH() + dp(24)
        lp = WindowManager.LayoutParams(
            w,
            h,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
            PixelFormat.TRANSLUCENT
        )
        lp.gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
        lp.y = dp(prefs.offsetYDp)
        lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        lp.title = "Centrum"
        disableMoveAnimation(lp)

        try {
            wm.addView(r, lp)
        } catch (e: Exception) {
            return
        }
        attached = true
        root = r
        island = v
        if (resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE) {
            r.visibility = View.GONE
        }
        IslandBus.sink = v
        v.onConfig()
    }

    private fun detach() {
        if (receiversOn) {
            try {
                unregisterReceiver(receiver)
            } catch (e: Exception) {
            }
            receiversOn = false
        }
        if (IslandBus.sink === island) IslandBus.sink = null
        val r = root
        if (attached && r != null) {
            try {
                wm.removeView(r)
            } catch (e: Exception) {
            }
        }
        attached = false
        root = null
        island = null
    }

    /** Matikan animasi geser bawaan sistem saat ukuran jendela berubah (tidak semua HP mengizinkan). */
    private fun disableMoveAnimation(p: WindowManager.LayoutParams) {
        try {
            val field = WindowManager.LayoutParams::class.java.getField("privateFlags")
            field.setInt(p, field.getInt(p) or 0x40) // PRIVATE_FLAG_NO_MOVE_ANIMATION
        } catch (e: Exception) {
        }
    }

    // ---------------------------------------------------------------- Host

    override fun resizeWindow(w: Int, h: Int, touchable: Boolean) {
        if (!attached) return
        val r = root ?: return
        val y = dp(prefs.offsetYDp)
        val flags = if (touchable) {
            lp.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()
        } else {
            lp.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        }
        // jangan sentuh jendela kalau tidak ada yang berubah
        if (lp.width == w && lp.height == h && lp.y == y && lp.flags == flags) return
        lp.width = w
        lp.height = h
        lp.y = y
        lp.flags = flags
        try {
            wm.updateViewLayout(r, lp)
        } catch (e: Exception) {
        }
    }

    override fun screenWidthPx(): Int = resources.displayMetrics.widthPixels

    // ---------------------------------------------------------------- siklus hidup

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        val r = root ?: return
        r.visibility = if (newConfig.orientation == Configuration.ORIENTATION_LANDSCAPE) View.GONE else View.VISIBLE
        island?.onConfig()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}

    override fun onInterrupt() {}

    override fun onUnbind(intent: Intent?): Boolean {
        detach()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        detach()
        super.onDestroy()
    }

    // ---------------------------------------------------------------- peristiwa sistem

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            when (i.action) {
                Intent.ACTION_POWER_CONNECTED -> if (prefs.chargingEnabled) postBattery(Kind.CHARGING)
                AudioManager.RINGER_MODE_CHANGED_ACTION -> if (prefs.ringerEnabled) postRinger()
                BluetoothDevice.ACTION_ACL_CONNECTED -> if (prefs.btEnabled) postBluetooth(i)
                Intent.ACTION_BATTERY_LOW -> if (prefs.chargingEnabled) postBattery(Kind.LOW_BATTERY)
                NotificationManager.ACTION_INTERRUPTION_FILTER_CHANGED -> if (prefs.dndEnabled) postDnd()
                Intent.ACTION_SCREEN_ON -> if (prefs.faceEnabled && isLocked()) postFace(false)
                Intent.ACTION_USER_PRESENT -> if (prefs.faceEnabled) postFace(true)
                Intent.ACTION_SCREEN_OFF -> IslandBus.remove("faceid")
            }
        }
    }

    private fun registerReceivers() {
        if (receiversOn) return
        val f = IntentFilter()
        f.addAction(Intent.ACTION_POWER_CONNECTED)
        f.addAction(AudioManager.RINGER_MODE_CHANGED_ACTION)
        f.addAction(BluetoothDevice.ACTION_ACL_CONNECTED)
        f.addAction(Intent.ACTION_BATTERY_LOW)
        f.addAction(NotificationManager.ACTION_INTERRUPTION_FILTER_CHANGED)
        f.addAction(Intent.ACTION_SCREEN_ON)
        f.addAction(Intent.ACTION_USER_PRESENT)
        f.addAction(Intent.ACTION_SCREEN_OFF)
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(receiver, f, Context.RECEIVER_EXPORTED)
        } else {
            registerReceiver(receiver, f)
        }
        receiversOn = true
    }

    private fun isLocked(): Boolean =
        (getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager).isKeyguardLocked

    private fun postFace(success: Boolean) {
        val l = Live("faceid", Kind.FACEID)
        l.level = if (success) 1 else 0
        IslandBus.submit(l)
    }

    private fun postDnd() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val filter = nm.currentInterruptionFilter
        if (filter == NotificationManager.INTERRUPTION_FILTER_UNKNOWN) return
        val l = Live("dnd", Kind.DND)
        l.playing = filter != NotificationManager.INTERRUPTION_FILTER_ALL
        IslandBus.submit(l)
    }

    private fun postBattery(kind: Kind) {
        val bi = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val lvl = bi?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = bi?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val l = Live(if (kind == Kind.CHARGING) "charging" else "lowbattery", kind)
        l.level = if (lvl >= 0 && scale > 0) lvl * 100 / scale else 0
        IslandBus.submit(l)
    }

    private fun postRinger() {
        val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val l = Live("ringer", Kind.RINGER)
        l.subtitle = "Mode dering"
        when (am.ringerMode) {
            AudioManager.RINGER_MODE_SILENT -> {
                l.title = "Senyap"
                l.emoji = "silent"
            }
            AudioManager.RINGER_MODE_VIBRATE -> {
                l.title = "Getar"
                l.emoji = "vibrate"
            }
            else -> {
                l.title = "Dering"
                l.emoji = "ring"
            }
        }
        IslandBus.submit(l)
    }

    @Suppress("DEPRECATION")
    private fun deviceOf(i: Intent): BluetoothDevice? =
        if (Build.VERSION.SDK_INT >= 33) {
            i.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
        } else {
            i.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
        }

    private fun postBluetooth(i: Intent) {
        val dev = deviceOf(i)
        var name: String? = null
        try {
            val major = dev?.bluetoothClass?.majorDeviceClass
            if (major != null && major != BluetoothClass.Device.Major.AUDIO_VIDEO &&
                major != BluetoothClass.Device.Major.WEARABLE
            ) {
                return
            }
            name = dev?.name
        } catch (e: SecurityException) {
            // izin Bluetooth belum diberikan
        }
        val l = Live("bt", Kind.BLUETOOTH)
        l.title = if (name.isNullOrEmpty()) "Perangkat Bluetooth" else name
        l.subtitle = "Tersambung"
        IslandBus.submit(l)
    }
}
