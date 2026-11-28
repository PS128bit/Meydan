package com.supernova.meydan.ui.auth

import android.os.Bundle
import android.view.View
import android.widget.EditText
import android.widget.ImageView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import com.google.android.material.textfield.TextInputLayout
import com.supernova.meydan.R
import com.supernova.meydan.data.remote.Api
import com.supernova.meydan.data.remote.data
import com.supernova.meydan.ui.colorOf
import com.supernova.meydan.ui.tintBackground
import com.supernova.meydan.ui.toast

/** Screen 03: sign up. Phone is required, email is optional (can be added later in Profile). */
class SignupActivity : AppCompatActivity() {

    private lateinit var cardPlayer: MaterialCardView
    private lateinit var cardOwner: MaterialCardView
    private lateinit var btnCreate: MaterialButton
    private var isOwner = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_signup)

        cardPlayer = findViewById(R.id.cardRolePlayer)
        cardOwner = findViewById(R.id.cardRoleOwner)
        cardPlayer.setOnClickListener { selectRole(player = true) }
        cardOwner.setOnClickListener { selectRole(player = false) }
        selectRole(player = true)

        findViewById<View>(R.id.btnBack).setOnClickListener { finish() }
        findViewById<View>(R.id.txtGoToLogin).setOnClickListener { finish() }

        val tilName = findViewById<TextInputLayout>(R.id.tilName)
        val tilPhone = findViewById<TextInputLayout>(R.id.tilPhone)
        val tilEmail = findViewById<TextInputLayout>(R.id.tilEmail)
        val tilPassword = findViewById<TextInputLayout>(R.id.tilSignupPassword)
        val fields = mapOf("name" to tilName, "phone" to tilPhone, "email" to tilEmail, "password" to tilPassword)

        btnCreate = findViewById(R.id.btnCreateAccount)
        btnCreate.setOnClickListener {
            fields.values.forEach { it.error = null }
            val name = findViewById<EditText>(R.id.etName).text.toString().trim()
            val phoneRaw = findViewById<EditText>(R.id.etPhone).text.toString().trim()
            val email = findViewById<EditText>(R.id.etEmail).text.toString().trim()
            val password = findViewById<EditText>(R.id.etSignupPassword).text.toString()

            if (name.length < 2) { tilName.error = "Enter your full name"; return@setOnClickListener }
            if (phoneRaw.isEmpty()) { tilPhone.error = "Phone number is required"; return@setOnClickListener }
            if (password.length < 8) { tilPassword.error = "At least 8 characters"; return@setOnClickListener }

            // The field shows +92 in front; accept "300 1234567" or "0300 1234567".
            val phone = if (phoneRaw.startsWith("0") || phoneRaw.startsWith("+")) phoneRaw else "+92 $phoneRaw"

            setLoading(true)
            Api.post("auth/register.php", mapOf(
                "name" to name, "phone" to phone, "email" to email.ifEmpty { null },
                "password" to password, "role" to if (isOwner) "owner" else "player",
            ), { resp ->
                finishLogin(resp.data)
            }, { e ->
                setLoading(false)
                when (e.code) {
                    "PHONE_TAKEN" -> tilPhone.error = e.message
                    "EMAIL_TAKEN" -> tilEmail.error = e.message
                    "VALIDATION" -> {
                        // Put the server's message under the field it's about.
                        val field = fields.keys.firstOrNull { e.message?.lowercase()?.contains(it) == true }
                        if (field != null) fields.getValue(field).error = e.message else toast(e.message ?: "Check your details")
                    }
                    else -> toast(if (e.isNetwork) "Can't reach the server. Check your connection." else e.message ?: "Couldn't sign up")
                }
            })
        }
    }

    private fun setLoading(loading: Boolean) {
        btnCreate.isEnabled = !loading
        btnCreate.text = if (loading) "Creating account…" else getString(R.string.signup_button)
    }

    /** Selected card turns dark, the other turns light. */
    private fun selectRole(player: Boolean) {
        isOwner = !player
        styleCard(cardPlayer, R.id.imgRolePlayer, R.id.txtRolePlayerTitle, R.id.txtRolePlayerSub, player)
        styleCard(cardOwner, R.id.imgRoleOwner, R.id.txtRoleOwnerTitle, R.id.txtRoleOwnerSub, !player)
    }

    private fun styleCard(card: MaterialCardView, iconId: Int, titleId: Int, subId: Int, selected: Boolean) {
        card.isChecked = selected
        card.setCardBackgroundColor(colorOf(if (selected) R.color.obsidian else R.color.mist))
        findViewById<ImageView>(iconId).tintBackground(if (selected) R.color.mint else R.color.white)
        findViewById<TextView>(titleId).setTextColor(colorOf(if (selected) R.color.white else R.color.obsidian))
        findViewById<TextView>(subId).setTextColor(colorOf(if (selected) R.color.slate_light else R.color.slate))
    }
}
