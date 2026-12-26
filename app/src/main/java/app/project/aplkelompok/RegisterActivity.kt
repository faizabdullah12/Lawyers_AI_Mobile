package app.project.aplkelompok

import android.content.res.ColorStateList
import android.graphics.Color
import android.os.Bundle
import android.text.InputType
import android.text.SpannableString
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.graphics.Typeface
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import androidx.appcompat.app.AppCompatActivity
import androidx.core.widget.doOnTextChanged
import androidx.lifecycle.lifecycleScope
import app.project.aplkelompok.databinding.ActivityRegisterBinding
import kotlinx.coroutines.launch

class RegisterActivity : AppCompatActivity() {

    private lateinit var b: ActivityRegisterBinding
    private var passwordVisible = false

    private val emailRegex = Regex("^[a-zA-Z0-9._%+-]+@[a-zA-Z0-9.-]+\\.[a-zA-Z]{2,}$")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        b = ActivityRegisterBinding.inflate(layoutInflater)
        setContentView(b.root)

        setupTermsText()
        setupFocusStates()
        setupStrength()

        b.btnTogglePassword.setOnClickListener { togglePassword() }
        b.btnRegister.setOnClickListener { submit() }
        b.tvLogin.setOnClickListener { finish() }
        b.etConfirm.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                submit()
                true
            } else false
        }
    }

    // ---------- UI ----------

    private fun setupTermsText() {
        val full = "Saya setuju dengan Syarat & Ketentuan"
        val link = "Syarat & Ketentuan"
        val start = full.indexOf(link)
        val sp = SpannableString(full)
        sp.setSpan(ForegroundColorSpan(0xFF3B82F6.toInt()), start, start + link.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        sp.setSpan(StyleSpan(Typeface.BOLD), start, start + link.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        b.cbTerms.text = sp
    }

    private fun focusTo(edit: EditText, target: View) {
        edit.setOnFocusChangeListener { _, hasFocus -> target.isActivated = hasFocus }
    }

    private fun setupFocusStates() {
        focusTo(b.etFirst, b.etFirst)
        focusTo(b.etLast, b.etLast)
        focusTo(b.etEmail, b.rowEmail)
        focusTo(b.etPassword, b.rowPassword)
        focusTo(b.etConfirm, b.rowConfirm)
    }

    private fun validatePassword(p: String) =
        p.length >= 6 && p.any { it.isLetter() } && p.any { it.isDigit() }

    private fun setupStrength() {
        b.etPassword.doOnTextChanged { text, _, _, _ ->
            val valid = validatePassword(text.toString())
            b.strengthBar.progress = if (valid) 100 else 50
            b.strengthBar.progressTintList =
                ColorStateList.valueOf(if (valid) 0xFF34D399.toInt() else 0xFFF87171.toInt())
            b.tvStrength.text = if (valid) "Format Benar ✅" else "Gunakan Huruf & Angka (Min. 6)"
            b.tvStrength.setTextColor(if (valid) 0xFF10B981.toInt() else 0xFFEF4444.toInt())
        }
    }

    private fun togglePassword() {
        passwordVisible = !passwordVisible
        val sel = b.etPassword.selectionEnd
        b.etPassword.inputType = InputType.TYPE_CLASS_TEXT or
                if (passwordVisible) InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
                else InputType.TYPE_TEXT_VARIATION_PASSWORD
        b.etPassword.setSelection(sel.coerceAtLeast(0))
        b.btnTogglePassword.setImageResource(if (passwordVisible) R.drawable.ic_eye_off else R.drawable.ic_eye)
    }

    private fun showLoading(show: Boolean) {
        b.loadingOverlay.visibility = if (show) View.VISIBLE else View.GONE
        b.btnRegister.isEnabled = !show
        b.btnRegister.alpha = if (show) 0.7f else 1f
    }

    private fun setError(row: View, tv: View, show: Boolean) {
        row.isSelected = show
        tv.visibility = if (show) View.VISIBLE else View.GONE
    }

    // ---------- submit ----------

    private fun submit() {
        val first = b.etFirst.text.toString().trim()
        val last = b.etLast.text.toString().trim()
        val email = b.etEmail.text.toString().trim()
        val pass = b.etPassword.text.toString()
        val confirm = b.etConfirm.text.toString()

        // reset error (sama seperti web)
        setError(b.rowEmail, b.tvEmailError, false)
        setError(b.rowPassword, b.tvPasswordError, false)
        setError(b.rowConfirm, b.tvConfirmError, false)

        if (first.isEmpty() || last.isEmpty()) {
            laiAlert(LaiType.WARNING, "Nama Wajib Diisi", "Nama lengkap tidak boleh kosong.")
            return
        }
        if (!emailRegex.matches(email)) {
            setError(b.rowEmail, b.tvEmailError, true)
            return
        }
        if (!validatePassword(pass)) {
            setError(b.rowPassword, b.tvPasswordError, true)
            return
        }
        if (pass != confirm) {
            setError(b.rowConfirm, b.tvConfirmError, true)
            return
        }
        if (!b.cbTerms.isChecked) {
            laiAlert(
                LaiType.WARNING, "Syarat & Ketentuan",
                "Kamu harus menyetujui syarat & ketentuan terlebih dahulu."
            )
            return
        }

        getSystemService(InputMethodManager::class.java)
            ?.hideSoftInputFromWindow(b.root.windowToken, 0)
        showLoading(true)

        lifecycleScope.launch {
            val r = AuthRepository.signUp("$first $last", email, pass)
            showLoading(false)

            if (!r.ok) {
                laiAlert(LaiType.DANGER, "Pendaftaran Gagal", r.message)
                return@launch
            }

            OtpDialog(
                this@RegisterActivity, lifecycleScope, email, "signup",
                "Verifikasi Email Kamu",
                "Kode OTP 6 digit telah dikirim ke<br><strong>${esc(email)}</strong><br>" +
                        "Cek folder spam jika tidak muncul."
            ) {
                laiAlert(
                    LaiType.SUCCESS, "Akun Berhasil Dibuat! 🎉",
                    "Email kamu sudah terverifikasi. Silakan login sekarang."
                ) { finish() }
            }.show()
        }
    }
}