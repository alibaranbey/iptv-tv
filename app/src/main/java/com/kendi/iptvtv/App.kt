package com.kendi.iptvtv

import android.app.Application
import android.content.Context
import com.kendi.iptvtv.data.Repository
import com.kendi.iptvtv.data.Store

/** Basit servis bulucu: tüm uygulama tek bir Store ve Repository kullanır. */
object Graph {
    lateinit var store: Store
        private set
    lateinit var repo: Repository
        private set

    /** Uygulama açılışında son hesaba otomatik giriş yalnızca bir kez denenir. */
    var autoLoginTried = false

    /** "Açılışta son kanal" bu oturumda bir kez uygulanır. */
    var autoStartDone = false

    /** Uyku zamanlayıcısı: yayının kapanacağı an (0 = kapalı) ve seçilen süre (dk). */
    var sleepAt = 0L
    var sleepMinutes = 0

    /** Oynatma hızı ve görüntü oranı (uygulama açık kaldıkça geçerli). */
    var playbackSpeed = 1f
    var resizeMode = 0   // 0 sığdır, 1 doldur (kırp), 2 esnet

    fun init(context: Context) {
        store = Store(context.applicationContext)
        repo = Repository(store)
    }
}

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        Graph.init(this)
    }
}
