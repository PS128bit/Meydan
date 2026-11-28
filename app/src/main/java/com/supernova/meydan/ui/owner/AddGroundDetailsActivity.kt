package com.supernova.meydan.ui.owner

import android.os.Bundle
import android.view.View
import android.widget.EditText
import android.widget.ImageView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.card.MaterialCardView
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.textfield.TextInputLayout
import com.supernova.meydan.R
import com.supernova.meydan.ui.colorOf
import com.supernova.meydan.ui.navigate
import com.supernova.meydan.ui.tintImage
import com.supernova.meydan.ui.toast
import com.supernova.meydan.util.sportLabel

/** Screen 18: Add ground, step 1 of 3 — sport, name, location, description, facilities. */
class AddGroundDetailsActivity : AppCompatActivity() {

    // card, court drawing, name for the three sport tiles
    private val tiles by lazy {
        listOf(
            Triple(R.id.pickFutsal, R.id.imgPickFutsal, R.id.txtPickFutsal) to "futsal",
            Triple(R.id.pickCricket, R.id.imgPickCricket, R.id.txtPickCricket) to "cricket",
            Triple(R.id.pickPadel, R.id.imgPickPadel, R.id.txtPickPadel) to "padel",
        )
    }
    private val moreSports = listOf("squash", "table_tennis", "swimming", "event_hall", "workshop")

    // Facility chip text → code the server knows
    private val facilityCodes by lazy {
        mapOf(
            getString(R.string.facility_floodlights) to "floodlights", getString(R.string.facility_parking) to "parking",
            getString(R.string.facility_changing) to "changing_rooms", getString(R.string.owner_facility_water) to "water",
            getString(R.string.owner_facility_washrooms) to "washrooms", getString(R.string.owner_facility_cafe) to "cafe",
        )
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_owner_add_ground_details)

        tiles.forEach { (ids, code) -> findViewById<View>(ids.first).setOnClickListener { selectSport(code) } }
        findViewById<View>(R.id.pickMore).setOnClickListener {
            MaterialAlertDialogBuilder(this)
                .setTitle("Other kinds of place")
                .setItems(moreSports.map { sportLabel(it) }.toTypedArray()) { _, i -> selectSport(moreSports[i]) }
                .show()
        }
        selectSport(GroundDraft.sport)

        // Restore what was typed before (going back from step 2 keeps it).
        findViewById<EditText>(R.id.etGroundName).setText(GroundDraft.name)
        findViewById<EditText>(R.id.etLocation).setText(GroundDraft.address)
        findViewById<EditText>(R.id.etDescription).setText(GroundDraft.description)
        facilityChips().forEach { chip -> chip.isChecked = facilityCodes[chip.text.toString()]?.let { it in GroundDraft.facilities } == true }

        findViewById<View>(R.id.txtPickOnMap).setOnClickListener { toast("Type the address. Players get directions from it in their maps app.") }
        findViewById<View>(R.id.btnBack).setOnClickListener { finish() }
        findViewById<View>(R.id.btnNextPhotos).setOnClickListener {
            val tilName = findViewById<TextInputLayout>(R.id.tilGroundName)
            val tilLocation = findViewById<TextInputLayout>(R.id.tilLocation)
            tilName.error = null
            tilLocation.error = null
            val name = findViewById<EditText>(R.id.etGroundName).text.toString().trim()
            val address = findViewById<EditText>(R.id.etLocation).text.toString().trim()
            if (name.length < 3) { tilName.error = "Give your ground a name"; return@setOnClickListener }
            if (address.length < 3) { tilLocation.error = "Where is it? e.g. F-11 Markaz, Islamabad"; return@setOnClickListener }
            GroundDraft.name = name
            GroundDraft.address = address
            GroundDraft.description = findViewById<EditText>(R.id.etDescription).text.toString().trim()
            GroundDraft.facilities = facilityChips().filter { it.isChecked }.mapNotNull { facilityCodes[it.text.toString()] }.toMutableSet()
            navigate(AddGroundPhotosActivity::class.java)
        }
    }

    private fun facilityChips(): List<Chip> {
        val g = findViewById<ChipGroup>(R.id.chipGroupOwnerFacilities)
        return (0 until g.childCount).mapNotNull { g.getChildAt(it) as? Chip }
    }

    /** Selected tile turns obsidian with a mint court; the others go light. */
    private fun selectSport(code: String) {
        GroundDraft.sport = code
        tiles.forEach { (ids, tileCode) ->
            val on = tileCode == code
            findViewById<MaterialCardView>(ids.first).setCardBackgroundColor(colorOf(if (on) R.color.obsidian else R.color.mist))
            findViewById<ImageView>(ids.second).apply {
                tintImage(if (on) R.color.mint else R.color.obsidian)
                alpha = if (on) 1f else 0.45f
            }
            findViewById<TextView>(ids.third).setTextColor(colorOf(if (on) R.color.white else R.color.obsidian))
        }
        // "More" tile shows the chosen sport when it's not one of the three.
        val more = findViewById<MaterialCardView>(R.id.pickMore)
        val moreOn = code in moreSports
        more.setCardBackgroundColor(colorOf(if (moreOn) R.color.obsidian else R.color.mist))
        val moreText = (0 until more.childCount).map { more.getChildAt(it) }.filterIsInstance<TextView>().firstOrNull()
            ?: ((more.getChildAt(0) as? android.view.ViewGroup)?.let { vg ->
                (0 until vg.childCount).map { vg.getChildAt(it) }.filterIsInstance<TextView>().firstOrNull()
            })
        moreText?.text = if (moreOn) sportLabel(code) else getString(R.string.owner_more)
        moreText?.setTextColor(colorOf(if (moreOn) R.color.white else R.color.obsidian))
    }
}
