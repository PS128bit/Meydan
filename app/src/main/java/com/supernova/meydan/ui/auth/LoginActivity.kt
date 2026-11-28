package com.supernova.meydan.ui.auth

import android.os.Bundle
import android.text.InputType
import android.view.View
import android.widget.EditText
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.textfield.TextInputLayout
import com.supernova.meydan.R
import com.supernova.meydan.data.Session
import com.supernova.meydan.data.remote.Api
import com.supernova.meydan.data.remote.data
import com.supernova.meydan.ui.inputDialog
import com.supernova.meydan.ui.navigate
import com.supernova.meydan.ui.toast

/** Screen 02: log in with phone number OR email + password. */
class LoginActivity : AppCompatActivity() {

    private lateinit var btnLogin: MaterialButton

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_login)

        val tilId = findViewById<TextInputLayout>(R.id.tilLoginId)
        val tilPassword = findViewById<TextInputLayout>(R.id.tilPassword)
        val etId = findViewById<EditText>(R.id.etLoginId)
        val etPassword = findViewById<EditText>(R.id.etPassword)
        btnLogin = findViewById(R.id.btnLogin)

        btnLogin.setOnClickListener {
            tilId.error = null
            tilPassword.error = null
            val id = etId.text.toString().trim()
            val password = etPassword.text.toString()
            if (id.isEmpty()) { tilId.error = "Enter your phone number or email"; return@setOnClickListener }
            if (password.isEmpty()) { tilPassword.error = "Enter your password"; return@setOnClickListener }

            setLoading(true)
            Api.post("auth/login.php", mapOf("identifier" to id, "password" to password), { resp ->
                finishLogin(resp.data)
            }, { e ->
                setLoading(false)
                when {
                    e.isNetwork -> serverProblem()
                    e.code == "BAD_LOGIN" -> tilPassword.error = e.message
                    else -> toast(e.message ?: "Couldn't log in")
                }
            })
        }

        // Long-press "Log in" to change the server address (laptop IP when testing on a real phone).
        btnLogin.setOnLongClickListener { editServer(); true }

        findViewById<View>(R.id.btnGoToSignup).setOnClickListener { navigate(SignupActivity::class.java) }
        findViewById<View>(R.id.txtForgot).setOnClickListener {
            MaterialAlertDialogBuilder(this)
                .setTitle("Forgot your password?")
                .setMessage("Ask the Meydan team to reset it for you. Self-service reset by SMS is coming later.")
                .setPositiveButton("OK", null)
                .show()
        }
    }

    private fun setLoading(loading: Boolean) {
        btnLogin.isEnabled = !loading
        btnLogin.text = if (loading) "Logging in…" else getString(R.string.login_button)
    }

    private fun serverProblem() {
        MaterialAlertDialogBuilder(this)
            .setTitle("Can't reach the server")
            .setMessage("Check your internet connection.\n\nServer: ${Session.baseUrl}\n\nTesting on a phone? The address must be your laptop's IP, e.g. http://192.168.1.5/meydan_api/")
            .setNegativeButton("OK", null)
            .setPositiveButton("Change server") { _, _ -> editServer() }
            .show()
    }

    private fun editServer() {
        inputDialog("Server address", Session.baseUrl, "http://192.168.1.5/meydan_api/",
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI,
            message = "Emulator: http://10.0.2.2/meydan_api/\nPhone: http://<laptop IPv4>/meydan_api/") { url ->
            if (url.isNotBlank()) {
                Session.baseUrl = url
                toast("Server set to ${Session.baseUrl}")
            }
        }
    }
}
