package com.supernova.meydan.ui.player

import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.RecyclerView
import androidx.viewpager2.widget.ViewPager2
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.supernova.meydan.R
import com.supernova.meydan.data.Review
import com.supernova.meydan.data.Venue
import com.supernova.meydan.data.local.ReviewDao
import com.supernova.meydan.data.local.SavedDao
import com.supernova.meydan.data.local.VenueDao
import com.supernova.meydan.data.objects
import com.supernova.meydan.data.remote.Api
import com.supernova.meydan.data.remote.data
import com.supernova.meydan.sync.requestSync
import com.supernova.meydan.ui.EXTRA_VENUE
import com.supernova.meydan.ui.EXTRA_VENUE_SERVER
import com.supernova.meydan.ui.PhotoPagerAdapter
import com.supernova.meydan.ui.ReviewAdapter
import com.supernova.meydan.ui.navigate
import com.supernova.meydan.ui.rupees
import com.supernova.meydan.ui.tintImage
import com.supernova.meydan.ui.toast
import com.supernova.meydan.util.facilityLabel
import com.supernova.meydan.util.hoursSummary
import com.supernova.meydan.util.initials
import com.supernova.meydan.util.openNowText
import com.supernova.meydan.util.sportCourt
import com.supernova.meydan.util.sportLabel
import java.util.Locale

/**
 * Screen 07: Ground details. Shown from the local copy first (works offline),
 * then refreshed from the server with its photos and latest reviews.
 */
class VenueDetailsActivity : AppCompatActivity() {

    private var venue: Venue? = null
    private var pageCallback: ViewPager2.OnPageChangeCallback? = null
    private lateinit var reviews: ReviewAdapter

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_venue_details)

        val localId = intent.getLongExtra(EXTRA_VENUE, 0)
        venue = if (localId != 0L) VenueDao.get(localId) else VenueDao.getByServerId(intent.getIntExtra(EXTRA_VENUE_SERVER, 0))
        val v = venue ?: run { toast("Ground not found"); finish(); return }

        reviews = ReviewAdapter(emptyList())
        findViewById<RecyclerView>(R.id.rvReviews).adapter = reviews

        findViewById<View>(R.id.btnBack).setOnClickListener { finish() }
        findViewById<View>(R.id.btnShare).setOnClickListener { share() }
        findViewById<ImageButton>(R.id.btnSave).setOnClickListener { toggleSaved() }
        findViewById<View>(R.id.txtSeeAllReviews).setOnClickListener { showAllReviews() }
        findViewById<View>(R.id.btnSeeSlots).setOnClickListener {
            navigate(PickSlotActivity::class.java) { putExtra(EXTRA_VENUE, venue!!.localId) }
        }

        bind(v)
        fetch(v)
    }

    /** Latest details + reviews from the server; saved locally for next time (and offline). */
    private fun fetch(v: Venue) {
        val serverId = v.serverId ?: return
        Api.get("venues/detail.php", mapOf("id" to serverId), { resp ->
            val d = resp.data
            val owner = d.optJSONObject("owner")
            val localId = VenueDao.upsertFromServer(Venue.from(d.getJSONObject("venue")), owner?.optString("name"))
            d.optJSONArray("reviews").objects().forEach { ReviewDao.upsertFromServer(Review.from(it)) }
            VenueDao.get(localId)?.let { venue = it; bind(it) }
        }, { /* offline: keep showing the saved copy */ })
    }

    private fun bind(v: Venue) {
        // Photos: swipeable gallery, or the sport's court drawing if there are none yet.
        val sources = v.photos.mapNotNull { it.source }
        val pager = findViewById<ViewPager2>(R.id.pagerPhotos)
        val cover = findViewById<ImageView>(R.id.imgCover)
        val count = findViewById<TextView>(R.id.txtPhotoCount)
        if (sources.isEmpty()) {
            cover.visibility = View.VISIBLE
            cover.setImageResource(sportCourt(v.sport))
            count.visibility = View.GONE
        } else {
            cover.visibility = View.GONE
            count.visibility = View.VISIBLE
            pager.adapter = PhotoPagerAdapter(sources, sportCourt(v.sport))
            count.text = "1 / ${sources.size}"
            pageCallback?.let { pager.unregisterOnPageChangeCallback(it) }
            val callback = object : ViewPager2.OnPageChangeCallback() {
                override fun onPageSelected(position: Int) {
                    count.text = "${position + 1} / ${sources.size}"
                }
            }
            pager.registerOnPageChangeCallback(callback)
            pageCallback = callback
        }

        val indoor = if ("indoor" in v.facilities) "Indoor" else "Outdoor"
        findViewById<TextView>(R.id.txtSportType).text = "${sportLabel(v.sport)} · $indoor"
        findViewById<TextView>(R.id.txtVenueName).text = v.name
        findViewById<TextView>(R.id.txtAddress).text = v.address
        findViewById<TextView>(R.id.txtRating).text =
            if (v.ratingCount == 0) "New" else String.format(Locale.US, "%.1f", v.ratingAvg)
        findViewById<TextView>(R.id.txtReviewCount).text = when (v.ratingCount) {
            0 -> "No reviews yet"
            1 -> "1 review"
            else -> "${v.ratingCount} reviews"
        }
        findViewById<TextView>(R.id.txtFactSize).text = v.pitchSize ?: "—"
        findViewById<TextView>(R.id.txtFactSurface).text = v.surface ?: "—"
        findViewById<TextView>(R.id.txtFactCourts).text = v.courts.toString()
        findViewById<TextView>(R.id.txtAbout).text = v.description ?: "No description yet."
        findViewById<TextView>(R.id.txtOpenNow).text = openNowText(v)
        findViewById<TextView>(R.id.txtHours).text = hoursSummary(v)

        val ownerName = v.ownerName ?: "Ground owner"
        findViewById<TextView>(R.id.txtOwnerInitials).text = initials(ownerName)
        findViewById<TextView>(R.id.txtOwnerName).text = ownerName
        findViewById<TextView>(R.id.txtOwnerMeta).text = "Their number is shared once they confirm"

        val price = findViewById<TextView>(R.id.txtPrice)
        price.text = rupees(v.priceStandard)

        // Facility chips
        val group = findViewById<ChipGroup>(R.id.chipGroupFacilities)
        group.removeAllViews()
        for (f in v.facilities) {
            val chip = LayoutInflater.from(this).inflate(R.layout.item_facility_chip, group, false) as Chip
            chip.text = facilityLabel(f)
            chip.setChipIconResource(when (f) {
                "parking" -> R.drawable.ic_parking
                "floodlights" -> R.drawable.ic_bolt
                "water" -> R.drawable.ic_droplet
                "indoor" -> R.drawable.ic_building
                "changing_rooms" -> R.drawable.ic_users
                else -> R.drawable.ic_check
            })
            group.addView(chip)
        }
        group.visibility = if (v.facilities.isEmpty()) View.GONE else View.VISIBLE

        val list = v.serverId?.let { ReviewDao.forVenue(it) } ?: emptyList()
        reviews.submit(list.take(3))
        findViewById<View>(R.id.txtSeeAllReviews).visibility = if (list.size > 3) View.VISIBLE else View.GONE

        drawHeart()
    }

    private fun drawHeart() {
        val id = venue?.serverId
        val saved = id != null && SavedDao.isSaved(id)
        val btn = findViewById<ImageButton>(R.id.btnSave)
        btn.setImageResource(if (saved) R.drawable.ic_heart_filled else R.drawable.ic_heart)
        btn.tintImage(if (saved) R.color.red else R.color.obsidian)
    }

    /** Heart: saved straight away on the phone, uploaded by the sync (works offline). */
    private fun toggleSaved() {
        val id = venue?.serverId ?: return
        val on = !SavedDao.isSaved(id)
        SavedDao.set(id, on)
        drawHeart()
        requestSync(this)
        toast(if (on) "Saved" else "Removed from saved")
    }

    private fun share() {
        val v = venue ?: return
        val text = "${v.name} (${sportLabel(v.sport)}) · ${v.address} · from ${rupees(v.priceStandard)}/hr. Book it on Meydan."
        startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), "Share ground"))
    }

    private fun showAllReviews() {
        val v = venue ?: return
        val all = v.serverId?.let { ReviewDao.forVenue(it) } ?: return
        val text = all.joinToString("\n\n") { r ->
            "★".repeat(r.groundRating) + "  ${r.playerName}" + (r.comment?.let { "\n$it" } ?: "")
        }
        MaterialAlertDialogBuilder(this).setTitle("Reviews (${all.size})").setMessage(text).setPositiveButton("Close", null).show()
    }
}
