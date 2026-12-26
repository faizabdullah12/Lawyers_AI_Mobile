package app.project.aplkelompok

import android.animation.Animator
import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.widget.TextView
import androidx.core.widget.doOnTextChanged
import app.project.aplkelompok.databinding.FragmentDashboardMitraBinding
import app.project.aplkelompok.databinding.ItemChatDateBinding
import app.project.aplkelompok.databinding.ItemChatMsgBinding
import app.project.aplkelompok.databinding.ItemChatTypingBinding
import app.project.aplkelompok.databinding.ItemConvBinding
import app.project.aplkelompok.databinding.ItemStateBinding
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

/** Tab Inbox dashboard advokat: daftar percakapan klien + ruang chat. */
class MitraInboxController(
    private val ctx: Context,
    private val b: FragmentDashboardMitraBinding,
    private val host: DashboardMitraFragment,
    private val scope: CoroutineScope,
    private val mitra: JSONObject
) {
    private val mid: String = mitra.str("id")
    private val muid: String = mitra.str("user_id")
    private val midRaw: Any? = mitra.opt("id")

    private class Conv(
        val convId: String, val clientId: String, val name: String, val av: String,
        val lastMsg: String, val lastIso: String, val isMe: Boolean, val unread: Int
    )

    private var convs: List<Conv> = emptyList()
    private var filterUnread = false
    private var firstLoad = true
    private val prevUnread = HashMap<String, Int>()
    private val chips = mutableListOf<TextView>()

    var inChat = false
        private set
    private var selConv = ""          // id percakapan di server (boleh kosong / "pair:..")
    private var activeConvId = ""     // id yang dipakai saat mengirim pesan
    private var selClientId = ""
    private var selName = ""
    private var selAv = ""

    private var lastSig = ""
    private var lastSeenIso: String? = null
    private var typingShown = false
    private var typingRow: View? = null
    private var typingAnims: List<Animator> = emptyList()
    private var lastTypingSent = 0L
    private var typingStopJob: Job? = null
    private var sending = false

    private val templates = listOf(
        "Baik, saya pahami masalah Anda.",
        "Silakan kirim dokumen pendukung.",
        "Kasus Anda termasuk kategori pidana.",
        "Kami bisa jadwalkan konsultasi lanjutan.",
        "Saya akan pelajari lebih lanjut.",
        "Ada pertanyaan tambahan?"
    )

    val totalUnread: Int get() = convs.sumOf { it.unread }

    init {
        b.etConvSearch.setOnFocusChangeListener { _, f -> b.convSearchBar.isActivated = f }
        b.etConvSearch.doOnTextChanged { _, _, _, _ -> renderConvList() }
        buildFilterChips()

        b.btnRefreshConv.setOnClickListener {
            b.btnRefreshConv.animate().rotationBy(360f).setDuration(600).start()
            scope.launch { loadConvs(false) }
        }
        b.btnChatBack.setOnClickListener { closeChat() }
        b.btnChatClear.setOnClickListener { clearChat() }
        b.btnSend.setOnClickListener { sendMsg() }

        b.etMsg.setOnFocusChangeListener { _, f ->
            b.inputField.isActivated = f
            updateQr()
        }
        b.etMsg.doOnTextChanged { t, _, _, _ ->
            updateQr()
            if (!t.isNullOrEmpty()) notifyTyping()
        }
        buildQr()
    }

    // ---------- filter ----------

    private fun styleChip(chip: TextView, active: Boolean) {
        chip.isActivated = active
        chip.setTextColor(ctx.getColor(if (active) R.color.white else R.color.t_text3))
    }

    private fun buildFilterChips() {
        listOf(false to "Semua", true to "Belum Dibaca").forEach { (unreadOnly, label) ->
            val chip = host.layoutInflater.inflate(R.layout.item_filter_chip, b.convFilterRow, false) as TextView
            chip.text = label
            styleChip(chip, unreadOnly == filterUnread)
            chip.setOnClickListener {
                filterUnread = unreadOnly
                chips.forEachIndexed { i, c -> styleChip(c, (i == 1) == filterUnread) }
                renderConvList()
            }
            chips.add(chip)
            b.convFilterRow.addView(chip)
        }
    }

    // ---------- daftar percakapan ----------

    suspend fun loadConvs(silent: Boolean) {
        val msgs = SupabaseRest.getArray(
            "messages?select=id,conversation_id,sender_id,receiver_id,message_text,created_at" +
                    "&or=(lawyer_id.eq.$mid,sender_id.eq.$muid,receiver_id.eq.$muid)&order=created_at.desc"
        )
        if (msgs == null) {
            if (!silent && convs.isEmpty()) renderEmpty("Gagal memuat percakapan")
            return
        }

        fun otherOf(m: JSONObject) =
            if (m.str("sender_id") == muid) m.str("receiver_id") else m.str("sender_id")

        val seen = LinkedHashMap<String, JSONObject>()
        for (i in 0 until msgs.length()) {
            val m = msgs.getJSONObject(i)
            val key = m.str("conversation_id").ifBlank { "pair:${otherOf(m)}" }
            if (!seen.containsKey(key)) seen[key] = m
        }

        val clientIds = seen.values.map { otherOf(it) }.filter { it.isNotBlank() && it != muid }.distinct()
        val pMap = HashMap<String, JSONObject>()
        if (clientIds.isNotEmpty()) {
            SupabaseRest.getArray(
                "profiles?select=id,full_name,avatar_url&id=in.(${clientIds.joinToString(",")})"
            )?.let { a -> for (i in 0 until a.length()) a.getJSONObject(i).let { pMap[it.str("id")] = it } }
        }

        val unreadMap = HashMap<String, Int>()
        SupabaseRest.getArray(
            "messages?select=conversation_id,sender_id&receiver_id=eq.$muid&is_read=eq.false"
        )?.let { a ->
            for (i in 0 until a.length()) {
                val r = a.getJSONObject(i)
                val key = r.str("conversation_id").ifBlank { "pair:${r.str("sender_id")}" }
                unreadMap[key] = (unreadMap[key] ?: 0) + 1
            }
        }

        val list = seen.map { (key, last) ->
            val cid = otherOf(last)
            val p = pMap[cid]
            val name = p?.str("full_name").orEmpty().ifBlank { "Klien" }
            Conv(
                convId = key, clientId = cid, name = name,
                av = p?.str("avatar_url").orEmpty().ifBlank { clientAvatar(name) },
                lastMsg = last.str("message_text"), lastIso = last.str("created_at"),
                isMe = last.str("sender_id") == muid, unread = unreadMap[key] ?: 0
            )
        }

        // notifikasi pesan baru dari percakapan yang sedang tidak dibuka
        if (!firstLoad) {
            for (cv in list) {
                val prev = prevUnread[cv.convId] ?: 0
                if (cv.unread > prev && !(inChat && cv.convId == selConv)) {
                    host.toast("info", "💬 ${cv.name}", cv.lastMsg.take(60))
                }
            }
        }
        prevUnread.clear()
        list.forEach { prevUnread[it.convId] = it.unread }
        firstLoad = false

        convs = list
        host.updateInboxBadge(totalUnread)
        renderConvList()
    }

    private fun renderEmpty(msg: String, sub: String = "") {
        b.convList.removeAllViews()
        val s = ItemStateBinding.inflate(host.layoutInflater, b.convList, false)
        s.stateIconBox.visibility = View.VISIBLE
        s.stateIconBox.tint(ctx.getColor(R.color.t_bg_input))
        s.stateIcon.setImageResource(R.drawable.ic_inbox)
        s.stateIcon.imageTintList = ColorStateList.valueOf(ctx.getColor(R.color.t_text3))
        s.stateTitle.text = msg
        s.stateTitle.setTextColor(ctx.getColor(R.color.t_text3))
        if (sub.isNotBlank()) s.stateMsg.text = sub else s.stateMsg.visibility = View.GONE
        b.convList.addView(s.root)
    }

    private fun renderConvList() {
        val q = b.etConvSearch.text.toString().lowercase().trim()
        var list = convs
        if (filterUnread) list = list.filter { it.unread > 0 }
        if (q.isNotEmpty()) {
            list = list.filter { it.name.lowercase().contains(q) || it.lastMsg.lowercase().contains(q) }
        }
        b.tvConvCount.text = "${convs.size} percakapan"

        if (list.isEmpty()) {
            if (convs.isEmpty()) renderEmpty("Belum ada percakapan", "Percakapan akan muncul saat klien menghubungi Anda")
            else renderEmpty("Tidak ada hasil")
            return
        }

        b.convList.removeAllViews()
        for (cv in list) {
            val cb = ItemConvBinding.inflate(host.layoutInflater, b.convList, false)
            cb.tvConvName.text = cv.name
            cb.tvConvTime.text = mFmtTime(cv.lastIso)
            cb.tvConvSpec.visibility = View.GONE
            cb.tvConvPreview.text = (if (cv.isMe) "Anda: " else "") + cv.lastMsg.take(55)
            cb.tvConvPreview.setTextColor(ctx.getColor(if (cv.unread > 0) R.color.t_text2 else R.color.t_text3))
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
            ImageLoader.load(scope, cv.av, cb.ivConv, fallback = clientAvatar(cv.name))
            cb.ivConv.roundCorners(14)
            cb.convRoot.setOnClickListener { openConv(cv.convId, cv.clientId, cv.name, cv.av) }
            b.convList.addView(cb.root)
        }
    }

    // ---------- buka / tutup percakapan ----------

    fun openChatWithClient(clientId: String, name: String, av: String) {
        val existing = convs.firstOrNull { it.clientId == clientId }
        openConv(existing?.convId ?: "", clientId, name, av)
    }

    fun openConv(convId: String, clientId: String, name: String, av: String) {
        selConv = convId
        activeConvId = if (convId.isBlank() || convId.startsWith("pair:")) UUID.randomUUID().toString() else convId
        selClientId = clientId
        selName = name
        selAv = av.ifBlank { clientAvatar(name) }
        inChat = true
        host.refreshBack()

        b.inboxListView.visibility = View.GONE
        b.chatView.visibility = View.VISIBLE
        b.tvClientName.text = name
        ImageLoader.load(scope, selAv, b.ivClient, fallback = clientAvatar(name))
        b.ivClient.roundCorners(14)

        lastSig = ""
        lastSeenIso = null
        typingStopJob?.cancel()
        hideTyping()
        applyStatus(null)
        b.chatBox.removeAllViews()
        updateQr()

        scope.launch {
            loadMessages(true)
            updateClientStatus()
        }
    }

    fun closeChat() {
        inChat = false
        host.refreshBack()
        typingStopJob?.cancel()
        hideTyping()
        (ctx.getSystemService(InputMethodManager::class.java))
            ?.hideSoftInputFromWindow(b.root.windowToken, 0)
        b.chatView.visibility = View.GONE
        b.inboxListView.visibility = View.VISIBLE
        scope.launch { loadConvs(true) }
    }

    // ---------- pesan ----------

    private suspend fun fetchMessages(): JSONArray? {
        val conv = selConv
        var arr: JSONArray? = null
        if (conv.isNotBlank() && !conv.startsWith("pair:")) {
            arr = SupabaseRest.getArray("messages?select=*&conversation_id=eq.$conv&order=created_at.asc")
        }
        if ((arr == null || arr.length() == 0) && selClientId.isNotBlank()) {
            val c = selClientId
            arr = SupabaseRest.getArray(
                "messages?select=*&or=(and(sender_id.eq.$muid,receiver_id.eq.$c)," +
                        "and(sender_id.eq.$c,receiver_id.eq.$muid))&order=created_at.asc"
            )
        }
        return arr
    }

    /** Dipanggil host tiap 2,5 detik saat ruang chat terbuka. */
    suspend fun pollChat(tick: Int) {
        if (!inChat) return
        loadMessages(false)
        pollTyping()
        if (tick % 6 == 0) updateClientStatus()
    }

    private suspend fun loadMessages(force: Boolean) {
        if (!inChat) return
        val conv = selConv
        val arr = fetchMessages() ?: return
        if (!inChat || selConv != conv) return

        var unreadIncoming = 0
        var readMine = 0
        for (i in 0 until arr.length()) {
            val m = arr.getJSONObject(i)
            if (m.str("sender_id") == muid) {
                if (m.optBoolean("is_read")) readMine++
            } else if (!m.optBoolean("is_read")) unreadIncoming++
        }
        val last = if (arr.length() > 0) arr.getJSONObject(arr.length() - 1) else null
        val sig = "${arr.length()}|${last?.str("id")}|${last?.str("created_at")}|$readMine"
        if (force || sig != lastSig) {
            lastSig = sig
            renderMessages(arr, force)
        }

        if (unreadIncoming > 0 && selClientId.isNotBlank()) {
            SupabaseRest.patch(
                "messages?receiver_id=eq.$muid&sender_id=eq.${selClientId}&is_read=eq.false",
                JSONObject().put("is_read", true)
            )
            convs = convs.map {
                if (it.clientId == selClientId) Conv(it.convId, it.clientId, it.name, it.av, it.lastMsg, it.lastIso, it.isMe, 0) else it
            }
            host.updateInboxBadge(totalUnread)
        }
    }

    private fun isAtBottom(): Boolean {
        val sv = b.chatScroll
        val child = sv.getChildAt(0) ?: return true
        return child.bottom - (sv.height + sv.scrollY) < ctx.dp(80)
    }

    private fun scrollToBottom() {
        b.chatScroll.post { b.chatScroll.smoothScrollTo(0, b.chatBox.height) }
    }

    private fun renderMessages(arr: JSONArray, forceBottom: Boolean) {
        val atBottom = forceBottom || isAtBottom()
        typingAnims.forEach { it.cancel() }
        typingAnims = emptyList()
        typingRow = null
        b.chatBox.removeAllViews()

        if (arr.length() == 0) {
            val tv = TextView(ctx)
            tv.text = "Belum ada pesan. Mulai percakapan dengan klien."
            tv.setTextColor(ctx.getColor(R.color.t_text3))
            tv.textSize = 12f
            tv.gravity = Gravity.CENTER
            tv.setPadding(0, ctx.dp(40), 0, 0)
            b.chatBox.addView(tv)
        }

        val dateFmt = SimpleDateFormat("EEEE, d MMMM yyyy", Locale("id", "ID"))
        val timeFmt = SimpleDateFormat("HH:mm", Locale.getDefault())
        val maxBubble = ctx.resources.displayMetrics.widthPixels - ctx.dp(24 + 36 + 36)
        val myName = mitra.str("nama_lengkap").ifBlank { "A" }
        val myInit = myName.first().uppercaseChar().toString()
        val myAvatar = mitra.str("foto_profil_url")

        var lastDate = ""
        var prevSender = ""
        for (i in 0 until arr.length()) {
            val m = arr.getJSONObject(i)
            val sender = m.str("sender_id")
            val isMe = sender == muid
            m.str("conversation_id").takeIf { it.isNotBlank() }?.let { activeConvId = it }

            val d = Date(isoToMillis(m.str("created_at")) ?: 0L)
            val dateStr = dateFmt.format(d)
            if (dateStr != lastDate) {
                lastDate = dateStr
                val db = ItemChatDateBinding.inflate(host.layoutInflater, b.chatBox, false)
                db.tvDate.text = dateStr
                b.chatBox.addView(db.root)
            }

            val first = prevSender != sender
            prevSender = sender

            val rb = ItemChatMsgBinding.inflate(host.layoutInflater, b.chatBox, false)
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
                rb.avSlotL.visibility = View.GONE
                if (first) {
                    if (myAvatar.isNotBlank()) {
                        ImageLoader.load(scope, myAvatar, rb.avR, fallback = clientAvatar(myName))
                        rb.avR.roundCorners(14)
                    } else {
                        rb.avR.visibility = View.GONE
                        rb.avRInit.visibility = View.VISIBLE
                        rb.avRInit.text = myInit
                        rb.avRInit.roundCorners(14)
                    }
                } else rb.avSlotR.visibility = View.INVISIBLE
            } else {
                rb.tvTick.visibility = View.GONE
                rb.avSlotR.visibility = View.GONE
                if (first) {
                    ImageLoader.load(scope, selAv, rb.avL, fallback = clientAvatar(selName))
                    rb.avL.roundCorners(14)
                } else rb.avSlotL.visibility = View.INVISIBLE
            }
            b.chatBox.addView(rb.root)
        }

        if (typingShown) addTypingRow()
        if (atBottom) scrollToBottom()
    }

    // ---------- kirim ----------

    private fun sendMsg() {
        if (sending || !inChat) return
        val text = b.etMsg.text.toString().trim()
        if (text.isEmpty() || selClientId.isBlank()) return

        sending = true
        b.btnSend.isEnabled = false
        b.btnSend.alpha = 0.6f
        b.etMsg.setText("")
        typingStopJob?.cancel()
        val cid = selClientId

        scope.launch {
            setTyping(cid, false)
            val body = JSONObject()
                .put("sender_id", muid)
                .put("receiver_id", cid)
                .put("lawyer_id", midRaw ?: JSONObject.NULL)
                .put("conversation_id", activeConvId)
                .put("message_text", text)
                .put("is_read", false)
            val r = SupabaseRest.insert("messages", body)
            r.onSuccess {
                if (selConv.isBlank() || selConv.startsWith("pair:")) selConv = activeConvId
                loadMessages(true)
            }.onFailure { e ->
                b.etMsg.setText(text)
                host.toast("error", "Gagal mengirim pesan", e.message ?: "")
            }
            sending = false
            b.btnSend.isEnabled = true
            b.btnSend.alpha = 1f
        }
    }

    private fun clearChat() {
        val cid = selClientId
        if (cid.isBlank()) return
        ctx.laiConfirm(
            type = LaiType.DANGER,
            title = "Hapus Riwayat Chat",
            message = "Semua pesan dengan <strong>${esc(selName)}</strong> akan dihapus permanen.",
            confirmText = "Ya, Hapus Semua",
            cancelText = "Batal"
        ) {
            scope.launch {
                SupabaseRest.delete(
                    "messages?or=(and(sender_id.eq.$muid,receiver_id.eq.$cid)," +
                            "and(sender_id.eq.$cid,receiver_id.eq.$muid))"
                )
                loadMessages(true)
                host.toast("info", "Riwayat chat dihapus")
            }
        }
    }

    // ---------- template balasan ----------

    private fun buildQr() {
        for (t in templates) {
            val chip = host.layoutInflater.inflate(R.layout.item_filter_chip, b.qrRow, false) as TextView
            chip.text = t
            chip.isAllCaps = false
            chip.letterSpacing = 0f
            chip.setTextColor(ctx.getColor(R.color.t_text2))
            chip.setOnClickListener {
                b.etMsg.setText(t)
                b.etMsg.setSelection(t.length)
                b.etMsg.requestFocus()
            }
            b.qrRow.addView(chip)
        }
    }

    private fun updateQr() {
        val show = inChat && b.etMsg.hasFocus() && b.etMsg.text.isNullOrEmpty()
        b.qrBar.visibility = if (show) View.VISIBLE else View.GONE
    }

    // ---------- mengetik & status klien ----------

    private fun notifyTyping() {
        val cid = selClientId
        if (!inChat || cid.isBlank()) return
        typingStopJob?.cancel()
        val now = System.currentTimeMillis()
        if (now - lastTypingSent > 1200) {
            lastTypingSent = now
            scope.launch { setTyping(cid, true) }
        }
        typingStopJob = scope.launch {
            delay(2500)
            setTyping(cid, false)
        }
    }

    private suspend fun setTyping(cid: String, flag: Boolean) {
        SupabaseRest.insert(
            "typing_status",
            JSONObject().put("user_id", muid).put("target_id", cid)
                .put("is_typing", flag).put("updated_at", nowIso()),
            upsertOn = "user_id,target_id"
        )
    }

    private suspend fun pollTyping() {
        val cid = selClientId
        if (cid.isBlank()) return
        val arr = SupabaseRest.getArray(
            "typing_status?select=is_typing,updated_at&user_id=eq.$cid&target_id=eq.$muid&limit=1"
        ) ?: return
        if (!inChat || selClientId != cid) return
        val row = arr.optJSONObject(0)
        val fresh = row?.let { r ->
            isoToMillis(r.str("updated_at"))?.let { System.currentTimeMillis() - it < 15_000 } ?: true
        } ?: false
        if (row != null && row.optBoolean("is_typing") && fresh) showTyping() else hideTyping()
    }

    private fun showTyping() {
        if (typingShown) return
        typingShown = true
        b.tvClientStatus.visibility = View.GONE
        b.tvClientTyping.visibility = View.VISIBLE
        val atBottom = isAtBottom()
        addTypingRow()
        if (atBottom) scrollToBottom()
    }

    private fun addTypingRow() {
        val tb = ItemChatTypingBinding.inflate(host.layoutInflater, b.chatBox, false)
        ImageLoader.load(scope, selAv, tb.avTyping, fallback = clientAvatar(selName))
        tb.avTyping.roundCorners(14)
        val d = ctx.dp(5).toFloat()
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
        b.tvClientTyping.visibility = View.GONE
        b.tvClientStatus.visibility = View.VISIBLE
        applyStatus(lastSeenIso)
    }

    private suspend fun updateClientStatus() {
        val cid = selClientId
        if (cid.isBlank()) return
        val arr = SupabaseRest.getArray("profiles?select=last_seen&id=eq.$cid")
        if (!inChat || selClientId != cid) return
        applyStatus(arr?.optJSONObject(0)?.str("last_seen")?.takeIf { it.isNotBlank() })
    }

    private fun applyStatus(lastSeen: String?) {
        lastSeenIso = lastSeen
        if (typingShown) return
        val ts = lastSeen?.let { isoToMillis(it) }
        val color: Int
        val text: String
        if (ts == null) {
            color = ctx.getColor(R.color.t_text3)
            text = "● Offline"
        } else {
            val diff = System.currentTimeMillis() - ts
            when {
                diff < 3 * 60_000L -> {
                    color = 0xFF10B981.toInt()
                    text = "● Online & Aktif"
                }
                diff < 30 * 60_000L -> {
                    color = 0xFFF59E0B.toInt()
                    text = "● ${diff / 60_000}m lalu"
                }
                else -> {
                    color = ctx.getColor(R.color.t_text3)
                    val hrs = diff / 3_600_000
                    text = if (hrs > 0) "● ${hrs}j lalu" else "● Offline"
                }
            }
        }
        b.clientDot.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(color)
            setStroke(ctx.dp(2), ctx.getColor(R.color.t_bg_sidebar))
        }
        b.tvClientStatus.text = text
        b.tvClientStatus.setTextColor(color)
    }

    fun onDestroy() {
        typingAnims.forEach { it.cancel() }
        typingStopJob?.cancel()
    }
}
