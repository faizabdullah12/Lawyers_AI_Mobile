package app.project.aplkelompok

import android.os.Bundle
import android.view.View
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import app.project.aplkelompok.databinding.FragmentUpgradeBinding
import kotlinx.coroutines.launch
import org.json.JSONObject

/** Halaman Upgrade PRO: status premium + aktivasi gratis selama masa pengembangan. */
class UpgradeFragment : Fragment(R.layout.fragment_upgrade) {

    private var _b: FragmentUpgradeBinding? = null
    private val b get() = _b!!
    private val mainOrNull get() = activity as? MainActivity
    private var uid = ""
    private var premium = false

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        _b = FragmentUpgradeBinding.bind(view)
        uid = SessionManager(requireContext()).userId().orEmpty()
        b.btnMenu.setOnClickListener { mainOrNull?.openDrawer() }
        b.btnActivate.setOnClickListener { activate() }
        render(false)
        load()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _b = null
    }

    private fun load() {
        if (uid.isBlank()) return
        viewLifecycleOwner.lifecycleScope.launch {
            val p = SupabaseRest.getArray("profiles?select=is_premium&id=eq.$uid")?.optJSONObject(0)
            if (_b == null) return@launch
            premium = p?.optBoolean("is_premium") == true
            render(premium)
        }
    }

    private fun render(isPro: Boolean) {
        if (isPro) {
            b.tvStatus.text = "PRO AKTIF ✓"
            b.tvStatus.setTextColor(0xFF34D399.toInt())
            b.tvStatusDesc.text = "Kamu sudah punya akses penuh ke Chat Konsultasi dengan Advokat."
            b.btnActivate.text = "PRO Sudah Aktif"
            b.btnActivate.isEnabled = false
            b.btnActivate.isClickable = false
            b.btnActivate.alpha = 0.6f
        } else {
            b.tvStatus.text = "FREE"
            b.tvStatus.setTextColor(requireContext().getColor(R.color.t_text2))
            b.tvStatusDesc.text = "Aktifkan PRO gratis selama masa pengembangan untuk membuka semua fitur konsultasi advokat."
            b.btnActivate.text = "Aktifkan PRO Gratis"
            b.btnActivate.isEnabled = true
            b.btnActivate.isClickable = true
            b.btnActivate.alpha = 1f
        }
    }

    private fun activate() {
        if (uid.isBlank() || premium) return
        requireContext().laiConfirm(
            type = LaiType.INFO,
            title = "Aktifkan Akses PRO?",
            message = "Status PRO akan langsung aktif di akun kamu dan membuka pengiriman pesan di <strong>Chat Konsultasi</strong>.",
            confirmText = "Ya, Aktifkan",
            cancelText = "Batal"
        ) {
            b.btnActivate.isEnabled = false
            b.btnActivate.alpha = 0.6f
            b.btnActivate.text = "Mengaktifkan..."
            viewLifecycleOwner.lifecycleScope.launch {
                val body = JSONObject().put("is_premium", true).put("updated_at", nowIso())
                val r = SupabaseRest.update("profiles?id=eq.$uid", body)
                if (_b == null) return@launch
                r.onSuccess {
                    premium = true
                    render(true)
                    mainOrNull?.refreshSidebar()
                    mainOrNull?.toast("success", "PRO Aktif!", "Sekarang kamu bisa membalas chat dengan advokat.")
                }.onFailure { e ->
                    render(false)
                    mainOrNull?.toast("error", "Gagal mengaktifkan PRO", e.message ?: "")
                }
            }
        }
    }
}
