package com.supernova.meydan.ui

import android.app.Activity
import android.content.Context
import android.text.InputType
import android.widget.EditText
import android.widget.FrameLayout
import androidx.annotation.ColorRes
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.supernova.meydan.R
import com.supernova.meydan.data.Booking
import com.supernova.meydan.data.Session
import com.supernova.meydan.data.SyncState
import com.supernova.meydan.data.local.MeydanDb
import com.supernova.meydan.data.remote.ApiException
import com.supernova.meydan.ui.auth.LoginActivity
import com.supernova.meydan.util.parseDt
import java.time.LocalDateTime

/** Status badge styles (Confirmed, Pending, Waiting to sync, ...). */
enum class StatusStyle(val label: String, @ColorRes val bg: Int, @ColorRes val fg: Int) {
    CONFIRMED("Confirmed", R.color.mint_tint, R.color.mint_dark),
    PENDING("Pending", R.color.yellow_tint, R.color.yellow_dark),
    WAITING_SYNC("Waiting to sync", R.color.mist_2, R.color.slate),
    DECLINED("Declined", R.color.red_tint, R.color.red_dark),
    PLAYED("Played", R.color.mist_2, R.color.slate),
    CANCELLED("Cancelled", R.color.mist_2, R.color.slate),
    EXPIRED("Expired", R.color.mist_2, R.color.slate),
    FAILED("Not sent", R.color.red_tint, R.color.red_dark),
}

val Booking.isPast: Boolean get() = parseDt(endAt).isBefore(LocalDateTime.now())

val Booking.style: StatusStyle
    get() = when {
        syncState == SyncState.NEW -> StatusStyle.WAITING_SYNC
        syncState == SyncState.FAILED -> StatusStyle.FAILED
        status == "accepted" && isPast -> StatusStyle.PLAYED
        status == "accepted" -> StatusStyle.CONFIRMED
        status == "pending" && isPast -> StatusStyle.EXPIRED
        status == "pending" -> StatusStyle.PENDING
        status == "cancelled" -> StatusStyle.CANCELLED
        else -> StatusStyle.DECLINED
    }

/** Played, accepted, and not reviewed yet → show "Rate your game". */
val Booking.canRate: Boolean get() = status == "accepted" && isPast && reviewId == null && syncState == SyncState.SYNCED

/** Upcoming tab: accepted or waiting, not finished. */
val Booking.isUpcoming: Boolean
    get() = !isPast && (status == "accepted" || status == "pending") && syncState != SyncState.FAILED

/** "Booking #MD-12", or "Not synced yet" for an offline request. */
val Booking.reference: String get() = serverId?.let { "Booking #MD-$it" } ?: "Not synced yet"

/** Show an API error the friendly way. A 401 means the login expired → back to Log in. */
fun Activity.showError(e: ApiException) {
    if (e.status == 401 && e.code == "UNAUTHORIZED") {
        toast("Please log in again")
        logout()
        return
    }
    toast(e.message ?: "Something went wrong")
}

/** Forget the user and everything on the phone, then open Log in. */
fun Activity.logout() {
    MeydanDb.clearAll()
    Session.clear()
    startFresh(LoginActivity::class.java)
}

/** A one-field dialog (name, email, price ...). */
fun Context.inputDialog(
    title: String,
    current: String? = null,
    hint: String = "",
    inputType: Int = InputType.TYPE_CLASS_TEXT,
    message: String? = null,
    onOk: (String) -> Unit,
) {
    val input = EditText(this).apply {
        setText(current ?: "")
        this.hint = hint
        this.inputType = inputType
        setSelection(text.length)
    }
    val box = FrameLayout(this).apply {
        val pad = (20 * resources.displayMetrics.density).toInt()
        setPadding(pad, pad / 2, pad, 0)
        addView(input)
    }
    MaterialAlertDialogBuilder(this)
        .setTitle(title)
        .apply { if (message != null) setMessage(message) }
        .setView(box)
        .setNegativeButton("Cancel", null)
        .setPositiveButton("Save") { _, _ -> onOk(input.text.toString().trim()) }
        .show()
}
