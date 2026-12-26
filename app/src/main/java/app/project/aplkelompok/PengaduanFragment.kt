package app.project.aplkelompok

import android.os.Bundle
import android.view.View
import androidx.core.os.bundleOf
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import app.project.aplkelompok.databinding.FragmentPengaduanBinding
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Halaman Pengaduan Advokat: laporan pelanggaran yang tersimpan di tabel pengaduan. */
class PengaduanFragment : Fragment(R.layout.fragment_pengaduan) {

    companion object {
        private const val ARG_TARGET = "target"
        fun newInstance(targetId: String?) = PengaduanFragment().apply {
            arguments = bundleOf(ARG_TARGET to targetId)
        }
    }

    private var _b: FragmentPengaduanBinding? = null
    private val b get() = _b!!
    private val mainOrNull get() = activity as? MainActivity
    private var targetId = ""
    private var kategori = ""
    private val kategoriList = listOf(
        "Pelanggaran Etik", "Kinerja Buruk", "Biaya Tidak Jelas", "Pelanggaran Hukum", "Lainnya"
    )

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        _b = FragmentPengaduanBinding.bind(view)
        targetId = arguments?.getString(ARG_TARGET).orEmpty()
        b.btnMenu.setOnClickListener { mainOrNull?.openDrawer() }
        b.tvKategori.setOnClickListener { chooseKategori() }
        b.etTanggal.setText(SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date()))
        b.tvBtnKirim.setOnClickListener { submit() }
        loadTarget()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _b = null
    }

    private fun loadTarget() {
        if (targetId.isBlank()) return
        viewLifecycleOwner.lifecycleScope.launch {
            val adv = SupabaseRest.getArray(
                "mitra_ahli?select=nama_lengkap,spesialisasi&or=(id.eq.$targetId,user_id.eq.$targetId)&limit=1"
            )?.optJSONObject(0)
            if (_b == null) return@launch
            if (adv != null) {
                val spec = adv.str("spesialisasi")
                b.tvTarget.text = "Advokat: ${adv.str("nama_lengkap").ifBlank { "Advokat" }}" +
                        if (spec.isNotBlank()) " • $spec" else ""
                b.tvTarget.visibility = View.VISIBLE
            }
        }
    }

    private fun chooseKategori() {
        val items = kategoriList.toTypedArray()
        MaterialAlertDialogBuilder(requireContext())
            .setTitle("Kategori Pengaduan")
            .setItems(items) { _, i ->
                kategori = items[i]
                _b?.tvKategori?.text = kategori
                _b?.tvKategori?.setTextColor(requireContext().getColor(R.color.t_text1))
            }.show()
    }

    private fun submit() {
        val judul = b.etJudul.text.toString().trim()
        val isi = b.etIsi.text.toString().trim()
        val tgl = b.etTanggal.text.toString().trim()
        if (kategori.isBlank()) {
            mainOrNull?.toast("warning", "Pilih kategori pengaduan")
            return
        }
        if (judul.isEmpty()) {
            mainOrNull?.toast("warning", "Judul wajib diisi")
            return
        }
        if (isi.length < 30) {
            mainOrNull?.toast("warning", "Uraian terlalu pendek", "Ceritakan minimal 30 karakter.")
            return
        }
        val uid = SessionManager(requireContext()).userId().orEmpty()
        if (uid.isEmpty()) return

        val ticket = "LAW-" + System.currentTimeMillis().toString(36).uppercase().takeLast(4) +
                "-" + (System.currentTimeMillis() % 9000 + 1000)
        val advId: Any = targetId.takeIf { it.isNotBlank() } ?: JSONObject.NULL
        val tglVal: Any = tgl.takeIf { it.isNotBlank() } ?: JSONObject.NULL
        val body = JSONObject()
            .put("reporter_id", uid)
            .put("advokat_id", advId)
            .put("kategori", kategori)
            .put("judul", judul)
            .put("isi", isi)
            .put("keparahan", 3)
            .put("tanggal_kejadian", tglVal)
            .put("is_anonim", false)
            .put("ticket_number", ticket)
            .put("status", "pending")

        b.tvBtnKirim.isEnabled = false
        b.tvBtnKirim.alpha = 0.6f
        b.tvBtnKirim.text = "Mengirim..."
        viewLifecycleOwner.lifecycleScope.launch {
            val r = SupabaseRest.insert("pengaduan", body)
            if (_b == null) return@launch
            r.onSuccess {
                requireContext().laiAlert(
                    type = LaiType.SUCCESS,
                    title = "Laporan Terkirim!",
                    message = "Nomor tiket: <strong>${esc(ticket)}</strong><br>Tim kami akan meninjau laporan dalam 3–5 hari kerja.",
                    okText = "Selesai"
                ) { mainOrNull?.showPage("mitra") }
            }.onFailure { e ->
                b.tvBtnKirim.isEnabled = true
                b.tvBtnKirim.alpha = 1f
                b.tvBtnKirim.text = "Kirim Laporan"
                mainOrNull?.toast("error", "Gagal Mengirim", e.message ?: "")
            }
        }
    }
}
