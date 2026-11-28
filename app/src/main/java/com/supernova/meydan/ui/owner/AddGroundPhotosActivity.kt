package com.supernova.meydan.ui.owner

import android.os.Bundle
import android.text.InputType
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.progressindicator.LinearProgressIndicator
import com.supernova.meydan.R
import com.supernova.meydan.ui.inputDialog
import com.supernova.meydan.ui.navigate
import com.supernova.meydan.ui.toast
import com.supernova.meydan.util.Images
import com.supernova.meydan.util.showPhoto
import com.supernova.meydan.util.sportCourt
import java.util.Locale

/**
 * Screen 19: Add ground, step 2 of 3 — photos and prices.
 * Photos are kept on the phone and uploaded to the server after Publish
 * (by the sync, so this works offline too).
 */
class AddGroundPhotosActivity : AppCompatActivity() {

    private val slotIds = listOf(R.id.imgCoverPhoto, R.id.imgPhoto2, R.id.imgPhoto3)
    private var pickingFor = 0   // which photo slot the gallery result goes into

    private val pickPhoto = registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri == null) return@registerForActivityResult
        val path = Images.saveFromUri(this, uri) ?: return@registerForActivityResult toast("Couldn't read that photo")
        val photos = GroundDraft.photos
        if (pickingFor < photos.size) photos[pickingFor] = path else photos.add(path)
        render()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_owner_add_ground_photos)

        slotIds.forEachIndexed { i, id ->
            findViewById<View>(id).setOnClickListener { pick(minOf(i, GroundDraft.photos.size)) }
        }
        findViewById<View>(R.id.btnRemovePhoto2).setOnClickListener { remove(1) }
        findViewById<View>(R.id.btnRemovePhoto3).setOnClickListener { remove(2) }
        findViewById<View>(R.id.btnAddPhoto).setOnClickListener {
            if (GroundDraft.photos.size >= slotIds.size) toast("Tap a photo to replace it") else pick(GroundDraft.photos.size)
        }
        findViewById<View>(R.id.cardPriceStandard).setOnClickListener {
            inputDialog("Standard price per hour (Rs)", GroundDraft.priceStandard.toString(), "e.g. 4000", InputType.TYPE_CLASS_NUMBER) {
                val p = it.toIntOrNull()
                if (p == null || p < 100) toast("Enter a price of at least Rs 100") else { GroundDraft.priceStandard = p; render() }
            }
        }
        findViewById<View>(R.id.cardPricePeak).setOnClickListener {
            inputDialog("Peak price, 6 PM – 11 PM (Rs)", GroundDraft.pricePeak?.toString(), "Leave empty for no peak price",
                InputType.TYPE_CLASS_NUMBER) {
                GroundDraft.pricePeak = it.toIntOrNull()?.takeIf { p -> p >= 100 }
                render()
            }
        }

        findViewById<View>(R.id.btnBack).setOnClickListener { finish() }
        findViewById<View>(R.id.btnNextAvailability).setOnClickListener {
            if (GroundDraft.photos.isEmpty()) { toast("Add at least one photo. The first is your cover."); return@setOnClickListener }
            navigate(AddGroundAvailabilityActivity::class.java)
        }
        render()
    }

    private fun pick(slot: Int) {
        pickingFor = slot
        pickPhoto.launch(PickVisualMediaRequest.Builder().setMediaType(ActivityResultContracts.PickVisualMedia.ImageOnly).build())
    }

    private fun remove(slot: Int) {
        if (slot < GroundDraft.photos.size) GroundDraft.photos.removeAt(slot)
        render()
    }

    private fun render() {
        val photos = GroundDraft.photos
        val court = sportCourt(GroundDraft.sport)
        slotIds.forEachIndexed { i, id ->
            val img = findViewById<ImageView>(id)
            if (i < photos.size) img.showPhoto(photos[i], court) else {
                img.scaleType = ImageView.ScaleType.FIT_CENTER
                img.setImageResource(if (i == 0) court else R.drawable.ic_plus)
            }
        }
        findViewById<View>(R.id.btnRemovePhoto2).visibility = if (photos.size > 1) View.VISIBLE else View.GONE
        findViewById<View>(R.id.btnRemovePhoto3).visibility = if (photos.size > 2) View.VISIBLE else View.GONE

        // The progress card shows how many photos are ready (they upload after Publish).
        val card = findViewById<ViewGroup>(R.id.cardUploading)
        ((card.getChildAt(0) as? ViewGroup)?.getChildAt(0) as? TextView)?.text = "Photos ready"
        findViewById<TextView>(R.id.txtUploadPercent).text = "${photos.size} / ${slotIds.size}"
        findViewById<LinearProgressIndicator>(R.id.progressUpload).progress = photos.size * 100 / slotIds.size

        findViewById<TextView>(R.id.txtPriceStandard).text = String.format(Locale.US, "%,d", GroundDraft.priceStandard)
        findViewById<TextView>(R.id.txtPricePeak).text = GroundDraft.pricePeak?.let { String.format(Locale.US, "%,d", it) } ?: "None"
    }
}
