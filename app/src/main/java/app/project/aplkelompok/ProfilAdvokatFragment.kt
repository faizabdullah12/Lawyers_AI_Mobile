package app.project.aplkelompok

import android.content.ClipData
import android.content.ClipboardManager
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.os.bundleOf
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import app.project.aplkelompok.databinding.FragmentProfilAdvokatBinding
import app.project.aplkelompok.databinding.ItemInfoBinding
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.net.URLEncoder
import java.util.Locale

/** Halaman profil satu advokat (setara profil-advokat.html). */
class ProfilAdvokatFragment : Fragment(R.layout.fragment_profil_advokat) {

    companion object {
        fun newInstance(id: String?) = ProfilAdvokatFragment().apply {
            arguments = bundleOf("id" to id)
        }
    }

    private var _b: FragmentProfilAdvokatBinding? = null
    private val b get() = _b!!
    private val main get() = requireActivity() as MainActivity

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        _b = FragmentProfilAdvokatBinding.bind(view)

        b.btnBack.setOnClickListener { main.showPage("mitra") }
        b.btnMenu.setOnClickListener { main.openDrawer() }
        b.btnBackDir.setOnClickListener { main.showPage("mitra") }
        b.btnOthers.setOnClickListener { main.showPage("mitra") }
        bindThemeToggle(b.btnTheme, b.knob)
        b.ivAvatar.roundCorners(48)

        load()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _b = null
    }

    // ---------- data ----------

    private fun load() {
        val id = arguments?.getString("id").orEmpty()
        if (id.isBlank()) {
            showNotFound("ID advokat tidak ditemukan.")
            return
        }
        viewLifecycleOwner.lifecycleScope.launch {
            val result = fetchAdvokat(id)
            if (_b == null) return@launch
            result.onSuccess { adv ->
                if (adv == null) showNotFound("Advokat tidak ditemukan atau belum terdaftar.")
                else render(adv)
            }.onFailure { showNotFound("Gagal memuat data: ${it.message}") }
        }
    }

    /** 1) cari lewat user_id, 2) cadangan lewat id tabel (sama seperti web). */
    private suspend fun fetchAdvokat(id: String): Result<JSONObject?> {
        val enc = Uri.encode(id)
        SupabaseRest.getArrayAnon("mitra_ahli?select=*&user_id=eq.$enc&limit=1")
            .getOrNull()?.optJSONObject(0)?.let { return Result.success(it) }

        return SupabaseRest.getArrayAnon("mitra_ahli?select=*&id=eq.$enc&limit=1")
            .map { it.optJSONObject(0) }
    }

    private fun hideLoading() {
        b.loadOverlay.animate().alpha(0f).setDuration(300).withEndAction {
            _b?.loadOverlay?.visibility = View.GONE
        }.start()
    }

    private fun showNotFound(msg: String) {
        b.tvNotFound.text = msg
        b.notFound.visibility = View.VISIBLE
        b.profileContent.visibility = View.GONE
        hideLoading()
    }

    // ---------- tampilan ----------

    private fun render(adv: JSONObject) {
        val ctx = requireContext()
        val nama = adv.str("nama_lengkap")
        val verified = adv.str("status_verifikasi") == "verified"
        val avatar = "https://ui-avatars.com/api/?name=${URLEncoder.encode(nama, "UTF-8")}" +
                "&background=1E3A5F&color=60A5FA&bold=true&size=200"
        val foto = adv.str("foto_profil_url").ifBlank { avatar }
        val lokasi = listOf(adv.str("kabupaten"), adv.str("provinsi"))
            .filter { it.isNotBlank() }.joinToString(", ")
        val exp = adv.str("pengalaman")
        val nia = adv.str("nomor_nia")
        val pendidikan = listOf(adv.str("jurusan"), adv.str("lulusan"))
            .filter { it.isNotBlank() }.joinToString(" — ")
        val chatId = adv.str("user_id").ifBlank { adv.str("id") }

        ImageLoader.load(viewLifecycleOwner.lifecycleScope, foto, b.ivAvatar, fallback = avatar)
        b.ivVerified.setImageResource(if (verified) R.drawable.ic_check else R.drawable.ic_clock)
        b.tvName.text = nama

        // badge
        b.badgeRow.removeAllViews()
        if (verified) addBadge("Terverifikasi NIA", R.drawable.ic_alert_success, R.drawable.bg_badge_green, 0xFF34D399.toInt())
        else addBadge("Proses Verifikasi", R.drawable.ic_clock, R.drawable.bg_badge_amber, 0xFFFBBF24.toInt())
        adv.str("spesialisasi").takeIf { it.isNotBlank() }?.let {
            addBadge(it, R.drawable.ic_cat_gavel, R.drawable.bg_badge_blue_soft, 0xFF60A5FA.toInt())
        }
        if (lokasi.isNotBlank()) {
            addBadge(lokasi, R.drawable.ic_cat_place, R.drawable.bg_chip, ctx.getColor(R.color.t_text2))
        }

        // statistik
        b.tvStatExp.text = exp.ifBlank { "—" }
        b.tvStatNia.text = nia.ifBlank { "—" }
        b.tvStatNia.textSize = if (nia.length > 8) 11f else 20f

        // tentang
        val bio = adv.str("bio_singkat")
        if (bio.isNotBlank()) {
            b.cardBio.visibility = View.VISIBLE
            b.tvBio.text = bio
        }

        // data profesional
        b.infoBox.removeAllViews()
        addInfo("Spesialisasi", adv.str("spesialisasi").ifBlank { "—" })
        addInfo("Pengalaman", if (exp.isNotBlank()) "$exp Tahun" else "—")
        addInfo("Nomor NIA", nia.ifBlank { "—" }, mono = true)
        addInfo("Domisili", lokasi.ifBlank { "—" })
        if (pendidikan.isNotBlank()) addInfo("Pendidikan", pendidikan)

        // tombol
        b.btnCopy.setOnClickListener { copyLink(chatId) }
        b.btnReport.setOnClickListener {
            ctx.laiConfirm(
                type = LaiType.DANGER,
                title = "Laporkan Advokat?",
                message = "Kamu akan diarahkan ke formulir pengaduan. " +
                        "Laporan palsu dapat berakibat hukum. Lanjutkan?",
                confirmText = "Ya, Buat Laporan",
                cancelText = "Batal"
            ) { (activity as? MainActivity)?.showPage("pengaduan", adv.str("id")) }
        }
        b.btnConsult.setOnClickListener { main.showPage("chat", chatId) }

        b.profileContent.visibility = View.VISIBLE
        b.notFound.visibility = View.GONE
        hideLoading()

        loadRating(chatId)
    }

    private fun addBadge(text: String, icon: Int, bg: Int, color: Int) {
        val ctx = requireContext()
        val tv = TextView(ctx).apply {
            this.text = text
            setBackgroundResource(bg)
            setTextColor(color)
            textSize = 10f
            setTypeface(typeface, Typeface.BOLD)
            isAllCaps = true
            letterSpacing = 0.06f
            compoundDrawablePadding = ctx.dp(6)
            setPadding(ctx.dp(12), ctx.dp(6), ctx.dp(12), ctx.dp(6))
            ContextCompat.getDrawable(ctx, icon)?.mutate()?.let { d ->
                d.setTint(color)
                d.setBounds(0, 0, ctx.dp(10), ctx.dp(10))
                setCompoundDrawablesRelative(d, null, null, null)
            }
        }
        val lp = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { marginEnd = ctx.dp(7) }
        b.badgeRow.addView(tv, lp)
    }

    private fun addInfo(label: String, value: String, mono: Boolean = false) {
        val ib = ItemInfoBinding.inflate(layoutInflater, b.infoBox, false)
        ib.infoLabel.text = label
        ib.infoValue.text = value
        if (mono) {
            ib.infoValue.typeface = Typeface.MONOSPACE
            ib.infoValue.textSize = 12f
            ib.infoValue.letterSpacing = 0.05f
        }
        b.infoBox.addView(ib.root)
    }

    private fun copyLink(id: String) {
        val ctx = requireContext()
        val url = "${SupabaseConfig.WEB_BASE_URL}/profil-advokat.html?id=${Uri.encode(id)}"
        ctx.getSystemService(ClipboardManager::class.java)
            ?.setPrimaryClip(ClipData.newPlainText("Link profil", url))
        (activity as? MainActivity)?.toast("success", "Link profil disalin!")

        // umpan balik di tombol selama 2 detik
        val green = 0xFF34D399.toInt()
        val grey = ctx.getColor(R.color.t_text2)
        b.tvCopy.text = "Tersalin!"
        b.tvCopy.setTextColor(green)
        b.ivCopy.imageTintList = ColorStateList.valueOf(green)
        b.tvCopy.postDelayed({
            _b?.let {
                it.tvCopy.text = "Salin Link"
                it.tvCopy.setTextColor(grey)
                it.ivCopy.imageTintList = ColorStateList.valueOf(grey)
            }
        }, 2000)
    }

    // ---------- rating ----------

    private fun loadRating(advisorUserId: String) {
        viewLifecycleOwner.lifecycleScope.launch {
            val arr = SupabaseRest.getArray(
                "ratings?select=score&advokat_id=eq.${Uri.encode(advisorUserId)}"
            ) ?: return@launch
            if (arr.length() == 0 || _b == null) return@launch

            var sum = 0.0
            for (i in 0 until arr.length()) sum += arr.getJSONObject(i).optDouble("score", 0.0)
            val count = arr.length()
            val avg = sum / count
            val avgText = String.format(Locale.US, "%.1f", avg)
            val rounded = Math.round(avg).toInt().coerceIn(0, 5)

            b.tvStars.text = "★".repeat(rounded) + "☆".repeat(5 - rounded)
            b.tvScore.text = avgText
            b.tvRatingCount.text = "· $count ulasan"
            b.ratingRow.visibility = View.VISIBLE

            b.tvStatRating.text = avgText
            b.statRatingBox.visibility = View.VISIBLE
        }
    }
}