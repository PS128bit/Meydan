package com.supernova.meydan.ui.player

import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.res.ColorStateList
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.supernova.meydan.R
import com.supernova.meydan.data.Booking
import com.supernova.meydan.data.SyncState
import com.supernova.meydan.data.local.BookingDao
import com.supernova.meydan.data.remote.Api
import com.supernova.meydan.data.remote.data
import com.supernova.meydan.sync.SyncEngine
import com.supernova.meydan.ui.EXTRA_BOOKING
import com.supernova.meydan.ui.EXTRA_BOOKING_SERVER
import com.supernova.meydan.ui.StatusStyle
import com.supernova.meydan.ui.bindTimelineStep
import com.supernova.meydan.ui.canRate
import com.supernova.meydan.ui.colorOf
import com.supernova.meydan.ui.isPast
import com.supernova.meydan.ui.navigate
import com.supernova.meydan.ui.reference
import com.supernova.meydan.ui.rupees
import com.supernova.meydan.ui.showError
import com.supernova.meydan.ui.showStatus
import com.supernova.meydan.ui.style
import com.supernova.meydan.ui.toast
import com.supernova.meydan.util.Net
import com.supernova.meydan.util.dateTimeLabel
import com.supernova.meydan.util.dayLabel
import com.supernova.meydan.util.hoursBetween
import com.supernova.meydan.util.hoursText
import com.supernova.meydan.util.initials
import com.supernova.meydan.util.timeRange

/** Screen 12: one booking, its progress, the owner's contact and cancel. */
class BookingDetailsActivity : AppCompatActivity() {

    private var booking: Booking? = null
    private val onSynced: () -> Unit = { reload() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_booking_details)
        findViewById<View>(R.id.btnBack).setOnClickListener { finish() }
        findViewById<View>(R.id.btnMore).setOnClickListener {
            booking?.let { b -> toast(b.reference + (b.syncError?.let { " · $it" } ?: "")) }
        }
        findViewById<View>(R.id.btnMessageOwner).setOnClickListener {
            val phone = booking?.ownerPhone ?: return@setOnClickListener toast("Messaging opens once the owner confirms")
            startActivity(Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:$phone")))
        }
    }

    override fun onResume() {
        super.onResume()
        reload()
        SyncEngine.addListener(onSynced)
        // From a push: make sure the latest status is here.
        if (intent.hasExtra(EXTRA_BOOKING_SERVER)) SyncEngine.runNow(this)
    }

    override fun onPause() {
        SyncEngine.removeListener(onSynced)
        super.onPause()
    }

    private fun reload() {
        val localId = intent.getLongExtra(EXTRA_BOOKING, 0)
        booking = if (localId != 0L) BookingDao.get(localId) else BookingDao.getByServerId(intent.getIntExtra(EXTRA_BOOKING_SERVER, 0))
        booking?.let { bind(it) } ?: run {
            if (!intent.hasExtra(EXTRA_BOOKING_SERVER)) { toast("Booking not found"); finish() }
        }
    }

    private fun bind(b: Booking) {
        val style = b.style
        val confirmed = b.status == "accepted"

        // Status card (dark)
        findViewById<TextView>(R.id.txtBookingStatus).apply {
            showStatus(style)
            if (style == StatusStyle.CONFIRMED) {
                backgroundTintList = ColorStateList.valueOf(colorOf(R.color.mint))
                setTextColor(colorOf(R.color.obsidian))
            }
        }
        findViewById<TextView>(R.id.txtBookingDate).text = dayLabel(b.startAt)
        findViewById<TextView>(R.id.txtBookingTime).text = timeRange(b.startAt, b.endAt)
        findViewById<TextView>(R.id.txtBookingVenue).text = b.venueName
        findViewById<TextView>(R.id.txtBookingCourt).text = "Court ${b.courtNo} · ${b.players} players · ${b.reference}"

        // Timeline
        val sentLabel = when (b.syncState) {
            SyncState.NEW -> "Waiting to sync"
            SyncState.FAILED -> "Not sent: ${b.syncError ?: "refused by the server"}"
            else -> "Request sent"
        }
        bindTimelineStep(findViewById(R.id.stepRequested), sentLabel, dateTimeLabel(b.createdAt),
            done = b.syncState == SyncState.SYNCED, last = false)
        val ownerStep = when (b.status) {
            "accepted" -> "${b.ownerName} accepted"
            "declined" -> "${b.ownerName} declined" + (b.declineReason?.let { ": $it" } ?: "")
            "cancelled" -> "You cancelled"
            else -> "Waiting for ${b.ownerName}"
        }
        val ownerTime = b.respondedAt?.let { dateTimeLabel(it) } ?: b.cancelledAt?.let { dateTimeLabel(it) } ?: "You'll get a notification"
        bindTimelineStep(findViewById(R.id.stepAccepted), ownerStep, ownerTime,
            done = b.status != "pending", last = false)
        bindTimelineStep(findViewById(R.id.stepMatchDay), "Match day", "${dayLabel(b.startAt)}, ${timeRange(b.startAt, b.endAt)}",
            done = confirmed && b.isPast, last = false)
        val stepRate = findViewById<View>(R.id.stepRate)
        val rated = b.reviewId != null
        bindTimelineStep(stepRate, if (rated) "Rated. Thanks!" else "Rate your game",
            when {
                rated -> if (b.reviewId == BookingDao.REVIEW_PENDING) "Posts when you're back online" else "Your review is live"
                b.canRate -> "Tap here to rate"
                else -> "After you play"
            }, done = rated, last = true)
        stepRate.setOnClickListener {
            if (b.canRate) navigate(RateGameActivity::class.java) { putExtra(EXTRA_BOOKING, b.localId) }
        }

        // Owner contact: number only shown once the owner confirms
        findViewById<TextView>(R.id.txtOwnerInitials).text = initials(b.ownerName)
        findViewById<TextView>(R.id.txtOwnerName).text = b.ownerName
        val phone = b.ownerPhone
        findViewById<TextView>(R.id.txtOwnerPhone).text = if (confirmed && phone != null) phone else "Shared once confirmed"
        val btnCall = findViewById<View>(R.id.btnCallOwner)
        btnCall.visibility = if (confirmed && phone != null) View.VISIBLE else View.GONE
        btnCall.setOnClickListener { startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:$phone"))) }

        // Location
        findViewById<TextView>(R.id.txtBookingAddress).text = b.venueAddress
        findViewById<View>(R.id.btnDirections).setOnClickListener {
            try {
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=" + Uri.encode("${b.venueName}, ${b.venueAddress}"))))
            } catch (e: ActivityNotFoundException) {
                toast("No maps app on this phone")
            }
        }

        // Payment
        findViewById<TextView>(R.id.txtBookingRate).text = hoursText(hoursBetween(b.startAt, b.endAt))
        findViewById<TextView>(R.id.txtBookingTotal).text = rupees(b.totalPrice)

        // Cancel: pending/accepted bookings that haven't started
        val btnCancel = findViewById<View>(R.id.btnCancelBooking)
        val cancellable = (b.status == "pending" || b.status == "accepted") && !b.isPast && b.syncState != SyncState.FAILED
        btnCancel.visibility = if (cancellable) View.VISIBLE else View.GONE
        btnCancel.setOnClickListener { confirmCancel(b) }
    }

    private fun confirmCancel(b: Booking) {
        MaterialAlertDialogBuilder(this)
            .setTitle("Cancel this booking?")
            .setMessage("${b.ownerName} will be notified and the slot opens up for other players.")
            .setNegativeButton("Keep it", null)
            .setPositiveButton("Cancel booking") { _, _ -> cancel(b) }
            .show()
    }

    private fun cancel(b: Booking) {
        // Never reached the server: just forget it.
        if (b.syncState == SyncState.NEW || b.serverId == null) {
            BookingDao.delete(b.localId)
            toast("Request removed")
            finish()
            return
        }
        if (!Net.isOnline) { toast("Cancelling needs internet, so the owner hears about it"); return }
        Api.post("bookings/cancel.php", mapOf("id" to b.serverId), { resp ->
            BookingDao.upsertFromServer(Booking.from(resp.data.getJSONObject("booking")))
            toast("Booking cancelled")
            reload()
        }, { e -> showError(e) })
    }
}
