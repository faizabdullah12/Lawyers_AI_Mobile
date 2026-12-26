package app.project.aplkelompok

import android.content.Context
import android.os.Bundle
import android.text.InputType
import android.view.LayoutInflater
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.ImageView
import androidx.appcompat.app.AppCompatDialog
import app.project.aplkelompok.databinding.DialogNewPasswordBinding
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** Setara showNewPasswordModal() + submitNewPassword() di login.html. */
class NewPasswordDialog(
    private val ctx: Context,
    private val scope: CoroutineScope,
    private val accessToken: String
) : AppCompatDialog(ctx, R.style.Theme_LawyersAI_Dialog) {

    private lateinit var b: DialogNewPasswordBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        b = DialogNewPasswordBinding.inflate(LayoutInflater.from(ctx))
        setContentView(b.root)
        window?.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        window?.setDimAmount(0.65f)
        window?.setSoftInputMode(
            WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE or
                    WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE
        )
        setCanceledOnTouchOutside(false)
        b.card.layoutParams.width = ctx.dialogWidth(400, 20)

        b.btnSave.tint(0xFF10B981.toInt())
        b.btnToggle1.setOnClickListener { toggle(b.etPass1, b.btnToggle1) }
        b.btnToggle2.setOnClickListener { toggle(b.etPass2, b.btnToggle2) }
        b.btnSave.setOnClickListener { save() }
        b.etPass2.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                save()
                true
            } else false
        }
        b.etPass1.requestFocus()
    }

    private fun toggle(edit: EditText, icon: ImageView) {
        val hidden = (edit.inputType and InputType.TYPE_TEXT_VARIATION_PASSWORD) != 0
        val sel = edit.selectionEnd
        edit.inputType = InputType.TYPE_CLASS_TEXT or
                if (hidden) InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
                else InputType.TYPE_TEXT_VARIATION_PASSWORD
        edit.setSelection(sel.coerceAtLeast(0))
        icon.setImageResource(if (hidden) R.drawable.ic_eye_off else R.drawable.ic_eye)
    }

    private fun save() {
        val p1 = b.etPass1.text.toString()
        val p2 = b.etPass2.text.toString()

        if (p1.length < 6) {
            b.tvStatus.text = "Minimal 6 karakter."
            return
        }
        if (p1 != p2) {
            b.tvStatus.text = "Kata sandi tidak cocok."
            return
        }
        b.tvStatus.text = ""
        b.btnSave.isEnabled = false
        b.btnSave.alpha = 0.55f

        scope.launch {
            val r = AuthRepository.updatePassword(accessToken, p1)
            if (!r.ok) {
                b.tvStatus.text = r.message
                b.btnSave.isEnabled = true
                b.btnSave.alpha = 1f
                return@launch
            }
            dismiss()
            ctx.laiAlert(
                LaiType.SUCCESS,
                "Kata Sandi Diperbarui! 🔐",
                "Kata sandi baru berhasil disimpan. Silakan login dengan sandi baru kamu."
            )
        }
    }
}