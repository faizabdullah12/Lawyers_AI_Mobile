package app.project.aplkelompok

import android.animation.Animator
import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.net.Uri
import android.os.Bundle
import android.text.SpannableString
import android.text.Spanned
import android.text.TextPaint
import android.text.method.LinkMovementMethod
import android.text.style.ClickableSpan
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.graphics.Typeface
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.bundleOf
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import app.project.aplkelompok.databinding.FragmentKonsultasiBinding
import app.project.aplkelompok.databinding.ItemMsgAiBinding
import app.project.aplkelompok.databinding.ItemMsgBadgeBinding
import app.project.aplkelompok.databinding.ItemMsgBannerBinding
import app.project.aplkelompok.databinding.ItemMsgErrorBinding
import app.project.aplkelompok.databinding.ItemMsgRecBinding
import app.project.aplkelompok.databinding.ItemMsgTypingBinding
import app.project.aplkelompok.databinding.ItemMsgUserBinding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.URLEncoder

/** Halaman Chat AI "lewis" (setara konsultasi.html). */
class KonsultasiFragment : Fragment(R.layout.fragment_konsultasi) {

    companion object {
        fun newInstance(cat: String?) = KonsultasiFragment().apply {
            arguments = bundleOf("cat" to cat)
        }

        // Teks otomatis dari kartu kategori di Beranda
        private val CATEGORY_MAP = mapOf(
            "pidana" to "Mau nanya soal hukum pidana nih. Bisa jelasin gak perbuatan apa aja yang masuk kategori pidana di Indonesia, hak-hak tersangka, dan kalau jadi korban tindak pidana harus ngapain?",
            "perdata" to "Pengen konsultasi soal hukum perdata. Gimana cara kerjanya, contoh kasusnya apa, dan kalau hak perdata aku dilanggar orang, langkah hukumnya gimana?",
            "keluarga" to "Mau tanya soal hukum keluarga nih — pernikahan, perceraian, hak asuh anak, sama waris di Indonesia. Bisa bantu jelasin?",
            "ite" to "Pengen nanya soal hukum ITE dan kejahatan siber. Perbuatan apa yang kena UU ITE, sanksinya gimana, dan kalau jadi korban harus gimana?",
            "kerja" to "Mau konsultasi soal hak-hak pekerja. Soal PHK, pesangon, upah, dan kalau ada masalah sama perusahaan, langkah hukumnya apa?",
            "tanah" to "Ada yang mau ditanyain soal hukum tanah — kepemilikan, sengketa, sertifikasi. Kalau tanah diserobot orang, bisa ngapain?",
            "bisnis" to "Pengen nanya soal hukum bisnis — pendirian usaha, kontrak, sampai sengketa. Gimana perlindungan hukum buat pelaku usaha?",
            "pajak" to "Mau konsultasi soal perpajakan. Kewajiban pajak gimana, sanksi pelanggarannya apa, dan kalau mau keberatan sama ketetapan pajak bisa ngapain?",
            "imigrasi" to "Mau tanya soal imigrasi — visa, izin tinggal, kewarganegaraan. Apa yang terjadi kalau ada pelanggaran keimigrasian?",
            "haki" to "Pengen nanya soal HAKI — hak cipta, merek, paten. Gimana daftarnya dan kalau ada yang niru karya/merek, langkah hukumnya apa?",
            "konsumen" to "Mau tanya soal hak konsumen. Apa aja hak aku sebagai konsumen dan kalau kena produk/jasa yang merugikan, bisa nuntut ganti rugi gak?"
        )

        private val REQUIRED = listOf("full_name", "wa_number")
        private val LABELS = mapOf("full_name" to "Nama Lengkap", "wa_number" to "Nomor WhatsApp")
        private const val WELCOME =
            "Hei! aku lewis, asisten hukum di sini. Mau konsultasi soal kasus hukum, atau sekedar " +
                    "nanya-nanya soal hukum juga boleh. Ceritain aja kasusnya, aku bantu analisis."
        private const val REC_TEXT = "Analisis aku bersifat umum ya. Buat penanganan yang lebih dalam dan spesifik, mending konsultasikan langsung sama advokat berlisensi kita."
    }

    private var _b: FragmentKonsultasiBinding? = null
    private val b get() = _b!!
    private val main get() = requireActivity() as MainActivity
    private val mainOrNull get() = activity as? MainActivity

    private lateinit var store: ChatStore
    private var items = mutableListOf<ChatItem>()
    private var conversation = mutableListOf<Msg>()
    private var analysis: Analysis? = null
    private var profileComplete = false
    private var sending = false

    private var welcomeView: View? = null
    private var typingView: View? = null
    private var recView: View? = null
    private var pulse: ObjectAnimator? = null

    // ---------- lifecycle ----------

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        _b = FragmentKonsultasiBinding.bind(view)
        val uid = SessionManager(requireContext()).userId().orEmpty()
        store = ChatStore(requireContext(), uid)

        setupHeader()
        b.ivAvatar.roundCorners(12)
        b.btnSend.setOnClickListener { sendMessage() }
        b.etInput.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEND) {
                sendMessage()
                true
            } else false
        }
        b.etInput.setOnFocusChangeListener { _, focused -> b.inputBar.isActivated = focused }
        b.btnAnalisis.setOnClickListener { openAnalisis() }

        analysis = store.loadAnalysis()
        conversation = store.loadConversation()
        items = store.loadItems()
        renderChat()
        updateAnalysisChip()

        val freshStart = savedInstanceState == null
        viewLifecycleOwner.lifecycleScope.launch {
            val missing = checkProfile()
            if (missing.isNotEmpty()) addBanner(missing)

            // Kartu kategori di Beranda: isi pesan lalu kirim otomatis
            val prompt = CATEGORY_MAP[arguments?.getString("cat")]
            if (freshStart && prompt != null) {
                _b?.etInput?.setText(prompt)
                delay(600)
                if (_b != null) sendMessage()
            }
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        pulse?.cancel()
        hideTyping()
        _b = null
    }

    // ---------- header ----------

    private fun isNight() =
        (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
                Configuration.UI_MODE_NIGHT_YES

    private fun setupHeader() {
        val ctx = requireContext()
        b.btnMenu.setOnClickListener { main.openDrawer() }
        b.btnClear.setOnClickListener { clearHistory() }
        b.ivAvatar.setOnClickListener { main.showPage("profile") }

        // judul "Legal AI Workspace" (Workspace berwarna biru)
        val full = "Legal AI Workspace"
        val title = SpannableString(full)
        title.setSpan(
            ForegroundColorSpan(0xFF60A5FA.toInt()), 9, full.length,
            Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
        )
        b.tvTitle.text = title

        // titik "AI Online" berdenyut
        pulse = ObjectAnimator.ofFloat(b.dotOnline, "alpha", 1f, 0.4f, 1f).apply {
            duration = 2000
            repeatCount = ValueAnimator.INFINITE
            start()
        }

        // toggle tema
        val night = isNight()
        b.knob.text = if (night) "🌙" else "☀️"
        b.knob.translationX = if (night) 0f else ctx.dp(20).toFloat()
        b.btnTheme.setOnClickListener {
            val next = if (night) "light" else "dark"
            AppPrefs.setTheme(ctx, next)
            AppCompatDelegate.setDefaultNightMode(
                if (next == "light") AppCompatDelegate.MODE_NIGHT_NO
                else AppCompatDelegate.MODE_NIGHT_YES
            )
        }
    }

    private fun updateAnalysisChip() {
        val ready = analysis != null
        _b?.dotAnalisis?.tint(if (ready) 0xFF10B981.toInt() else requireContext().getColor(R.color.t_text4))
    }

    // ---------- render chat ----------

    private fun scrollToBottom() {
        _b?.chatScroll?.post { _b?.let { it.chatScroll.smoothScrollTo(0, it.chatBox.height) } }
    }

    private fun addToChat(v: View) {
        b.chatBox.addView(v)
        scrollToBottom()
    }

    /** Bangun ulang seluruh isi chat dari state (setara loadHistory()). */
    private fun renderChat() {
        b.chatBox.removeAllViews()
        typingView = null
        recView = null

        addWelcome()
        items.forEach { addItemView(it) }

        if (items.isNotEmpty()) {
            val nb = ItemMsgBadgeBinding.inflate(layoutInflater, b.chatBox, false)
            val prefix = "📂 ${items.size} pesan tersimpan  ·  "
            val s = SpannableString(prefix + "Hapus")
            s.setSpan(object : ClickableSpan() {
                override fun onClick(widget: View) = clearHistory()
                override fun updateDrawState(ds: TextPaint) {
                    ds.color = 0xFFF87171.toInt()
                    ds.isUnderlineText = false
                    ds.isFakeBoldText = true
                }
            }, prefix.length, s.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            nb.tvBadge.text = s
            nb.tvBadge.movementMethod = LinkMovementMethod.getInstance()
            val idx = b.chatBox.indexOfChild(welcomeView) + 1
            b.chatBox.addView(nb.root, idx)
        }
        scrollToBottom()
    }

    private fun addWelcome() {
        val ctx = requireContext()
        val nb = ItemMsgAiBinding.inflate(layoutInflater, b.chatBox, false)
        nb.aiIconBox.layoutParams.width = ctx.dp(34)
        nb.aiIconBox.layoutParams.height = ctx.dp(34)
        styleAiIcon(nb, legal = false)
        nb.aiTitle.text = "lewis — Lawyers AI"
        nb.aiTitle.textSize = 14f
        nb.aiLabel.text = "Asisten Hukum · Siap 24/7"
        nb.aiLabel.setTextColor(ctx.getColor(R.color.t_text3))
        nb.aiLabel.visibility = View.VISIBLE
        nb.aiBody.text = WELCOME
        welcomeView = nb.root
        b.chatBox.addView(nb.root)
    }

    private fun styleAiIcon(nb: ItemMsgAiBinding, legal: Boolean) {
        nb.aiIconBox.tint(0x1F3B82F6)
        nb.aiIcon.setImageResource(if (legal) R.drawable.ic_scale else R.drawable.ic_robot)
        nb.aiIcon.imageTintList = ColorStateList.valueOf(0xFF60A5FA.toInt())
    }

    private fun addItemView(item: ChatItem) {
        when (item.role) {
            "user" -> addUser(item.text)
            "legal" -> addAi(item.text, legal = true, kategori = item.kategori)
            "error" -> addError(item.kategori == "429", item.text)
            else -> addAi(item.text, legal = false, kategori = "")
        }
    }

    private fun appendItem(item: ChatItem) {
        items.add(item)
        store.saveItems(items)
        addItemView(item)
    }

    private fun addUser(text: String) {
        val nb = ItemMsgUserBinding.inflate(layoutInflater, b.chatBox, false)
        nb.tvUser.text = text
        val screen = resources.displayMetrics.widthPixels - requireContext().dp(32)
        nb.tvUser.maxWidth = (screen * 0.78f).toInt()
        addToChat(nb.root)
    }

    private fun addAi(text: String, legal: Boolean, kategori: String) {
        val nb = ItemMsgAiBinding.inflate(layoutInflater, b.chatBox, false)
        styleAiIcon(nb, legal)
        if (legal) {
            nb.aiTitle.text = "Analisis Hukum"
            if (kategori.isNotBlank()) {
                nb.aiLabel.text = kategori
                nb.aiLabel.visibility = View.VISIBLE
            }
        } else {
            nb.aiTitle.text = "lewis — Lawyers AI"
        }
        nb.aiBody.text = Markdown.render(requireContext(), text)
        addToChat(nb.root)
    }

    private fun addError(is429: Boolean, message: String) {
        val nb = ItemMsgErrorBinding.inflate(layoutInflater, b.chatBox, false)
        nb.errTitle.text = if (is429) "AI Lagi Sibuk" else "Ada Masalah"
        if (is429) {
            nb.errMain.visibility = View.VISIBLE
            nb.errMsg.text =
                "Tunggu bentar terus coba lagi ya, atau langsung chat sama advokat kalau urgent."
            nb.errButtons.visibility = View.VISIBLE
            nb.btnRetry.setOnClickListener { b.etInput.requestFocus() }
            nb.btnAdvokat.setOnClickListener { main.showPage("mitra") }
        } else {
            nb.errMsg.text = message
            nb.errHint.visibility = View.VISIBLE
        }
        addToChat(nb.root)
    }

    private fun addBanner(missing: List<String>) {
        val nb = ItemMsgBannerBinding.inflate(layoutInflater, b.chatBox, false)
        val labels = missing.joinToString(" & ") { LABELS[it] ?: it }
        val prefix = "$labels belum diisi. "
        val link = "Lengkapi sekarang →"
        val s = SpannableString(prefix + link)
        s.setSpan(object : ClickableSpan() {
            override fun onClick(widget: View) = main.showPage("profile")
            override fun updateDrawState(ds: TextPaint) {
                ds.color = 0xFFFBBF24.toInt()
                ds.isUnderlineText = false
                ds.isFakeBoldText = true
            }
        }, prefix.length, s.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        nb.tvBannerMsg.text = s
        nb.tvBannerMsg.movementMethod = LinkMovementMethod.getInstance()
        nb.btnBannerClose.setOnClickListener { b.chatBox.removeView(nb.root) }
        b.chatBox.addView(nb.root, 0)
    }

    private fun showTyping() {
        hideTyping()
        val nb = ItemMsgTypingBinding.inflate(layoutInflater, b.chatBox, false)
        val d = requireContext().dp(6).toFloat()
        val anims = listOf(nb.dot1, nb.dot2, nb.dot3).mapIndexed { i, dot ->
            ObjectAnimator.ofFloat(dot, "translationY", 0f, -d, 0f).apply {
                duration = 1200
                startDelay = i * 200L
                repeatCount = ValueAnimator.INFINITE
                start()
            }
        }
        nb.root.tag = anims
        typingView = nb.root
        addToChat(nb.root)
    }

    private fun hideTyping() {
        val v = typingView ?: return
        (v.tag as? List<*>)?.forEach { (it as? Animator)?.cancel() }
        (v.parent as? android.view.ViewGroup)?.removeView(v)
        typingView = null
    }

    private fun showAdvocateRecommendation() {
        recView?.let { (it.parent as? android.view.ViewGroup)?.removeView(it) }
        val nb = ItemMsgRecBinding.inflate(layoutInflater, b.chatBox, false)
        nb.recText.text = REC_TEXT
        nb.btnCari.setOnClickListener { main.showPage("mitra") }
        nb.btnRecClose.setOnClickListener {
            (nb.root.parent as? android.view.ViewGroup)?.removeView(nb.root)
            recView = null
        }
        recView = nb.root
        addToChat(nb.root)
    }

    // ---------- kirim pesan ----------

    private fun sendMessage() {
        if (sending) return
        viewLifecycleOwner.lifecycleScope.launch {
            // Profil harus lengkap sebelum bisa chat
            if (!profileComplete) {
                val missing = checkProfile()
                if (missing.isNotEmpty()) {
                    showProfileDialog(missing)
                    return@launch
                }
            }

            val bb = _b ?: return@launch
            val msg = bb.etInput.text.toString().trim()
            if (msg.length < 2) {
                mainOrNull?.toast("warning", "Terlalu Pendek", "Ketik pesan dulu ya.")
                return@launch
            }

            setSending(true)
            hideKeyboard()
            appendItem(ChatItem("user", msg))
            bb.etInput.setText("")
            conversation.add(Msg("user", msg))
            showTyping()

            val result = AiRepository.chat(conversation)
            if (_b == null) return@launch

            when (result) {
                is AiResult.Success -> handleReply(result.content)
                is AiResult.Error -> {
                    hideTyping()
                    val is429 = Regex("429|overload|rate|sibuk", RegexOption.IGNORE_CASE)
                        .containsMatchIn(result.message)
                    appendItem(ChatItem("error", result.message, if (is429) "429" else ""))
                    // Hapus pesan user dari konteks kalau error
                    if (conversation.isNotEmpty()) conversation.removeAt(conversation.lastIndex)
                }
            }
            store.saveConversation(conversation)
            setSending(false)
        }
    }

    private fun handleReply(raw: String) {
        val legalRe = Regex("\\[LEGAL_DATA\\]([\\s\\S]*?)\\[/LEGAL_DATA\\]")
        val match = legalRe.find(raw)
        val clean = raw.replace(legalRe, "").trim()

        conversation.add(Msg("assistant", clean))
        if (conversation.size > 20) conversation = conversation.takeLast(20).toMutableList()
        hideTyping()

        if (match != null) {
            // MODE LEGAL: ada kasus spesifik
            var data = JSONObject()
            runCatching {
                data = JSONObject(match.groupValues[1].trim().replace(Regex("[\\u0000-\\u001F\\u007F]"), " "))
            }
            val a = Analysis(
                summary = clean,
                pasal = data.str("pasal"),
                isiPasal = data.str("isi_pasal"),
                kategori = data.str("kategori").ifBlank { "Hukum Umum" },
                saran = data.str("saran")
            )
            analysis = a
            store.saveAnalysis(a)
            updateAnalysisChip()

            appendItem(ChatItem("legal", clean, data.str("kategori")))
            showAdvocateRecommendation()
        } else {
            // MODE CHAT BIASA
            appendItem(ChatItem("ai", clean))
        }
    }

    private fun setSending(on: Boolean) {
        sending = on
        val bb = _b ?: return
        bb.btnSend.isEnabled = !on
        bb.btnSend.alpha = if (on) 0.6f else 1f
        bb.etInput.isEnabled = !on
        bb.btnText.text = if (on) "Memproses..." else "Kirim"
        if (!on) bb.etInput.requestFocus()
    }

    private fun hideKeyboard() {
        requireContext().getSystemService(InputMethodManager::class.java)
            ?.hideSoftInputFromWindow(b.root.windowToken, 0)
    }

    // ---------- riwayat ----------

    private fun clearHistory() {
        requireContext().laiConfirm(
            type = LaiType.DANGER,
            title = "Hapus Riwayat Chat",
            message = "Semua percakapan akan dihapus permanen dan tidak bisa dikembalikan. " +
                    "Yakin ingin melanjutkan?",
            confirmText = "Ya, Hapus Semua",
            cancelText = "Batal"
        ) {
            store.clear()
            items = mutableListOf()
            conversation = mutableListOf()
            analysis = null
            if (_b != null) {
                renderChat()
                updateAnalysisChip()
            }
            mainOrNull?.toast("success", "Riwayat Dihapus", "Chat baru siap dimulai.")
        }
    }

    // ---------- profil ----------

    /** Setara checkProfileComplete(): kembalikan daftar field yang belum diisi. */
    private suspend fun checkProfile(): List<String> {
        val uid = SessionManager(requireContext()).userId() ?: return emptyList()
        // gagal ambil data -> anggap lengkap (seperti catch di web)
        val arr = SupabaseRest.getArray("profiles?select=full_name,wa_number,avatar_url&id=eq.$uid")
        if (arr == null) {
            profileComplete = true
            return emptyList()
        }
        val p = arr.optJSONObject(0)

        val name = p?.str("full_name").orEmpty()
        val avatar = p?.str("avatar_url").orEmpty().ifBlank {
            "https://ui-avatars.com/api/?name=${URLEncoder.encode(name.ifBlank { "U" }, "UTF-8")}" +
                    "&background=1E3A5F&color=60A5FA"
        }
        _b?.let { ImageLoader.load(viewLifecycleOwner.lifecycleScope, avatar, it.ivAvatar) }

        val missing = REQUIRED.filter { p?.str(it).isNullOrBlank() }
        profileComplete = missing.isEmpty()
        return missing
    }

    private fun showProfileDialog(missing: List<String>) {
        val labels = missing.joinToString(" dan ") { "<strong>${LABELS[it] ?: it}</strong>" }
        requireContext().laiConfirm(
            type = LaiType.WARNING,
            title = "Lengkapi Profil Dulu",
            message = "Sebelum konsultasi, lengkapi $labels di halaman profil kamu dulu ya." +
                    "<br><br>Ini penting biar advokat bisa hubungi kamu kalau diperlukan.",
            confirmText = "Ke Halaman Profil",
            cancelText = "Nanti Saja"
        ) { mainOrNull?.showPage("profile") }
    }

    // ---------- analisis & PDF ----------

    private fun openAnalisis() {
        AnalisisDialog(requireContext(), analysis) { generatePdf() }.show()
    }

    private fun generatePdf() {
        val a = analysis
        if (a == null) {
            mainOrNull?.toast("warning", "Belum Ada Analisis", "Ceritain kasusnya dulu ya.")
            return
        }
        val appCtx = requireContext().applicationContext
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                val saved = withContext(Dispatchers.IO) {
                    val doc = SomasiPdf(a).build()
                    try {
                        PdfSaver.save(appCtx, doc)
                    } finally {
                        doc.close()
                    }
                }
                mainOrNull?.toast("success", "PDF Berhasil Dibuat", "Draf somasi udah diunduh! (${saved.label})")
                saved.uri?.let { openPdf(it) }
            } catch (e: Exception) {
                mainOrNull?.toast("error", "Gagal Buat PDF", e.message ?: "Terjadi kesalahan.")
            }
        }
    }

    private fun openPdf(uri: Uri) {
        val intent = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, "application/pdf")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        try {
            startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            // tidak ada aplikasi PDF: file tetap tersimpan di folder Download
        }
    }
}