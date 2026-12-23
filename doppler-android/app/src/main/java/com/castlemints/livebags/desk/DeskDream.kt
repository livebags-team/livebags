package com.castlemints.livebags.desk

import android.app.Activity
import android.os.Bundle
import android.service.dreams.DreamService
import android.view.WindowManager

/**
 * "LiveBags desk": Android's screen saver (Settings > Display > Screen saver), shown while charging.
 * The Android counterpart of iPhone StandBy.
 */
class DeskDream : DreamService() {
    private var controller: DeskController? = null

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        isInteractive = false
        isFullscreen = true
        isScreenBright = false
        val view = DeskView(this)
        setContentView(view)
        controller = DeskController(this, view)
    }

    override fun onDreamingStarted() {
        super.onDreamingStarted()
        controller?.start()
    }

    override fun onDreamingStopped() {
        controller?.stop()
        controller = null
        super.onDreamingStopped()
    }
}

/** Full-screen preview of desk mode, opened from the app (and used for screenshots). */
class DeskActivity : Activity() {
    private lateinit var controller: DeskController

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val view = DeskView(this)
        view.setOnClickListener { finish() }
        setContentView(view)
        controller = DeskController(this, view)
    }

    override fun onStart() {
        super.onStart()
        controller.start()
    }

    override fun onStop() {
        controller.stop()
        super.onStop()
    }
}
