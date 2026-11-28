package com.supernova.meydan.push

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.supernova.meydan.R
import com.supernova.meydan.data.Session
import com.supernova.meydan.ui.EXTRA_BOOKING
import com.supernova.meydan.ui.EXTRA_BOOKING_SERVER
import com.supernova.meydan.ui.owner.OwnerHomeActivity
import com.supernova.meydan.ui.owner.OwnerRequestDetailsActivity
import com.supernova.meydan.ui.player.BookingDetailsActivity
import com.supernova.meydan.ui.player.NotificationsActivity

/** Shows notifications on the phone (pushes from the server, and local ones from the sync). */
object Notifier {

    /** Same id the server uses in fcm.php (android.notification.channel_id). */
    const val CHANNEL = "bookings"

    fun createChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(CHANNEL, "Bookings", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "Booking requests, confirmations and reviews"
            }
            context.getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    fun canNotify(context: Context): Boolean =
        Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    /** A push from the server. [type] and [refId] decide which screen opens on tap. */
    fun showPush(context: Context, title: String, body: String, type: String?, refId: Int?) {
        val ownerAlert = type == "booking_request" || type == "booking_cancelled" || type == "new_review"
        val intent = when {
            type == "new_review" -> Intent(context, OwnerHomeActivity::class.java)
            refId != null && ownerAlert -> Intent(context, OwnerRequestDetailsActivity::class.java).putExtra(EXTRA_BOOKING_SERVER, refId)
            refId != null && type != null && type.startsWith("booking") ->
                Intent(context, BookingDetailsActivity::class.java).putExtra(EXTRA_BOOKING_SERVER, refId)
            else -> Intent(context, NotificationsActivity::class.java)
        }
        show(context, title, body, intent, refId ?: title.hashCode())
    }

    /** A notification made on the phone (e.g. an offline request the server refused). */
    fun showLocal(context: Context, title: String, body: String, localBookingId: Long) {
        val intent = Intent(context, BookingDetailsActivity::class.java).putExtra(EXTRA_BOOKING, localBookingId)
        show(context, title, body, intent, (100_000 + localBookingId).toInt())
    }

    private fun show(context: Context, title: String, body: String, intent: Intent, id: Int) {
        if (!Session.pushEnabled || !canNotify(context)) return
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val pending = PendingIntent.getActivity(
            context, id, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val n = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_bell)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(pending)
            .build()
        try {
            NotificationManagerCompat.from(context).notify(id, n)
        } catch (e: SecurityException) {
            // Permission was turned off in settings; nothing to show.
        }
    }
}
