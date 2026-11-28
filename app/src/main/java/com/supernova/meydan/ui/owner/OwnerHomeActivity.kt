package com.supernova.meydan.ui.owner

import android.Manifest
import android.os.Build
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.RecyclerView
import com.supernova.meydan.R
import com.supernova.meydan.data.Session
import com.supernova.meydan.data.local.BookingDao
import com.supernova.meydan.data.local.VenueDao
import com.supernova.meydan.push.Notifier
import com.supernova.meydan.sync.SyncEngine
import com.supernova.meydan.ui.EXTRA_REQUEST
import com.supernova.meydan.ui.OwnerRequestAdapter
import com.supernova.meydan.ui.isPast
import com.supernova.meydan.ui.navigate
import com.supernova.meydan.ui.player.NotificationsActivity
import com.supernova.meydan.ui.rupees
import com.supernova.meydan.ui.setupOwnerNav
import com.supernova.meydan.util.parseDt
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Calendar
import java.util.Locale

/** Screen 17: Owner home — this week's bookings, requests waiting for an answer. */
class OwnerHomeActivity : AppCompatActivity() {

    private lateinit var adapter: OwnerRequestAdapter
    private val onSynced: () -> Unit = { refresh() }
    private val askNotifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_owner_home)
        setupOwnerNav(R.id.nav_owner_home)

        adapter = OwnerRequestAdapter(
            emptyList(), compact = true,
            onOpen = { b -> navigate(OwnerRequestDetailsActivity::class.java) { putExtra(EXTRA_REQUEST, b.localId) } },
            onAccept = { b -> respondToRequest(b, accept = true) { refresh() } },
            onDecline = { b -> respondToRequest(b, accept = false) { refresh() } },
        )
        findViewById<RecyclerView>(R.id.rvOwnerHomeRequests).adapter = adapter

        findViewById<View>(R.id.txtSeeAllRequests).setOnClickListener { navigate(OwnerRequestsActivity::class.java) }
        findViewById<View>(R.id.pillNewRequests).setOnClickListener { navigate(OwnerRequestsActivity::class.java) }
        findViewById<View>(R.id.btnOwnerNotifications).setOnClickListener { navigate(NotificationsActivity::class.java) }
        // Owners have no Profile tab: tap the greeting to switch mode or log out.
        findViewById<View>(R.id.txtOwnerGreeting).setOnClickListener { ownerMenu() }

        if (Build.VERSION.SDK_INT >= 33 && !Notifier.canNotify(this) && Session.pushEnabled) {
            askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    override fun onResume() {
        super.onResume()
        refresh()
        SyncEngine.addListener(onSynced)
        loadOwnerSummary { refresh() }
    }

    override fun onPause() {
        SyncEngine.removeListener(onSynced)
        super.onPause()
    }

    private fun refresh() {
        val me = Session.user ?: return
        val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        val part = when (hour) {
            in 5..11 -> "Good morning"
            in 12..16 -> "Good afternoon"
            else -> "Good evening"
        }
        findViewById<TextView>(R.id.txtOwnerGreeting).text = "$part, ${me.firstName} ▾"

        val grounds = VenueDao.mine(me.id)
        val summary = Session.ownerSummary
        val slots = summary?.optInt("week_slots_booked") ?: 0
        val earnings = summary?.optInt("week_earnings") ?: 0
        findViewById<TextView>(R.id.txtSlotsBooked).text = slots.toString()
        val groundText = when (grounds.size) {
            0 -> "Add your first ground"
            1 -> grounds[0].name
            else -> "${grounds.size} grounds"
        }
        findViewById<TextView>(R.id.txtOccupancy).text = "$groundText · ${rupees(earnings)} this week"
        drawWeekChart(summary?.optJSONArray("week_days"))

        val todayCount = BookingDao.forOwner(me.id).count {
            parseDt(it.startAt).toLocalDate() == LocalDate.now() && (it.status == "accepted" || it.status == "pending")
        }
        findViewById<TextView>(R.id.pillToday).text = "$todayCount today"
        val rated = grounds.filter { it.ratingCount > 0 }
        findViewById<TextView>(R.id.pillRating).text = if (rated.isEmpty()) "No ratings yet" else
            String.format(Locale.US, "%.1f rating", rated.sumOf { it.ratingAvg * it.ratingCount } / rated.sumOf { it.ratingCount })

        val pending = BookingDao.forOwner(me.id).filter { it.status == "pending" && !it.isPast }
        adapter.submit(pending.take(2))
        findViewById<TextView>(R.id.pillNewRequests).text =
            if (pending.size == 1) "1 new request" else "${pending.size} new requests"
        findViewById<TextView>(R.id.txtSeeAllRequests).text = "See all ${pending.size}"
    }

    /** The 7 bars (Mon–Sun) show how many slots were booked each day this week. */
    private fun drawWeekChart(days: org.json.JSONArray?) {
        val chart = findViewById<ViewGroup>(R.id.layoutOccupancyChart)
        val counts = (0 until 7).map { days?.optJSONObject(it)?.optInt("slots") ?: 0 }
        val max = (counts.maxOrNull() ?: 0).coerceAtLeast(1)
        val dayNames = (0 until 7).map {
            days?.optJSONObject(it)?.optString("date")?.let { d ->
                runCatching { LocalDate.parse(d).format(DateTimeFormatter.ofPattern("EEEEE", Locale.US)) }.getOrNull()
            }
        }
        for (i in 0 until minOf(7, chart.childCount)) {
            val column = chart.getChildAt(i) as? ViewGroup ?: continue
            val track = column.getChildAt(0) as? ViewGroup ?: continue
            val bar = track.getChildAt(0) ?: continue
            val trackHeight = track.layoutParams.height.takeIf { it > 0 } ?: (104 * resources.displayMetrics.density).toInt()
            val lp = bar.layoutParams
            lp.height = if (counts[i] == 0) (4 * resources.displayMetrics.density).toInt() else trackHeight * counts[i] / max
            bar.layoutParams = lp
            (column.getChildAt(1) as? TextView)?.let { label -> dayNames[i]?.let { label.text = it } }
        }
    }
}
