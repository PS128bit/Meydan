package com.supernova.meydan.ui.player

import android.Manifest
import android.os.Build
import android.os.Bundle
import android.view.View
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.RecyclerView
import com.supernova.meydan.R
import com.supernova.meydan.data.Notice
import com.supernova.meydan.data.Session
import com.supernova.meydan.data.local.BookingDao
import com.supernova.meydan.data.local.NoticeDao
import com.supernova.meydan.data.remote.Api
import com.supernova.meydan.push.MeydanMessagingService
import com.supernova.meydan.push.Notifier
import com.supernova.meydan.sync.SyncEngine
import com.supernova.meydan.ui.AlertAdapter
import com.supernova.meydan.ui.EXTRA_BOOKING
import com.supernova.meydan.ui.EXTRA_BOOKING_SERVER
import com.supernova.meydan.ui.canRate
import com.supernova.meydan.ui.navigate
import com.supernova.meydan.ui.owner.OwnerHomeActivity
import com.supernova.meydan.ui.owner.OwnerRequestDetailsActivity
import com.supernova.meydan.ui.setupPlayerNav
import com.supernova.meydan.ui.toast
import com.supernova.meydan.util.parseDt
import java.time.LocalDate

/** Screen 15: Alerts. Every push is also saved here by the sync, so it works offline. */
class NotificationsActivity : AppCompatActivity() {

    private lateinit var today: AlertAdapter
    private lateinit var earlier: AlertAdapter
    private val onSynced: () -> Unit = { refresh() }

    private val askPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            Session.pushEnabled = true
            MeydanMessagingService.registerToken()
            toast("Notifications on")
        }
        refresh()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_notifications)
        setupPlayerNav(R.id.nav_alerts)

        today = AlertAdapter(emptyList()) { open(it) }
        earlier = AlertAdapter(emptyList()) { open(it) }
        findViewById<RecyclerView>(R.id.rvAlertsToday).adapter = today
        findViewById<RecyclerView>(R.id.rvAlertsEarlier).adapter = earlier

        findViewById<View>(R.id.txtMarkAllRead).setOnClickListener {
            NoticeDao.markAllRead()
            Api.post("notifications/mark_read.php", mapOf("all" to 1), {}, {})
            refresh()
        }
        findViewById<View>(R.id.btnEnablePush).setOnClickListener {
            if (Build.VERSION.SDK_INT >= 33) askPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
            else {
                Session.pushEnabled = true
                MeydanMessagingService.registerToken()
                refresh()
            }
        }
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
        val all = NoticeDao.all()
        val todayDate = LocalDate.now()
        today.submit(all.filter { parseDt(it.createdAt).toLocalDate() == todayDate })
        earlier.submit(all.filter { parseDt(it.createdAt).toLocalDate() != todayDate })
        val pushOn = Session.pushEnabled && Notifier.canNotify(this)
        findViewById<View>(R.id.cardEnablePush).visibility = if (pushOn) View.GONE else View.VISIBLE
    }

    /** Tap an alert: mark it read and open what it's about. */
    private fun open(n: Notice) {
        if (!n.isRead) {
            NoticeDao.markRead(n.id)
            Api.post("notifications/mark_read.php", mapOf("id" to n.id), {}, {})
        }
        if (n.type == "new_review") {
            navigate(OwnerHomeActivity::class.java)
            return
        }
        val ref: Int = n.refId ?: run { refresh(); return }
        when {
            n.type == "booking_request" || (n.type == "booking_cancelled" && Session.user?.isOwner == true) ->
                navigate(OwnerRequestDetailsActivity::class.java) { putExtra(EXTRA_BOOKING_SERVER, ref) }
            n.type == "system" -> {
                val b = BookingDao.getByServerId(ref)
                if (b != null && b.canRate) navigate(RateGameActivity::class.java) { putExtra(EXTRA_BOOKING, b.localId) }
                else if (b != null) navigate(BookingDetailsActivity::class.java) { putExtra(EXTRA_BOOKING, b.localId) }
            }
            else -> navigate(BookingDetailsActivity::class.java) { putExtra(EXTRA_BOOKING_SERVER, ref) }
        }
        refresh()
    }
}
