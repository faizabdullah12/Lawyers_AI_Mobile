package app.project.aplkelompok

import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.LayoutInflater
import android.view.ViewGroup
import android.view.View
import androidx.appcompat.app.AppCompatDialog
import app.project.aplkelompok.databinding.DialogRatingBinding
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.json.JSONObject

/** Modal beri rating (setara #rating-modal di tmpat.html). */
class RatingDialog(
    private val ctx: Context,
    private val scope: CoroutineScope,
    private val advName: String,
    private val uid: String,
    private val advokatId: String,
    private val lawyerId: Any?,
    private val onToast: (type: String, title: String) -> Unit
) : AppCompatDialog(ctx, R.style.Theme_LawyersAI_Dialog) {

    private var selected = 0
    private val labels = listOf("", "Kurang Memuaskan", "Cukup", "Baik", "Sangat Baik", "Luar Biasa! ⭐")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val b = DialogRatingBinding.inflate(LayoutInflater.from(ctx))
        setContentView(b.root)

        window?.let { w ->
            w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            w.setGravity(Gravity.BOTTOM)
            w.setDimAmount(0.65f)
        }
        setCanceledOnTouchOutside(true)

        b.tvAdvName.text = advName.ifBlank { "Advokat" }
        val stars = listOf(b.star1, b.star2, b.star3, b.star4, b.star5)

        fun setRating(v: Int) {
            selected = v
            stars.forEachIndexed { i, s ->
                s.setTextColor(if (i < v) 0xFFF59E0B.toInt() else ctx.getColor(R.color.t_text4))
            }
            b.tvRatingLabel.text = labels[v]
            b.btnSubmit.alpha = 1f
        }
        stars.forEachIndexed { i, s -> s.setOnClickListener { setRating(i + 1) } }

        b.btnClose.setOnClickListener { dismiss() }
        b.btnCancel.setOnClickListener { dismiss() }

        // rating lama (kalau pernah memberi)
        scope.launch {
            val old = SupabaseRest.getArray(
                "ratings?select=score,comment&reviewer_id=eq.$uid&advokat_id=eq.${Uri.encode(advokatId)}"
            )?.optJSONObject(0) ?: return@launch
            setRating(old.optInt("score", 0).coerceIn(1, 5))
            b.etComment.setText(old.str("comment"))
            b.tvAlreadyRated.visibility = View.VISIBLE
        }

        b.btnSubmit.setOnClickListener {
            if (selected == 0) return@setOnClickListener
            b.btnSubmit.isClickable = false
            b.btnSubmit.text = "Menyimpan..."
            val comment = b.etComment.text.toString().trim()

            scope.launch {
                val body = JSONObject()
                    .put("reviewer_id", uid)
                    .put("advokat_id", advokatId)
                    .put("lawyer_id", lawyerId ?: JSONObject.NULL)
                    .put("score", selected)
                    .put("comment", if (comment.isBlank()) JSONObject.NULL else comment)
                    .put("updated_at", nowIso())
                val r = SupabaseRest.insert("ratings", body, upsertOn = "reviewer_id,advokat_id")
                r.onSuccess {
                    dismiss()
                    onToast("success", "⭐ Rating berhasil dikirim!")
                }.onFailure { e ->
                    val m = e.message.orEmpty()
                    if (m.contains("does not exist") || m.contains("relation")) {
                        onToast("warning", "⚠️ Tabel ratings belum dibuat di Supabase")
                    } else {
                        onToast("error", "Gagal kirim rating: $m")
                    }
                    b.btnSubmit.isClickable = true
                    b.btnSubmit.text = "Kirim Rating"
                }
            }
        }
    }
}