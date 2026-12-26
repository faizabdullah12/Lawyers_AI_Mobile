package app.project.aplkelompok

import android.content.res.ColorStateList
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.widget.ImageView
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import app.project.aplkelompok.databinding.FragmentDashboardMitraBinding
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONObject

/**
 * Dashboard Mitra / Advokat Panel (setara dashboard-mitra.html): tab Inbox, Kasus, dan Profil.
 * Pesan & kasus baru diambil lewat polling (bukan websocket realtime).
 */
class DashboardMitraFragment : Fragment(R.layout.fragment_dashboard_mitra) {

    private var _b: FragmentDashboardMitraBinding? = null
    private val b get() = _b!!
    private val main get() = requireActivity() as MainActivity
    private val mainOrNull get() = activity as? MainActivity

    var mitra: JSONObject? = null
        private set
    lateinit var inbox: MitraInboxController
        private set
    private lateinit var kasus: MitraKasusController
    private lateinit var profil: MitraProfilController

    private var currentTab = "inbox"
    private var tick = 0
    private lateinit var backCallback: OnBackPressedCallback

    private val pickImage = registerForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null && ::profil.isInitialized) profil.upload(uri)
    }

    // ---------- lifecycle ----------

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        _b = FragmentDashboardMitraBinding.bind(view)

        backCallback = object : OnBackPressedCallback(false) {
            override fun handleOnBackPressed() {
                if (::inbox.isInitialized && inbox.inChat) inbox.closeChat()
            }
        }
        requireActivity().onBackPressedDispatcher.addCallback(viewLifecycleOwner, backCallback)

        b.btnMenu.setOnClickListener { main.openDrawer() }
        b.btnLogout.setOnClickListener { main.confirmLogout() }
        bindThemeToggle(b.btnTheme, b.knob)

        b.tabInbox.setOnClickListener { switchTab("inbox") }
        b.tabKasus.setOnClickListener { switchTab("kasus") }
        b.tabProfil.setOnClickListener { switchTab("profil") }
        styleTabs()

        start()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        if (::inbox.isInitialized) inbox.onDestroy()
        _b = null
    }

    private fun start() {
        viewLifecycleOwner.lifecycleScope.launch {
            val uid = SessionManager(requireContext()).userId().orEmpty()
            val arr = SupabaseRest.getArray("mitra_ahli?select=*&user_id=eq.$uid&limit=1")
            if (_b == null) return@launch

            if (arr == null) {
                requireContext().laiAlert(
                    LaiType.DANGER, "Gagal Memuat",
                    "Tidak bisa memuat data mitra. Periksa koneksi internet lalu coba lagi."
                ) { mainOrNull?.showPage("beranda") }
                return@launch
            }
            val m = arr.optJSONObject(0)
            if (m == null) {
                requireContext().laiAlert(
                    LaiType.WARNING, "Akses Ditolak", "Akun ini bukan mitra advokat."
                ) { mainOrNull?.showPage("beranda") }
                return@launch
            }
            if (m.str("status_verifikasi") != "verified") {
                requireContext().laiAlert(
                    LaiType.WARNING, "Belum Terverifikasi",
                    "Akun mitra Anda belum diverifikasi oleh admin."
                ) { mainOrNull?.showPage("beranda") }
                return@launch
            }

            mitra = m
            val scope = viewLifecycleOwner.lifecycleScope
            val ctx = requireContext()
            inbox = MitraInboxController(ctx, b, this@DashboardMitraFragment, scope, m)
            kasus = MitraKasusController(ctx, b, this@DashboardMitraFragment, scope, m)
            profil = MitraProfilController(ctx, b, this@DashboardMitraFragment, scope, m)

            updateHeader()
            switchTab("inbox")
            updateLastSeen()
            inbox.loadConvs(false)
            kasus.load(false)
            if (_b == null) return@launch
            b.loadOverlay.animate().alpha(0f).setDuration(300).withEndAction {
                _b?.loadOverlay?.visibility = View.GONE
            }.start()

            pollLoop()
        }
    }

    /** Pengganti realtime: ambil data terbaru tiap 2,5 detik selama halaman terbuka. */
    private suspend fun pollLoop() {
        while (currentCoroutineContext().isActive) {
            delay(2500)
            if (_b == null) return
            tick++
            if (currentTab == "inbox" && inbox.inChat) inbox.pollChat(tick)
            if (tick % 4 == 0) inbox.loadConvs(true)
            if ((tick % 4 == 0 && currentTab == "kasus") || tick % 8 == 0) kasus.load(true)
            if (tick % 8 == 0) updateLastSeen()
        }
    }

    private suspend fun updateLastSeen() {
        val uid = SessionManager(requireContext()).userId() ?: return
        SupabaseRest.patch("profiles?id=eq.$uid", JSONObject().put("last_seen", nowIso()))
    }

    // ---------- tab ----------

    private fun styleTab(ind: View, ic: ImageView, lbl: TextView, active: Boolean) {
        val c = requireContext().getColor(if (active) R.color.t_accent else R.color.t_text3)
        ind.visibility = if (active) View.VISIBLE else View.INVISIBLE
        ic.imageTintList = ColorStateList.valueOf(c)
        lbl.setTextColor(c)
    }

    private fun styleTabs() {
        styleTab(b.indInbox, b.icInbox, b.lblInbox, currentTab == "inbox")
        styleTab(b.indKasus, b.icKasus, b.lblKasus, currentTab == "kasus")
        styleTab(b.indProfil, b.icProfil, b.lblProfil, currentTab == "profil")
    }

    fun switchTab(tab: String) {
        currentTab = tab
        b.panelInbox.visibility = if (tab == "inbox") View.VISIBLE else View.GONE
        b.panelKasus.visibility = if (tab == "kasus") View.VISIBLE else View.GONE
        b.panelProfil.visibility = if (tab == "profil") View.VISIBLE else View.GONE
        styleTabs()
        refreshBack()
        if (tab == "kasus" && ::kasus.isInitialized) {
            viewLifecycleOwner.lifecycleScope.launch { kasus.load(true) }
        }
    }

    fun refreshBack() {
        if (!::backCallback.isInitialized) return
        backCallback.isEnabled = currentTab == "inbox" && ::inbox.isInitialized && inbox.inChat
    }

    // ---------- dipakai controller ----------

    fun updateHeader() {
        val m = mitra ?: return
        val nama = m.str("nama_lengkap")
        val spec = m.str("spesialisasi")
        _b?.tvSub?.text = listOf(nama, spec).filter { it.isNotBlank() }.joinToString(" · ")
    }

    private fun setBadge(tv: TextView, n: Int) {
        if (n > 0) {
            tv.text = if (n > 99) "99+" else n.toString()
            tv.visibility = View.VISIBLE
        } else tv.visibility = View.GONE
    }

    fun updateInboxBadge(n: Int) {
        _b?.let { setBadge(it.badgeInbox, n) }
    }

    fun updateKasusBadge(n: Int) {
        _b?.let { setBadge(it.badgeKasus, n) }
    }

    fun toast(type: String, title: String, body: String = "") {
        mainOrNull?.toast(type, title, body)
    }

    fun pickPhoto() {
        pickImage.launch("image/*")
    }
}
