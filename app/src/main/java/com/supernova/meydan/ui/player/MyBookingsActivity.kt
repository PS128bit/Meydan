package com.supernova.meydan.ui.player

import android.os.Bundle
import android.view.View
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.tabs.TabLayout
import com.supernova.meydan.R
import com.supernova.meydan.data.Booking
import com.supernova.meydan.data.Session
import com.supernova.meydan.data.SyncState
import com.supernova.meydan.data.local.BookingDao
import com.supernova.meydan.sync.SyncEngine
import com.supernova.meydan.sync.requestSync
import com.supernova.meydan.ui.EXTRA_BOOKING
import com.supernova.meydan.ui.TicketAdapter
import com.supernova.meydan.ui.isPast
import com.supernova.meydan.ui.isUpcoming
import com.supernova.meydan.ui.navigate
import com.supernova.meydan.ui.setupPlayerNav

/** Screen 11: Your matches. Requests made offline show "Waiting to sync" until they upload. */
class MyBookingsActivity : AppCompatActivity() {

    private lateinit var adapter: TicketAdapter
    private lateinit var tabs: TabLayout
    private val onSynced: () -> Unit = { showTab(tabs.selectedTabPosition) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_my_bookings)
        setupPlayerNav(R.id.nav_bookings)

        adapter = TicketAdapter(emptyList()) { b ->
            navigate(BookingDetailsActivity::class.java) { putExtra(EXTRA_BOOKING, b.localId) }
        }
        findViewById<RecyclerView>(R.id.rvBookings).adapter = adapter

        tabs = findViewById(R.id.tabsBookings)
        tabs.addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
            override fun onTabSelected(tab: TabLayout.Tab) = showTab(tab.position)
            override fun onTabUnselected(tab: TabLayout.Tab) {}
            override fun onTabReselected(tab: TabLayout.Tab) {}
        })
        findViewById<View>(R.id.bannerPendingSync).setOnClickListener { requestSync(this) }
    }

    override fun onResume() {
        super.onResume()
        showTab(tabs.selectedTabPosition.coerceAtLeast(0))
        SyncEngine.addListener(onSynced)
    }

    override fun onPause() {
        SyncEngine.removeListener(onSynced)
        super.onPause()
    }

    private fun showTab(position: Int) {
        val all = BookingDao.forPlayer(Session.userId)
        val waiting = { b: Booking -> b.syncState == SyncState.NEW }
        val list: List<Booking> = when (position) {
            0 -> all.filter { it.isUpcoming || waiting(it) }.sortedBy { it.startAt }
            1 -> all.filter { (it.status == "pending" && !it.isPast) || waiting(it) }.sortedBy { it.startAt }
            else -> all.filter { (it.isPast || it.status == "declined" || it.status == "cancelled" || it.syncState == SyncState.FAILED) && !waiting(it) }
                .sortedByDescending { it.startAt }
        }
        adapter.submit(list)

        val pendingUploads = all.count(waiting)
        findViewById<View>(R.id.bannerPendingSync).visibility = if (pendingUploads > 0) View.VISIBLE else View.GONE
        findViewById<TextView>(R.id.txtPendingSync).text =
            if (pendingUploads == 1) "1 request is waiting to sync. It'll send when you're back online."
            else "$pendingUploads requests are waiting to sync. They'll send when you're back online."
        findViewById<TextView>(R.id.txtSyncStatus).text =
            if (pendingUploads == 0) getString(R.string.all_synced) else "$pendingUploads waiting to sync"
    }
}
