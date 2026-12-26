package app.project.aplkelompok

import android.content.Intent
import android.os.Bundle
import android.text.InputType
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import androidx.appcompat.app.AppCompatActivity
import androidx.core.widget.doOnTextChanged
import androidx.lifecycle.lifecycleScope
import app.project.aplkelompok.databinding.ActivityLoginBinding
import kotlinx.coroutines.launch

class LoginActivity : AppCompatActivity() {

    private lateinit var b: ActivityLoginBinding
    private lateinit var session: SessionManager
    private var passwordVisible = false

    private val emailRegex = Regex("^[a-zA-Z0-9._%+-]+@[a-zA-Z0-9.-]+\\.[a-zA-Z]{2,}$")
    private val looseEmailRegex = Regex("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Sama seperti checkAlreadyLogin() di web: sudah login -> langsung ke dashboard
        session = SessionManager(this)
        if (session.isLoggedIn()) {
            goToMain()
            return
        }

        b = ActivityLoginBinding.inflate(layoutInflater)
        setContentView(b.root)

        setupFocusStates()
        setupValidation()

        b.btnTogglePassword.setOnClickListener { togglePassword() }
        b.btnLogin.setOnClickListener { submit() }
        b.etPassword.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                submit()
                true
            } else false
        }

        b.tvForgot.setOnClickListener { handleForgotPassword() }
        b.tvRegister.setOnClickListener {
            startActivity(Intent(this, RegisterActivity::class.java))
        }
    }

    // ---------- UI state ----------

    private fun setupFocusStates() {
        b.etEmail.setOnFocusChangeListener { _, hasFocus ->
            b.rowEmail.isActivated = hasFocus
            if (!hasFocus) {
                val v = b.etEmail.text.toString().trim()
                if (v.isNotEmpty() && !isValidEmail(v)) setEmailError(true)
            }
        }
        b.etPassword.setOnFocusChangeListener { _, hasFocus ->
            b.rowPassword.isActivated = hasFocus
        }
    }

    private fun setupValidation() {
        b.etEmail.doOnTextChanged { _, _, _, _ -> setEmailError(false) }
        b.etPassword.doOnTextChanged { _, _, _, _ -> setPasswordError(false) }
    }

    private fun setEmailError(show: Boolean) {
        b.rowEmail.isSelected = show
        b.tvEmailError.visibility = if (show) View.VISIBLE else View.GONE
    }

    private fun setPasswordError(show: Boolean) {
        b.rowPassword.isSelected = show
        b.tvPasswordError.visibility = if (show) View.VISIBLE else View.GONE
    }

    private fun togglePassword() {
        passwordVisible = !passwordVisible
        val selection = b.etPassword.selectionEnd
        b.etPassword.inputType = InputType.TYPE_CLASS_TEXT or
                if (passwordVisible) InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
                else InputType.TYPE_TEXT_VARIATION_PASSWORD
        b.etPassword.setSelection(selection.coerceAtLeast(0))
        b.btnTogglePassword.setImageResource(if (passwordVisible) R.drawable.ic_eye_off else R.drawable.ic_eye)
    }

    private fun showLoading(show: Boolean) {
        b.loadingOverlay.visibility = if (show) View.VISIBLE else View.GONE
        b.btnLogin.isEnabled = !show
        b.btnLogin.alpha = if (show) 0.7f else 1f
    }

    // ---------- Login ----------

    private fun submit() {
        val email = b.etEmail.text.toString().trim()
        val password = b.etPassword.text.toString()

        var hasError = false
        if (!isValidEmail(email)) {
            setEmailError(true)
            hasError = true
        }
        if (password.isEmpty()) {
            setPasswordError(true)
            hasError = true
        }
        if (hasError) return

        hideKeyboard()
        showLoading(true)

        lifecycleScope.launch {
            when (val result = AuthRepository.signIn(email, password)) {
                is AuthResult.Success -> {
                    session.save(result.session)
                    goToMain()
                }
                is AuthResult.Error -> {
                    showLoading(false)
                    laiAlert(LaiType.DANGER, "Gagal Masuk", result.message)
                }
            }
        }
    }

    // ---------- Lupa password ----------

    private fun handleForgotPassword() {
        val email = b.etEmail.text.toString().trim()

        if (!looseEmailRegex.matches(email)) {
            laiAlert(
                LaiType.WARNING, "Email Diperlukan",
                "Masukkan email kamu di kolom email terlebih dahulu, lalu klik Lupa Password."
            )
            b.etEmail.requestFocus()
            return
        }

        laiConfirm(
            type = LaiType.INFO,
            title = "Reset Kata Sandi",
            message = "Kode OTP akan dikirim ke <strong>${esc(email)}</strong> untuk mereset kata sandi kamu.",
            confirmText = "Kirim OTP",
            cancelText = "Batal"
        ) { sendRecovery(email) }
    }

    private fun sendRecovery(email: String) {
        hideKeyboard()
        showLoading(true)

        lifecycleScope.launch {
            val r = AuthRepository.recover(email)
            showLoading(false)

            if (!r.ok) {
                laiAlert(LaiType.DANGER, "Gagal Mengirim OTP", r.message)
                return@launch
            }

            OtpDialog(
                this@LoginActivity, lifecycleScope, email, "recovery",
                "Verifikasi Reset Sandi",
                "Kode OTP 6 digit untuk reset sandi telah dikirim ke<br><strong>${esc(email)}</strong>"
            ) { otpSession ->
                val token = otpSession?.accessToken
                if (token.isNullOrEmpty()) {
                    laiAlert(
                        LaiType.DANGER, "Gagal",
                        "Sesi reset sandi tidak ditemukan. Silakan coba lagi."
                    )
                } else {
                    NewPasswordDialog(this@LoginActivity, lifecycleScope, token).show()
                }
            }.show()
        }
    }

    // ---------- util ----------

    private fun isValidEmail(email: String) = emailRegex.matches(email.lowercase())

    private fun hideKeyboard() {
        getSystemService(InputMethodManager::class.java)
            ?.hideSoftInputFromWindow(b.root.windowToken, 0)
    }

    private fun goToMain() {
        startActivity(Intent(this, MainActivity::class.java))
        finish()
    }
}