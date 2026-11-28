package com.supernova.meydan.ui.player

import android.Manifest
import android.os.Build
import android.os.Bundle
import android.view.View
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.RecyclerView
import com.supernova.meydan.R
import com.supernova.meydan.data.Session
import com.supernova.meydan.data.local.BookingDao
import com.supernova.meydan.data.local.NoticeDao
import com.supernova.meydan.data.local.VenueDao
import com.supernova.meydan.push.Notifier
import com.supernova.meydan.sync.SyncEngine
import com.supernova.meydan.ui.EXTRA_BOOKING
import com.supernova.meydan.ui.EXTRA_SPORT
import com.supernova.meydan.ui.EXTRA_VENUE
import com.supernova.meydan.ui.SportAdapter
import com.supernova.meydan.ui.TicketAdapter
import com.supernova.meydan.ui.VenueAdapter
import com.supernova.meydan.ui.isUpcoming
import com.supernova.meydan.ui.navigate
import com.supernova.meydan.ui.setupPlayerNav
import com.supernova.meydan.util.SPORTS
import java.util.Calendar

/** Screen 04: Home. Everything here comes from the local database, so it opens offline too. */
class HomeActivity : AppCompatActivity() {

    private lateinit var sports: SportAdapter
    private lateinit var nearby: VenueAdapter
    private val onSynced: () -> Unit = { refresh() }

    private val askNotifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_home)
        setupPlayerNav(R.id.nav_home)

        findViewById<View>(R.id.btnSearch).setOnClickListener { navigate(SearchResultsActivity::class.java) }
        findViewById<View>(R.id.btnFilters).setOnClickListener {
            SearchState.reset()
            navigate(FiltersActivity::class.java)
        }
        findViewById<View>(R.id.btnNotifications).setOnClickListener { navigate(NotificationsActivity::class.java) }
        findViewById<View>(R.id.txtAllBookings).setOnClickListener { navigate(MyBookingsActivity::class.java) }
        findViewById<View>(R.id.txtSeeAllNear).setOnClickListener { navigate(SearchResultsActivity::class.java) }

        sports = SportAdapter(emptyList()) { sport ->
            navigate(SearchResultsActivity::class.java) { putExtra(EXTRA_SPORT, sport) }
        }
        findViewById<RecyclerView>(R.id.rvSports).adapter = sports

        nearby = VenueAdapter(emptyList()) { venue ->
            navigate(VenueDetailsActivity::class.java) { putExtra(EXTRA_VENUE, venue.localId) }
        }
        findViewById<RecyclerView>(R.id.rvNearby).adapter = nearby

        // Android 13+: ask once so booking replies can arrive as notifications.
        if (Build.VERSION.SDK_INT >= 33 && !Notifier.canNotify(this) && Session.pushEnabled) {
            askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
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
        val user = Session.user
        val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        val partOfDay = when (hour) {
            in 5..11 -> "Morning"
            in 12..16 -> "Afternoon"
            else -> "Evening"
        }
        findViewById<TextView>(R.id.txtGreeting).text = "$partOfDay, ${user?.firstName ?: "there"}"
        findViewById<TextView>(R.id.txtLocation).text = "Islamabad"
        findViewById<View>(R.id.dotUnread).visibility = if (NoticeDao.unreadCount() > 0) View.VISIBLE else View.GONE

        // Sport tiles: every sport that has at least one ground, in the usual order.
        val counts = VenueDao.countBySport()
        sports.submit(SPORTS.filter { (counts[it] ?: 0) > 0 }.map { it to counts.getValue(it) })

        // "Your next match": soonest upcoming booking.
        val next = BookingDao.forPlayer(Session.userId).filter { it.isUpcoming }.minByOrNull { it.startAt }
        val nextMatch = findViewById<View>(R.id.nextMatch)
        if (next == null) {
            nextMatch.visibility = View.GONE
            findViewById<TextView>(R.id.txtAllBookings).text = "No matches yet"
        } else {
            nextMatch.visibility = View.VISIBLE
            findViewById<TextView>(R.id.txtAllBookings).text = getString(R.string.see_all)
            TicketAdapter.bindTicket(nextMatch, next)
            nextMatch.findViewById<View>(R.id.cardTicket).setOnClickListener {
                navigate(BookingDetailsActivity::class.java) { putExtra(EXTRA_BOOKING, next.localId) }
            }
        }

        nearby.submit(VenueDao.allActive().take(4))
    }
}
