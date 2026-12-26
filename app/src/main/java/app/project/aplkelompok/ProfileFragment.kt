package app.project.aplkelompok

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.View
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import app.project.aplkelompok.databinding.FragmentProfileBinding
import kotlinx.coroutines.launch
import org.json.JSONObject

/** Halaman profil user: edit nama/WA, logout, dan hapus akun permanen. */
class ProfileFragment : Fragment(R.layout.fragment_profile) {

    private var _b: FragmentProfileBinding? = null
    private val b get() = _b!!
    private val mainOrNull get() = activity as? MainActivity
    private var uid = ""

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        _b = FragmentProfileBinding.bind(view)
        uid = SessionManager(requireContext()).userId().orEmpty()

        b.btnMenu.setOnClickListener { mainOrNull?.openDrawer() }
        b.btnSave.setOnClickListener { save() }
        b.btnLogout.setOnClickListener { mainOrNull?.confirmLogout() }
        b.btnDelete.setOnClickListener { confirmDelete() }
        b.btnPrivacy.setOnClickListener { openPrivacyPolicy() }
        load()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _b = null
    }

    private fun load() {
        val email = SessionManager(requireContext()).email().orEmpty()
        b.tvEmail.text = "Email: $email"
        if (uid.isBlank()) return
        viewLifecycleOwner.lifecycleScope.launch {
            val p = SupabaseRest.getArray(
                "profiles?select=full_name,wa_number,email&id=eq.$uid"
            )?.optJSONObject(0)
            if (_b == null) return@launch
            if (p != null) {
                b.etName.setText(p.str("full_name"))
                b.etWa.setText(p.str("wa_number"))
                b.tvEmail.text = "Email: ${p.str("email").ifBlank { email }}"
            } else {
                mainOrNull?.toast("warning", "Gagal memuat profil", "Periksa koneksi lalu coba lagi.")
            }
        }
    }

    private fun save() {
        val name = b.etName.text.toString().trim()
        val wa = b.etWa.text.toString().trim()
        if (name.isEmpty()) {
            mainOrNull?.toast("warning", "Nama wajib diisi")
            return
        }
        val digits = wa.filter { it.isDigit() }
        if (digits.length !in 8..15) {
            mainOrNull?.toast("warning", "Nomor WhatsApp tidak valid", "Masukkan 8–15 digit nomor WhatsApp.")
            return
        }
        if (uid.isBlank()) return

        b.btnSave.isEnabled = false
        b.btnSave.alpha = 0.6f
        b.btnSave.text = "Menyimpan..."
        viewLifecycleOwner.lifecycleScope.launch {
            val body = JSONObject()
                .put("full_name", name)
                .put("wa_number", wa)
                .put("updated_at", nowIso())
            val r = SupabaseRest.update("profiles?id=eq.$uid", body)
            if (_b == null) return@launch
            b.btnSave.isEnabled = true
            b.btnSave.alpha = 1f
            b.btnSave.text = "Simpan Profil"
            r.onSuccess {
                mainOrNull?.refreshSidebar()
                mainOrNull?.toast("success", "Profil disimpan", "Data kamu berhasil diperbarui.")
            }.onFailure { e ->
                mainOrNull?.toast("error", "Gagal menyimpan", e.message ?: "")
            }
        }
    }

    private fun openPrivacyPolicy() {
        runCatching {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("${SupabaseConfig.WEB_BASE_URL}/privacy.html")))
        }.onFailure {
            mainOrNull?.toast("error", "Tidak dapat membuka browser")
        }
    }

    private fun confirmDelete() {
        if (uid.isBlank()) return
        requireContext().laiConfirm(
            type = LaiType.DANGER,
            title = "Hapus Akun Permanen?",
            message = "Akun, profil, riwayat konsultasi, dan pesan kamu akan <strong>dihapus permanen</strong> dan tidak bisa dikembalikan.",
            confirmText = "Ya, Hapus Akun",
            cancelText = "Batal"
        ) {
            b.btnDelete.isEnabled = false
            b.btnDelete.alpha = 0.6f
            viewLifecycleOwner.lifecycleScope.launch {
                val r = SupabaseRest.rpc("delete_account")
                if (_b == null) return@launch
                r.onSuccess {
                    SessionManager(requireContext()).clear()
                    val ctx = requireContext()
                    startActivity(
                        Intent(ctx, LoginActivity::class.java)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                    )
                    requireActivity().finish()
                }.onFailure { e ->
                    b.btnDelete.isEnabled = true
                    b.btnDelete.alpha = 1f
                    requireContext().laiAlert(
                        type = LaiType.DANGER,
                        title = "Gagal Menghapus Akun",
                        message = esc(e.message ?: "Terjadi kesalahan.")
                    )
                }
            }
        }
    }
}
