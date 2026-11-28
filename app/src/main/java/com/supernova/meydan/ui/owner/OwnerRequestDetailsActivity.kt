package com.supernova.meydan.ui.owner

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.button.MaterialButton
import com.supernova.meydan.R
import com.supernova.meydan.data.Booking
import com.supernova.meydan.data.local.BookingDao
import com.supernova.meydan.data.local.VenueDao
import com.supernova.meydan.sync.SyncEngine
import com.supernova.meydan.ui.EXTRA_BOOKING_SERVER
import com.supernova.meydan.ui.EXTRA_DAY
import com.supernova.meydan.ui.EXTRA_REQUEST
import com.supernova.meydan.ui.EXTRA_VENUE_SERVER
import com.supernova.meydan.ui.isPast
import com.supernova.meydan.ui.navigate
import com.supernova.meydan.ui.rupees
import com.supernova.meydan.ui.tintBackground
import com.supernova.meydan.ui.toast
import com.supernova.meydan.util.friendlyDay
import com.supernova.meydan.util.hourLabel
import com.supernova.meydan.util.hoursBetween
import com.supernova.meydan.util.hoursText
import com.supernova.meydan.util.initials
import com.supernova.meydan.util.openingWindow
import com.supernova.meydan.util.parseDt
import com.supernova.meydan.util.shortTimeRange
import com.supernova.meydan.util.timeRange
import com.supernova.meydan.util.toServer
import java.time.Duration

/** Screen 22: one booking request, how it fits the day, Accept / Decline. */
class OwnerRequestDetailsActivity : AppCompatActivity() {

    private var booking: Booking? = null
    private val onSynced: () -> Unit = { reload() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_owner_request_details)
        findViewById<View>(R.id.btnBack).setOnClickListener { finish() }
    }

    override fun onResume() {
        super.onResume()
        reload()
        SyncEngine.addListener(onSynced)
        if (intent.hasExtra(EXTRA_BOOKING_SERVER)) SyncEngine.runNow(this)   // opened from a push
    }

    override fun onPause() {
        SyncEngine.removeListener(onSynced)
        super.onPause()
    }

    private fun reload() {
        val localId = intent.getLongExtra(EXTRA_REQUEST, 0)
        booking = if (localId != 0L) BookingDao.get(localId) else BookingDao.getByServerId(intent.getIntExtra(EXTRA_BOOKING_SERVER, 0))
        val b = booking ?: run {
            if (!intent.hasExtra(EXTRA_BOOKING_SERVER)) { toast("Request not found"); finish() }
            return
        }
        bind(b)
    }

    private fun bind(b: Booking) {
        val first = b.playerName.substringBefore(' ')
        val pending = b.status == "pending" && !b.isPast
        findViewById<TextView>(R.id.txtPlayerInitials).text = initials(b.playerName)
        findViewById<TextView>(R.id.txtPlayerName).text = b.playerName
        findViewById<TextView>(R.id.txtPlayerMeta).text = "${b.venueName} · Court ${b.courtNo} · ${b.players} players"

        val phone = b.playerPhone
        val note = findViewById<TextView>(R.id.txtNumberNote)
        if (b.status == "accepted" && phone != null) {
            note.text = "Call $first: $phone"
            note.setOnClickListener { startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:$phone"))) }
        } else {
            note.text = "$first's number is shared with you once you accept."
        }

        findViewById<TextView>(R.id.txtSlotDay).text = "${friendlyDay(b.startAt)} · ${hoursText(hoursBetween(b.startAt, b.endAt))}"
        findViewById<TextView>(R.id.txtSlotTime).text = timeRange(b.startAt, b.endAt)
        findViewById<TextView>(R.id.txtSlotPrice).text = rupees(b.totalPrice)
        findViewById<TextView>(R.id.txtMessageLabel).text = "$first says"
        findViewById<TextView>(R.id.txtMessage).text = b.note ?: "No message."
        findViewById<TextView>(R.id.txtHeadsUp).text =
            "Accepting blocks ${shortTimeRange(b.startAt, b.endAt)} on ${friendlyDay(b.startAt)} for Court ${b.courtNo}. " +
                getString(R.string.owner_heads_up_2)

        drawDayFit(b)

        val btnAccept = findViewById<MaterialButton>(R.id.btnAccept)
        val btnDecline = findViewById<View>(R.id.btnDecline)
        if (pending) {
            btnAccept.isEnabled = true
            btnAccept.text = getString(R.string.owner_accept_request)
            btnDecline.visibility = View.VISIBLE
        } else {
            btnAccept.isEnabled = false
            btnDecline.visibility = View.GONE
            btnAccept.text = when (b.status) {
                "accepted" -> "Accepted"
                "cancelled" -> "Cancelled by player"
                "pending" -> "Expired"
                else -> "Declined"
            }
        }
        btnAccept.setOnClickListener {
            respondToRequest(b, accept = true) { updated ->
                navigate(OwnerScheduleActivity::class.java) {
                    putExtra(EXTRA_VENUE_SERVER, updated.venueId)
                    putExtra(EXTRA_DAY, parseDt(updated.startAt).toLocalDate().toString())
                }
                finish()
            }
        }
        btnDecline.setOnClickListener { respondToRequest(b, accept = false) { finish() } }
    }

    /**
     * The strip of blocks under the time = the ground's opening hours that day.
     * Dark = already booked, mint = this request, yellow = another pending request.
     */
    private fun drawDayFit(b: Booking) {
        val strip = findViewById<ViewGroup>(R.id.layoutDayFit)
        val venue = VenueDao.getByServerId(b.venueId)
        val start = parseDt(b.startAt)
        val end = parseDt(b.endAt)
        // The opening day this booking belongs to (after midnight counts as the day before).
        val window = venue?.let { v ->
            listOf(start.toLocalDate(), start.toLocalDate().minusDays(1))
                .mapNotNull { openingWindow(v, it) }
                .firstOrNull { !start.isBefore(it.first) && !end.isAfter(it.second) }
        }
        val fitsText = findViewById<TextView>(R.id.txtFitsDay)
        if (venue == null || window == null) {
            strip.visibility = View.GONE
            fitsText.text = "Outside your usual opening hours."
            return
        }
        strip.visibility = View.VISIBLE
        val others = BookingDao.forVenueBetween(b.venueId, window.first.toServer(), window.second.toServer())
            .filter { it.courtNo == b.courtNo && it.localId != b.localId }
        val n = strip.childCount
        val totalMin = Duration.between(window.first, window.second).toMinutes()
        for (i in 0 until n) {
            val s = window.first.plusMinutes(totalMin * i / n)
            val e = window.first.plusMinutes(totalMin * (i + 1) / n)
            fun overlaps(a: Booking) = parseDt(a.startAt).isBefore(e) && parseDt(a.endAt).isAfter(s)
            val color = when {
                start.isBefore(e) && end.isAfter(s) -> R.color.mint
                others.any { it.status == "accepted" && overlaps(it) } -> R.color.obsidian
                others.any { it.status == "pending" && overlaps(it) } -> R.color.vault_yellow
                else -> R.color.mist_2
            }
            strip.getChildAt(i).tintBackground(color)
        }
        // Start / end labels under the strip.
        val parent = strip.parent as ViewGroup
        (parent.getChildAt(parent.indexOfChild(strip) + 1) as? ViewGroup)?.let { labels ->
            (labels.getChildAt(0) as? TextView)?.text = hourLabel(window.first.toLocalTime())
            (labels.getChildAt(1) as? TextView)?.text = hourLabel(window.second.toLocalTime())
        }
        val clash = others.any { it.status == "accepted" && parseDt(it.startAt).isBefore(end) && parseDt(it.endAt).isAfter(start) }
        val otherPending = others.count { it.status == "pending" && parseDt(it.startAt).isBefore(end) && parseDt(it.endAt).isAfter(start) }
        fitsText.text = when {
            clash -> "Clashes with a booking you already accepted."
            otherPending > 0 -> "Fits your day. $otherPending other request(s) want this time; they'll be declined if you accept."
            else -> getString(R.string.owner_fits_day)
        }
    }
}
