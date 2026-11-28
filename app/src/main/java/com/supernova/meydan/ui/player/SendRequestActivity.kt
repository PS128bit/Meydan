package com.supernova.meydan.ui.player

import android.os.Bundle
import android.view.View
import android.widget.EditText
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.supernova.meydan.R
import com.supernova.meydan.data.Booking
import com.supernova.meydan.data.Session
import com.supernova.meydan.data.local.BookingDao
import com.supernova.meydan.data.local.VenueDao
import com.supernova.meydan.sync.requestSync
import com.supernova.meydan.ui.EXTRA_BOOKING
import com.supernova.meydan.ui.EXTRA_COURT
import com.supernova.meydan.ui.EXTRA_END
import com.supernova.meydan.ui.EXTRA_START
import com.supernova.meydan.ui.EXTRA_TOTAL
import com.supernova.meydan.ui.EXTRA_VENUE
import com.supernova.meydan.ui.navigate
import com.supernova.meydan.ui.rupees
import com.supernova.meydan.ui.toast
import com.supernova.meydan.util.dayLabel
import com.supernova.meydan.util.hoursBetween
import com.supernova.meydan.util.hoursText
import com.supernova.meydan.util.nowServer
import com.supernova.meydan.util.sportLabel
import com.supernova.meydan.util.timeRange
import java.util.UUID

/**
 * Screen 09: confirm and send the request. It is saved on the phone first
 * (so it works offline) and uploaded by the sync — right away if online.
 */
class SendRequestActivity : AppCompatActivity() {

    private var players = 10

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_send_request)

        val venue = VenueDao.get(intent.getLongExtra(EXTRA_VENUE, 0)) ?: run { finish(); return }
        val court = intent.getIntExtra(EXTRA_COURT, 1)
        val start = intent.getStringExtra(EXTRA_START) ?: run { finish(); return }
        val end = intent.getStringExtra(EXTRA_END) ?: run { finish(); return }
        val total = intent.getIntExtra(EXTRA_TOTAL, 0)
        val hours = hoursBetween(start, end)

        players = when (venue.sport) {
            "cricket" -> 22
            "padel", "squash", "table_tennis" -> 4
            "swimming" -> 2
            "event_hall", "workshop" -> 30
            else -> 10
        }

        findViewById<View>(R.id.btnBack).setOnClickListener { finish() }
        findViewById<TextView>(R.id.txtReqVenue).text = venue.name
        findViewById<TextView>(R.id.txtReqCourt).text =
            listOfNotNull(sportLabel(venue.sport), "Court $court", venue.area).joinToString(" · ")
        findViewById<TextView>(R.id.txtReqDate).text = dayLabel(start)
        findViewById<TextView>(R.id.txtReqTime).text = timeRange(start, end)
        findViewById<TextView>(R.id.txtReqRate).text = "${hoursText(hours)} · from ${rupees(venue.priceStandard)}/hr"
        findViewById<TextView>(R.id.txtReqTotal).text = rupees(total)

        val txtPlayers = findViewById<TextView>(R.id.txtPlayers)
        txtPlayers.text = players.toString()
        findViewById<View>(R.id.btnPlayersMinus).setOnClickListener {
            if (players > 1) players--
            txtPlayers.text = players.toString()
        }
        findViewById<View>(R.id.btnPlayersPlus).setOnClickListener {
            if (players < 300) players++
            txtPlayers.text = players.toString()
        }

        findViewById<View>(R.id.btnSendRequest).setOnClickListener {
            val me = Session.user ?: return@setOnClickListener
            val venueServerId = venue.serverId
            if (venueServerId == null) { toast("This ground isn't on the server yet"); return@setOnClickListener }
            if (venue.ownerId == me.id) { toast("You can't book your own ground"); return@setOnClickListener }

            val note = findViewById<EditText>(R.id.etMessage).text.toString().trim().ifEmpty { null }
            val localId = BookingDao.insertNew(Booking(
                clientUuid = UUID.randomUUID().toString(),
                venueId = venueServerId, venueName = venue.name, venueSport = venue.sport,
                venueAddress = venue.address, venueCover = venue.coverUrl,
                playerId = me.id, playerName = me.name, playerPhone = me.phone,
                ownerId = venue.ownerId, ownerName = venue.ownerName ?: "The owner",
                courtNo = court, startAt = start, endAt = end, players = players, note = note,
                totalPrice = total, status = "pending", createdAt = nowServer(),
            ))
            requestSync(this)   // uploads now if online, otherwise as soon as the phone is back online
            navigate(RequestSentActivity::class.java) { putExtra(EXTRA_BOOKING, localId) }
            finish()
        }
    }
}
