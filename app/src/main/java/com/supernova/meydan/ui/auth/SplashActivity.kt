package com.supernova.meydan.ui.auth

import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.appcompat.app.AppCompatActivity
import com.supernova.meydan.R
import com.supernova.meydan.data.Session
import com.supernova.meydan.sync.SyncEngine

class SplashActivity : AppCompatActivity() {

    private val handler = Handler(Looper.getMainLooper())

    private val next = Runnable {
        if (Session.isLoggedIn) {
            // Already logged in: open straight away from the local database
            // (works offline) and refresh in the background.
            SyncEngine.runNow(this)
            openHome()
        } else {
            startActivity(Intent(this, LoginActivity::class.java))
            finish() // so Back from Log in doesn't return to the splash
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_splash)
        handler.postDelayed(next, SPLASH_DELAY_MS)
    }

    override fun onDestroy() {
        // If the user leaves during the splash, don't open the next screen afterwards
        handler.removeCallbacks(next)
        super.onDestroy()
    }

    companion object {
        private const val SPLASH_DELAY_MS = 1200L
    }
}
