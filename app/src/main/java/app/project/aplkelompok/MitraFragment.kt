package app.project.aplkelompok

import android.content.res.ColorStateList
import android.graphics.Typeface
import android.os.Bundle
import android.text.SpannableString
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.core.widget.doOnTextChanged
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import app.project.aplkelompok.databinding.FragmentMitraBinding
import app.project.aplkelompok.databinding.ItemPartnerBinding
import app.project.aplkelompok.databinding.ItemStateBinding
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.net.URLEncoder

/** Halaman Partner Ahli Hukum (setara mitra.html). */
class MitraFragment : Fragment(R.layout.fragment_mitra) {

    private var _b: FragmentMitraBinding? = null
    private val b get() = _b!!
    private val main get() = requireActivity() as MainActivity

    private var all: List<JSONObject> = emptyList()
    private var activeFilter = "all"
    private var searchJob: Job? = null
    private val chips = mutableMapOf<String, TextView>()

    private val filters = listOf(
        "all" to "Semua", "Pidana" to "Pidana", "Perdata" to "Perdata",
        "Bisnis" to "Bisnis", "Keluarga" to "Keluarga", "Properti" to "Properti"
    )

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        _b = FragmentMitraBinding.bind(view)

        b.btnMenu.setOnClickListener { main.openDrawer() }
        bindThemeToggle(b.btnTheme, b.knob)

        // judul "Partner Ahli Hukum" (Ahli Hukum berwarna biru)
        val full = "Partner Ahli Hukum"
        val title = SpannableString(full)
        title.setSpan(
            ForegroundColorSpan(0xFF60A5FA.toInt()), 8, full.length,
            Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
        )
        b.tvTitle.text = title

        buildChips()

        b.etSearch.setOnFocusChangeListener { _, focused -> b.searchBar.isActivated = focused }
        b.etSearch.doOnTextChanged { _, _, _, _ ->
            searchJob?.cancel()
            searchJob = viewLifecycleOwner.lifecycleScope.launch {
                delay(200)
                if (_b != null) applyFilterAndSearch()
            }
        }
        b.etSearch.setOnEditorActionListener { v, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                requireContext().getSystemService(InputMethodManager::class.java)
                    ?.hideSoftInputFromWindow(v.windowToken, 0)
                true
            } else false
        }

        fetchPartners()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        searchJob?.cancel()
        _b = null
    }

    // ---------- filter ----------

    private fun styleChip(chip: TextView, active: Boolean) {
        chip.isActivated = active
        chip.setTextColor(
            requireContext().getColor(if (active) R.color.white else R.color.t_text3)
        )
    }

    private fun buildChips() {
        for ((key, label) in filters) {
            val chip = layoutInflater.inflate(R.layout.item_filter_chip, b.chipRow, false) as TextView
            chip.text = label
            styleChip(chip, key == activeFilter)
            chip.setOnClickListener {
                activeFilter = key
                chips.forEach { (k, c) -> styleChip(c, k == key) }
                applyFilterAndSearch()
            }
            chips[key] = chip
            b.chipRow.addView(chip)
        }
    }

    // ---------- data ----------

    private fun fetchPartners() {
        b.tvCount.visibility = View.GONE
        b.listBox.removeAllViews()
        b.listBox.addView(loadingState())

        viewLifecycleOwner.lifecycleScope.launch {
            val r = SupabaseRest.getArrayAnon(
                "mitra_ahli?select=*&status_verifikasi=eq.verified&order=created_at.desc"
            )
            if (_b == null) return@launch
            r.onSuccess { arr ->
                all = List(arr.length()) { arr.getJSONObject(it) }
                applyFilterAndSearch()
            }.onFailure { e ->
                b.listBox.removeAllViews()
                b.listBox.addView(errorState(e.message ?: "Gagal memuat data"))
            }
        }
    }

    private fun applyFilterAndSearch() {
        val kw = b.etSearch.text.toString().lowercase().trim()
        var list = all
        if (activeFilter != "all") {
            list = list.filter { it.str("spesialisasi").contains(activeFilter, ignoreCase = true) }
        }
        if (kw.isNotEmpty()) {
            val keys = listOf("nama_lengkap", "spesialisasi", "kabupaten", "provinsi", "lulusan")
            list = list.filter { p -> keys.any { p.str(it).lowercase().contains(kw) } }
        }
        renderCards(list, kw)
    }

    // ---------- tampilan ----------

    private fun avatarUrl(name: String) =
        "https://ui-avatars.com/api/?name=${URLEncoder.encode(name, "UTF-8")}" +
                "&background=1E3A5F&color=60A5FA&bold=true"

    private fun renderCards(list: List<JSONObject>, kw: String) {
        b.listBox.removeAllViews()

        if (list.isEmpty()) {
            b.tvCount.visibility = View.GONE
            b.listBox.addView(emptyState(kw))
            return
        }
        b.tvCount.text = "${list.size} advokat ditemukan"
        b.tvCount.visibility = View.VISIBLE

        val scope = viewLifecycleOwner.lifecycleScope
        for (p in list) {
            val ib = ItemPartnerBinding.inflate(layoutInflater, b.listBox, false)
            val nama = p.str("nama_lengkap")

            val img = p.str("foto_profil_url").ifBlank { avatarUrl(nama) }
            ImageLoader.load(scope, img, ib.ivAvatar, fallback = avatarUrl(nama))
            ib.ivAvatar.roundCorners(20)

            ib.tvSpec.text = p.str("spesialisasi").ifBlank { "Legal" }
            ib.tvName.text = nama
            ib.tvLulusan.text = p.str("lulusan").ifBlank { "Universitas Hukum" }
            ib.tvLokasi.text = listOf(p.str("kabupaten"), p.str("provinsi"))
                .filter { it.isNotBlank() }.joinToString(", ").ifBlank { "Indonesia" }

            val exp = p.str("pengalaman")
            ib.tvPengalaman.text = if (exp.isNotBlank() && exp != "0") "$exp Thn" else "—"
            ib.tvJurusan.text = p.str("jurusan").ifBlank { "—" }

            // Chat selalu memakai user_id; kalau kosong tombol dinonaktifkan
            val chatId = p.str("user_id")
            val profilId = chatId.ifBlank { p.str("id") }

            ib.btnProfil.setOnClickListener { main.showPage("profil-advokat", profilId) }
            if (chatId.isNotBlank()) {
                ib.btnChat.setOnClickListener { main.showPage("chat", chatId) }
            } else {
                ViewCompat.setBackgroundTintList(ib.btnChat, null)
                ib.btnChat.setBackgroundResource(R.drawable.bg_input_r12)
                ib.btnChat.alpha = 0.5f
                ib.btnChat.isClickable = false
                ib.tvChat.setTextColor(requireContext().getColor(R.color.t_text3))
                ib.ivChat.imageTintList =
                    ColorStateList.valueOf(requireContext().getColor(R.color.t_text3))
            }
            b.listBox.addView(ib.root)
        }
    }

    // ---------- state: memuat / error / kosong ----------

    private fun loadingState(): View {
        val s = ItemStateBinding.inflate(layoutInflater, b.listBox, false)
        s.stateProgress.visibility = View.VISIBLE
        s.stateTitle.text = "Memuat data mitra..."
        s.stateTitle.textSize = 10f
        s.stateTitle.isAllCaps = true
        s.stateTitle.letterSpacing = 0.12f
        s.stateTitle.setTextColor(requireContext().getColor(R.color.t_text3))
        s.stateMsg.visibility = View.GONE
        return s.root
    }

    private fun errorState(message: String): View {
        val s = ItemStateBinding.inflate(layoutInflater, b.listBox, false)
        s.stateIconBox.visibility = View.VISIBLE
        s.stateIconBox.tint(0x1AEF4444)
        s.stateIcon.setImageResource(R.drawable.ic_alert_warning)
        s.stateIcon.imageTintList = ColorStateList.valueOf(0xFFF87171.toInt())
        s.stateTitle.text = "Gagal Memuat Data"
        s.stateMsg.text = message
        s.stateBtn.visibility = View.VISIBLE
        s.stateBtnText.text = "Coba Lagi"
        s.stateBtn.setOnClickListener { fetchPartners() }
        return s.root
    }

    private fun emptyState(kw: String): View {
        val ctx = requireContext()
        val s = ItemStateBinding.inflate(layoutInflater, b.listBox, false)
        s.stateRoot.setBackgroundResource(R.drawable.bg_empty_dashed)
        s.stateRoot.alpha = 0.6f
        s.stateIconBox.visibility = View.VISIBLE
        s.stateIconBox.background = null
        s.stateIcon.setImageResource(R.drawable.ic_search)
        s.stateIcon.imageTintList = ColorStateList.valueOf(ctx.getColor(R.color.t_text3))
        s.stateTitle.text =
            if (kw.isNotEmpty()) "Tidak ada advokat cocok dengan \"$kw\"" else "Belum ada mitra terdaftar"
        s.stateTitle.setTextColor(ctx.getColor(R.color.t_text2))
        s.stateMsg.visibility = View.GONE
        if (kw.isNotEmpty()) {
            s.stateBtn.visibility = View.VISIBLE
            ViewCompat.setBackgroundTintList(s.stateBtn, null)
            s.stateBtn.setBackgroundResource(R.drawable.bg_input_r12)
            s.stateBtnText.text = "Hapus pencarian"
            s.stateBtnText.setTextColor(ctx.getColor(R.color.t_text2))
            s.stateBtn.setOnClickListener { b.etSearch.setText("") }
        }
        return s.root
    }
}