package com.supernova.meydan.ui.player

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.EditText
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.widget.doAfterTextChanged
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import com.supernova.meydan.R
import com.supernova.meydan.data.Venue
import com.supernova.meydan.data.local.VenueDao
import com.supernova.meydan.data.objects
import com.supernova.meydan.data.remote.Api
import com.supernova.meydan.data.remote.data
import com.supernova.meydan.ui.EXTRA_SPORT
import com.supernova.meydan.ui.EXTRA_VENUE
import com.supernova.meydan.ui.VenueAdapter
import com.supernova.meydan.ui.navigate
import com.supernova.meydan.ui.toast
import com.supernova.meydan.util.Net
import org.json.JSONArray

/**
 * Screen 05: search box + results list.
 * Online: asks the server (venues/list.php) and saves the results locally.
 * Offline: searches the grounds already saved on the phone (SQLite LIKE).
 */
class SearchResultsActivity : AppCompatActivity() {

    private lateinit var adapter: VenueAdapter
    private lateinit var etSearch: EditText
    private lateinit var chips: ChipGroup
    private val handler = Handler(Looper.getMainLooper())
    private val searchLater = Runnable { search() }
    private var updatingChips = false
    private val onNetwork: (Boolean) -> Unit = { search() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_search_results)

        // From a sport tile on Home: only that sport. From the search box: start fresh.
        if (!intent.getBooleanExtra(FiltersActivity.KEEP_FILTERS, false)) SearchState.reset()
        intent.getStringExtra(EXTRA_SPORT)?.let { SearchState.query = SearchState.query.copy(sports = setOf(it)) }

        adapter = VenueAdapter(emptyList()) { venue ->
            navigate(VenueDetailsActivity::class.java) { putExtra(EXTRA_VENUE, venue.localId) }
        }
        findViewById<RecyclerView>(R.id.rvResults).adapter = adapter

        etSearch = findViewById(R.id.etSearch)
        etSearch.doAfterTextChanged {
            SearchState.query = SearchState.query.copy(text = it?.toString() ?: "")
            handler.removeCallbacks(searchLater)
            handler.postDelayed(searchLater, 350)   // wait until typing pauses
        }

        chips = findViewById(R.id.chipGroupQuick)
        setupQuickChips()

        findViewById<View>(R.id.btnBack).setOnClickListener { finish() }
        findViewById<View>(R.id.chipOpenFilters).setOnClickListener {
            navigate(FiltersActivity::class.java) { putExtra(FiltersActivity.FROM_SEARCH, true) }
        }
        findViewById<View>(R.id.btnSort).setOnClickListener {
            val next = when (SearchState.query.sort) {
                "rating" -> "price_asc"
                "price_asc" -> "price_desc"
                else -> "rating"
            }
            SearchState.query = SearchState.query.copy(sort = next)
            toast(when (next) {
                "price_asc" -> "Sorted by price, low to high"
                "price_desc" -> "Sorted by price, high to low"
                else -> "Sorted by rating"
            })
            search()
        }
    }

    override fun onResume() {
        super.onResume()
        showQuickChips()   // Filters screen may have changed things
        search()
        Net.listen(onNetwork)
    }

    override fun onPause() {
        Net.unlisten(onNetwork)
        handler.removeCallbacks(searchLater)
        super.onPause()
    }

    /** Quick chips after "Filters": Futsal, Tonight, Under Rs 4,000, Floodlights, Parking. */
    private fun quickChip(index: Int): Chip? = chips.getChildAt(index) as? Chip

    private fun setupQuickChips() {
        for (i in 1 until chips.childCount) {
            quickChip(i)?.setOnCheckedChangeListener { _, on ->
                if (updatingChips) return@setOnCheckedChangeListener
                val q = SearchState.query
                SearchState.query = when (i) {
                    1 -> q.copy(sports = if (on) q.sports + "futsal" else q.sports - "futsal")
                    2 -> q.copy(timeBand = if (on) "evening" else null)
                    3 -> q.copy(maxPrice = if (on) 4000 else null)
                    4 -> q.copy(facilities = if (on) q.facilities + "floodlights" else q.facilities - "floodlights")
                    else -> q.copy(facilities = if (on) q.facilities + "parking" else q.facilities - "parking")
                }
                search()
            }
        }
    }

    private fun showQuickChips() {
        val q = SearchState.query
        updatingChips = true
        quickChip(1)?.isChecked = "futsal" in q.sports
        quickChip(2)?.isChecked = q.timeBand == "evening"
        quickChip(3)?.isChecked = q.maxPrice == 4000
        quickChip(4)?.isChecked = "floodlights" in q.facilities
        quickChip(5)?.isChecked = "parking" in q.facilities
        updatingChips = false
        val n = SearchState.activeFilterCount
        (findViewById<View>(R.id.chipOpenFilters) as Chip).text = if (n == 0) getString(R.string.filters) else "Filters · $n"
    }

    private fun search() {
        val online = Net.isOnline
        findViewById<View>(R.id.bannerOffline).visibility = if (online) View.GONE else View.VISIBLE
        showResults(VenueDao.search(SearchState.query))   // instant answer from the phone
        if (!online) return

        val q = SearchState.query
        Api.get("venues/list.php", mapOf(
            "q" to q.text.ifBlank { null },
            "sport" to q.sports.singleOrNull(),
            "min_price" to q.minPrice, "max_price" to q.maxPrice,
            "facilities" to if (q.facilities.isEmpty()) null else JSONArray(q.facilities.toList()).toString(),
            "time_band" to q.timeBand,
            "sort" to q.sort, "per_page" to 100,
        ), { resp ->
            resp.data.optJSONArray("venues").objects().forEach { VenueDao.upsertFromServer(Venue.from(it)) }
            if (q == SearchState.query) showResults(VenueDao.search(q))
        }, { /* offline or server down: the local results are already showing */ })
    }

    private fun showResults(results: List<Venue>) {
        adapter.submit(results)
        val count = results.size
        findViewById<TextView>(R.id.txtResultCount).text =
            if (count == 1) "1 ground in Islamabad" else "$count grounds in Islamabad"
        findViewById<View>(R.id.rvResults).visibility = if (count == 0) View.GONE else View.VISIBLE
        findViewById<View>(R.id.layoutEmpty).visibility = if (count == 0) View.VISIBLE else View.GONE
    }
}
