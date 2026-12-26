package app.project.aplkelompok

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.text.TextUtils
import android.view.Gravity
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** Util bersama untuk Dashboard Mitra (sisi advokat). */

internal fun clientAvatar(name: String) =
    "https://ui-avatars.com/api/?name=${URLEncoder.encode(name.ifBlank { "K" }, "UTF-8")}" +
            "&background=EFF6FF&color=2563EB&bold=true"

internal fun mFmtTime(iso: String): String {
    val t = isoToMillis(iso) ?: return ""
    val diff = System.currentTimeMillis() - t
    return when {
        diff < 60_000 -> "Baru"
        diff < 3_600_000 -> "${diff / 60_000}m"
        diff < 86_400_000 -> SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(t))
        diff < 604_800_000 -> {
            val d = Calendar.getInstance().apply { timeInMillis = t }.get(Calendar.DAY_OF_WEEK)
            listOf("Min", "Sen", "Sel", "Rab", "Kam", "Jum", "Sab")[d - 1]
        }
        else -> SimpleDateFormat("d MMM", Locale("id", "ID")).format(Date(t))
    }
}

internal fun mFmtDate(iso: String): String {
    val t = isoToMillis(iso) ?: return ""
    return SimpleDateFormat("d MMM yyyy, HH:mm", Locale("id", "ID")).format(Date(t))
}

internal class KStatus(val label: String, val color: Int)

internal fun kStatus(s: String) = when (s) {
    "sedang_ditangani" -> KStatus("Sedang Ditangani", 0xFFFBBF24.toInt())
    "selesai" -> KStatus("Selesai", 0xFF34D399.toInt())
    "ditutup" -> KStatus("Ditutup", 0xFFF87171.toInt())
    else -> KStatus("Menunggu", 0xFF94A3B8.toInt())
}

/** Tombol kecil berwarna (ikon + teks) untuk aksi kasus. */
internal fun Context.kbtn(text: String, icon: Int, color: Int, onClick: () -> Unit): LinearLayout {
    val ll = LinearLayout(this)
    ll.orientation = LinearLayout.HORIZONTAL
    ll.gravity = Gravity.CENTER
    ll.setBackgroundResource(R.drawable.bg_round_white10)
    ll.tint((0x1F shl 24) or (color and 0xFFFFFF))
    ll.minimumHeight = dp(38)
    ll.isClickable = true
    ll.isFocusable = true
    ll.setPadding(dp(8), 0, dp(8), 0)
    ll.setOnClickListener { onClick() }

    val iv = ImageView(this)
    iv.setImageResource(icon)
    iv.imageTintList = ColorStateList.valueOf(color)
    ll.addView(iv, LinearLayout.LayoutParams(dp(11), dp(11)))

    val tv = TextView(this)
    tv.text = text
    tv.setTextColor(color)
    tv.textSize = 10.5f
    tv.setTypeface(tv.typeface, Typeface.BOLD)
    tv.maxLines = 1
    tv.ellipsize = TextUtils.TruncateAt.END
    ll.addView(
        tv,
        LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { marginStart = dp(6) }
    )
    return ll
}
