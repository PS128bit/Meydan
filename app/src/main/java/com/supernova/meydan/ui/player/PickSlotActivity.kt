package com.supernova.meydan.ui.player

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.widget.GridLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.button.MaterialButton
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import com.supernova.meydan.R
import com.supernova.meydan.data.Venue
import com.supernova.meydan.data.local.VenueDao
import com.supernova.meydan.data.objects
import com.supernova.meydan.data.remote.Api
import com.supernova.meydan.data.remote.data
import com.supernova.meydan.ui.DayAdapter
import com.supernova.meydan.ui.EXTRA_COURT
import com.supernova.meydan.ui.EXTRA_END
import com.supernova.meydan.ui.EXTRA_START
import com.supernova.meydan.ui.EXTRA_TOTAL
import com.supernova.meydan.ui.EXTRA_VENUE
import com.supernova.meydan.ui.colorOf
import com.supernova.meydan.ui.navigate
import com.supernova.meydan.ui.rupees
import com.supernova.meydan.ui.toast
import com.supernova.meydan.util.Net
import com.supernova.meydan.util.bookingPrice
import com.supernova.meydan.util.hourLabel
import com.supernova.meydan.util.hoursText
import com.supernova.meydan.util.openingWindow
import com.supernova.meydan.util.parseDt
import com.supernova.meydan.util.toServer
import java.time.LocalDate
import java.time.LocalDateTime

/**
 * Screen 08: pick a day, a court and back-to-back slots.
 * Slots come from the ground's opening hours; which ones are taken comes
 * from the server (venues/slots.php). Offline, every open hour shows and the
 * server checks for clashes when the request uploads.
 */
class PickSlotActivity : AppCompatActivity() {

    private lateinit var venue: Venue
    private lateinit var grid: GridLayout
    private lateinit var txtSelectedTime: TextView
    private lateinit var txtSelectedTotal: TextView
    private lateinit var btnNext: MaterialButton

    private var day: LocalDate = LocalDate.now()
    private var court = 1
    private var slots: List<LocalDateTime> = emptyList()           // start of each slot
    private var taken: List<Taken> = emptyList()                   // from the server
    private var picked: IntRange? = null                           // indexes into slots

    private data class Taken(val court: Int, val start: LocalDateTime, val end: LocalDateTime, val mine: Boolean)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_pick_slot)

        venue = VenueDao.get(intent.getLongExtra(EXTRA_VENUE, 0)) ?: run { finish(); return }
        findViewById<TextView>(R.id.txtSlotVenue).text = venue.name

        grid = findViewById(R.id.gridSlots)
        txtSelectedTime = findViewById(R.id.txtSelectedTime)
        txtSelectedTotal = findViewById(R.id.txtSelectedTotal)
        btnNext = findViewById(R.id.btnNext)

        // Courts: one chip per court the ground has.
        val courts = findViewById<ChipGroup>(R.id.chipGroupCourt)
        courts.removeAllViews()
        for (n in 1..venue.courts) {
            val chip = LayoutInflater.from(this).inflate(R.layout.item_court_chip, courts, false) as Chip
            chip.id = View.generateViewId()
            chip.text = "Court $n"
            chip.isChecked = n == 1
            chip.setOnClickListener { court = n; picked = null; render() }
            courts.addView(chip)
        }

        // Next 7 days.
        val days = (0L until 7L).map { LocalDate.now().plusDays(it) }
        findViewById<RecyclerView>(R.id.rvDays).adapter = DayAdapter(days, 0) { d ->
            day = d
            loadDay()
        }

        findViewById<View>(R.id.btnBack).setOnClickListener { finish() }
        btnNext.setOnClickListener {
            val range = picked ?: return@setOnClickListener
            val start = slots[range.first]
            val end = slots[range.last].plusMinutes(venue.slotMinutes.toLong())
            navigate(SendRequestActivity::class.java) {
                putExtra(EXTRA_VENUE, venue.localId)
                putExtra(EXTRA_COURT, court)
                putExtra(EXTRA_START, start.toServer())
                putExtra(EXTRA_END, end.toServer())
                putExtra(EXTRA_TOTAL, bookingPrice(venue, start, end))
            }
        }

        if (!Net.isOnline) toast("You're offline. The owner's server checks the slot when your request uploads.")
        loadDay()
    }

    /** Build the day's slots from opening hours, then ask the server which are taken. */
    private fun loadDay() {
        picked = null
        taken = emptyList()
        val window = openingWindow(venue, day)
        slots = if (window == null) emptyList() else generateSequence(window.first) { it.plusMinutes(venue.slotMinutes.toLong()) }
            .takeWhile { !it.plusMinutes(venue.slotMinutes.toLong()).isAfter(window.second) }
            .toList()
        render()

        val serverId = venue.serverId ?: return
        val asked = day
        Api.get("venues/slots.php", mapOf("venue_id" to serverId, "date" to day.toString()), { resp ->
            if (asked != day) return@get
            taken = resp.data.optJSONArray("taken").objects().map {
                Taken(it.getInt("court_no"), parseDt(it.getString("start_at")), parseDt(it.getString("end_at")), it.optBoolean("is_mine"))
            }
            render()
        }, { })
    }

    private fun isTaken(i: Int): Boolean {
        val s = slots[i]
        val e = s.plusMinutes(venue.slotMinutes.toLong())
        if (!s.isAfter(LocalDateTime.now())) return true      // already started
        return taken.any { it.court == court && it.start.isBefore(e) && it.end.isAfter(s) }
    }

    private fun isMine(i: Int): Boolean {
        val s = slots[i]
        val e = s.plusMinutes(venue.slotMinutes.toLong())
        return taken.any { it.mine && it.court == court && it.start.isBefore(e) && it.end.isAfter(s) }
    }

    private fun tap(i: Int) {
        if (isTaken(i)) {
            toast(if (isMine(i)) "You've already asked for this slot" else "That slot is already taken")
            return
        }
        val p = picked
        picked = when {
            p == null -> i..i
            i in p && p.first == p.last -> null                     // un-pick the only slot
            i == p.first -> (p.first + 1)..p.last                   // shrink from the start
            i == p.last -> p.first until p.last                     // shrink from the end
            i == p.first - 1 -> i..p.last                           // grow back-to-back
            i == p.last + 1 -> p.first..i
            else -> i..i                                            // not next to it: start again
        }
        render()
    }

    private fun render() {
        grid.removeAllViews()
        val inflater = LayoutInflater.from(this)
        slots.forEachIndexed { i, start ->
            val cell = inflater.inflate(R.layout.item_slot, grid, false) as TextView
            cell.text = hourLabel(start.toLocalTime())
            val p = picked
            when {
                p != null && i in p -> {
                    cell.setBackgroundResource(R.drawable.bg_slot_selected)
                    cell.setTextColor(colorOf(R.color.obsidian))
                }
                isTaken(i) -> {
                    cell.setBackgroundResource(R.drawable.bg_slot_taken)
                    cell.setTextColor(colorOf(R.color.line_dark))
                }
                else -> {
                    cell.setBackgroundResource(R.drawable.bg_slot_open)
                    cell.setTextColor(colorOf(R.color.white))
                }
            }
            cell.setOnClickListener { tap(i) }
            grid.addView(cell)
        }

        val p = picked
        if (slots.isEmpty()) {
            txtSelectedTime.text = "Closed on this day"
            txtSelectedTotal.text = ""
            btnNext.isEnabled = false
            return
        }
        if (p == null || p.isEmpty()) {
            txtSelectedTime.text = "Pick at least one slot"
            txtSelectedTotal.text = rupees(0)
            btnNext.isEnabled = false
            return
        }
        val start = slots[p.first]
        val end = slots[p.last].plusMinutes(venue.slotMinutes.toLong())
        val hours = (p.last - p.first + 1) * venue.slotMinutes / 60.0
        val hoursLabel = if (hours % 1.0 == 0.0) hoursText(hours.toInt()) else "$hours hours"
        txtSelectedTime.text = "$hoursLabel · ${hourLabel(start.toLocalTime())} – ${hourLabel(end.toLocalTime())}"
        txtSelectedTotal.text = rupees(bookingPrice(venue, start, end))
        btnNext.isEnabled = true
    }
}
