package com.supernova.meydan.util

import androidx.annotation.DrawableRes
import com.supernova.meydan.R
import com.supernova.meydan.data.Hours
import com.supernova.meydan.data.Venue
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/* Turning server values (datetimes, sports, prices) into what the screens show. */

private val SERVER_DT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss", Locale.US)
private val DAY_SHORT: DateTimeFormatter = DateTimeFormatter.ofPattern("EEE, d MMM", Locale.US)

fun parseDt(s: String): LocalDateTime = LocalDateTime.parse(s, SERVER_DT)
fun LocalDateTime.toServer(): String = format(SERVER_DT)
fun nowServer(): String = LocalDateTime.now().toServer()

/** "8 PM", "8:30 PM", "12 AM" */
fun hourLabel(t: LocalTime): String {
    val h = if (t.hour % 12 == 0) 12 else t.hour % 12
    val ampm = if (t.hour < 12) "AM" else "PM"
    return if (t.minute == 0) "$h $ampm" else "$h:${"%02d".format(t.minute)} $ampm"
}

/** "8:00 – 10:00 PM" or "11:00 PM – 1:00 AM" */
fun timeRange(startAt: String, endAt: String): String {
    val s = parseDt(startAt).toLocalTime()
    val e = parseDt(endAt).toLocalTime()
    fun hm(t: LocalTime) = "${if (t.hour % 12 == 0) 12 else t.hour % 12}:${"%02d".format(t.minute)}"
    val sameHalf = (s.hour < 12) == (e.hour < 12) && e.isAfter(s)
    return if (sameHalf) "${hm(s)} – ${hm(e)} ${if (e.hour < 12) "AM" else "PM"}"
    else "${hm(s)} ${if (s.hour < 12) "AM" else "PM"} – ${hm(e)} ${if (e.hour < 12) "AM" else "PM"}"
}

/** "7–9 PM" (short, for owner cards) */
fun shortTimeRange(startAt: String, endAt: String): String {
    val s = parseDt(startAt).toLocalTime()
    val e = parseDt(endAt).toLocalTime()
    return if ((s.hour < 12) == (e.hour < 12) && e.isAfter(s)) {
        hourLabel(s).substringBefore(' ') + "–" + hourLabel(e)
    } else hourLabel(s) + " – " + hourLabel(e)
}

/** "Sat, 23 Nov" */
fun dayLabel(dt: String): String = parseDt(dt).format(DAY_SHORT)

/** "Today", "Tomorrow" or "Sat, 23 Nov" */
fun friendlyDay(dt: String): String {
    val d = parseDt(dt).toLocalDate()
    val today = LocalDate.now()
    return when (d) {
        today -> "Today"
        today.plusDays(1) -> "Tomorrow"
        today.minusDays(1) -> "Yesterday"
        else -> d.format(DAY_SHORT)
    }
}

/** Hours between two datetimes (rounded). */
fun hoursBetween(startAt: String, endAt: String): Int =
    Duration.between(parseDt(startAt), parseDt(endAt)).toMinutes().let { ((it + 30) / 60).toInt() }.coerceAtLeast(1)

fun hoursText(h: Int) = if (h == 1) "1 hour" else "$h hours"

/** "5m", "2h", "3d", "1w" */
fun ago(dt: String?): String {
    if (dt == null) return ""
    val mins = Duration.between(parseDt(dt), LocalDateTime.now()).toMinutes().coerceAtLeast(0)
    return when {
        mins < 1 -> "now"
        mins < 60 -> "${mins}m"
        mins < 60 * 24 -> "${mins / 60}h"
        mins < 60 * 24 * 7 -> "${mins / (60 * 24)}d"
        else -> "${mins / (60 * 24 * 7)}w"
    }
}

/** "Thu 21 Nov, 6:12 PM" */
fun dateTimeLabel(dt: String): String {
    val d = parseDt(dt)
    return d.format(DateTimeFormatter.ofPattern("EEE d MMM", Locale.US)) + ", " + hourLabel(d.toLocalTime())
}

fun initials(name: String): String =
    name.split(' ').filter { it.isNotBlank() }.take(2).joinToString("") { it.first().uppercase() }

// ---------------------------------------------------------------- sports

val SPORTS = listOf("futsal", "cricket", "padel", "squash", "table_tennis", "swimming", "event_hall", "workshop")

fun sportLabel(sport: String): String = when (sport) {
    "futsal" -> "Futsal"
    "cricket" -> "Cricket"
    "padel" -> "Padel"
    "squash" -> "Squash"
    "table_tennis" -> "Table tennis"
    "swimming" -> "Swimming"
    "event_hall" -> "Event hall"
    "workshop" -> "Workshop"
    else -> sport.replaceFirstChar { it.uppercase() }
}

/** Court drawing used when a ground has no photo yet. */
@DrawableRes
fun sportCourt(sport: String): Int = when (sport) {
    "futsal" -> R.drawable.court_futsal
    "cricket" -> R.drawable.court_cricket
    "padel" -> R.drawable.court_padel
    "squash" -> R.drawable.court_squash
    "table_tennis" -> R.drawable.court_tabletennis
    "swimming" -> R.drawable.court_pool
    else -> R.drawable.court_hall
}

fun facilityLabel(f: String): String = when (f) {
    "parking" -> "Parking"
    "floodlights" -> "Floodlights"
    "changing_rooms" -> "Changing rooms"
    "water" -> "Drinking water"
    "indoor" -> "Indoor / covered"
    "washrooms" -> "Washrooms"
    "cafe" -> "Cafe"
    else -> f
}

// ---------------------------------------------------------------- opening hours & price

/** Today's (or [date]'s) opening window, or null if closed. Late-night hours end the next day. */
fun openingWindow(venue: Venue, date: LocalDate): Pair<LocalDateTime, LocalDateTime>? {
    if (date.toString() in venue.blockedDates) return null
    val h: Hours = venue.hours.firstOrNull { it.day == date.dayOfWeek.value } ?: return null
    val start = date.atTime(LocalTime.parse(h.open))
    var end = date.atTime(LocalTime.parse(h.close))
    if (!end.isAfter(start)) end = end.plusDays(1)
    return start to end
}

/** "6:00 AM – 11:00 PM, every day" style summary for Ground details. */
fun hoursSummary(venue: Venue): String {
    if (venue.hours.isEmpty()) return "Hours not set"
    val groups = venue.hours.groupBy { it.open to it.close }
    return groups.entries.joinToString("\n") { (oc, days) ->
        val range = hourLabel(LocalTime.parse(oc.first)) + " – " + hourLabel(LocalTime.parse(oc.second))
        val names = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")
        val d = days.map { it.day }.sorted()
        val which = when {
            d.size == 7 -> "every day"
            d.size > 1 && d.last() - d.first() == d.size - 1 -> "${names[d.first() - 1]} – ${names[d.last() - 1]}"
            else -> d.joinToString(", ") { names[it - 1] }
        }
        "$range, $which"
    }
}

/** "Open now · till 3 AM", "Opens 4 PM", "Closed today" */
fun openNowText(venue: Venue): String {
    val now = LocalDateTime.now()
    for (d in listOf(now.toLocalDate().minusDays(1), now.toLocalDate())) {
        val w = openingWindow(venue, d) ?: continue
        if (!now.isBefore(w.first) && now.isBefore(w.second)) return "Open now · till ${hourLabel(w.second.toLocalTime())}"
    }
    val today = openingWindow(venue, now.toLocalDate())
    return if (today != null && now.isBefore(today.first)) "Opens ${hourLabel(today.first.toLocalTime())}" else "Closed now"
}

/** Same pricing as the server (format.php booking_price): peak hours cost price_peak. */
fun bookingPrice(venue: Venue, start: LocalDateTime, end: LocalDateTime): Int {
    var total = 0.0
    var t = start
    val slot = venue.slotMinutes.toLong().coerceAtLeast(15)
    while (t.isBefore(end)) {
        var rate = venue.priceStandard
        val ps = venue.peakStart
        val pe = venue.peakEnd
        if (venue.pricePeak != null && ps != null && pe != null) {
            val hm = t.toLocalTime()
            val s = LocalTime.parse(ps)
            val e = LocalTime.parse(pe)
            val inPeak = if (!s.isAfter(e)) (!hm.isBefore(s) && hm.isBefore(e)) else (!hm.isBefore(s) || hm.isBefore(e))
            if (inPeak) rate = venue.pricePeak
        }
        total += rate * slot / 60.0
        t = t.plusMinutes(slot)
    }
    return Math.round(total).toInt()
}
