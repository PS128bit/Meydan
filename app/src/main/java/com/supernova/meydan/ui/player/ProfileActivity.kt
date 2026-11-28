package com.supernova.meydan.ui.player

import android.Manifest
import android.os.Build
import android.os.Bundle
import android.text.InputType
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.materialswitch.MaterialSwitch
import com.supernova.meydan.BuildConfig
import com.supernova.meydan.R
import com.supernova.meydan.data.Session
import com.supernova.meydan.data.User
import com.supernova.meydan.data.local.BookingDao
import com.supernova.meydan.data.remote.Api
import com.supernova.meydan.data.remote.data
import com.supernova.meydan.push.MeydanMessagingService
import com.supernova.meydan.sync.SyncEngine
import com.supernova.meydan.ui.inputDialog
import com.supernova.meydan.ui.logout
import com.supernova.meydan.ui.navigate
import com.supernova.meydan.ui.owner.OwnerHomeActivity
import com.supernova.meydan.ui.setupPlayerNav
import com.supernova.meydan.ui.showError
import com.supernova.meydan.ui.toast
import com.supernova.meydan.util.Images
import com.supernova.meydan.util.Net
import com.supernova.meydan.util.initials
import com.supernova.meydan.util.parseDt
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Screen 16: Profile — account details, sync status, push switch, owner mode, log out. */
class ProfileActivity : AppCompatActivity() {

    private val onSynced: () -> Unit = { refresh() }

    private val pickAvatar = registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri == null) return@registerForActivityResult
        val path = Images.saveFromUri(this, uri) ?: return@registerForActivityResult toast("Couldn't read that photo")
        val b64 = Images.base64(path) ?: return@registerForActivityResult
        toast("Uploading photo…")
        updateProfile(mapOf("avatar" to b64), "Profile photo updated")
    }

    private val askNotifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (!granted) toast("Allow notifications in Settings to get booking updates")
        refresh()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_profile)
        setupPlayerNav(R.id.nav_profile)

        findViewById<TextView>(R.id.txtVersion).text = "Meydan ${BuildConfig.VERSION_NAME} · Team Supernova"

        // The third stat box shows reviews posted (owners don't rate players).
        val ratingValue = findViewById<TextView>(R.id.txtStatRating)
        ((ratingValue.parent as? LinearLayout)?.getChildAt(1) as? TextView)?.text = "Reviews"

        findViewById<View>(R.id.btnAddEmail).setOnClickListener { editEmail() }
        findViewById<View>(R.id.rowPhoneEmail).setOnClickListener { editEmail() }
        findViewById<View>(R.id.btnEditProfile).setOnClickListener { editName() }
        findViewById<View>(R.id.rowPersonal).setOnClickListener { editName() }
        findViewById<View>(R.id.rowPassword).setOnClickListener { changePassword() }
        findViewById<View>(R.id.btnChangePhoto).setOnClickListener {
            pickAvatar.launch(PickVisualMediaRequest.Builder()
                .setMediaType(ActivityResultContracts.PickVisualMedia.ImageOnly).build())
        }
        findViewById<View>(R.id.rowHelp).setOnClickListener {
            info("Help and support", "Problems with a booking? Call the ground owner from the booking once it's confirmed.\n\nApp issues: team Supernova, FAST NUCES Islamabad.")
        }
        findViewById<View>(R.id.rowPrivacy).setOnClickListener {
            info("Privacy and terms", "Your phone number is only shared with a ground owner after they accept your request. Payments happen at the ground.")
        }

        findViewById<View>(R.id.btnSyncNow).setOnClickListener {
            if (!Net.isOnline) { toast("You're offline. Everything will sync when you're back online."); return@setOnClickListener }
            findViewById<TextView>(R.id.txtLastSynced).text = "Syncing…"
            SyncEngine.runNow(this) { ok ->
                toast(if (ok) "Synced" else "Couldn't reach the server")
                refresh()
            }
        }

        val switch = findViewById<MaterialSwitch>(R.id.switchPush)
        switch.isChecked = Session.pushEnabled
        switch.setOnCheckedChangeListener { _, on ->
            Session.pushEnabled = on
            if (on) {
                if (Build.VERSION.SDK_INT >= 33) askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
                MeydanMessagingService.registerToken()
                toast("Notifications on")
            } else {
                // The server stops sending pushes to this phone.
                Api.post("auth/logout.php", emptyMap(), {}, {})
                toast("Notifications off")
            }
        }

        findViewById<View>(R.id.cardOwnerMode).setOnClickListener { switchToOwner() }
        findViewById<View>(R.id.btnLogout).setOnClickListener {
            MaterialAlertDialogBuilder(this)
                .setTitle("Log out?")
                .setMessage(if (BookingDao.countPendingUploads() > 0) "You have requests that haven't synced yet. They'll be lost if you log out now." else "You can log back in any time.")
                .setNegativeButton("Stay", null)
                .setPositiveButton("Log out") { _, _ ->
                    Api.post("auth/logout.php", emptyMap(), {}, {})
                    logout()
                }
                .show()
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
        val user = Session.user ?: return
        findViewById<TextView>(R.id.txtProfileInitials).text = initials(user.name)
        findViewById<TextView>(R.id.txtProfileName).text = user.name
        findViewById<TextView>(R.id.txtProfilePhone).text = listOfNotNull(user.phone, user.email).joinToString(" · ")
        findViewById<TextView>(R.id.txtProfileSince).text = user.createdAt?.let {
            "On Meydan since " + parseDt(it).format(DateTimeFormatter.ofPattern("MMMM yyyy", Locale.US))
        } ?: ""
        val stats = Session.stats
        findViewById<TextView>(R.id.txtStatGames).text = stats.optInt("games_played").toString()
        findViewById<TextView>(R.id.txtStatGrounds).text = stats.optInt("grounds_played").toString()
        findViewById<TextView>(R.id.txtStatRating).text = stats.optInt("reviews_posted").toString()
        findViewById<View>(R.id.cardAddEmail).visibility = if (user.email == null) View.VISIBLE else View.GONE

        val waiting = BookingDao.countPendingUploads()
        val last = Session.lastSyncMillis
        val ago = if (last == 0L) "Not synced yet" else {
            val mins = (System.currentTimeMillis() - last) / 60_000
            "Last synced " + when {
                mins < 1 -> "just now"
                mins < 60 -> "$mins min ago"
                else -> "${mins / 60} h ago"
            }
        }
        findViewById<TextView>(R.id.txtLastSynced).text =
            "$ago · " + if (waiting == 0) "Everything is up to date" else "$waiting waiting to upload"
        findViewById<MaterialSwitch>(R.id.switchPush).isChecked = Session.pushEnabled
    }

    private fun updateProfile(params: Map<String, Any?>, done: String, after: (() -> Unit)? = null) {
        Api.post("auth/update_profile.php", params, { resp ->
            Session.user = User.from(resp.data.getJSONObject("user"))
            toast(done)
            refresh()
            after?.invoke()
        }, { e -> showError(e) })
    }

    private fun editName() {
        inputDialog("Your name", Session.user?.name, "Full name", InputType.TYPE_TEXT_VARIATION_PERSON_NAME or InputType.TYPE_CLASS_TEXT) {
            if (it.length >= 2) updateProfile(mapOf("name" to it), "Name updated")
        }
    }

    private fun editEmail() {
        inputDialog(getString(R.string.add_email_title), Session.user?.email, "you@email.com",
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS,
            message = "Optional. You can log in with it too. Leave empty to remove it.") {
            updateProfile(mapOf("email" to it), if (it.isEmpty()) "Email removed" else "Email saved")
        }
    }

    private fun changePassword() {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val pad = (20 * resources.displayMetrics.density).toInt()
            setPadding(pad, pad / 2, pad, 0)
        }
        val current = EditText(this).apply { hint = "Current password"; inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD }
        val next = EditText(this).apply { hint = "New password (8+ characters)"; inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD }
        box.addView(current)
        box.addView(next)
        MaterialAlertDialogBuilder(this)
            .setTitle("Change password")
            .setView(box)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Change") { _, _ ->
                Api.post("auth/change_password.php", mapOf(
                    "current_password" to current.text.toString(), "new_password" to next.text.toString(),
                ), { toast("Password changed") }, { e -> showError(e) })
            }
            .show()
    }

    /** "Own a ground?": switch the account to owner mode (needs internet once). */
    private fun switchToOwner() {
        if (Session.user?.isOwner == true) {
            navigate(OwnerHomeActivity::class.java)
            return
        }
        MaterialAlertDialogBuilder(this)
            .setTitle("Switch to owner mode?")
            .setMessage("List your ground and get booking requests. You can switch back from Owner home any time.")
            .setNegativeButton("Not now", null)
            .setPositiveButton("Switch") { _, _ ->
                updateProfile(mapOf("role" to "owner"), "You're in owner mode") {
                    Session.lastSyncAt = null   // download the owner's requests too
                    SyncEngine.runNow(this)
                    navigate(OwnerHomeActivity::class.java)
                }
            }
            .show()
    }

    private fun info(title: String, text: String) {
        MaterialAlertDialogBuilder(this).setTitle(title).setMessage(text).setPositiveButton("OK", null).show()
    }
}
