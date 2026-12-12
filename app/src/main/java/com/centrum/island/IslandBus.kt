package com.centrum.island

import android.os.Handler
import android.os.Looper

/**
 * Penghubung antara layanan pembaca data (notifikasi, musik, telepon)
 * dan layanan penggambar pulau. Semua dijalankan di main thread.
 */
object IslandBus {
    interface Sink {
        fun onSubmit(l: Live)
        fun onRemove(key: String)
        fun onConfig()
    }

    private val main = Handler(Looper.getMainLooper())
    private val persistent = LinkedHashMap<String, Live>()

    var sink: Sink? = null
        set(value) {
            field = value
            if (value != null) {
                main.post {
                    for (l in persistent.values.toList()) value.onSubmit(l)
                }
            }
        }

    fun submit(l: Live) {
        main.post {
            if (l.persistent) persistent[l.key] = l
            sink?.onSubmit(l)
        }
    }

    fun remove(key: String) {
        main.post {
            persistent.remove(key)
            sink?.onRemove(key)
        }
    }

    fun clearAll() {
        main.post {
            val keys = persistent.keys.toList()
            persistent.clear()
            for (k in keys) sink?.onRemove(k)
        }
    }

    fun configChanged() {
        main.post { sink?.onConfig() }
    }
}
