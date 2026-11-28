package com.supernova.meydan.ui.player

import android.os.Bundle
import android.view.View
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import com.supernova.meydan.R
import com.supernova.meydan.data.local.BookingDao
import com.supernova.meydan.ui.EXTRA_BOOKING
import com.supernova.meydan.ui.bindTimelineStep
import com.supernova.meydan.ui.goHome
import com.supernova.meydan.ui.navigate
import com.supernova.meydan.util.Net

/** Screen 10: request sent (or saved to send when back online). */
class RequestSentActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_request_sent)

        val booking = BookingDao.get(intent.getLongExtra(EXTRA_BOOKING, 0))
        val owner = booking?.ownerName ?: "The owner"
        val online = Net.isOnline

        findViewById<TextView>(R.id.txtSentBody).text = if (online) {
            "$owner usually replies within the hour. We'll send you a notification as soon as they do."
        } else {
            "You're offline, so your request is saved on your phone. It sends by itself as soon as you're back online."
        }

        bindTimelineStep(findViewById(R.id.stepSent),
            if (online) "Request sent" else "Saved on your phone",
            if (online) "Just now" else "Sends when you're back online", done = true, last = false)
        bindTimelineStep(findViewById(R.id.stepOwner), "$owner reviews it", "You'll get a notification", done = false, last = false)
        bindTimelineStep(findViewById(R.id.stepConfirmed), "Confirmed", "Owner's number unlocks for you", done = false, last = true)

        findViewById<View>(R.id.btnTrackBooking).setOnClickListener {
            goHome()
            navigate(MyBookingsActivity::class.java)
            finish()
        }
        findViewById<View>(R.id.btnBackHome).setOnClickListener {
            goHome()
            finish()
        }

        // Back goes Home instead of returning to the request form that was already sent
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                goHome()
                finish()
            }
        })
    }
}
