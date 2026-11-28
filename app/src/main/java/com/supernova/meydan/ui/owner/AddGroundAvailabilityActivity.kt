package com.supernova.meydan.ui.owner

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.CheckBox
import android.widget.RadioGroup
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.supernova.meydan.R
import com.supernova.meydan.data.Hours
import com.supernova.meydan.data.Session
import com.supernova.meydan.data.Venue
import com.supernova.meydan.data.local.VenueDao
import com.supernova.meydan.sync.requestSync
import com.supernova.meydan.ui.toast
import com.supernova.meydan.util.Net
import com.supernova.meydan.util.hourLabel
import java.time.Duration
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Screen 20: Add ground, step 3 of 3 — open days, hours, slot length,
 * blocked dates. Publish saves the ground on the phone and the sync uploads
 * it (and its photos) to the server.
 */
class AddGroundAvailabilityActivity : AppCompatActivity() {

    private val dayIds = listOf(R.id.dayMon, R.id.dayTue, R.id.dayWed, R.id.dayThu, R.id.dayFri, R.id.daySat, R.id.daySun)
    private val dayNames = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")
    private lateinit var slotLength: RadioGroup

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_owner_add_ground_availability)

        dayIds.forEachIndexed { i, id ->
            findViewById<CheckBox>(id).apply {
                isChecked = (i + 1) in GroundDraft.days
                setOnCheckedChangeListener { _, on ->
                    if (on) GroundDraft.days.add(i + 1) else GroundDraft.days.remove(i + 1)
                    updatePreview()
                }
            }
        }

        slotLength = findViewById(R.id.segSlotLength)
        slotLength.check(when (GroundDraft.slotMinutes) {
            30 -> R.id.segHalfHour
            120 -> R.id.segTwoHours
            else -> R.id.segOneHour
        })
        slotLength.setOnCheckedChangeListener { _, id ->
            GroundDraft.slotMinutes = when (id) {
                R.id.segHalfHour -> 30
                R.id.segTwoHours -> 120
                else -> 60
            }
            updatePreview()
        }

        findViewById<View>(R.id.txtHoursRange).setOnClickListener { pickHours() }
        findViewById<View>(R.id.layoutHoursBar).setOnClickListener { pickHours() }
        findViewById<View>(R.id.btnAddBlockedDate).setOnClickListener { pickBlockedDate() }
        findViewById<View>(R.id.btnRemoveBlockedDate).setOnClickListener {
            GroundDraft.blockedDates.clear()
            updatePreview()
        }
        findViewById<View>(R.id.btnBack).setOnClickListener { finish() }
        findViewById<View>(R.id.btnPublish).setOnClickListener { publish() }
        updatePreview()
    }

    /** Opening time, then closing time (closing earlier than opening = after midnight). */
    private fun pickHours() {
        val open = LocalTime.parse(GroundDraft.open)
        TimePickerDialog(this, { _, h, m ->
            GroundDraft.open = "%02d:%02d".format(h, m)
            val close = LocalTime.parse(GroundDraft.close)
            TimePickerDialog(this, { _, h2, m2 ->
                GroundDraft.close = "%02d:%02d".format(h2, m2)
                updatePreview()
            }, close.hour, close.minute, false).apply { setTitle("Closing time") }.show()
        }, open.hour, open.minute, false).apply { setTitle("Opening time") }.show()
    }

    private fun pickBlockedDate() {
        val d = LocalDate.now().plusDays(1)
        DatePickerDialog(this, { _, y, mo, day ->
            val date = LocalDate.of(y, mo + 1, day).toString()
            GroundDraft.blockedDates = mutableListOf(date)   // the layout shows one blocked date
            updatePreview()
        }, d.year, d.monthValue - 1, d.dayOfMonth).apply {
            datePicker.minDate = System.currentTimeMillis()
        }.show()
    }

    /** Open minutes per day (late-night hours wrap past midnight). */
    private fun openMinutes(): Long {
        val o = LocalTime.parse(GroundDraft.open)
        val c = LocalTime.parse(GroundDraft.close)
        val mins = Duration.between(o, c).toMinutes()
        return if (mins <= 0) mins + 24 * 60 else mins
    }

    /** "Players will see": slots a day and which days. */
    private fun updatePreview() {
        findViewById<TextView>(R.id.txtHoursRange).text =
            "${hourLabel(LocalTime.parse(GroundDraft.open))} – ${hourLabel(LocalTime.parse(GroundDraft.close))}"

        val perDay = openMinutes() / GroundDraft.slotMinutes
        val on = dayIds.indices.filter { (it + 1) in GroundDraft.days }
        val days = when {
            on.isEmpty() -> "no days picked"
            on.size == 7 -> "every day"
            on.last() - on.first() == on.size - 1 && on.size > 1 -> "${dayNames[on.first()]} – ${dayNames[on.last()]}"
            else -> on.joinToString(", ") { dayNames[it] }
        }
        findViewById<TextView>(R.id.txtSlotsPerDay).text = if (on.isEmpty()) "0" else perDay.toString()
        findViewById<TextView>(R.id.txtSlotsPerDayLabel).text = "slots a day, $days"

        val blocked = GroundDraft.blockedDates.firstOrNull()
        findViewById<View>(R.id.rowBlockedDate).visibility = if (blocked == null) View.GONE else View.VISIBLE
        if (blocked != null) {
            findViewById<TextView>(R.id.txtBlockedDate).text =
                LocalDate.parse(blocked).format(DateTimeFormatter.ofPattern("EEE d MMM", Locale.US)) + " · Closed"
        }
    }

    private fun publish() {
        val me = Session.user ?: return
        if (GroundDraft.days.isEmpty()) { toast("Pick at least one open day"); return }
        val d = GroundDraft
        val venue = Venue(
            ownerId = me.id, ownerName = me.name,
            name = d.name, sport = d.sport, description = d.description.ifBlank { null },
            address = d.address, area = d.address.substringBefore(',').trim().takeIf { it.length in 2..40 },
            city = if (d.address.contains("Rawalpindi", ignoreCase = true)) "Rawalpindi" else "Islamabad",
            facilities = d.facilities.toList() + if (d.sport in listOf("squash", "table_tennis", "swimming", "event_hall", "workshop")) listOf("indoor") else emptyList(),
            priceStandard = d.priceStandard, pricePeak = d.pricePeak,
            peakStart = if (d.pricePeak != null) "18:00" else null, peakEnd = if (d.pricePeak != null) "23:00" else null,
            slotMinutes = d.slotMinutes,
            hours = d.days.sorted().map { Hours(it, d.open, d.close) },
            blockedDates = d.blockedDates.toList(),
        )
        VenueDao.insertNew(venue, d.photos.toList())
        requestSync(this)
        toast(if (Net.isOnline) "${d.name} is going live" else "${d.name} is saved. It goes live when you're back online.")
        GroundDraft.reset()
        startActivity(Intent(this, OwnerHomeActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
        finish()
    }
}
