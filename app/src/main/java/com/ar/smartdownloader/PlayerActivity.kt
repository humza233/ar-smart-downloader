package com.ar.smartdownloader

import android.app.Activity
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.widget.FrameLayout
import android.widget.MediaController
import android.widget.Toast
import android.widget.VideoView

/** Plays a saved video or audio file inside the app. */
class PlayerActivity : Activity() {

    private lateinit var video: VideoView
    private var position = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val uri: Uri = intent.data ?: return finish()
        val root = FrameLayout(this)
        video = VideoView(this)
        root.addView(video, FrameLayout.LayoutParams(-1, -1, Gravity.CENTER))
        setContentView(root)
        val controls = MediaController(this)
        controls.setAnchorView(video)
        video.setMediaController(controls)
        video.setOnPreparedListener {
            video.start()
            controls.show()
        }
        video.setOnErrorListener { _, _, _ ->
            Toast.makeText(this, "Cannot play this file.", Toast.LENGTH_SHORT).show()
            finish()
            true
        }
        video.setVideoURI(uri)
    }

    override fun onPause() {
        super.onPause()
        if (::video.isInitialized) position = video.currentPosition
    }

    override fun onResume() {
        super.onResume()
        if (::video.isInitialized && position > 0) video.seekTo(position)
    }
}
