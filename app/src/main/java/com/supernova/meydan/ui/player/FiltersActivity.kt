package com.supernova.meydan.ui.player

import android.os.Bundle
import android.view.View
import android.widget.CheckBox
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.button.MaterialButton
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import com.google.android.material.slider.RangeSlider
import com.google.android.material.slider.Slider
import com.supernova.meydan.R
import com.supernova.meydan.data.local.VenueDao
import com.supernova.meydan.ui.navigate
import com.supernova.meydan.ui.rupees

/**
 * Screen 06: Filters. Changes SearchState; "Show N grounds" counts matches
 * in the local database as you change things.
 */
class FiltersActivity : AppCompatActivity() {

    // Same order as the chips in activity_filters.xml
    private val sportCodes = listOf("futsal", "cricket", "padel", "squash", "table_tennis", "swimming", "event_hall", "workshop")
    private val bandCodes = listOf("morning", "afternoon", "evening", "night")
    private val facilityBoxes by lazy {
        mapOf(
            R.id.cbParking to "parking", R.id.cbFloodlights to "floodlights", R.id.cbChanging to "changing_rooms",
            R.id.cbWater to "water", R.id.cbIndoor to "indoor",
        )
    }

    private lateinit var sliderPrice: RangeSlider
    private lateinit var sliderDistance: Slider
    private lateinit var groupSport: ChipGroup
    private lateinit var groupTime: ChipGroup
    private lateinit var btnShow: MaterialButton
    private var loading = true

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_filters)

        sliderPrice = findViewById(R.id.sliderPrice)
        sliderDistance = findViewById(R.id.sliderDistance)
        groupSport = findViewById(R.id.chipGroupSport)
        groupTime = findViewById(R.id.chipGroupTime)
        btnShow = findViewById(R.id.btnShowResults)

        // Start from the current search.
        val q = SearchState.query
        chips(groupSport).forEachIndexed { i, c -> c.isChecked = sportCodes.getOrNull(i)?.let { it in q.sports } == true }
        chips(groupTime).forEachIndexed { i, c -> c.isChecked = bandCodes.getOrNull(i) == q.timeBand }
        facilityBoxes.forEach { (id, f) -> findViewById<CheckBox>(id).isChecked = f in q.facilities }
        val from = (q.minPrice ?: sliderPrice.valueFrom.toInt()).toFloat().coerceIn(sliderPrice.valueFrom, sliderPrice.valueTo)
        val to = (q.maxPrice ?: sliderPrice.valueTo.toInt()).toFloat().coerceIn(sliderPrice.valueFrom, sliderPrice.valueTo)
        sliderPrice.setValues(from, to)
        loading = false

        sliderPrice.addOnChangeListener { _, _, _ -> changed() }
        sliderDistance.addOnChangeListener { _, _, _ -> showDistance() }
        chips(groupSport).forEach { it.setOnCheckedChangeListener { _, _ -> changed() } }
        chips(groupTime).forEach { it.setOnCheckedChangeListener { _, _ -> changed() } }
        facilityBoxes.keys.forEach { id -> findViewById<CheckBox>(id).setOnCheckedChangeListener { _, _ -> changed() } }
        showDistance()
        changed()

        btnShow.setOnClickListener {
            // Opened from Home: go on to the results. Opened from Search: just go back to it.
            if (!intent.getBooleanExtra(FROM_SEARCH, false)) {
                navigate(SearchResultsActivity::class.java) { putExtra(KEEP_FILTERS, true) }
            }
            finish()
        }
        findViewById<View>(R.id.btnClose).setOnClickListener { finish() }
        findViewById<View>(R.id.btnReset).setOnClickListener {
            loading = true
            chips(groupSport).forEach { it.isChecked = false }
            chips(groupTime).forEach { it.isChecked = false }
            facilityBoxes.keys.forEach { findViewById<CheckBox>(it).isChecked = false }
            sliderPrice.setValues(sliderPrice.valueFrom, sliderPrice.valueTo)
            sliderDistance.value = sliderDistance.valueTo
            loading = false
            changed()
        }
    }

    private fun chips(group: ChipGroup): List<Chip> = (0 until group.childCount).mapNotNull { group.getChildAt(it) as? Chip }

    /** Rebuild SearchState from the controls and show how many grounds match. */
    private fun changed() {
        if (loading) return
        val values = sliderPrice.values
        val min = values[0].toInt().takeIf { it > sliderPrice.valueFrom.toInt() }
        val max = values[1].toInt().takeIf { it < sliderPrice.valueTo.toInt() }
        SearchState.query = SearchState.query.copy(
            sports = chips(groupSport).mapIndexedNotNull { i, c -> if (c.isChecked) sportCodes.getOrNull(i) else null }.toSet(),
            timeBand = chips(groupTime).indexOfFirst { it.isChecked }.let { bandCodes.getOrNull(it) },
            facilities = facilityBoxes.filter { (id, _) -> findViewById<CheckBox>(id).isChecked }.values.toSet(),
            minPrice = min, maxPrice = max,
        )
        findViewById<TextView>(R.id.txtPriceRange).text =
            "${rupees(values[0].toInt())} – ${rupees(values[1].toInt()).removePrefix("Rs ")}${if (max == null) "+" else ""}"
        val n = VenueDao.search(SearchState.query).size
        btnShow.text = if (n == 1) "Show 1 ground" else "Show $n grounds"
    }

    private fun showDistance() {
        findViewById<TextView>(R.id.txtDistance).text = "Within ${sliderDistance.value.toInt()} km (Islamabad & Rawalpindi)"
    }

    companion object {
        const val FROM_SEARCH = "from_search"
        const val KEEP_FILTERS = "keep_filters"
    }
}
