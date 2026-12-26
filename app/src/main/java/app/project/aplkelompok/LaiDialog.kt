package app.project.aplkelompok

import android.content.Context
import android.content.res.ColorStateList
import android.text.TextUtils
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.appcompat.app.AppCompatDialog
import androidx.core.text.HtmlCompat
import androidx.core.view.ViewCompat
import app.project.aplkelompok.databinding.DialogLaiBinding

/** Setara ICONS di shared-modal.js */
enum class LaiType(val bg: Int, val fg: Int, val icon: Int, val btn: Int) {
    DANGER(0x1FEF4444, 0xFFF87171.toInt(), R.drawable.ic_alert_danger, 0xFFEF4444.toInt()),
    WARNING(0x1FF59E0B, 0xFFFBBF24.toInt(), R.drawable.ic_alert_warning, 0xFFF59E0B.toInt()),
    INFO(0x1F3B82F6, 0xFF60A5FA.toInt(), R.drawable.ic_alert_info, 0xFF2563EB.toInt()),
    SUCCESS(0x1F10B981, 0xFF34D399.toInt(), R.drawable.ic_alert_success, 0xFF10B981.toInt()),
    LOGOUT(0x1FEF4444, 0xFFF87171.toInt(), R.drawable.ic_logout, 0xFFEF4444.toInt())
}

// ---------- util kecil (dipakai juga oleh dialog lain) ----------

internal fun View.tint(color: Int) =
    ViewCompat.setBackgroundTintList(this, ColorStateList.valueOf(color))

internal fun Context.dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

internal fun Context.dialogWidth(maxDp: Int, sideMarginDp: Int): Int =
    minOf(resources.displayMetrics.widthPixels - dp(sideMarginDp * 2), dp(maxDp))

internal fun String.html(): CharSequence =
    HtmlCompat.fromHtml(this, HtmlCompat.FROM_HTML_MODE_LEGACY)

internal fun esc(s: String): String = TextUtils.htmlEncode(s)

// ---------- dialog ----------

private fun Context.buildLai(
    type: LaiType,
    title: String,
    message: String
): Pair<AppCompatDialog, DialogLaiBinding> {
    val dialog = AppCompatDialog(this, R.style.Theme_LawyersAI_Dialog)
    val b = DialogLaiBinding.inflate(LayoutInflater.from(this))
    dialog.setContentView(b.root)
    dialog.window?.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
    dialog.window?.setDimAmount(0.65f)
    b.card.layoutParams.width = dialogWidth(380, 20)

    b.iconBox.tint(type.bg)
    b.icon.setImageResource(type.icon)
    b.icon.imageTintList = ColorStateList.valueOf(type.fg)
    b.title.text = title
    b.message.text = message.html()
    return dialog to b
}

/** Setara laiAlert(): tombol OK selalu biru. onOk jalan saat dialog tertutup (OK / tap di luar). */
fun Context.laiAlert(
    type: LaiType = LaiType.INFO,
    title: String,
    message: String,
    okText: String = "Oke, Mengerti",
    onOk: (() -> Unit)? = null
) {
    val (dialog, b) = buildLai(type, title, message)
    b.btnOk.text = okText
    b.btnOk.tint(LaiType.INFO.btn)
    b.btnOk.setOnClickListener { dialog.dismiss() }
    dialog.setOnDismissListener { onOk?.invoke() }
    dialog.show()
}

/** Setara laiConfirm(): onConfirm hanya jalan kalau user menekan tombol konfirmasi. */
fun Context.laiConfirm(
    type: LaiType = LaiType.DANGER,
    title: String = "Konfirmasi",
    message: String,
    confirmText: String = "Ya, Lanjutkan",
    cancelText: String = "Batal",
    onConfirm: () -> Unit
) {
    val (dialog, b) = buildLai(type, title, message)
    var confirmed = false

    b.btnCancel.visibility = View.VISIBLE
    b.btnCancel.text = cancelText
    b.btnCancel.setOnClickListener { dialog.dismiss() }

    b.btnOk.text = confirmText
    b.btnOk.tint(type.btn)
    b.btnOk.setOnClickListener {
        confirmed = true
        dialog.dismiss()
    }
    dialog.setOnDismissListener { if (confirmed) onConfirm() }
    dialog.show()
}