package com.supernova.meydan.ui

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.RatingBar
import android.widget.TextView
import androidx.annotation.LayoutRes
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.button.MaterialButton
import com.supernova.meydan.R
import com.supernova.meydan.data.Booking
import com.supernova.meydan.data.Notice
import com.supernova.meydan.data.Review
import com.supernova.meydan.data.Venue
import com.supernova.meydan.data.local.SavedDao
import com.supernova.meydan.sync.requestSync
import com.supernova.meydan.util.ago
import com.supernova.meydan.util.friendlyDay
import com.supernova.meydan.util.hoursBetween
import com.supernova.meydan.util.hoursText
import com.supernova.meydan.util.initials
import com.supernova.meydan.util.openNowText
import com.supernova.meydan.util.parseDt
import com.supernova.meydan.util.shortTimeRange
import com.supernova.meydan.util.showPhoto
import com.supernova.meydan.util.sportCourt
import com.supernova.meydan.util.sportLabel
import com.supernova.meydan.util.timeRange
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/*
 * RecyclerView adapters. Each fills one of the item_*.xml layouts with data
 * from the local database.
 */

class SimpleVH(view: View) : RecyclerView.ViewHolder(view)

private fun ViewGroup.inflate(@LayoutRes layout: Int): View =
    LayoutInflater.from(context).inflate(layout, this, false)

/** Sport tiles on Home: sport code + how many grounds. */
class SportAdapter(
    private var items: List<Pair<String, Int>>,
    private val onClick: (String) -> Unit,
) : RecyclerView.Adapter<SimpleVH>() {

    fun submit(newItems: List<Pair<String, Int>>) {
        items = newItems
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) = SimpleVH(parent.inflate(R.layout.item_sport_tile))
    override fun getItemCount() = items.size

    override fun onBindViewHolder(holder: SimpleVH, position: Int) {
        val (sport, count) = items[position]
        val v = holder.itemView
        v.findViewById<ImageView>(R.id.imgSportCourt).setImageResource(sportCourt(sport))
        v.findViewById<TextView>(R.id.txtSportName).text = sportLabel(sport)
        v.findViewById<TextView>(R.id.txtSportCount).text = if (count == 1) "1 place" else "$count places"
        v.setOnClickListener { onClick(sport) }
    }
}

/** Ground cards on Home and Search results. The heart saves offline and syncs later. */
class VenueAdapter(
    private var items: List<Venue>,
    private val onClick: (Venue) -> Unit,
) : RecyclerView.Adapter<SimpleVH>() {

    fun submit(newItems: List<Venue>) {
        items = newItems
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) = SimpleVH(parent.inflate(R.layout.item_venue_card))
    override fun getItemCount() = items.size

    override fun onBindViewHolder(holder: SimpleVH, position: Int) {
        val venue = items[position]
        val v = holder.itemView
        v.findViewById<ImageView>(R.id.imgVenue).showPhoto(venue.coverSource, sportCourt(venue.sport))
        v.findViewById<TextView>(R.id.txtVenueSport).text = sportLabel(venue.sport).uppercase()
        v.findViewById<TextView>(R.id.txtVenueName).text = venue.name
        v.findViewById<TextView>(R.id.txtVenueArea).text = listOfNotNull(venue.area, venue.city).joinToString(" · ")
        v.findViewById<TextView>(R.id.txtVenueRating).text =
            if (venue.ratingCount == 0) "New" else String.format(Locale.US, "%.1f", venue.ratingAvg)
        v.findViewById<TextView>(R.id.txtVenueReviews).text = if (venue.ratingCount == 0) "" else "(${venue.ratingCount})"
        v.findViewById<TextView>(R.id.txtVenuePrice).text = rupees(venue.priceStandard)
        v.findViewById<TextView>(R.id.txtVenueSlotsLeft).text = openNowText(venue)

        val heart = v.findViewById<ImageView>(R.id.btnSave)
        val serverId = venue.serverId
        fun drawHeart(on: Boolean) {
            heart.setImageResource(if (on) R.drawable.ic_heart_filled else R.drawable.ic_heart)
            heart.tintImage(if (on) R.color.red else R.color.slate)
        }
        drawHeart(serverId != null && SavedDao.isSaved(serverId))
        heart.setOnClickListener {
            if (serverId == null) return@setOnClickListener
            val on = !SavedDao.isSaved(serverId)
            SavedDao.set(serverId, on)
            drawHeart(on)
            requestSync(v.context)
        }
        v.setOnClickListener { onClick(venue) }
    }
}

/** Match tickets on Home and Your matches. */
class TicketAdapter(
    private var items: List<Booking>,
    private val onClick: (Booking) -> Unit,
) : RecyclerView.Adapter<SimpleVH>() {

    fun submit(newItems: List<Booking>) {
        items = newItems
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) = SimpleVH(parent.inflate(R.layout.item_ticket))
    override fun getItemCount() = items.size

    override fun onBindViewHolder(holder: SimpleVH, position: Int) {
        val booking = items[position]
        bindTicket(holder.itemView, booking)
        holder.itemView.findViewById<View>(R.id.cardTicket).setOnClickListener { onClick(booking) }
    }

    companion object {
        /** Fills an item_ticket.xml view. Also used for "Your next match" on Home. */
        fun bindTicket(v: View, b: Booking) {
            val start = parseDt(b.startAt)
            v.findViewById<TextView>(R.id.txtTicketDay).text = start.format(DateTimeFormatter.ofPattern("EEE", Locale.US)).uppercase()
            v.findViewById<TextView>(R.id.txtTicketDate).text = start.dayOfMonth.toString()
            v.findViewById<TextView>(R.id.txtTicketMonth).text = start.format(DateTimeFormatter.ofPattern("MMM", Locale.US)).uppercase()
            v.findViewById<TextView>(R.id.txtTicketSport).text = "${sportLabel(b.venueSport)} · Court ${b.courtNo}"
            v.findViewById<TextView>(R.id.txtTicketStatus).showStatus(b.style)
            v.findViewById<TextView>(R.id.txtTicketVenue).text = b.venueName
            v.findViewById<TextView>(R.id.txtTicketTime).text = timeRange(b.startAt, b.endAt)
            v.findViewById<TextView>(R.id.txtTicketMeta).text =
                "${hoursText(hoursBetween(b.startAt, b.endAt))} · ${rupees(b.totalPrice)} at the ground"
        }
    }
}

/** Reviews on Ground details. */
class ReviewAdapter(private var items: List<Review>) : RecyclerView.Adapter<SimpleVH>() {

    fun submit(newItems: List<Review>) {
        items = newItems
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) = SimpleVH(parent.inflate(R.layout.item_review))
    override fun getItemCount() = items.size

    override fun onBindViewHolder(holder: SimpleVH, position: Int) {
        val r = items[position]
        val v = holder.itemView
        v.findViewById<TextView>(R.id.txtReviewerInitials).text = initials(r.playerName)
        v.findViewById<TextView>(R.id.txtReviewerName).text = r.playerName
        v.findViewById<TextView>(R.id.txtReviewDate).text = "Played ${friendlyDay(r.createdAt).lowercase()}"
        v.findViewById<RatingBar>(R.id.ratingReview).rating = r.groundRating.toFloat()
        val tags = r.tags.joinToString(" · ") { it.replace('_', ' ').replaceFirstChar { c -> c.uppercase() } }
        v.findViewById<TextView>(R.id.txtReviewBody).text = listOfNotNull(r.comment, tags.ifBlank { null }).joinToString("\n")
    }
}

/**
 * Date strip. Dark version (Pick a slot): selected day turns mint.
 * [light] version (owner Schedule): white cells, selected day turns obsidian.
 */
class DayAdapter(
    private val days: List<LocalDate>,
    private var selected: Int,
    private val light: Boolean = false,
    private val onSelect: (LocalDate) -> Unit,
) : RecyclerView.Adapter<SimpleVH>() {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) = SimpleVH(parent.inflate(R.layout.item_day))
    override fun getItemCount() = days.size

    override fun onBindViewHolder(holder: SimpleVH, position: Int) {
        val day = days[position]
        val v = holder.itemView
        val isSelected = position == selected
        val bg: Int
        val nameColor: Int
        val numberColor: Int
        if (light) {
            bg = if (isSelected) R.color.obsidian else R.color.white
            nameColor = if (isSelected) R.color.mint else R.color.slate
            numberColor = if (isSelected) R.color.white else R.color.obsidian
        } else {
            bg = if (isSelected) R.color.mint else R.color.charcoal_raised
            nameColor = if (isSelected) R.color.obsidian else R.color.slate_light
            numberColor = if (isSelected) R.color.obsidian else R.color.white
        }
        v.findViewById<TextView>(R.id.txtDayName).apply {
            text = day.format(DateTimeFormatter.ofPattern("EEE", Locale.US)).uppercase()
            setTextColor(context.getColor(nameColor))
        }
        v.findViewById<TextView>(R.id.txtDayNumber).apply {
            text = day.dayOfMonth.toString()
            setTextColor(context.getColor(numberColor))
        }
        v.tintBackground(bg)
        v.setOnClickListener {
            val pos = holder.bindingAdapterPosition
            if (pos == RecyclerView.NO_POSITION) return@setOnClickListener
            val old = selected
            selected = pos
            notifyItemChanged(old)
            notifyItemChanged(selected)
            onSelect(days[selected])
        }
    }
}

/** Picked photos (file paths) on Rate your game. Tapping the x removes one. */
class PhotoThumbAdapter(val paths: MutableList<String> = mutableListOf()) : RecyclerView.Adapter<SimpleVH>() {

    fun add(path: String) {
        paths.add(path)
        notifyItemInserted(paths.size - 1)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) = SimpleVH(parent.inflate(R.layout.item_photo_thumb))
    override fun getItemCount() = paths.size

    override fun onBindViewHolder(holder: SimpleVH, position: Int) {
        holder.itemView.findViewById<ImageView>(R.id.imgThumb).showPhoto(paths[position], R.drawable.court_futsal)
        holder.itemView.findViewById<ImageButton>(R.id.btnRemovePhoto).setOnClickListener {
            val pos = holder.bindingAdapterPosition
            if (pos != RecyclerView.NO_POSITION) {
                paths.removeAt(pos)
                notifyItemRemoved(pos)
            }
        }
    }
}

/** Photo gallery pages on Ground details (ViewPager2). */
class PhotoPagerAdapter(private val sources: List<String>, private val fallback: Int) : RecyclerView.Adapter<SimpleVH>() {
    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) = SimpleVH(parent.inflate(R.layout.item_photo_page))
    override fun getItemCount() = sources.size
    override fun onBindViewHolder(holder: SimpleVH, position: Int) {
        (holder.itemView as ImageView).showPhoto(sources[position], fallback)
    }
}

/** Saved ground tiles. Tapping the heart unsaves (offline OK, syncs later). */
class SavedAdapter(
    private var items: MutableList<Venue>,
    private val onClick: (Venue) -> Unit,
    private val onChanged: (count: Int) -> Unit,
) : RecyclerView.Adapter<SimpleVH>() {

    fun submit(newItems: List<Venue>) {
        items = newItems.toMutableList()
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) = SimpleVH(parent.inflate(R.layout.item_saved_venue))
    override fun getItemCount() = items.size

    override fun onBindViewHolder(holder: SimpleVH, position: Int) {
        val venue = items[position]
        val v = holder.itemView
        v.findViewById<ImageView>(R.id.imgSaved).showPhoto(venue.coverSource, sportCourt(venue.sport))
        v.findViewById<TextView>(R.id.txtSavedSport).text = sportLabel(venue.sport).uppercase()
        v.findViewById<TextView>(R.id.txtSavedName).text = venue.name
        v.findViewById<TextView>(R.id.txtSavedArea).text = listOfNotNull(venue.area, venue.city).joinToString(" · ")
        v.findViewById<TextView>(R.id.txtSavedPrice).text = rupees(venue.priceStandard)
        v.findViewById<TextView>(R.id.txtSavedRating).text =
            if (venue.ratingCount == 0) "New" else String.format(Locale.US, "%.1f", venue.ratingAvg)
        v.findViewById<ImageButton>(R.id.btnUnsave).setOnClickListener {
            val pos = holder.bindingAdapterPosition
            if (pos == RecyclerView.NO_POSITION) return@setOnClickListener
            venue.serverId?.let { SavedDao.set(it, false) }
            requestSync(v.context)
            items.removeAt(pos)
            notifyItemRemoved(pos)
            onChanged(items.size)
        }
        v.setOnClickListener { onClick(venue) }
    }
}

/** Alerts list. */
class AlertAdapter(
    private var items: List<Notice>,
    private val onOpen: (Notice) -> Unit,
) : RecyclerView.Adapter<SimpleVH>() {

    fun submit(newItems: List<Notice>) {
        items = newItems
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) = SimpleVH(parent.inflate(R.layout.item_notification))
    override fun getItemCount() = items.size

    override fun onBindViewHolder(holder: SimpleVH, position: Int) {
        val n = items[position]
        val v = holder.itemView
        val (icon, bg, tint) = when (n.type) {
            "booking_accepted" -> Triple(R.drawable.ic_check, R.color.mint_tint, R.color.mint_dark)
            "booking_declined", "booking_cancelled" -> Triple(R.drawable.ic_close, R.color.red_tint, R.color.red_dark)
            "booking_request" -> Triple(R.drawable.ic_calendar, R.color.yellow_tint, R.color.yellow_dark)
            "new_review" -> Triple(R.drawable.ic_star, R.color.yellow_tint, R.color.yellow_dark)
            else -> Triple(R.drawable.ic_bell, R.color.mist_2, R.color.slate)
        }
        v.findViewById<ImageView>(R.id.imgAlertIcon).apply {
            setImageResource(icon)
            tintBackground(bg)
            tintImage(tint)
        }
        v.findViewById<TextView>(R.id.txtAlertTitle).text = n.title
        v.findViewById<TextView>(R.id.txtAlertTime).text = ago(n.createdAt)
        v.findViewById<TextView>(R.id.txtAlertBody).text = n.body
        v.findViewById<View>(R.id.dotAlertUnread).visibility = if (n.isRead) View.GONE else View.VISIBLE
        val button = v.findViewById<MaterialButton>(R.id.btnAlertAction)
        val label = when {
            n.refId == null -> null
            n.type == "booking_request" -> "Review request"
            n.type == "system" -> "Rate now"
            n.type.startsWith("booking") -> "See booking"
            else -> null
        }
        button.visibility = if (label == null) View.GONE else View.VISIBLE
        button.text = label ?: ""
        button.setOnClickListener { onOpen(n) }
        v.setOnClickListener { onOpen(n) }
    }
}

// ---------------------------------------------------------------- owner

/**
 * Booking request cards for owners.
 * [compact] = short card on Owner home, otherwise the full card on Requests.
 */
class OwnerRequestAdapter(
    private var items: List<Booking>,
    private val compact: Boolean,
    private val onOpen: (Booking) -> Unit,
    private val onAccept: (Booking) -> Unit,
    private val onDecline: (Booking) -> Unit,
) : RecyclerView.Adapter<SimpleVH>() {

    fun submit(newItems: List<Booking>) {
        items = newItems
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
        SimpleVH(parent.inflate(if (compact) R.layout.item_owner_request_compact else R.layout.item_owner_request))

    override fun getItemCount() = items.size

    override fun onBindViewHolder(holder: SimpleVH, position: Int) {
        val b = items[position]
        val v = holder.itemView
        v.findViewById<TextView>(R.id.txtReqInitials).text = initials(b.playerName)
        v.findViewById<TextView>(R.id.txtReqName).text = b.playerName
        v.findViewById<TextView>(R.id.txtReqPrice).text = rupees(b.totalPrice)

        if (compact) {
            v.findViewById<TextView>(R.id.txtReqWhen).text = "${friendlyDay(b.startAt)} · ${shortTimeRange(b.startAt, b.endAt)}"
        } else {
            v.findViewById<TextView>(R.id.txtReqVenue).text = "${b.venueName} · Court ${b.courtNo}"
            v.findViewById<TextView>(R.id.txtReqAgo).text = ago(b.createdAt)
            v.findViewById<TextView>(R.id.txtReqDate).text = friendlyDay(b.startAt)
            v.findViewById<TextView>(R.id.txtReqTime).text = timeRange(b.startAt, b.endAt)
            val msg = v.findViewById<TextView>(R.id.txtReqMessage)
            msg.text = b.note?.let { "“$it”" } ?: "${b.players} players"

            val pending = b.status == "pending" && !b.isPast
            v.findViewById<View>(R.id.layoutReqActions).visibility = if (pending) View.VISIBLE else View.GONE
            val status = v.findViewById<TextView>(R.id.txtReqStatus)
            status.visibility = if (pending) View.GONE else View.VISIBLE
            if (!pending) {
                status.showStatus(b.style)
                status.text = when (b.status) {
                    "accepted" -> "Accepted"
                    "cancelled" -> "Cancelled"
                    "pending" -> "Expired"
                    else -> "Declined"
                }
            }
        }

        v.findViewById<View>(R.id.btnReqAccept).setOnClickListener { onAccept(b) }
        v.findViewById<View>(R.id.btnReqDecline).setOnClickListener { onDecline(b) }
        v.setOnClickListener { onOpen(b) }
    }
}

enum class SlotKind { OPEN, BOOKED, PENDING }

/** One row on the owner Schedule. A booking longer than an hour spans [hours] rows. */
data class ScheduleSlot(
    val time: String,
    val kind: SlotKind,
    val who: String = "",
    val hours: Int = 1,
    val note: String = "",
    val booking: Booking? = null,
)

/** Hourly rows on the owner Schedule: open, booked (dark) or waiting (yellow). */
class ScheduleAdapter(
    private var slots: List<ScheduleSlot>,
    private val onPendingClick: (ScheduleSlot) -> Unit,
    private val onBookedClick: (ScheduleSlot) -> Unit,
    private val onBlockClick: (ScheduleSlot) -> Unit,
) : RecyclerView.Adapter<SimpleVH>() {

    fun submit(newSlots: List<ScheduleSlot>) {
        slots = newSlots
        notifyDataSetChanged()
    }

    override fun getItemViewType(position: Int) = slots[position].kind.ordinal

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): SimpleVH {
        val layout = when (SlotKind.entries[viewType]) {
            SlotKind.OPEN -> R.layout.item_owner_slot_open
            SlotKind.BOOKED -> R.layout.item_owner_slot_booked
            SlotKind.PENDING -> R.layout.item_owner_slot_pending
        }
        return SimpleVH(parent.inflate(layout))
    }

    override fun getItemCount() = slots.size

    override fun onBindViewHolder(holder: SimpleVH, position: Int) {
        val slot = slots[position]
        val v = holder.itemView
        v.findViewById<TextView>(R.id.txtSlotTime).text = slot.time
        val card = v.findViewById<View>(R.id.cardSlot)
        when (slot.kind) {
            SlotKind.OPEN -> {
                v.findViewById<View>(R.id.btnBlockSlot).setOnClickListener { onBlockClick(slot) }
            }
            SlotKind.BOOKED -> {
                v.findViewById<TextView>(R.id.txtSlotWho).text = slot.who
                v.findViewById<TextView>(R.id.txtSlotStatus).text = slot.note.ifEmpty { "Confirmed" }
                v.findViewById<TextView>(R.id.txtSlotLength).text = if (slot.hours == 1) "1 hr" else "${slot.hours} hrs"
                // A 2-hour booking spans two rows: 52dp per hour plus the 8dp gap
                val density = v.resources.displayMetrics.density
                card.minimumHeight = ((52 * slot.hours + 8 * (slot.hours - 1)) * density).toInt()
                card.setOnClickListener { onBookedClick(slot) }
            }
            SlotKind.PENDING -> {
                v.findViewById<TextView>(R.id.txtSlotWho).text = slot.who
                if (slot.note.isNotEmpty()) v.findViewById<TextView>(R.id.txtSlotStatus).text = slot.note
                card.setOnClickListener { onPendingClick(slot) }
            }
        }
    }
}
