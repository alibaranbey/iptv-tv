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
