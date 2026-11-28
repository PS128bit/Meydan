package com.supernova.meydan.ui.player

import android.os.Bundle
import android.view.View
import android.widget.EditText
import android.widget.RatingBar
import android.widget.TextView
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import com.supernova.meydan.R
import com.supernova.meydan.data.Review
import com.supernova.meydan.data.Session
import com.supernova.meydan.data.local.BookingDao
import com.supernova.meydan.data.local.ReviewDao
import com.supernova.meydan.sync.requestSync
import com.supernova.meydan.ui.EXTRA_BOOKING
import com.supernova.meydan.ui.PhotoThumbAdapter
import com.supernova.meydan.ui.toast
import com.supernova.meydan.util.Images
import com.supernova.meydan.util.dayLabel
import com.supernova.meydan.util.nowServer
import com.supernova.meydan.util.timeRange
import java.util.UUID

/**
 * Screen 13: rate a game you played. Saved on the phone and uploaded by the
 * sync with its photos (Base64 → reviews/upload_photo.php).
 */
class RateGameActivity : AppCompatActivity() {

    private val photos = PhotoThumbAdapter()

    private val pickPhoto = registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri == null) return@registerForActivityResult
        val path = Images.saveFromUri(this, uri)
        if (path == null) toast("Couldn't read that photo") else photos.add(path)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_rate_game)

        val booking = BookingDao.get(intent.getLongExtra(EXTRA_BOOKING, 0)) ?: run { finish(); return }
        findViewById<TextView>(R.id.txtRateVenue).text = booking.venueName
        findViewById<TextView>(R.id.txtRateWhen).text =
            "${dayLabel(booking.startAt)} · ${timeRange(booking.startAt, booking.endAt)} · Court ${booking.courtNo}"

        // Chip text → tag code the server knows.
        val tagCodes = mapOf(
            getString(R.string.tag_good_turf) to "good_turf", getString(R.string.tag_bright_lights) to "bright_lights",
            getString(R.string.tag_clean) to "clean", getString(R.string.tag_easy_parking) to "easy_parking",
            getString(R.string.tag_overpriced) to "overpriced", getString(R.string.tag_quick_replies) to "quick_replies",
            getString(R.string.tag_friendly) to "friendly", getString(R.string.tag_on_time) to "on_time",
        )
        val tagChips = listOf(R.id.chipGroupGroundTags, R.id.chipGroupOwnerTags).flatMap { id ->
            val g = findViewById<ChipGroup>(id)
            (0 until g.childCount).mapNotNull { g.getChildAt(it) as? Chip }
        }
        tagChips.forEach { it.isChecked = false }   // the layout pre-ticks some for the design preview

        findViewById<RecyclerView>(R.id.rvReviewPhotos).adapter = photos
        findViewById<View>(R.id.btnAddPhoto).setOnClickListener {
            if (photos.itemCount >= 6) { toast("Up to 6 photos"); return@setOnClickListener }
            pickPhoto.launch(PickVisualMediaRequest.Builder()
                .setMediaType(ActivityResultContracts.PickVisualMedia.ImageOnly).build())
        }

        findViewById<View>(R.id.btnBack).setOnClickListener { finish() }
        findViewById<View>(R.id.btnPostReview).setOnClickListener {
            val me = Session.user ?: return@setOnClickListener
            val ground = findViewById<RatingBar>(R.id.ratingGround).rating.toInt()
            val owner = findViewById<RatingBar>(R.id.ratingOwner).rating.toInt()
            if (ground < 1 || owner < 1) { toast("Give the ground and the owner at least 1 star"); return@setOnClickListener }

            ReviewDao.insertNew(Review(
                clientUuid = UUID.randomUUID().toString(),
                bookingServerId = booking.serverId, bookingLocalId = booking.localId,
                venueId = booking.venueId, playerId = me.id, playerName = me.name,
                groundRating = ground, ownerRating = owner,
                tags = tagChips.filter { it.isChecked }.mapNotNull { tagCodes[it.text.toString()] },
                comment = findViewById<EditText>(R.id.etReview).text.toString().trim().ifEmpty { null },
                createdAt = nowServer(),
            ), photos.paths)
            BookingDao.markReviewPending(booking.localId)
            requestSync(this)
            toast("Thanks! Your review is posting.")
            finish()
        }
    }
}
