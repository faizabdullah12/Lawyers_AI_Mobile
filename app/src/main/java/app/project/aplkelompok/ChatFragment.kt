package app.project.aplkelompok

import android.animation.Animator
import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.core.os.bundleOf
import androidx.core.widget.doOnTextChanged
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import app.project.aplkelompok.databinding.FragmentChatBinding
import app.project.aplkelompok.databinding.ItemChatDateBinding
import app.project.aplkelompok.databinding.ItemChatMsgBinding
import app.project.aplkelompok.databinding.ItemChatTypingBinding
import app.project.aplkelompok.databinding.ItemConvBinding
import app.project.aplkelompok.databinding.ItemStateBinding
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID

// ---------- util waktu (dipakai juga oleh RatingDialog) ----------

internal fun isoToMillis(s: String): Long? = runCatching {
    SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US).apply {
        timeZone = TimeZone.getTimeZone("UTC")
    }.parse(s.take(19))?.time
}.getOrNull()

internal fun nowIso(): String =
    SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US).apply {
        timeZone = TimeZone.getTimeZone("UTC")
    }.format(Date())

private fun fmtTime(iso: String): String {
    val t = isoToMillis(iso) ?: return ""
    val diff = System.currentTimeMillis() - t
    return when {
        diff < 60_000 -> "Baru"
        diff < 3_600_000 -> "${diff / 60_000}m"
        diff < 86_400_000 -> SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(t))
        diff < 604_800_000 -> {
            val d = Calendar.getInstance().apply { timeInMillis = t }.get(Calendar.DAY_OF_WEEK)
            listOf("Min", "Sen", "Sel", "Rab", "Kam", "Jum", "Sab")[d - 1]
        }
        else -> SimpleDateFormat("d MMM", Locale("id", "ID")).format(Date(t))
    }
}

private fun avatarFallback(name: String) =
    "https://ui-avatars.com/api/?name=${URLEncoder.encode(name.ifBlank { "A" }, "UTF-8")}" +
            "&background=1E3A5F&color=60A5FA&bold=true"

private fun imgSrc(url: String, name: String): String {
    if (url.isBlank()) return avatarFallback(name)
    val base = url.substringBefore('?')
    return if (base.contains("supabase")) base + "?t=" + (System.currentTimeMillis() / 60_000) else url
}

/**
 * Chat Konsultasi dengan advokat (setara tmpat.html): daftar percakapan + ruang chat.
 * Pesan baru, status online, dan status mengetik diambil lewat polling (bukan websocket realtime).
 */
class ChatFragment : Fragment(R.layout.fragment_chat) {

    companion object {
        fun newInstance(pid: String?) = ChatFragment().apply {
            arguments = bundleOf("pid" to pid)
        }

        private val QUICK = listOf(
            "Halo, saya ingin konsultasi",
            "Tolong jelaskan lebih detail",
            "Berapa biaya konsultasinya?",
            "Kapan bisa meeting?",
            "Terima kasih atas bantuannya",
            "Saya sudah paham"
        )
    }

    private data class Conv(
        val pid: String, val name: String, val spec: String, val foto: String,
        val unread: Int, val isMe: Boolean, val preview: String, val time: String
    )

    private var _b: FragmentChatBinding? = null
    private val b get() = _b!!
    private val main get() = requireActivity() as MainActivity
    private val mainOrNull get() = activity as? MainActivity

    private var uid = ""
    private var myProfile: JSONObject? = null
    private var isPremium = false
    private var convs: List<Conv> = emptyList()

    private var receiverId: String? = null
    private var advData: JSONObject? = null
    private var advName = ""
    private var advAvatar = ""
    private var lawyerId: Any? = null
    private var activeConvId = ""
    private var inChat = false
    private var lastSig = ""
    private var lastSeenIso: String? = null

    private var typingShown = false
    private var typingRow: View? = null
    private var typingAnims: List<Animator> = emptyList()
    private var lastTypingSent = 0L
    private var typingStopJob: Job? = null

    private var sending = false
    private var tick = 0
    private lateinit var backCallback: OnBackPressedCallback

    // ---------- lifecycle ----------

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        _b = FragmentChatBinding.bind(view)
        uid = SessionManager(requireContext()).userId().orEmpty()

        // tombol back HP: dari ruang chat kembali ke inbox
        backCallback = object : OnBackPressedCallback(false) {
            override fun handleOnBackPressed() = closeChat()
        }
        requireActivity().onBackPressedDispatcher.addCallback(viewLifecycleOwner, backCallback)

        b.btnMenu.setOnClickListener { main.openDrawer() }
        bindThemeToggle(b.btnTheme, b.knob)
        b.etSearch.setOnFocusChangeListener { _, f -> b.searchBar.isActivated = f }
        b.etSearch.doOnTextChanged { t, _, _, _ -> renderConvList(filtered(t.toString())) }

        b.btnBack.setOnClickListener { closeChat() }
        b.btnRating.setOnClickListener { openRating() }
        b.btnContact.setOnClickListener { openContact() }
        b.btnClear.setOnClickListener { clearChat() }
        b.btnSend.setOnClickListener { sendMsg() }
        b.btnUpgradeWall.setOnClickListener { main.showPage("upgrade") }
        b.ivAdv.roundCorners(14)

        b.etMsg.setOnFocusChangeListener { _, f ->
            b.inputField.isActivated = f
            updateQuickBar()
        }
        b.etMsg.doOnTextChanged { t, _, _, _ ->
            updateQuickBar()
            if (!t.isNullOrEmpty()) notifyTyping()
        }
        buildQuick()

        startUp()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        typingAnims.forEach { it.cancel() }
        typingStopJob?.cancel()
        _b = null
    }

    private fun startUp() {
        viewLifecycleOwner.lifecycleScope.launch {
            // Mitra terverifikasi tidak memakai halaman ini (seperti di web)
            val mitra = SupabaseRest
                .getArray("mitra_ahli?select=id&user_id=eq.$uid&status_verifikasi=eq.verified&limit=1")
                ?.optJSONObject(0)
            if (mitra != null) {
                mainOrNull?.showPage("dashboard-mitra")
                return@launch
            }

            myProfile = SupabaseRest.getArray("profiles?select=*&id=eq.$uid")?.optJSONObject(0)
            isPremium = myProfile?.optBoolean("is_premium") == true
            if (_b == null) return@launch
            b.tvPremium.visibility = if (isPremium) View.VISIBLE else View.GONE

            updateMyLastSeen()
            loadInbox(first = true)
            if (_b == null) return@launch
            hideOverlay()

            val pid = arguments?.getString("pid")
            if (!pid.isNullOrBlank()) openConv(pid, "")

            pollLoop()
        }
    }

    /** Pengganti realtime: ambil data terbaru tiap 2,5 detik selama halaman terbuka. */
    private suspend fun pollLoop() {
        while (currentCoroutineContext().isActive) {
            delay(2500)
            if (_b == null) return
            tick++
            if (inChat) {
                refreshMessages(false)
                pollTyping()
                if (tick % 6 == 0) updateOnlineStatus()
            } else if (tick % 4 == 0) {
                loadInbox(first = false)
            }
            if (tick % 12 == 0) updateMyLastSeen()
        }
    }

    private fun hideOverlay() {
        b.loadOverlay.animate().alpha(0f).setDuration(300).withEndAction {
            _b?.loadOverlay?.visibility = View.GONE
        }.start()
    }

    private suspend fun updateMyLastSeen() {
        SupabaseRest.patch("profiles?id=eq.$uid", JSONObject().put("last_seen", nowIso()))
    }

    // ---------- inbox ----------

    private fun filtered(q: String): List<Conv> {
        val ql = q.lowercase().trim()
        if (ql.isEmpty()) return convs
        return convs.filter {
            it.name.lowercase().contains(ql) || it.spec.lowercase().contains(ql) ||
                    it.preview.lowercase().contains(ql)
        }
    }

    private suspend fun loadInbox(first: Boolean) {
        val msgs = SupabaseRest.getArray(
            "messages?select=sender_id,receiver_id,message_text,created_at" +
                    "&or=(sender_id.eq.$uid,receiver_id.eq.$uid)&order=created_at.desc"
        )
        if (_b == null) return
        if (msgs == null) {
            if (first) renderConvList(emptyList())
            return
        }

        // percakapan terakhir per lawan bicara
        val seen = LinkedHashMap<String, JSONObject>()
        for (i in 0 until msgs.length()) {
            val m = msgs.getJSONObject(i)
            val pid = if (m.str("sender_id") == uid) m.str("receiver_id") else m.str("sender_id")
            if (pid.isNotBlank() && pid != uid && !seen.containsKey(pid)) seen[pid] = m
        }
        if (seen.isEmpty()) {
            convs = emptyList()
            renderConvList(emptyList())
            b.tvConvCount.text = "0 percakapan"
            return
        }

        val unreadMap = HashMap<String, Int>()
        SupabaseRest.getArray("messages?select=sender_id&receiver_id=eq.$uid&is_read=eq.false")?.let { a ->
            for (i in 0 until a.length()) {
                val s = a.getJSONObject(i).str("sender_id")
                unreadMap[s] = (unreadMap[s] ?: 0) + 1
            }
        }

        val inList = seen.keys.joinToString(",") { Uri.encode(it) }
        val mMap = HashMap<String, JSONObject>()
        SupabaseRest.getArrayAnon(
            "mitra_ahli?select=user_id,id,nama_lengkap,spesialisasi,foto_profil_url&user_id=in.($inList)"
        ).getOrNull()?.let { a ->
            for (i in 0 until a.length()) a.getJSONObject(i).let { mMap[it.str("user_id")] = it }
        }
        val pMap = HashMap<String, JSONObject>()
        SupabaseRest.getArray("profiles?select=id,full_name,avatar_url&id=in.($inList)")?.let { a ->
            for (i in 0 until a.length()) a.getJSONObject(i).let { pMap[it.str("id")] = it }
        }

        val list = seen.map { (pid, last) ->
            val m = mMap[pid]
            val p = pMap[pid]
            val name = m?.str("nama_lengkap").orEmpty()
                .ifBlank { p?.str("full_name").orEmpty() }.ifBlank { "Advokat" }
            val foto = m?.str("foto_profil_url").orEmpty().ifBlank { p?.str("avatar_url").orEmpty() }
            Conv(
                pid = pid,
                name = name,
                spec = m?.str("spesialisasi").orEmpty(),
                foto = imgSrc(foto, name),
                unread = unreadMap[pid] ?: 0,
                isMe = last.str("sender_id") == uid,
                preview = last.str("message_text"),
                time = fmtTime(last.str("created_at"))
            )
        }

        if (_b == null) return
        if (first || list != convs) {
            convs = list
            renderConvList(filtered(b.etSearch.text.toString()))
        }
        b.tvConvCount.text = "${list.size} percakapan"
    }

    private fun renderConvList(list: List<Conv>) {
        val ctx = requireContext()
        b.convList.removeAllViews()

        if (list.isEmpty()) {
            val s = ItemStateBinding.inflate(layoutInflater, b.convList, false)
            s.stateIconBox.visibility = View.VISIBLE
            s.stateIconBox.tint(ctx.getColor(R.color.t_bg_input))
            s.stateIcon.setImageResource(R.drawable.ic_inbox)
            s.stateIcon.imageTintList = ColorStateList.valueOf(ctx.getColor(R.color.t_text3))
            s.stateTitle.text = "Belum ada percakapan"
            s.stateTitle.setTextColor(ctx.getColor(R.color.t_text3))
            s.stateMsg.visibility = View.GONE
            s.stateBtn.visibility = View.VISIBLE
            s.stateBtnText.text = "Temukan Advokat →"
            s.stateBtn.setOnClickListener { main.showPage("mitra") }
            b.convList.addView(s.root)
            return
        }

        val scope = viewLifecycleOwner.lifecycleScope
        for (cv in list) {
            val cb = ItemConvBinding.inflate(layoutInflater, b.convList, false)
            cb.tvConvName.text = cv.name
            cb.tvConvTime.text = cv.time
            if (cv.spec.isNotBlank()) {
                cb.tvConvSpec.text = cv.spec
            } else {
                cb.tvConvSpec.visibility = View.GONE
            }
            cb.tvConvPreview.text = (if (cv.isMe) "✓ " else "") + cv.preview.take(55)
            cb.tvConvPreview.setTextColor(ctx.getColor(if (cv.unread > 0) R.color.t_text2 else R.color.t_text3))
            cb.tvConvPreview.setTypeface(null, if (cv.unread > 0) Typeface.BOLD else Typeface.NORMAL)

            if (cv.unread > 0) {
                cb.dotUnread.visibility = View.VISIBLE
                cb.dotUnread.background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(ctx.getColor(R.color.t_accent))
                    setStroke(ctx.dp(2), ctx.getColor(R.color.t_bg_base))
                }
                cb.tvConvUnread.visibility = View.VISIBLE
                cb.tvConvUnread.text = if (cv.unread > 99) "99+" else cv.unread.toString()
            }

            ImageLoader.load(scope, cv.foto, cb.ivConv, fallback = avatarFallback(cv.name))
            cb.ivConv.roundCorners(14)
            cb.convRoot.setOnClickListener { scope.launch { openConv(cv.pid, cv.name) } }
            b.convList.addView(cb.root)
        }
    }

    // ---------- buka / tutup percakapan ----------

    private suspend fun openConv(pid: String, name: String) {
        receiverId = pid
        advName = name
        inChat = true
        backCallback.isEnabled = true

        b.inboxPanel.visibility = View.GONE
        b.chatPanel.visibility = View.VISIBLE
        b.upgradeWall.visibility = if (isPremium) View.GONE else View.VISIBLE
        b.inputWrap.visibility = if (isPremium) View.VISIBLE else View.GONE
        updateQuickBar()

        loadChatMode()
    }

    private fun closeChat() {
        inChat = false
        backCallback.isEnabled = false
        receiverId = null
        typingStopJob?.cancel()
        hideTyping()
        hideKeyboard()
        b.chatPanel.visibility = View.GONE
        b.inboxPanel.visibility = View.VISIBLE
        viewLifecycleOwner.lifecycleScope.launch { loadInbox(first = false) }
    }

    private suspend fun fetchMitraData(id: String): JSONObject? {
        val enc = Uri.encode(id)
        SupabaseRest.getArrayAnon("mitra_ahli?select=*&user_id=eq.$enc&limit=1")
            .getOrNull()?.optJSONObject(0)?.let { return it }
        return SupabaseRest.getArrayAnon("mitra_ahli?select=*&id=eq.$enc&limit=1")
            .getOrNull()?.optJSONObject(0)
    }

    private suspend fun fetchPartnerName(id: String): String {
        val enc = Uri.encode(id)
        SupabaseRest.getArrayAnon("mitra_ahli?select=nama_lengkap&user_id=eq.$enc&limit=1")
            .getOrNull()?.optJSONObject(0)?.str("nama_lengkap")?.takeIf { it.isNotBlank() }
            ?.let { return it }
        SupabaseRest.getArray("profiles?select=full_name&id=eq.$enc")
            ?.optJSONObject(0)?.str("full_name")?.takeIf { it.isNotBlank() }
            ?.let { return it }
        return "Advokat"
    }

    private suspend fun loadChatMode() {
        val rid0 = receiverId ?: return
        val scope = viewLifecycleOwner.lifecycleScope

        typingStopJob?.cancel()
        hideTyping()
        lastSig = ""
        lastSeenIso = null
        advData = null
        lawyerId = null
        advAvatar = ""
        b.tvAdvName.text = advName.ifBlank { "Memuat..." }
        b.tvAdvSpec.text = ""
        b.chatBox.removeAllViews()
        b.ivAdv.setImageDrawable(null)
        applyOnlineStatus(null)

        val adv = fetchMitraData(rid0)
        if (_b == null) return
        if (adv != null) {
            advData = adv
            val u = adv.str("user_id")
            if (u.isNotBlank() && u != rid0) receiverId = u
            advName = adv.str("nama_lengkap").ifBlank { "Advokat" }
            lawyerId = adv.opt("id")
            b.tvAdvName.text = advName
            b.tvAdvSpec.text = adv.str("spesialisasi")
        } else {
            advName = fetchPartnerName(rid0)
            if (_b == null) return
            b.tvAdvName.text = advName
        }

        val rid = receiverId ?: return
        advAvatar = imgSrc(advData?.str("foto_profil_url").orEmpty(), advName)
        ImageLoader.load(scope, advAvatar, b.ivAdv, fallback = avatarFallback(advName))

        // id percakapan: pakai yang sudah ada, kalau belum buat baru
        val ex = SupabaseRest.getArray(
            "messages?select=conversation_id" +
                    "&or=(and(sender_id.eq.$uid,receiver_id.eq.$rid),and(sender_id.eq.$rid,receiver_id.eq.$uid))" +
                    "&conversation_id=not.is.null&limit=1"
        )
        activeConvId = ex?.optJSONObject(0)?.str("conversation_id").orEmpty()
            .ifBlank { UUID.randomUUID().toString() }

        refreshMessages(true)
        updateOnlineStatus()
    }

    // ---------- pesan ----------

    private suspend fun refreshMessages(force: Boolean) {
        val rid = receiverId ?: return
        val arr = SupabaseRest.getArray(
            "messages?select=*" +
                    "&or=(and(sender_id.eq.$uid,receiver_id.eq.$rid),and(sender_id.eq.$rid,receiver_id.eq.$uid))" +
                    "&order=created_at.asc"
        ) ?: return
        if (_b == null || receiverId != rid) return

        var readMine = 0
        var unreadIncoming = 0
        for (i in 0 until arr.length()) {
            val m = arr.getJSONObject(i)
            if (m.str("sender_id") == uid) {
                if (m.optBoolean("is_read")) readMine++
            } else if (!m.optBoolean("is_read")) {
                unreadIncoming++
            }
        }
        val last = if (arr.length() > 0) arr.getJSONObject(arr.length() - 1) else null
        val sig = "${arr.length()}|${last?.str("id")}|${last?.str("created_at")}|$readMine"

        if (force || sig != lastSig) {
            lastSig = sig
            renderMessages(arr, force)
        }
        if (unreadIncoming > 0) markRead(rid)
    }

    private suspend fun markRead(rid: String) {
        SupabaseRest.patch(
            "messages?sender_id=eq.$rid&receiver_id=eq.$uid&is_read=eq.false",
            JSONObject().put("is_read", true)
        )
        if (_b == null) return
        convs = convs.map { if (it.pid == rid) it.copy(unread = 0) else it }
        mainOrNull?.refreshInboxBadge()
    }

    private fun isAtBottom(): Boolean {
        val sv = b.chatScroll
        val child = sv.getChildAt(0) ?: return true
        return child.bottom - (sv.height + sv.scrollY) < requireContext().dp(80)
    }

    private fun scrollToBottom() {
        _b?.chatScroll?.post { _b?.let { it.chatScroll.smoothScrollTo(0, it.chatBox.height) } }
    }

    private fun renderMessages(arr: JSONArray, forceBottom: Boolean) {
        val ctx = requireContext()
        val atBottom = forceBottom || isAtBottom()

        typingAnims.forEach { it.cancel() }
        typingAnims = emptyList()
        typingRow = null
        b.chatBox.removeAllViews()

        val scope = viewLifecycleOwner.lifecycleScope
        val dateFmt = SimpleDateFormat("EEEE, d MMMM yyyy", Locale("id", "ID"))
        val timeFmt = SimpleDateFormat("HH:mm", Locale.getDefault())
        val maxBubble = ctx.resources.displayMetrics.widthPixels - ctx.dp(24 + 36 + 36)

        val myName = myProfile?.str("full_name").orEmpty()
            .ifBlank { SessionManager(ctx).email()?.substringBefore('@') ?: "U" }
        val myInit = myName.firstOrNull()?.uppercaseChar()?.toString() ?: "U"
        val myAvatar = myProfile?.str("avatar_url").orEmpty()

        var lastDate = ""
        var prevSender = ""
        for (i in 0 until arr.length()) {
            val m = arr.getJSONObject(i)
            val sender = m.str("sender_id")
            val isMe = sender == uid
            m.str("conversation_id").takeIf { it.isNotBlank() }?.let { activeConvId = it }

            val d = Date(isoToMillis(m.str("created_at")) ?: 0L)
            val dateStr = dateFmt.format(d)
            if (dateStr != lastDate) {
                lastDate = dateStr
                val db = ItemChatDateBinding.inflate(layoutInflater, b.chatBox, false)
                db.tvDate.text = dateStr
                b.chatBox.addView(db.root)
            }

            val first = prevSender != sender
            prevSender = sender

            val rb = ItemChatMsgBinding.inflate(layoutInflater, b.chatBox, false)
            (rb.root.layoutParams as ViewGroup.MarginLayoutParams).topMargin = ctx.dp(if (first) 10 else 3)
            rb.root.gravity = (if (isMe) Gravity.END else Gravity.START) or Gravity.BOTTOM

            rb.tvBubble.text = m.str("message_text")
            rb.tvBubble.maxWidth = maxBubble
            rb.tvBubble.setBackgroundResource(if (isMe) R.drawable.bg_bubble_out else R.drawable.bg_bubble_in)
            rb.tvBubble.setTextColor(ctx.getColor(if (isMe) R.color.white else R.color.t_text1))

            rb.tvTime.text = timeFmt.format(d)
            rb.metaRow.gravity = if (isMe) Gravity.END else Gravity.START
            if (isMe) {
                val read = m.optBoolean("is_read")
                rb.tvTick.text = if (read) "✓✓" else "✓"
                rb.tvTick.setTextColor(if (read) 0xFF60A5FA.toInt() else ctx.getColor(R.color.t_text3))
            } else {
                rb.tvTick.visibility = View.GONE
            }

            if (isMe) {
                rb.avSlotL.visibility = View.GONE
                if (first) {
                    if (myAvatar.isNotBlank()) {
                        ImageLoader.load(scope, myAvatar, rb.avR, fallback = avatarFallback(myName))
                        rb.avR.roundCorners(14)
                    } else {
                        rb.avR.visibility = View.GONE
                        rb.avRInit.visibility = View.VISIBLE
                        rb.avRInit.text = myInit
                        rb.avRInit.roundCorners(14)
                    }
                } else {
                    rb.avSlotR.visibility = View.INVISIBLE
                }
            } else {
                rb.avSlotR.visibility = View.GONE
                if (first) {
                    ImageLoader.load(scope, advAvatar.ifBlank { avatarFallback(advName) }, rb.avL,
                        fallback = avatarFallback(advName))
                    rb.avL.roundCorners(14)
                } else {
                    rb.avSlotL.visibility = View.INVISIBLE
                }
            }
            b.chatBox.addView(rb.root)
        }

        if (typingShown) addTypingRow()
        if (atBottom) scrollToBottom()
    }

    // ---------- kirim pesan ----------

    private fun sendMsg() {
        if (sending) return
        if (!isPremium) {
            mainOrNull?.toast("warning", "🔒 Upgrade PRO untuk membalas pesan")
            return
        }
        val rid = receiverId
        if (rid == null) {
            mainOrNull?.toast("warning", "Pilih percakapan terlebih dahulu")
            return
        }
        val text = b.etMsg.text.toString().trim()
        if (text.isEmpty()) return

        sending = true
        b.btnSend.isEnabled = false
        b.btnSend.alpha = 0.6f
        b.etMsg.setText("")
        typingStopJob?.cancel()

        viewLifecycleOwner.lifecycleScope.launch {
            setTyping(rid, false)
            val body = JSONObject()
                .put("sender_id", uid)
                .put("receiver_id", rid)
                .put("lawyer_id", lawyerId ?: JSONObject.NULL)
                .put("conversation_id", activeConvId)
                .put("message_text", text)
                .put("is_read", false)
            val r = SupabaseRest.insert("messages", body)
            if (_b == null) return@launch

            r.onSuccess {
                convs = convs.map { if (it.pid == rid) it.copy(preview = text, isMe = true, time = "Baru") else it }
                refreshMessages(true)
            }.onFailure { e ->
                b.etMsg.setText(text)
                mainOrNull?.toast("error", "Gagal kirim", e.message ?: "")
            }
            sending = false
            b.btnSend.isEnabled = true
            b.btnSend.alpha = 1f
        }
    }

    private fun clearChat() {
        val rid = receiverId ?: return
        requireContext().laiConfirm(
            type = LaiType.DANGER,
            title = "Hapus Riwayat Chat",
            message = "Hapus semua riwayat chat dengan ${esc(advName)}?",
            confirmText = "Ya, Hapus Semua",
            cancelText = "Batal"
        ) {
            viewLifecycleOwner.lifecycleScope.launch {
                SupabaseRest.delete(
                    "messages?or=(and(sender_id.eq.$uid,receiver_id.eq.$rid)," +
                            "and(sender_id.eq.$rid,receiver_id.eq.$uid))"
                )
                if (_b == null) return@launch
                refreshMessages(true)
                mainOrNull?.toast("info", "Riwayat chat dihapus")
            }
        }
    }

    // ---------- status mengetik & online ----------

    private fun notifyTyping() {
        val rid = receiverId ?: return
        if (!isPremium) return
        typingStopJob?.cancel()
        val scope = viewLifecycleOwner.lifecycleScope
        val now = System.currentTimeMillis()
        if (now - lastTypingSent > 1200) {
            lastTypingSent = now
            scope.launch { setTyping(rid, true) }
        }
        typingStopJob = scope.launch {
            delay(2500)
            setTyping(rid, false)
        }
    }

    private suspend fun setTyping(rid: String, flag: Boolean) {
        SupabaseRest.insert(
            "typing_status",
            JSONObject().put("user_id", uid).put("target_id", rid)
                .put("is_typing", flag).put("updated_at", nowIso()),
            upsertOn = "user_id,target_id"
        )
    }

    private suspend fun pollTyping() {
        val rid = receiverId ?: return
        val arr = SupabaseRest.getArray(
            "typing_status?select=is_typing,updated_at&user_id=eq.$rid&target_id=eq.$uid&limit=1"
        ) ?: return
        if (_b == null || receiverId != rid) return

        val row = arr.optJSONObject(0)
        val fresh = row?.let { r ->
            isoToMillis(r.str("updated_at"))?.let { System.currentTimeMillis() - it < 15_000 } ?: true
        } ?: false
        if (row != null && row.optBoolean("is_typing") && fresh) showTyping() else hideTyping()
    }

    private fun showTyping() {
        if (typingShown) return
        typingShown = true
        b.tvStatus.visibility = View.GONE
        b.tvTyping.visibility = View.VISIBLE
        val atBottom = isAtBottom()
        addTypingRow()
        if (atBottom) scrollToBottom()
    }

    private fun addTypingRow() {
        val tb = ItemChatTypingBinding.inflate(layoutInflater, b.chatBox, false)
        ImageLoader.load(
            viewLifecycleOwner.lifecycleScope, advAvatar.ifBlank { avatarFallback(advName) },
            tb.avTyping, fallback = avatarFallback(advName)
        )
        tb.avTyping.roundCorners(14)
        val d = requireContext().dp(5).toFloat()
        typingAnims = listOf(tb.tdot1, tb.tdot2, tb.tdot3).mapIndexed { i, dot ->
            ObjectAnimator.ofFloat(dot, "translationY", 0f, -d, 0f).apply {
                duration = 1200
                startDelay = i * 200L
                repeatCount = ValueAnimator.INFINITE
                start()
            }
        }
        typingRow = tb.root
        b.chatBox.addView(tb.root)
    }

    private fun hideTyping() {
        if (!typingShown && typingRow == null) return
        typingShown = false
        typingAnims.forEach { it.cancel() }
        typingAnims = emptyList()
        typingRow?.let { (it.parent as? ViewGroup)?.removeView(it) }
        typingRow = null
        _b?.let {
            it.tvTyping.visibility = View.GONE
            it.tvStatus.visibility = View.VISIBLE
        }
        applyOnlineStatus(lastSeenIso)
    }

    private suspend fun updateOnlineStatus() {
        val rid = receiverId ?: return
        val arr = SupabaseRest.getArray("profiles?select=last_seen&id=eq.${Uri.encode(rid)}")
        if (_b == null || receiverId != rid) return
        applyOnlineStatus(arr?.optJSONObject(0)?.str("last_seen")?.takeIf { it.isNotBlank() })
    }

    private fun applyOnlineStatus(lastSeen: String?) {
        val bb = _b ?: return
        lastSeenIso = lastSeen
        if (typingShown) return
        val ctx = requireContext()

        val ts = lastSeen?.let { isoToMillis(it) }
        val color: Int
        val text: String
        if (ts == null) {
            color = ctx.getColor(R.color.t_text3)
            text = "• offline"
        } else {
            val diff = System.currentTimeMillis() - ts
            when {
                diff < 3 * 60_000L -> {
                    color = 0xFF10B981.toInt()
                    text = "• online"
                }
                diff < 30 * 60_000L -> {
                    color = 0xFFF59E0B.toInt()
                    text = "• ${diff / 60_000}m lalu"
                }
                else -> {
                    color = ctx.getColor(R.color.t_text3)
                    val hrs = diff / 3_600_000
                    text = if (hrs > 0) "• ${hrs}j lalu" else "• offline"
                }
            }
        }
        bb.onlineDot.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(color)
            setStroke(ctx.dp(2), ctx.getColor(R.color.t_bg_sidebar))
        }
        bb.tvStatus.text = text
        bb.tvStatus.setTextColor(color)
    }

    // ---------- balasan cepat ----------

    private fun buildQuick() {
        val ctx = requireContext()
        for (q in QUICK) {
            val chip = layoutInflater.inflate(R.layout.item_filter_chip, b.quickRow, false) as TextView
            chip.text = q
            chip.isAllCaps = false
            chip.letterSpacing = 0f
            chip.setTextColor(ctx.getColor(R.color.t_text2))
            chip.setOnClickListener {
                if (!isPremium) {
                    mainOrNull?.toast("warning", "🔒 Upgrade PRO untuk mengirim pesan")
                    return@setOnClickListener
                }
                b.etMsg.setText(q)
                b.etMsg.setSelection(q.length)
                b.etMsg.requestFocus()
            }
            b.quickRow.addView(chip)
        }
    }

    private fun updateQuickBar() {
        val bb = _b ?: return
        val show = isPremium && inChat && bb.etMsg.hasFocus() && bb.etMsg.text.isNullOrEmpty()
        bb.quickBar.visibility = if (show) View.VISIBLE else View.GONE
    }

    // ---------- kontak & rating ----------

    private fun openContact() {
        val rid = receiverId ?: return
        if (advData == null && advName.isBlank()) {
            mainOrNull?.toast("warning", "Data advokat tidak tersedia")
            return
        }
        val targetId = advData?.str("id").orEmpty().ifBlank { rid }
        ContactDialog(
            requireContext(), advData, advName, advAvatar, rid,
            viewLifecycleOwner.lifecycleScope,
            onProfile = { mainOrNull?.showPage("profil-advokat", rid) },
            onReport = {
                requireContext().laiConfirm(
                    type = LaiType.DANGER,
                    title = "Laporkan Advokat?",
                    message = "Kamu akan diarahkan ke formulir pengaduan. " +
                            "Laporan palsu dapat berakibat hukum. Lanjutkan?",
                    confirmText = "Ya, Buat Laporan",
                    cancelText = "Batal"
                ) { mainOrNull?.showPage("pengaduan", targetId) }
            }
        ).show()
    }

    private fun openRating() {
        val rid = receiverId ?: return
        RatingDialog(
            requireContext(), viewLifecycleOwner.lifecycleScope,
            advName, uid, rid, lawyerId
        ) { type, title -> mainOrNull?.toast(type, title) }.show()
    }

    private fun hideKeyboard() {
        requireContext().getSystemService(InputMethodManager::class.java)
            ?.hideSoftInputFromWindow(b.root.windowToken, 0)
    }
}