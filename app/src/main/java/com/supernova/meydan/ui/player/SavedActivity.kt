package com.supernova.meydan.ui.player

import android.os.Bundle
import android.view.View
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import com.supernova.meydan.R
import com.supernova.meydan.data.Venue
import com.supernova.meydan.data.local.SavedDao
import com.supernova.meydan.data.local.VenueDao
import com.supernova.meydan.sync.SyncEngine
import com.supernova.meydan.ui.EXTRA_VENUE
import com.supernova.meydan.ui.SavedAdapter
import com.supernova.meydan.ui.navigate
import com.supernova.meydan.ui.setupPlayerNav

/** Screen 14: saved grounds. Read from the phone, so it works offline. */
class SavedActivity : AppCompatActivity() {

    // Same order as the chips in activity_saved.xml: All, Futsal, Padel, Cricket, Squash
    private val chipSports = listOf<String?>(null, "futsal", "padel", "cricket", "squash")
    private var sport: String? = null

    private lateinit var adapter: SavedAdapter
    private val onSynced: () -> Unit = { refresh() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_saved)
        setupPlayerNav(R.id.nav_saved)

        adapter = SavedAdapter(
            mutableListOf(),
            onClick = { v -> navigate(VenueDetailsActivity::class.java) { putExtra(EXTRA_VENUE, v.localId) } },
            onChanged = { count -> showCount(count) },
        )
        findViewById<RecyclerView>(R.id.rvSaved).adapter = adapter

        val group = findViewById<ChipGroup>(R.id.chipGroupSavedSport)
        for (i in 0 until group.childCount) {
            (group.getChildAt(i) as? Chip)?.setOnClickListener {
                sport = chipSports.getOrNull(i)
                refresh()
            }
        }
    }

    override fun onResume() {
        super.onResume()
        refresh()
        SyncEngine.addListener(onSynced)
    }

    override fun onPause() {
        SyncEngine.removeListener(onSynced)
        super.onPause()
    }

    private fun refresh() {
        val list: List<Venue> = SavedDao.savedIds()
            .mapNotNull { VenueDao.getByServerId(it) }
            .filter { it.isActive && (sport == null || it.sport == sport) }
        adapter.submit(list)
        showCount(list.size)
    }

    private fun showCount(count: Int) {
        findViewById<TextView>(R.id.txtSavedCount).text = if (count == 1) "1 ground" else "$count grounds"
        findViewById<View>(R.id.layoutSavedEmpty).visibility = if (count == 0) View.VISIBLE else View.GONE
    }
}
