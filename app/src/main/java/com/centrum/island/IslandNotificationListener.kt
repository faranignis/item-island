package com.centrum.island

import android.app.Notification
import android.app.PendingIntent
import android.content.ComponentName
import android.graphics.Bitmap
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

/**
 * Membaca notifikasi (pesan, panggilan, timer) dan sesi media aktif,
 * lalu meneruskannya ke pulau lewat IslandBus.
 */
class IslandNotificationListener : NotificationListenerService() {

    private lateinit var prefs: Prefs
    private val keyMap = HashMap<String, String>()          // key notifikasi -> key aktivitas
    private val iconCache = HashMap<String, Bitmap>()
    private val controllers = ArrayList<MediaController>()
    private val cbs = HashMap<MediaController, MediaController.Callback>()
    private var sessionManager: MediaSessionManager? = null
    private var artSrc: Bitmap? = null
    private var artScaled: Bitmap? = null
    private val main = Handler(Looper.getMainLooper())
    private val removeMedia = Runnable { IslandBus.remove("media") }
    private val lastNotif = HashMap<String, Pair<String, Long>>()

    private val sessionsListener = MediaSessionManager.OnActiveSessionsChangedListener { list ->
        bindSessions(list)
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        prefs = Prefs(this)
        try {
            val msm = getSystemService(MediaSessionManager::class.java)
            sessionManager = msm
            val cn = ComponentName(this, IslandNotificationListener::class.java)
            msm.addOnActiveSessionsChangedListener(sessionsListener, cn)
            bindSessions(msm.getActiveSessions(cn))
        } catch (e: SecurityException) {
            // akses notifikasi belum diberikan penuh
        } catch (e: Exception) {
        }
        try {
            val now = activeNotifications
            if (now != null) {
                for (sbn in now) handle(sbn, true)
            }
        } catch (e: Exception) {
        }
    }

    override fun onListenerDisconnected() {
        super.onListenerDisconnected()
        main.removeCallbacks(removeMedia)
        try {
            sessionManager?.removeOnActiveSessionsChangedListener(sessionsListener)
        } catch (e: Exception) {
        }
        for ((c, cb) in cbs) {
            try {
                c.unregisterCallback(cb)
            } catch (e: Exception) {
            }
        }
        cbs.clear()
        controllers.clear()
        keyMap.clear()
        IslandBus.clearAll()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        handle(sbn, false)
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        val k = keyMap.remove(sbn.key)
        if (k != null) IslandBus.remove(k)
    }

    // ---------------------------------------------------------------- notifikasi

    private fun appLabel(pkg: String): String = try {
        packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString()
    } catch (e: Exception) {
        pkg
    }

    private fun appIcon(pkg: String): Bitmap? {
        val c = iconCache[pkg]
        if (c != null) return c
        val b = try {
            Util.toBitmap(packageManager.getApplicationIcon(pkg), 96)
        } catch (e: Exception) {
            null
        }
        if (b != null) iconCache[pkg] = b
        return b
    }

    private fun sendPi(pi: PendingIntent?) {
        try {
            pi?.send()
        } catch (e: PendingIntent.CanceledException) {
        }
    }

    private fun containsAny(s: String, words: List<String>): Boolean {
        for (w in words) if (s.contains(w)) return true
        return false
    }

    private fun handle(sbn: StatusBarNotification, initial: Boolean) {
        if (sbn.packageName == packageName) return
        val n = sbn.notification ?: return
        if ((n.flags and Notification.FLAG_GROUP_SUMMARY) != 0) return
        val ex = n.extras ?: return
        // notifikasi pemutar musik sudah ditangani lewat sesi media
        if (ex.containsKey(Notification.EXTRA_MEDIA_SESSION) || n.category == Notification.CATEGORY_TRANSPORT) return

        val title = ex.getCharSequence(Notification.EXTRA_TITLE)?.toString() ?: ""
        val text = (ex.getCharSequence(Notification.EXTRA_BIG_TEXT) ?: ex.getCharSequence(Notification.EXTRA_TEXT))?.toString() ?: ""
        val ongoing = (n.flags and Notification.FLAG_ONGOING_EVENT) != 0
        val chrono = ex.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER)
        val pkg = sbn.packageName

        when {
            n.category == Notification.CATEGORY_CALL -> {
                if (prefs.callEnabled) handleCall(sbn, n, ex, title, text, ongoing, chrono)
            }
            ongoing && chrono -> {
                if (prefs.timerEnabled) handleTimer(sbn, n, ex, title)
            }
            ongoing -> {
                // timer yang dijeda tidak lagi punya chronometer: jangan biarkan terus berjalan
                if (keyMap[sbn.key]?.startsWith("timer:") == true) {
                    keyMap.remove(sbn.key)?.let { IslandBus.remove(it) }
                }
            }
            else -> {
                if (initial || !prefs.notifEnabled) return
                handleNotif(sbn, n, title, text, pkg)
            }
        }
    }

    private fun handleCall(
        sbn: StatusBarNotification, n: Notification, ex: android.os.Bundle,
        title: String, text: String, ongoing: Boolean, chrono: Boolean
    ) {
        val callType = ex.getInt("android.callType", 0)
        val ongoingCall = callType == 2 || chrono || (ongoing && callType != 1 && n.fullScreenIntent == null)
        val l = Live("call", Kind.CALL)
        l.title = if (title.isNotBlank()) title else appLabel(sbn.packageName)
        l.incoming = !ongoingCall
        l.subtitle = if (l.incoming) "Panggilan masuk" else text
        l.whenMs = if (n.`when` > 0L) n.`when` else System.currentTimeMillis()
        // foto kontak bila ada
        val photo = try {
            Util.toBitmap(n.getLargeIcon()?.loadDrawable(this), 144)
        } catch (e: Exception) {
            null
        }
        l.icon = photo ?: appIcon(sbn.packageName)
        l.onTap = { sendPi(n.contentIntent) }

        val acceptWords = listOf("answer", "accept", "terima", "jawab", "angkat")
        val declineWords = listOf("decline", "reject", "tolak", "hang", "end", "akhiri", "putus", "tutup", "dismiss")
        var accept: Notification.Action? = null
        var decline: Notification.Action? = null
        val acts = n.actions
        if (acts != null) {
            for (a in acts) {
                val t = (a.title?.toString() ?: "").lowercase()
                if (accept == null && containsAny(t, acceptWords)) {
                    accept = a
                } else if (decline == null && containsAny(t, declineWords)) {
                    decline = a
                }
            }
            if (accept == null && decline == null) {
                if (acts.size >= 2) {
                    decline = acts[0]
                    accept = acts[1]
                } else if (acts.size == 1) {
                    decline = acts[0]
                }
            }
        }
        val accPi = accept?.actionIntent
        val decPi = decline?.actionIntent
        if (accPi != null) l.accept = { sendPi(accPi) }
        if (decPi != null) l.decline = { sendPi(decPi) }

        keyMap[sbn.key] = l.key
        IslandBus.submit(l)
    }

    private fun handleTimer(sbn: StatusBarNotification, n: Notification, ex: android.os.Bundle, title: String) {
        val k = "timer:" + sbn.key
        val l = Live(k, Kind.TIMER)
        l.title = if (title.isNotBlank()) title else appLabel(sbn.packageName)
        l.whenMs = n.`when`
        l.countDown = ex.getBoolean("android.chronometerCountDown", false)
        l.icon = appIcon(sbn.packageName)
        l.onTap = { sendPi(n.contentIntent) }
        val items = ArrayList<ActionItem>()
        val acts = n.actions
        if (acts != null) {
            for (a in acts) {
                val label = a.title?.toString() ?: continue
                val pi = a.actionIntent
                items.add(ActionItem(label) { sendPi(pi) })
            }
        }
        l.actions = items
        keyMap[sbn.key] = k
        IslandBus.submit(l)
    }

    private fun handleNotif(sbn: StatusBarNotification, n: Notification, title: String, text: String, pkg: String) {
        if (title.isBlank() && text.isBlank()) return
        val cat = n.category
        if (cat == Notification.CATEGORY_PROGRESS || cat == Notification.CATEGORY_SERVICE ||
            cat == Notification.CATEGORY_STATUS || cat == Notification.CATEGORY_SYSTEM
        ) return

        // lewati notifikasi senyap (prioritas rendah)
        try {
            val r = Ranking()
            if (currentRanking.getRanking(sbn.key, r) && r.importance < android.app.NotificationManager.IMPORTANCE_DEFAULT) return
        } catch (e: Exception) {
        }

        val content = title + "|" + text
        val now = SystemClock.elapsedRealtime()
        val last = lastNotif[sbn.key]
        if (last != null && last.first == content && now - last.second < 60000L) return
        lastNotif[sbn.key] = content to now

        val l = Live("notif", Kind.NOTIF)
        l.appName = appLabel(pkg)
        l.title = title
        l.subtitle = text
        var big: Bitmap? = null
        try {
            big = Util.toBitmap(n.getLargeIcon()?.loadDrawable(this), 96)
        } catch (e: Exception) {
        }
        l.appIcon = appIcon(pkg)
        l.icon = big ?: l.appIcon
        l.onTap = { sendPi(n.contentIntent) }
        IslandBus.submit(l)
    }

    // ---------------------------------------------------------------- musik

    private fun bindSessions(list: List<MediaController>?) {
        for ((c, cb) in cbs) {
            try {
                c.unregisterCallback(cb)
            } catch (e: Exception) {
            }
        }
        cbs.clear()
        controllers.clear()
        if (list != null) {
            for (c in list) {
                val cb = object : MediaController.Callback() {
                    override fun onPlaybackStateChanged(state: PlaybackState?) {
                        publishMedia()
                    }

                    override fun onMetadataChanged(metadata: MediaMetadata?) {
                        publishMedia()
                    }

                    override fun onSessionDestroyed() {
                        publishMedia()
                    }
                }
                try {
                    c.registerCallback(cb)
                    cbs[c] = cb
                    controllers.add(c)
                } catch (e: Exception) {
                }
            }
        }
        publishMedia()
    }

    private fun removeMediaSoon() {
        main.removeCallbacks(removeMedia)
        main.postDelayed(removeMedia, 900L)
    }

    private fun publishMedia() {
        if (!prefs.mediaEnabled) {
            IslandBus.remove("media")
            return
        }
        var pick: MediaController? = null
        for (c in controllers) {
            if (c.playbackState?.state == PlaybackState.STATE_PLAYING) {
                pick = c
                break
            }
        }
        if (pick == null) {
            for (c in controllers) {
                val s = c.playbackState?.state
                if ((s == PlaybackState.STATE_PAUSED || s == PlaybackState.STATE_BUFFERING) && c.metadata != null) {
                    pick = c
                    break
                }
            }
        }
        val c = pick
        if (c == null) {
            removeMediaSoon()
            return
        }
        val md = c.metadata
        val st = c.playbackState
        val title = md?.getString(MediaMetadata.METADATA_KEY_TITLE) ?: ""
        val artist = md?.getString(MediaMetadata.METADATA_KEY_ARTIST)
            ?: md?.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST) ?: ""
        if (title.isBlank() && artist.isBlank()) {
            removeMediaSoon()
            return
        }

        val l = Live("media", Kind.MEDIA)
        l.title = title
        l.subtitle = artist
        l.playing = st?.state == PlaybackState.STATE_PLAYING
        l.position = st?.position ?: 0L
        l.positionAt = st?.lastPositionUpdateTime ?: SystemClock.elapsedRealtime()
        l.speed = st?.playbackSpeed ?: 1f
        l.duration = md?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: 0L
        l.icon = appIcon(c.packageName)

        val src = md?.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
            ?: md?.getBitmap(MediaMetadata.METADATA_KEY_ART)
            ?: md?.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON)
        if (src != null) {
            val same = try {
                artSrc?.let { it === src || it.sameAs(src) } == true
            } catch (e: Exception) {
                false
            }
            if (!same) {
                artSrc = src
                artScaled = try {
                    Bitmap.createScaledBitmap(src, 192, 192, true)
                } catch (e: Exception) {
                    src
                }
            }
            l.art = artScaled
        } else {
            artSrc = null
            artScaled = null
        }

        l.onToggle = {
            if (c.playbackState?.state == PlaybackState.STATE_PLAYING) c.transportControls.pause()
            else c.transportControls.play()
        }
        l.onPrev = { c.transportControls.skipToPrevious() }
        l.onNext = { c.transportControls.skipToNext() }
        l.onTap = {
            val launch = packageManager.getLaunchIntentForPackage(c.packageName)
            if (launch != null) {
                launch.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                try {
                    startActivity(launch)
                } catch (e: Exception) {
                }
            }
        }
        main.removeCallbacks(removeMedia)
        IslandBus.submit(l)
    }
}
