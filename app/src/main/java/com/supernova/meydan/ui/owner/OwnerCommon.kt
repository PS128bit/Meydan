package com.supernova.meydan.ui.owner

import android.app.Activity
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.supernova.meydan.data.Booking
import com.supernova.meydan.data.Session
import com.supernova.meydan.data.User
import com.supernova.meydan.data.local.BookingDao
import com.supernova.meydan.data.objects
import com.supernova.meydan.data.remote.Api
import com.supernova.meydan.data.remote.data
import com.supernova.meydan.sync.SyncEngine
import com.supernova.meydan.ui.goHome
import com.supernova.meydan.ui.inputDialog
import com.supernova.meydan.ui.logout
import com.supernova.meydan.ui.showError
import com.supernova.meydan.ui.toast
import com.supernova.meydan.util.Net

/**
 * Accept / decline a request (screens 17, 21, 22). This needs internet:
 * the server checks for clashes and tells the player straight away.
 */
fun Activity.respondToRequest(b: Booking, accept: Boolean, done: (Booking) -> Unit) {
    val id = b.serverId ?: return
    if (!Net.isOnline) {
        toast("Answering a request needs internet, so the player hears back right away")
        return
    }
    val send = { reason: String? ->
        Api.post("bookings/respond.php", mapOf("id" to id, "action" to if (accept) "accept" else "decline", "reason" to reason), { resp ->
            val d = resp.data
            val updated = Booking.from(d.getJSONObject("booking"))
            BookingDao.upsertFromServer(updated)
            val autoDeclined = d.optJSONArray("auto_declined")?.length() ?: 0
            toast(if (accept) {
                "Accepted. ${b.playerName.substringBefore(' ')} gets a notification." +
                    if (autoDeclined > 0) " $autoDeclined other request(s) for that time were declined." else ""
            } else "Declined. ${b.playerName.substringBefore(' ')} gets a notification.")
            SyncEngine.runNow(this)   // pick up the auto-declined ones too
            done(updated)
        }, { e -> showError(e) })
    }
    if (accept) send(null)
    else inputDialog("Decline request?", null, "Reason (optional), e.g. Court under maintenance",
        message = "${b.playerName} will be told it's declined.") { send(it.ifBlank { null }) }
}

/** Owners have no Profile tab: tapping the greeting on Owner home opens this. */
fun Activity.ownerMenu() {
    MaterialAlertDialogBuilder(this)
        .setTitle(Session.user?.name ?: "Owner")
        .setItems(arrayOf("Switch to player mode", "Log out")) { _, which ->
            if (which == 0) {
                Api.post("auth/update_profile.php", mapOf("role" to "player"), { resp ->
                    Session.user = User.from(resp.data.getJSONObject("user"))
                    goHome()
                    finish()
                }, { e ->
                    if (e.isNetwork) { goHome(); finish() } else showError(e)
                })
            } else {
                Api.post("auth/logout.php", emptyMap(), {}, {})
                logout()
            }
        }
        .show()
}

/** Owner summary from the server, kept for offline. */
fun loadOwnerSummary(done: () -> Unit) {
    Api.get("owner/summary.php", emptyMap(), { resp ->
        Session.ownerSummary = resp.data
        resp.data.optJSONArray("pending_requests").objects().forEach { BookingDao.upsertFromServer(Booking.from(it)) }
        resp.data.optJSONArray("today").objects().forEach { BookingDao.upsertFromServer(Booking.from(it)) }
        done()
    }, { done() })
}

/** The "Add ground" steps (18 → 19 → 20) fill this in; Publish saves it. */
object GroundDraft {
    var sport = "futsal"
    var name = ""
    var address = ""
    var description = ""
    var facilities = mutableSetOf("floodlights", "parking", "changing_rooms", "water")
    var photos = mutableListOf<String>()        // local file paths, cover first
    var priceStandard = 4000
    var pricePeak: Int? = 5000
    var days = mutableSetOf(1, 2, 3, 4, 5, 6, 7)
    var open = "16:00"
    var close = "03:00"
    var slotMinutes = 60
    var blockedDates = mutableListOf<String>()

    fun reset() {
        sport = "futsal"; name = ""; address = ""; description = ""
        facilities = mutableSetOf("floodlights", "parking", "changing_rooms", "water")
        photos = mutableListOf(); priceStandard = 4000; pricePeak = 5000
        days = mutableSetOf(1, 2, 3, 4, 5, 6, 7); open = "16:00"; close = "03:00"
        slotMinutes = 60; blockedDates = mutableListOf()
    }
}
