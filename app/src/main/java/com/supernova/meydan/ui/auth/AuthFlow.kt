package com.supernova.meydan.ui.auth

import android.app.Activity
import com.supernova.meydan.data.Session
import com.supernova.meydan.data.User
import com.supernova.meydan.push.MeydanMessagingService
import com.supernova.meydan.sync.SyncEngine
import com.supernova.meydan.sync.SyncWorker
import com.supernova.meydan.ui.owner.OwnerHomeActivity
import com.supernova.meydan.ui.player.HomeActivity
import com.supernova.meydan.ui.startFresh
import org.json.JSONObject

/**
 * After log in / sign up: remember the user, download their data into the
 * local database, register for push, then open Home (or Owner home).
 */
fun Activity.finishLogin(data: JSONObject) {
    Session.saveLogin(User.from(data.getJSONObject("user")), data.getString("token"))
    data.optJSONObject("stats")?.let { Session.stats = it }
    Session.lastSyncAt = null
    SyncEngine.firstPull {
        MeydanMessagingService.registerToken()
        SyncWorker.enqueue(this)
        openHome()
    }
}

/** Players land on Home, owners on Owner home. */
fun Activity.openHome() {
    startFresh(if (Session.user?.isOwner == true) OwnerHomeActivity::class.java else HomeActivity::class.java)
}
