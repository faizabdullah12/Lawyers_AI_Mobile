package app.project.aplkelompok

import android.content.Context
import android.content.res.ColorStateList
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatDialog
import androidx.core.widget.doOnTextChanged
import app.project.aplkelompok.databinding.DialogKasusDetailBinding
import app.project.aplkelompok.databinding.FragmentDashboardMitraBinding
import app.project.aplkelompok.databinding.ItemDetailBlockBinding
import app.project.aplkelompok.databinding.ItemKasusBinding
import app.project.aplkelompok.databinding.ItemStateBinding
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.json.JSONObject

/** Tab Kasus dashboard advokat: daftar kasus klien, ambil/selesaikan/tutup, catatan internal. */
class MitraKasusController(
    private val ctx: Context,
    private val b: FragmentDashboardMitraBinding,
    private val host: DashboardMitraFragment,
    private val scope: CoroutineScope,
    private val mitra: JSONObject
) {
    private val mid: String = mitra.str("id")
    private val midRaw: Any? = mitra.opt("id")
    private val namaMitra: String = mitra.str("nama_lengkap")

    private class Kasus(
        val id: String, val userId: String, val query: String, val topik: String,
        val kronologi: String, val response: String, val hasil: String, val pasal: String,
        val category: String, val createdAt: String,
        var status: String, var assignedId: String, var lawyerName: String, var catatan: String,
        val clientName: String, val clientAv: String
    )

    private var all: List<Kasus> = emptyList()
    private var filter = "semua"
    private var loaded = false
    private val knownIds = HashSet<String>()
    private val chips = LinkedHashMap<String, TextView>()
    private val filters = listOf(
        "semua" to "Semua", "menunggu" to "Menunggu", "sedang_ditangani" to "Sedang Ditangani",
        "selesai" to "Selesai", "ditutup" to "Ditutup"
    )

    init {
        for ((key, label) in filters) {
            val chip = host.layoutInflater.inflate(R.layout.item_filter_chip, b.kfRow, false) as TextView
            chip.text = label
            styleChip(chip, key == filter)
            chip.setOnClickListener {
                filter = key
                chips.forEach { (k, c) -> styleChip(c, k == key) }
                render()
            }
            chips[key] = chip
            b.kfRow.addView(chip)
        }
        b.etKasusSearch.setOnFocusChangeListener { _, f -> b.kasusSearchBar.isActivated = f }
        b.etKasusSearch.doOnTextChanged { _, _, _, _ -> render() }
        b.btnRefreshKasus.setOnClickListener {
            b.btnRefreshKasus.animate().rotationBy(360f).setDuration(600).start()
            scope.launch { load(false) }
        }
    }

    private fun styleChip(chip: TextView, active: Boolean) {
        chip.isActivated = active
        chip.setTextColor(ctx.getColor(if (active) R.color.white else R.color.t_text3))
    }

    // ---------- data ----------

    suspend fun load(silent: Boolean) {
        val data = SupabaseRest.getArray("riwayat_konsultasi?select=*&order=created_at.desc")
        if (data == null) {
            if (!silent) showMessage("Gagal memuat kasus")
            return
        }

        val userIds = (0 until data.length()).map { data.getJSONObject(it).str("user_id") }
            .filter { it.isNotBlank() }.distinct()
        val pMap = HashMap<String, JSONObject>()
        if (userIds.isNotEmpty()) {
            SupabaseRest.getArray(
                "profiles?select=id,full_name,avatar_url&id=in.(${userIds.joinToString(",")})"
            )?.let { a -> for (i in 0 until a.length()) a.getJSONObject(i).let { pMap[it.str("id")] = it } }
        }

        val list = (0 until data.length()).map { i ->
            val r = data.getJSONObject(i)
            val p = pMap[r.str("user_id")]
            val name = p?.str("full_name").orEmpty().ifBlank { "Klien" }
            Kasus(
                id = r.str("id"), userId = r.str("user_id"), query = r.str("query"),
                topik = r.str("topik_kasus"), kronologi = r.str("kronologi"),
                response = r.str("response"), hasil = r.str("hasil_analisis"),
                pasal = r.str("pasal_terkait"), category = r.str("category").ifBlank { "Umum" },
                createdAt = r.str("created_at"),
                status = r.str("handling_status").ifBlank { "menunggu" },
                assignedId = r.str("assigned_lawyer_id"), lawyerName = r.str("lawyer_name"),
                catatan = r.str("catatan_advokat"),
                clientName = name, clientAv = p?.str("avatar_url").orEmpty().ifBlank { clientAvatar(name) }
            )
        }

        if (loaded && silent) {
            val fresh = list.filter { it.id !in knownIds && it.status == "menunggu" }
            if (fresh.isNotEmpty()) {
                host.toast("info", "📋 Kasus Baru", "${fresh.size} kasus baru menunggu ditangani")
            }
        }
        knownIds.clear()
        list.forEach { knownIds.add(it.id) }
        loaded = true
        all = list
        updateStats()
        render()
    }

    private fun updateStats() {
        val menunggu = all.count { it.status == "menunggu" }
        b.statTotal.text = all.size.toString()
        b.statMenunggu.text = menunggu.toString()
        b.statDitangani.text = all.count { it.status == "sedang_ditangani" && it.assignedId == mid }.toString()
        b.statSelesai.text = all.count { it.status == "selesai" }.toString()
        host.updateKasusBadge(menunggu)

        chips["semua"]?.text = "Semua (${all.size})"
        chips["menunggu"]?.text = "Menunggu ($menunggu)"
        chips["sedang_ditangani"]?.text = "Sedang Ditangani (${all.count { it.status == "sedang_ditangani" }})"
        chips["selesai"]?.text = "Selesai (${all.count { it.status == "selesai" }})"
        chips["ditutup"]?.text = "Ditutup (${all.count { it.status == "ditutup" }})"
    }

    // ---------- tampilan daftar ----------

    private fun showMessage(msg: String) {
        b.kasusList.removeAllViews()
        val s = ItemStateBinding.inflate(host.layoutInflater, b.kasusList, false)
        s.stateIconBox.visibility = View.VISIBLE
        s.stateIconBox.tint(ctx.getColor(R.color.t_bg_input))
        s.stateIcon.setImageResource(R.drawable.ic_folder_open)
        s.stateIcon.imageTintList = ColorStateList.valueOf(ctx.getColor(R.color.t_text3))
        s.stateTitle.text = msg
        s.stateTitle.setTextColor(ctx.getColor(R.color.t_text3))
        s.stateMsg.visibility = View.GONE
        b.kasusList.addView(s.root)
    }

    private fun render() {
        val q = b.etKasusSearch.text.toString().lowercase().trim()
        var list = all
        if (filter != "semua") list = list.filter { it.status == filter }
        if (q.isNotEmpty()) {
            list = list.filter {
                it.query.lowercase().contains(q) || it.topik.lowercase().contains(q) ||
                        it.clientName.lowercase().contains(q) || it.category.lowercase().contains(q)
            }
        }
        if (list.isEmpty()) {
            showMessage(if (all.isEmpty()) "Belum ada kasus masuk" else "Tidak ada kasus yang cocok")
            return
        }

        b.kasusList.removeAllViews()
        val lpBtn = { first: Boolean ->
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                .apply { if (!first) marginStart = ctx.dp(8) }
        }
        for (k in list) {
            val kb = ItemKasusBinding.inflate(host.layoutInflater, b.kasusList, false)
            val st = kStatus(k.status)
            val mine = mid.isNotBlank() && k.assignedId == mid

            kb.kBar.setBackgroundColor(st.color)
            ImageLoader.load(scope, k.clientAv, kb.kAvatar, fallback = clientAvatar(k.clientName))
            kb.kAvatar.roundCorners(10)
            kb.kName.text = k.clientName
            kb.kMeta.text = "${k.category} · ${mFmtDate(k.createdAt)}" + if (mine) " · ✓ Anda" else ""
            kb.kBadge.text = st.label
            kb.kBadge.setTextColor(st.color)
            kb.kBadge.tint((0x1F shl 24) or (st.color and 0xFFFFFF))
            kb.kTitle.text = k.topik.ifBlank { k.query.take(100) }
            kb.kContent.text = k.kronologi.ifBlank { k.query }.take(160)
            if (k.catatan.isNotBlank()) {
                kb.kNoteBox.visibility = View.VISIBLE
                kb.kNote.text = k.catatan
            }

            val rowA = statusButtons(k, mine)
            rowA.forEachIndexed { i, v -> kb.kActA.addView(v, lpBtn(i == 0)) }
            if (rowA.isEmpty()) kb.kActA.visibility = View.GONE

            kb.kActB.addView(ctx.kbtn("Detail", R.drawable.ic_note, 0xFF60A5FA.toInt()) { showDetail(k) }, lpBtn(true))
            if (k.userId.isNotBlank()) {
                kb.kActB.addView(
                    ctx.kbtn("Chat Klien", R.drawable.ic_chat, 0xFF34D399.toInt()) { openChat(k) },
                    lpBtn(false)
                )
            }
            b.kasusList.addView(kb.root)
        }
    }

    private fun statusButtons(k: Kasus, mine: Boolean, after: () -> Unit = {}): List<View> = when (k.status) {
        "menunggu" -> listOf(
            ctx.kbtn("Tangani", R.drawable.ic_alert_success, 0xFFFBBF24.toInt()) {
                after(); updateStatus(k, "sedang_ditangani")
            }
        )
        "sedang_ditangani" -> if (mine) listOf(
            ctx.kbtn("Selesai", R.drawable.ic_check, 0xFF34D399.toInt()) { after(); updateStatus(k, "selesai") },
            ctx.kbtn("Tutup", R.drawable.ic_close, 0xFFF87171.toInt()) { after(); updateStatus(k, "ditutup") }
        ) else emptyList()
        else -> if (mine) listOf(
            ctx.kbtn("Buka Kembali", R.drawable.ic_refresh, 0xFF94A3B8.toInt()) {
                after(); updateStatus(k, "sedang_ditangani")
            }
        ) else emptyList()
    }

    private fun openChat(k: Kasus) {
        host.switchTab("inbox")
        host.inbox.openChatWithClient(k.userId, k.clientName, k.clientAv)
    }

    // ---------- ubah status ----------

    private fun updateStatus(k: Kasus, newStatus: String) {
        scope.launch {
            val body = JSONObject().put("handling_status", newStatus)
            if (newStatus == "sedang_ditangani") {
                body.put("assigned_lawyer_id", midRaw ?: JSONObject.NULL).put("lawyer_name", namaMitra)
            }
            val r = SupabaseRest.update("riwayat_konsultasi?id=eq.${k.id}", body)
            r.onSuccess {
                k.status = newStatus
                if (newStatus == "sedang_ditangani") {
                    k.assignedId = mid
                    k.lawyerName = namaMitra
                }
                updateStats()
                render()
                host.toast(
                    "success",
                    when (newStatus) {
                        "sedang_ditangani" -> "Kasus Anda tangani"
                        "selesai" -> "Kasus ditandai selesai"
                        else -> "Kasus ditutup"
                    }
                )
            }.onFailure { e ->
                host.toast("error", "Gagal memperbarui kasus", e.message ?: "")
                load(true)
            }
        }
    }

    // ---------- detail kasus ----------

    private fun addBlock(body: LinearLayout, label: String, text: String, color: Int) {
        if (text.isBlank()) return
        val ib = ItemDetailBlockBinding.inflate(host.layoutInflater, body, false)
        ib.detLabel.text = label
        ib.detLabel.setTextColor(color)
        ib.detText.text = text
        body.addView(ib.root)
    }

    private fun showDetail(k: Kasus) {
        val dialog = AppCompatDialog(ctx, R.style.Theme_LawyersAI_Dialog)
        val d = DialogKasusDetailBinding.inflate(host.layoutInflater)
        dialog.setContentView(d.root)
        dialog.window?.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        dialog.window?.setDimAmount(0.65f)
        dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        d.card.layoutParams.width = ctx.dialogWidth(440, 14)

        val st = kStatus(k.status)
        d.dTitle.text = "Detail Kasus"
        d.dDate.text = "${k.clientName} · ${mFmtDate(k.createdAt)}"
        d.dBadge.text = st.label
        d.dBadge.setTextColor(st.color)
        d.dBadge.tint((0x1F shl 24) or (st.color and 0xFFFFFF))
        d.dClose.setOnClickListener { dialog.dismiss() }

        addBlock(d.dBody, "Pertanyaan Klien", k.query, 0xFF60A5FA.toInt())
        addBlock(d.dBody, "Topik Kasus", k.topik, 0xFFA78BFA.toInt())
        addBlock(d.dBody, "Kronologi", k.kronologi, 0xFF22D3EE.toInt())
        addBlock(d.dBody, "Analisis AI", k.hasil.ifBlank { k.response }, 0xFF34D399.toInt())
        addBlock(d.dBody, "Pasal Terkait", k.pasal, 0xFFFBBF24.toInt())

        d.dCatatan.setText(k.catatan)
        d.dCatatan.setOnFocusChangeListener { v, f -> v.isActivated = f }
        d.dSaveNote.setOnClickListener {
            val text = d.dCatatan.text.toString().trim()
            scope.launch {
                val r = SupabaseRest.update(
                    "riwayat_konsultasi?id=eq.${k.id}",
                    JSONObject().put("catatan_advokat", text)
                )
                r.onSuccess {
                    k.catatan = text
                    render()
                    host.toast("success", "Catatan disimpan")
                }.onFailure { e -> host.toast("error", "Gagal menyimpan catatan", e.message ?: "") }
            }
        }

        // tombol aksi di bawah dialog
        val mine = mid.isNotBlank() && k.assignedId == mid
        val footer = d.dFooter
        statusButtons(k, mine) { dialog.dismiss() }.forEach { btn ->
            val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            lp.bottomMargin = ctx.dp(8)
            footer.addView(btn, lp)
        }
        if (k.userId.isNotBlank()) {
            val chat = ctx.kbtn("Chat Klien", R.drawable.ic_chat, 0xFF34D399.toInt()) {
                dialog.dismiss()
                openChat(k)
            }
            footer.addView(chat, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        if (footer.childCount == 0) footer.visibility = View.GONE

        dialog.show()
    }
}
