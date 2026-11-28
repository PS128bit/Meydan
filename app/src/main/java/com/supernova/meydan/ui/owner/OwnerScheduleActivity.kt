package com.supernova.meydan.ui.owner

import android.os.Bundle
import android.view.View
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.supernova.meydan.R
import com.supernova.meydan.data.Booking
import com.supernova.meydan.data.Session
import com.supernova.meydan.data.Venue
import com.supernova.meydan.data.local.BookingDao
import com.supernova.meydan.data.local.VenueDao
import com.supernova.meydan.data.objects
import com.supernova.meydan.data.remote.Api
import com.supernova.meydan.data.remote.data
import com.supernova.meydan.ui.DayAdapter
import com.supernova.meydan.ui.EXTRA_DAY
import com.supernova.meydan.ui.EXTRA_REQUEST
import com.supernova.meydan.ui.EXTRA_VENUE_SERVER
import com.supernova.meydan.ui.ScheduleAdapter
import com.supernova.meydan.ui.ScheduleSlot
import com.supernova.meydan.ui.SlotKind
import com.supernova.meydan.ui.navigate
import com.supernova.meydan.ui.setupOwnerNav
import com.supernova.meydan.ui.toast
import com.supernova.meydan.util.hourLabel
import com.supernova.meydan.util.openingWindow
import com.supernova.meydan.util.parseDt
import com.supernova.meydan.util.shortTimeRange
import com.supernova.meydan.util.toServer
import java.time.LocalDate

/** Screen 23: one ground's day, hour by hour — open, booked or waiting for an answer. */
class OwnerScheduleActivity : AppCompatActivity() {

    private var grounds: List<Venue> = emptyList()
    private var ground: Venue? = null
    private var day: LocalDate = LocalDate.now()
    private lateinit var adapter: ScheduleAdapter

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_owner_schedule)
        setupOwnerNav(R.id.nav_owner_schedule)

        intent.getStringExtra(EXTRA_DAY)?.let { runCatching { day = LocalDate.parse(it) } }
        val days = (0L until 7L).map { LocalDate.now().plusDays(it) }.let { if (day in it) it else listOf(day) + it }

        findViewById<RecyclerView>(R.id.rvScheduleDays).adapter =
            DayAdapter(days, days.indexOf(day).coerceAtLeast(0), light = true) { d ->
                day = d
                load()
            }

        adapter = ScheduleAdapter(
            emptyList(),
            onPendingClick = { slot -> open(slot.booking) },
            onBookedClick = { slot -> open(slot.booking) },
            onBlockClick = { slot ->
                toast("${slot.time} is open. To close a whole day, add a blocked date to the ground.")
            },
        )
        findViewById<RecyclerView>(R.id.rvScheduleSlots).adapter = adapter

        findViewById<View>(R.id.btnGroundSwitcher).setOnClickListener { pickGround() }
    }

    override fun onResume() {
        super.onResume()
        grounds = VenueDao.mine(Session.userId).filter { it.serverId != null }
        val wanted = ground?.serverId ?: intent.getIntExtra(EXTRA_VENUE_SERVER, 0)
        ground = grounds.firstOrNull { it.serverId == wanted } ?: grounds.firstOrNull()
        if (ground == null) {
            findViewById<TextView>(R.id.txtScheduleGround).text = "No grounds yet"
            adapter.submit(emptyList())
            toast("Add a ground first (Grounds tab)")
            return
        }
        load()
    }

    private fun open(b: Booking?) {
        if (b != null) navigate(OwnerRequestDetailsActivity::class.java) { putExtra(EXTRA_REQUEST, b.localId) }
    }

    private fun pickGround() {
        if (grounds.size < 2) { toast(if (grounds.isEmpty()) "No grounds yet" else "You have one ground"); return }
        MaterialAlertDialogBuilder(this)
            .setTitle("Pick a ground")
            .setItems(grounds.map { it.name }.toTypedArray()) { _, i ->
                ground = grounds[i]
                load()
            }
            .show()
    }

    /** Show the local copy right away, then refresh from the server. */
    private fun load() {
        val g = ground ?: return
        findViewById<TextView>(R.id.txtScheduleGround).text = g.name
        build(g)
        val asked = day
        Api.get("bookings/schedule.php", mapOf("venue_id" to g.serverId, "date" to day.toString()), { resp ->
            resp.data.optJSONArray("bookings").objects().forEach { BookingDao.upsertFromServer(Booking.from(it)) }
            if (asked == day && ground?.serverId == g.serverId) build(g)
        }, { })
    }

    private fun build(g: Venue) {
        val window = openingWindow(g, day)
        if (window == null) {
            adapter.submit(emptyList())
            setCounts(0, 0, 0)
            toast(if (day.toString() in g.blockedDates) "Blocked date: closed" else "Closed on this day")
            return
        }
        val bookings = BookingDao.forVenueBetween(g.serverId ?: 0, window.first.toServer(), window.second.toServer())
        val step = g.slotMinutes.toLong()
        val rows = mutableListOf<ScheduleSlot>()
        var t = window.first
        while (t.isBefore(window.second)) {
            val slotEnd = t.plusMinutes(step)
            val here = bookings.filter { parseDt(it.startAt).isBefore(slotEnd) && parseDt(it.endAt).isAfter(t) }
            val b = here.firstOrNull { it.status == "accepted" } ?: here.firstOrNull()
            if (b == null) {
                rows += ScheduleSlot(hourLabel(t.toLocalTime()), SlotKind.OPEN)
                t = slotEnd
                continue
            }
            // One row for the whole booking (from here to its end, within opening hours).
            val bEnd = parseDt(b.endAt).let { if (it.isAfter(window.second)) window.second else it }
            val n = ((java.time.Duration.between(t, bEnd).toMinutes() + step - 1) / step).toInt().coerceAtLeast(1)
            val more = if (here.size > 1) " · +${here.size - 1} more" else ""
            rows += if (b.status == "accepted") {
                ScheduleSlot(hourLabel(t.toLocalTime()), SlotKind.BOOKED, b.playerName, hours = n,
                    note = "Court ${b.courtNo} · ${shortTimeRange(b.startAt, b.endAt)}$more", booking = b)
            } else {
                ScheduleSlot(hourLabel(t.toLocalTime()), SlotKind.PENDING, b.playerName, hours = n,
                    note = "Court ${b.courtNo} · waiting for you$more", booking = b)
            }
            t = t.plusMinutes(step * n)
        }
        adapter.submit(rows)
        setCounts(
            rows.filter { it.kind == SlotKind.BOOKED }.sumOf { it.hours },
            rows.count { it.kind == SlotKind.PENDING },
            rows.count { it.kind == SlotKind.OPEN },
        )
    }

    private fun setCounts(booked: Int, pending: Int, open: Int) {
        findViewById<TextView>(R.id.txtCountBooked).text = "$booked booked"
        findViewById<TextView>(R.id.txtCountPending).text = "$pending pending"
        findViewById<TextView>(R.id.txtCountOpen).text = "$open open"
    }
}
