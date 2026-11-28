package com.supernova.meydan.ui.owner

import android.os.Bundle
import android.view.View
import android.widget.RadioGroup
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.RecyclerView
import com.supernova.meydan.R
import com.supernova.meydan.data.Booking
import com.supernova.meydan.data.Session
import com.supernova.meydan.data.local.BookingDao
import com.supernova.meydan.sync.SyncEngine
import com.supernova.meydan.ui.EXTRA_REQUEST
import com.supernova.meydan.ui.OwnerRequestAdapter
import com.supernova.meydan.ui.isPast
import com.supernova.meydan.ui.navigate
import com.supernova.meydan.ui.setupOwnerNav

/** Screen 21: all requests for the owner's grounds — Pending / Accepted / Declined. */
class OwnerRequestsActivity : AppCompatActivity() {

    private lateinit var adapter: OwnerRequestAdapter
    private lateinit var tabs: RadioGroup
    private val onSynced: () -> Unit = { refresh() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_owner_requests)
        setupOwnerNav(R.id.nav_owner_requests)

        adapter = OwnerRequestAdapter(
            emptyList(), compact = false,
            onOpen = { b -> navigate(OwnerRequestDetailsActivity::class.java) { putExtra(EXTRA_REQUEST, b.localId) } },
            onAccept = { b -> respondToRequest(b, accept = true) { refresh() } },
            onDecline = { b -> respondToRequest(b, accept = false) { refresh() } },
        )
        findViewById<RecyclerView>(R.id.rvOwnerRequests).adapter = adapter

        tabs = findViewById(R.id.segRequestStatus)
        tabs.setOnCheckedChangeListener { _, _ -> refresh() }
    }

    override fun onResume() {
        super.onResume()
        refresh()
        SyncEngine.addListener(onSynced)
        SyncEngine.runNow(this)
    }

    override fun onPause() {
        SyncEngine.removeListener(onSynced)
        super.onPause()
    }

    private fun refresh() {
        val all = BookingDao.forOwner(Session.userId)
        val pending = all.filter { it.status == "pending" && !it.isPast }
        val list: List<Booking> = when (tabs.checkedRadioButtonId) {
            R.id.segAccepted -> all.filter { it.status == "accepted" }.sortedWith(compareBy({ it.isPast }, { it.startAt }))
            R.id.segDeclined -> all.filter { it.status == "declined" || it.status == "cancelled" || (it.status == "pending" && it.isPast) }
                .sortedByDescending { it.startAt }
            else -> pending
        }
        adapter.submit(list)
        findViewById<View>(R.id.txtRequestsEmpty).visibility = if (list.isEmpty()) View.VISIBLE else View.GONE
        findViewById<TextView>(R.id.txtNewCount).apply {
            text = "${pending.size} new"
            visibility = if (pending.isEmpty()) View.GONE else View.VISIBLE
        }
    }
}
