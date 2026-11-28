package com.supernova.meydan.push

import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import com.supernova.meydan.data.Session
import com.supernova.meydan.data.remote.Api
import com.supernova.meydan.sync.SyncEngine

/**
 * Receives push notifications from Firebase Cloud Messaging.
 * The server (backend/meydan_api/fcm.php) sends one when a request arrives,
 * is accepted/declined/cancelled, or a review is posted.
 */
class MeydanMessagingService : FirebaseMessagingService() {

    /** Firebase gave this phone a new address: tell our server. */
    override fun onNewToken(token: String) {
        if (Session.isLoggedIn && Session.pushEnabled) sendToken(token)
    }

    /** A push arrived while the app is open (when closed, Android shows it by itself). */
    override fun onMessageReceived(message: RemoteMessage) {
        val data = message.data
        val title = message.notification?.title ?: data["title"] ?: "Meydan"
        val body = message.notification?.body ?: data["body"] ?: ""
        Notifier.showPush(this, title, body, data["type"], data["ref_id"]?.toIntOrNull())
        // Pull the change (new request, new status) into the local database.
        SyncEngine.runNow(this)
    }

    companion object {
        /** Send this phone's push token to the server (after login, or when it changes). */
        fun registerToken() {
            if (!Session.isLoggedIn || !Session.pushEnabled) return
            FirebaseMessaging.getInstance().token.addOnSuccessListener { sendToken(it) }
        }

        private fun sendToken(token: String) {
            Api.post("auth/save_fcm_token.php", mapOf("fcm_token" to token), {}, {})
        }
    }
}
