package app.project.aplkelompok

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.view.LayoutInflater
import android.view.ViewGroup
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatDialog
import androidx.core.content.ContextCompat
import app.project.aplkelompok.databinding.DialogContactBinding
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.net.URLEncoder
import java.util.Locale

/** Kartu info & kontak advokat (setara #contact-modal di tmpat.html). */
class ContactDialog(
    private val ctx: Context,
    private val adv: JSONObject?,
    private val advName: String,
    private val avatarUrl: String,
    private val receiverId: String,
    private val scope: CoroutineScope,
    private val onProfile: () -> Unit,
    private val onReport: () -> Unit
) : AppCompatDialog(ctx, R.style.Theme_LawyersAI_Dialog) {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val b = DialogContactBinding.inflate(LayoutInflater.from(ctx))
        setContentView(b.root)

        window?.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        window?.setDimAmount(0.65f)
        setCanceledOnTouchOutside(true)
        b.card.layoutParams.width = ctx.dialogWidth(420, 16)
        b.card.post {
            val max = (ctx.resources.displayMetrics.heightPixels * 0.9f).toInt()
            if (b.card.height > max) b.card.layoutParams = b.card.layoutParams.apply { height = max }
        }

        b.btnClose.setOnClickListener { dismiss() }

        val name = adv?.str("nama_lengkap").orEmpty().ifBlank { advName.ifBlank { "Advokat" } }
        val fallback = "https://ui-avatars.com/api/?name=${URLEncoder.encode(name, "UTF-8")}" +
                "&background=1E3A5F&color=60A5FA&bold=true"
        ImageLoader.load(scope, avatarUrl.ifBlank { fallback }, b.mImg, fallback = fallback)
        b.mImg.roundCorners(20)
        b.mName.text = name
        b.mSpec.text = adv?.str("spesialisasi").orEmpty()

        // badge: NIA, pengalaman, kota
        val nia = adv?.str("nomor_nia").orEmpty()
        val exp = adv?.str("pengalaman").orEmpty()
        val kota = listOf(adv?.str("kabupaten").orEmpty(), adv?.str("provinsi").orEmpty())
            .filter { it.isNotBlank() }.joinToString(", ")
        addBadge(b.mBadgeRow, if (nia.isNotBlank()) "✓ NIA $nia" else "✓ NIA Terverifikasi",
            R.drawable.bg_badge_green, 0xFF34D399.toInt())
        addBadge(b.mBadgeRow, if (exp.isNotBlank()) "$exp Tahun Pengalaman" else "Berpengalaman",
            R.drawable.bg_badge_blue_soft, 0xFF60A5FA.toInt())
        if (kota.isNotBlank()) {
            addBadge(b.mBadgeRow, "📍 $kota", R.drawable.bg_chip, ctx.getColor(R.color.t_text2))
        }

        // pendidikan
        val pend = listOf(adv?.str("jurusan").orEmpty(), adv?.str("lulusan").orEmpty())
            .filter { it.isNotBlank() }.joinToString(" — ")
        if (pend.isNotBlank()) {
            b.mPendRow.visibility = View.VISIBLE
            b.mPend.text = pend
        }

        // WhatsApp
        val waRaw = adv?.str("wa_number").orEmpty()
        var wa = waRaw.replace(Regex("\\D"), "")
        if (wa.startsWith("0")) wa = "62" + wa.drop(1)
        if (wa.isNotBlank()) {
            b.btnWa.setOnClickListener { open(Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/$wa"))) }
            b.tvCopyWa.text = "Salin: $waRaw"
            b.btnCopyWa.setOnClickListener {
                ctx.getSystemService(ClipboardManager::class.java)
                    ?.setPrimaryClip(ClipData.newPlainText("WhatsApp", waRaw))
                b.tvCopyWa.text = "✓ Tersalin!"
                b.tvCopyWa.postDelayed({ b.tvCopyWa.text = "Salin: $waRaw" }, 2000)
            }
        } else {
            b.btnWa.alpha = 0.4f
            b.btnWa.isClickable = false
            b.btnCopyWa.visibility = View.GONE
        }

        // Email
        val email = adv?.str("email_kontak").orEmpty()
        if (email.isNotBlank()) {
            b.btnEmail.setOnClickListener { open(Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:$email"))) }
        } else {
            b.btnEmail.alpha = 0.4f
            b.btnEmail.isClickable = false
        }

        b.btnProfile.setOnClickListener { dismiss(); onProfile() }
        b.btnReport.setOnClickListener { dismiss(); onReport() }

        // rating asli dari tabel ratings
        scope.launch {
            val arr = SupabaseRest.getArray(
                "ratings?select=score&advokat_id=eq.${Uri.encode(receiverId)}"
            ) ?: return@launch
            if (arr.length() == 0) return@launch
            var sum = 0.0
            for (i in 0 until arr.length()) sum += arr.getJSONObject(i).optDouble("score", 0.0)
            b.mRating.text = String.format(Locale.US, "%.1f", sum / arr.length())
            b.mRatingPill.visibility = View.VISIBLE
        }
    }

    private fun open(intent: Intent) {
        try {
            ctx.startActivity(intent)
        } catch (_: ActivityNotFoundException) {
        }
    }

    private fun addBadge(row: LinearLayout, text: String, bg: Int, color: Int) {
        val tv = TextView(ctx).apply {
            this.text = text
            setBackgroundResource(bg)
            setTextColor(color)
            textSize = 10f
            setTypeface(typeface, Typeface.BOLD)
            setPadding(ctx.dp(12), ctx.dp(6), ctx.dp(12), ctx.dp(6))
            maxLines = 1
        }
        val lp = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { marginEnd = ctx.dp(7) }
        row.addView(tv, lp)
    }
}