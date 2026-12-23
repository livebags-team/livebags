package com.castlemints.livebags

import android.app.Application
import com.castlemints.livebags.data.BagStore
import com.castlemints.livebags.live.LiveUpdates
import com.castlemints.livebags.net.ProxyClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

class LiveBagsApp : Application() {
    lateinit var store: BagStore
        private set
    lateinit var proxy: ProxyClient
        private set
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onCreate() {
        super.onCreate()
        com.castlemints.livebags.diag.Diag.install(this)
        store = BagStore(this)
        proxy = ProxyClient(BuildConfig.PROXY_URL)
        LiveUpdates.createChannels(this)
    }
}

val android.content.Context.app: LiveBagsApp get() = applicationContext as LiveBagsApp
