package app.project.aplkelompok

import android.animation.ObjectAnimator
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.os.Bundle
import android.text.Editable
import android.text.SpannableStringBuilder
import android.text.TextWatcher
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import androidx.appcompat.app.AppCompatDialog
import app.project.aplkelompok.databinding.DialogOtpBinding
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Setara showOTPModal() di shared-otp.js.
 * type: "signup" (verifikasi email) atau "recovery" (reset sandi).
 */
class OtpDialog(
    private val ctx: android.content.Context,
    private val scope: CoroutineScope,
    private val email: String,
    private val type: String,
    private val titleText: String,
    private val subtitleHtml: String,
    private val onSuccess: (AuthSession?) -> Unit
) : AppCompatDialog(ctx, R.style.Theme_LawyersAI_Dialog) {

    private lateinit var b: DialogOtpBinding
    private lateinit var boxes: List<EditText>
    private var timerJob: Job? = null
    private var updating = false

    private val colInfo = 0xFF60A5FA.toInt()
    private val colSuccess = 0xFF34D399.toInt()
    private val colError = 0xFFF87171.toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        b = DialogOtpBinding.inflate(LayoutInflater.from(ctx))
        setContentView(b.root)
        window?.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        window?.setSoftInputMode(
            WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE or
                    WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE
        )
        setCanceledOnTouchOutside(false)
        b.card.layoutParams.width = ctx.dialogWidth(420, 16)

        setupHeader()
        boxes = listOf(b.otp0, b.otp1, b.otp2, b.otp3, b.otp4, b.otp5)
        setupBoxes()

        b.btnVerify.tint(0xFF2563EB.toInt())
        b.btnVerify.setOnClickListener { verify() }
        b.btnResend.setOnClickListener { resend() }
        setOnDismissListener { timerJob?.cancel() }

        startCountdown()
        boxes[0].requestFocus()
    }

    // ---------- header ----------

    private fun setupHeader() {
        val (icon, color, bg) = if (type == "recovery")
            Triple(R.drawable.ic_key, 0xFFFBBF24.toInt(), 0x1FF59E0B)
        else
            Triple(R.drawable.ic_mail, 0xFF60A5FA.toInt(), 0x1F3B82F6)

        b.iconBox.tint(bg)
        b.icon.setImageResource(icon)
        b.icon.imageTintList = ColorStateList.valueOf(color)
        b.title.text = titleText

        // <strong>/<b> berwarna #94A3B8 seperti .lai-otp-sub strong
        val sp = SpannableStringBuilder(subtitleHtml.html())
        sp.getSpans(0, sp.length, StyleSpan::class.java)
            .filter { it.style == Typeface.BOLD }
            .forEach {
                sp.setSpan(
                    ForegroundColorSpan(0xFF94A3B8.toInt()),
                    sp.getSpanStart(it), sp.getSpanEnd(it), 0
                )
            }
        b.subtitle.text = sp
    }

    // ---------- 6 kotak OTP ----------

    private fun setBox(box: EditText, ch: String) {
        box.setText(ch)
        box.setSelection(box.text.length)
        box.isActivated = ch.isNotEmpty()
    }

    private fun setupBoxes() {
        boxes.forEachIndexed { i, box ->
            box.addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, a: Int) {}
                override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) {}
                override fun afterTextChanged(s: Editable?) {
                    if (updating) return
                    val d = s?.toString().orEmpty().filter { it.isDigit() }
                    updating = true
                    try {
                        when {
                            d.length <= 1 -> setBox(box, d)
                            d.length == 2 -> setBox(box, d.last().toString()) // ketik di kotak terisi
                            else -> d.take(boxes.size - i).forEachIndexed { k, c ->
                                setBox(boxes[i + k], c.toString()) // tempel kode utuh
                            }
                        }
                        if (d.isNotEmpty()) {
                            val next = if (d.length <= 2) i + 1 else minOf(i + d.length, boxes.lastIndex)
                            if (next <= boxes.lastIndex) boxes[next].requestFocus()
                        }
                    } finally {
                        updating = false
                    }
                }
            })

            box.setOnKeyListener { _, keyCode, event ->
                if (keyCode == KeyEvent.KEYCODE_DEL &&
                    event.action == KeyEvent.ACTION_DOWN &&
                    box.text.isNullOrEmpty() && i > 0
                ) {
                    boxes[i - 1].apply {
                        setText("")
                        isActivated = false
                        requestFocus()
                    }
                    true
                } else false
            }
        }

        boxes.last().setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                verify()
                true
            } else false
        }
    }

    private fun getOtp() = boxes.joinToString("") { it.text.toString() }

    private fun clearBoxes() {
        updating = true
        boxes.forEach { it.setText(""); it.isActivated = false }
        updating = false
        boxes[0].requestFocus()
    }

    // ---------- status ----------

    private fun setStatus(msg: String, color: Int) {
        b.tvStatus.text = msg
        b.tvStatus.setTextColor(color)
    }

    private fun setError(msg: String) {
        setStatus(msg, colError)
        val d = ctx.resources.displayMetrics.density
        ObjectAnimator.ofFloat(b.boxRow, "translationX", 0f, -6 * d, 6 * d, -4 * d, 4 * d, 0f)
            .setDuration(350).start()
        boxes.forEach { it.isSelected = true }
        scope.launch {
            delay(400)
            boxes.forEach { it.isSelected = false }
        }
    }

    private fun setVerifyEnabled(enabled: Boolean) {
        b.btnVerify.isEnabled = enabled
        b.btnVerify.alpha = if (enabled) 1f else 0.55f
    }

    private fun setResendEnabled(enabled: Boolean) {
        b.btnResend.isEnabled = enabled
        b.btnResend.setTextColor(if (enabled) 0xFF60A5FA.toInt() else 0xFF475569.toInt())
    }

    // ---------- countdown kirim ulang ----------

    private fun startCountdown() {
        timerJob?.cancel()
        setResendEnabled(false)
        timerJob = scope.launch {
            for (r in 60 downTo 1) {
                b.btnResend.text = "Kirim ulang (${r}s)"
                delay(1000)
            }
            setResendEnabled(true)
            b.btnResend.text = "Kirim ulang OTP"
        }
    }

    private fun resend() {
        setResendEnabled(false)
        setStatus("Mengirim kode baru...", colInfo)
        scope.launch {
            val r = if (type == "recovery") AuthRepository.recover(email)
            else AuthRepository.resendSignup(email)
            if (r.ok) {
                setStatus("Kode baru terkirim! Cek email ✓", colSuccess)
                clearBoxes()
                startCountdown()
            } else {
                setError("Gagal kirim ulang. Coba lagi.")
                setResendEnabled(true)
            }
        }
    }

    // ---------- verifikasi ----------

    private fun verify() {
        val token = getOtp()
        if (token.length < 6) {
            setError("Masukkan 6 digit kode OTP")
            boxes.firstOrNull { it.text.isNullOrEmpty() }?.requestFocus()
            return
        }

        setVerifyEnabled(false)
        b.btnVerify.text = "Memverifikasi..."
        setStatus("Memeriksa kode...", colInfo)

        scope.launch {
            val r = AuthRepository.verifyOtp(email, token, type)
            if (r.ok) {
                timerJob?.cancel()
                setStatus("Verifikasi berhasil! ✓", colSuccess)
                b.btnVerify.text = "Berhasil!"
                b.btnVerify.tint(0xFF10B981.toInt())
                delay(900)
                dismiss()
                onSuccess(r.session)
            } else {
                setError(mapVerifyError(r.message))
                setVerifyEnabled(true)
                b.btnVerify.text = "Verifikasi Kode"
                boxes[0].requestFocus()
            }
        }
    }

    // Pesan error sama dengan shared-otp.js
    private fun mapVerifyError(raw: String): String {
        val m = raw.lowercase()
        return when {
            raw.isBlank() -> "Terjadi kesalahan. Coba lagi."
            m.contains("expired") -> "Kode sudah kadaluarsa. Klik kirim ulang."
            m.contains("invalid") || m.contains("incorrect") -> "Kode OTP salah. Periksa kembali."
            m.contains("rate") || m.contains("limit") -> "Terlalu banyak percobaan. Tunggu sebentar."
            else -> raw
        }
    }
}