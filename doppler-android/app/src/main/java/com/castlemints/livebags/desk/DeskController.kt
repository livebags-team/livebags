package com.castlemints.livebags.desk

import android.content.Context
import com.castlemints.livebags.app
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Feeds a [DeskView] with live prices every 15 s. Shared by the screen saver and the preview activity. */
class DeskController(private val context: Context, private val view: DeskView) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var job: Job? = null

    fun start() {
        job?.cancel()
        job = scope.launch {
            while (true) {
                val store = context.app.store
                val open = store.bags.value.filter { it.isOpen }
                if (open.isNotEmpty()) {
                    runCatching { context.app.proxy.prices(open.map { it.mint }) }.onSuccess { quotes ->
                        val now = System.currentTimeMillis()
                        open.forEach { b ->
                            quotes[b.mint]?.priceUsd?.let { p -> store.update(b.id) { it.copy(lastPriceUsd = p, lastPriceAt = now) } }
                        }
                        view.updatedAt = now
                    }
                }
                view.bags = store.bags.value
                delay(15_000)
            }
        }
    }

    fun stop() {
        job?.cancel()
        job = null
    }
}
