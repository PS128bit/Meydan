package com.supernova.meydan

import android.app.Application
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.supernova.meydan.data.Session
import com.supernova.meydan.data.local.MeydanDb
import com.supernova.meydan.data.remote.Api
import com.supernova.meydan.push.MeydanMessagingService
import com.supernova.meydan.push.Notifier
import com.supernova.meydan.sync.SyncEngine
import com.supernova.meydan.sync.SyncWorker
import com.supernova.meydan.util.Net

/**
 * Runs once when the app starts: opens the local database, the API client and
 * Firebase, and syncs whenever the network comes back.
 */
class MeydanApp : Application() {

    override fun onCreate() {
        super.onCreate()
        Session.init(this)
        MeydanDb.init(this)
        Api.init(this)
        Notifier.createChannel(this)
        initFirebase()

        // Back online → upload what was saved offline and download changes.
        Net.init(this) { if (Session.isLoggedIn) SyncEngine.runNow(this) }

        if (Session.isLoggedIn) {
            SyncWorker.enqueue(this)
            MeydanMessagingService.registerToken()
        }
    }

    /**
     * Firebase is set up in code with the values from app/google-services.json
     * (project meydan-58e3e), instead of the google-services Gradle plugin,
     * which doesn't support AGP 9 reliably yet.
     */
    private fun initFirebase() {
        if (FirebaseApp.getApps(this).isNotEmpty()) return
        val options = FirebaseOptions.Builder()
            .setApplicationId("1:400281795066:android:764b264255600c7c374c43")
            .setApiKey("AIzaSyBAKq55oUAymWPqAg8GZPW1ksqrEbrFeJ0")
            .setProjectId("meydan-58e3e")
            .setGcmSenderId("400281795066")
            .setStorageBucket("meydan-58e3e.firebasestorage.app")
            .build()
        FirebaseApp.initializeApp(this, options)
    }
}
