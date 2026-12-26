package app.project.aplkelompok

import android.content.res.ColorStateList
import android.graphics.Color
import android.os.Bundle
import android.view.View
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import app.project.aplkelompok.databinding.FragmentArsipBinding
import app.project.aplkelompok.databinding.ItemArsipBinding
import kotlinx.coroutines.launch

/** Halaman Arsip Kasus: riwayat konsultasi AI user. */
class ArsipFragment : Fragment(R.layout.fragment_arsip) {

    private var _b: FragmentArsipBinding? = null
    private val b get() = _b!!
    private val mainOrNull get() = activity as? MainActivity

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        _b = FragmentArsipBinding.bind(view)
        b.btnMenu.setOnClickListener { mainOrNull?.openDrawer() }
        b.btnStartChat.setOnClickListener { mainOrNull?.showPage("konsultasi") }
        load()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _b = null
    }

    private fun load() {
        val uid = SessionManager(requireContext()).userId().orEmpty()
        b.listBox.removeAllViews()
        viewLifecycleOwner.lifecycleScope.launch {
            val arr = SupabaseRest.getArray(
                "riwayat_konsultasi?select=*&user_id=eq.$uid&order=created_at.desc&limit=50"
            )
            if (_b == null) return@launch
            if (arr == null) {
                b.tvEmpty.visibility = View.VISIBLE
                b.tvEmpty.text = "Gagal memuat arsip kasus. Periksa koneksi lalu coba lagi."
                b.btnStartChat.visibility = View.GONE
                return@launch
            }
            if (arr.length() == 0) {
                b.tvEmpty.visibility = View.VISIBLE
                b.tvEmpty.text = "Belum ada riwayat konsultasi. Mulai chat dengan Chat AI untuk melihat arsip kasus di sini."
                b.btnStartChat.visibility = View.VISIBLE
                return@launch
            }
            b.tvEmpty.visibility = View.GONE
            b.btnStartChat.visibility = View.GONE
            for (i in 0 until arr.length()) {
                val r = arr.getJSONObject(i)
                val ib = ItemArsipBinding.inflate(layoutInflater, b.listBox, false)
                val query = r.str("query").ifBlank { r.str("topik_kasus") }.ifBlank { "Konsultasi AI" }
                val resp = r.str("response").ifBlank { r.str("hasil_analisis") }.ifBlank { r.str("kronologi") }
                ib.tvCategory.text = r.str("category").ifBlank { "Umum" }
                ib.tvStatus.text = when (r.str("handling_status")) {
                    "sedang_ditangani" -> "Sedang Ditangani"
                    "selesai" -> "Selesai"
                    "ditutup" -> "Ditutup"
                    else -> {
                        ib.tvStatus.setTextColor(Color.parseColor("#C2410C"))
                        ib.tvStatus.backgroundTintList = ColorStateList.valueOf(Color.parseColor("#FFEDD5"))
                        "Menunggu"
                    }
                }
                val date = r.str("created_at")
                ib.tvDate.text = mFmtDate(date).ifBlank { date.take(10) }
                ib.tvQuery.text = query
                ib.tvResponse.text = resp.ifBlank { "Belum ada analisis." }
                ib.root.setOnClickListener {
                    requireContext().laiAlert(
                        type = LaiType.INFO,
                        title = query,
                        message = esc(resp.ifBlank { "Belum ada analisis." }).replace("\n", "<br>")
                    )
                }
                b.listBox.addView(ib.root)
            }
        }
    }
}