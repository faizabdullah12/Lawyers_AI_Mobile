package app.project.aplkelompok

import android.net.Uri
import android.os.Bundle
import android.view.View
import androidx.activity.result.contract.ActivityResultContracts
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import app.project.aplkelompok.databinding.FragmentDaftarMitraBinding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

/** Halaman Daftar Mitra: formulir pendaftaran Partner Ahli Hukum. */
class DaftarMitraFragment : Fragment(R.layout.fragment_daftar_mitra) {

    private var _b: FragmentDaftarMitraBinding? = null
    private val b get() = _b!!
    private val mainOrNull get() = activity as? MainActivity
    private var uid = ""
    private var fotoUri: Uri? = null
    private var ktpUri: Uri? = null

    private val pickFoto = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri == null) return@registerForActivityResult
        fotoUri = uri
        _b?.tvFoto?.text = "Foto profil dipilih ✓"
    }

    private val pickKtp = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri == null) return@registerForActivityResult
        ktpUri = uri
        _b?.tvKtp?.text = "Foto KTP dipilih ✓"
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        _b = FragmentDaftarMitraBinding.bind(view)
        uid = SessionManager(requireContext()).userId().orEmpty()
        b.btnMenu.setOnClickListener { mainOrNull?.openDrawer() }
        b.tvFoto.setOnClickListener { pickFoto.launch("image/*") }
        b.tvKtp.setOnClickListener { pickKtp.launch("image/*") }
        b.tvBtnKirim.setOnClickListener { submit() }
        b.btnOpenDashboard.setOnClickListener { mainOrNull?.showPage("dashboard-mitra") }
        loadStatus()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _b = null
    }

    private fun loadStatus() {
        if (uid.isBlank()) return
        viewLifecycleOwner.lifecycleScope.launch {
            val arr = SupabaseRest.getArray(
                "mitra_ahli?select=id,status_verifikasi,created_at,nama_lengkap,spesialisasi&user_id=eq.$uid&limit=1"
            )
            if (_b == null) return@launch
            if (arr == null) {
                mainOrNull?.toast("error", "Gagal memuat status", "Periksa koneksi lalu coba lagi.")
                showForm()
                return@launch
            }
            val row = arr.optJSONObject(0)
            if (row == null) showForm() else showStatus(row)
        }
    }

    private fun showForm() {
        b.formSection.visibility = View.VISIBLE
        b.statusSection.visibility = View.GONE
    }

    private fun showStatus(row: JSONObject) {
        b.formSection.visibility = View.GONE
        b.statusSection.visibility = View.VISIBLE
        val st = row.str("status_verifikasi")
        val id = row.str("id").take(8).uppercase()
        val tgl = mFmtDate(row.str("created_at")).ifBlank { row.str("created_at").take(10) }
        b.tvStatusMeta.text = "ID Pendaftaran: #$id" + if (tgl.isNotBlank()) " • $tgl" else ""
        when (st) {
            "verified" -> {
                b.tvStatusTitle.text = "Akun Terverifikasi ✓"
                b.tvStatusTitle.setTextColor(0xFF34D399.toInt())
                b.tvStatusDesc.text = "Selamat! Akun kamu sudah aktif sebagai Partner Ahli."
                b.btnOpenDashboard.visibility = View.VISIBLE
            }
            "pending" -> {
                b.tvStatusTitle.text = "Dalam Verifikasi"
                b.tvStatusTitle.setTextColor(0xFFFBBF24.toInt())
                b.tvStatusDesc.text = "Data kamu sedang diperiksa tim kami. Biasanya 1–3 hari kerja."
                b.btnOpenDashboard.visibility = View.GONE
            }
            else -> {
                b.tvStatusTitle.text = "Pendaftaran Ditolak"
                b.tvStatusTitle.setTextColor(0xFFF87171.toInt())
                b.tvStatusDesc.text = "Mohon maaf, berkas kamu belum sesuai kriteria. Hubungi support."
                b.btnOpenDashboard.visibility = View.GONE
            }
        }
    }

    private suspend fun upload(uri: Uri, bucket: String, prefix: String): Result<String> {
        val ctx = requireContext().applicationContext
        val mime = ctx.contentResolver.getType(uri) ?: "image/jpeg"
        if (!mime.startsWith("image/")) return Result.failure(Exception("File harus berupa gambar"))
        val bytes = withContext(Dispatchers.IO) {
            runCatching { ctx.contentResolver.openInputStream(uri)?.use { it.readBytes() } }.getOrNull()
        } ?: return Result.failure(Exception("Gagal membaca gambar"))
        if (bytes.size > 5 * 1024 * 1024) return Result.failure(Exception("Ukuran file maksimal 5 MB"))
        val ext = mime.substringAfter('/').substringBefore('+').ifBlank { "jpg" }
        return SupabaseRest.uploadStorage(bucket, "$prefix/$uid-${System.currentTimeMillis()}.$ext", bytes, mime)
    }

    private fun setBusy(busy: Boolean, hint: String = "") {
        _b?.let {
            it.tvBtnKirim.isEnabled = !busy
            it.tvBtnKirim.alpha = if (busy) 0.6f else 1f
            it.tvBtnKirim.text = if (busy) "Mengirim..." else "Kirim Pendaftaran"
            it.tvFormHint.text = hint
        }
    }

    private fun submit() {
        val nama = b.etNama.text.toString().trim()
        val nia = b.etNia.text.toString().trim()
        val spec = b.etSpec.text.toString().trim()
        val exp = b.etExp.text.toString().trim().toIntOrNull() ?: 0
        val lulusan = b.etLulusan.text.toString().trim()
        val jurusan = b.etJurusan.text.toString().trim()
        val provinsi = b.etProvinsi.text.toString().trim()
        val kabupaten = b.etKab.text.toString().trim()
        val bio = b.etBio.text.toString().trim()

        if (nama.isEmpty() || spec.isEmpty() || lulusan.isEmpty() ||
            provinsi.isEmpty() || kabupaten.isEmpty() || bio.isEmpty()
        ) {
            mainOrNull?.toast("warning", "Data belum lengkap", "Lengkapi nama, spesialisasi, lulusan, provinsi, kabupaten, dan bio.")
            return
        }
        if (fotoUri == null || ktpUri == null) {
            mainOrNull?.toast("warning", "Foto belum lengkap", "Pilih foto profil dan foto KTP terlebih dahulu.")
            return
        }
        if (uid.isBlank()) return

        setBusy(true, "Mengunggah foto profil...")
        viewLifecycleOwner.lifecycleScope.launch {
            val foto = upload(fotoUri!!, "avatars", "mitra-profil")
            if (foto.isFailure) {
                setBusy(false)
                mainOrNull?.toast("error", "Gagal unggah foto profil", foto.exceptionOrNull()?.message ?: "")
                return@launch
            }
            setBusy(true, "Mengunggah foto KTP...")
            val ktp = upload(ktpUri!!, "dokumen-mitra", "mitra-ktp")
            if (ktp.isFailure) {
                setBusy(false)
                mainOrNull?.toast("error", "Gagal unggah foto KTP", ktp.exceptionOrNull()?.message ?: "")
                return@launch
            }
            setBusy(true, "Menyimpan pendaftaran...")
            val body = JSONObject()
                .put("user_id", uid)
                .put("nama_lengkap", nama)
                .put("nomor_nia", nia)
                .put("pengalaman", exp)
                .put("spesialisasi", spec)
                .put("lulusan", lulusan)
                .put("jurusan", jurusan)
                .put("provinsi", provinsi)
                .put("kabupaten", kabupaten)
                .put("bio_singkat", bio)
                .put("foto_profil_url", foto.getOrThrow())
                .put("foto_ktp_url", ktp.getOrThrow())
                .put("status_verifikasi", "pending")
            val r = SupabaseRest.insert("mitra_ahli", body)
            if (_b == null) return@launch
            r.onSuccess {
                setBusy(false)
                requireContext().laiAlert(
                    type = LaiType.SUCCESS,
                    title = "Pendaftaran Terkirim!",
                    message = "Data kamu sudah masuk sistem. Tunggu verifikasi tim kami.",
                    okText = "Oke"
                ) { loadStatus() }
            }.onFailure { e ->
                setBusy(false)
                mainOrNull?.toast("error", "Gagal Mendaftar", e.message ?: "")
            }
        }
    }
}
