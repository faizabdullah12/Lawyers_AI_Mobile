package app.project.aplkelompok

import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Typeface
import android.os.Bundle
import android.text.Spannable
import android.text.SpannableString
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.view.View
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.content.ContextCompat
import androidx.core.text.HtmlCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import app.project.aplkelompok.databinding.FragmentDashboardBinding
import app.project.aplkelompok.databinding.ItemCategoryBinding
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

/** Halaman Beranda (setara index.html). */
class DashboardFragment : Fragment(R.layout.fragment_dashboard) {

    data class NotifItem(
        val id: String,
        val type: String,
        val icon: Int,
        val iconBg: Int,
        val iconFg: Int,
        val title: String,
        val body: String,
        val time: String,
        val unread: Boolean,
        val createdAt: String,
        val target: String
    )

    private data class Cat(val key: String, val label: String, val icon: Int, val fg: Int, val bg: Int)

    private val cats = listOf(
        Cat("pidana", "Pidana", R.drawable.ic_cat_gavel, 0xFFF87171.toInt(), 0x1AEF4444),
        Cat("perdata", "Perdata", R.drawable.ic_cat_doc, 0xFF60A5FA.toInt(), 0x1A3B82F6),
        Cat("keluarga", "Keluarga", R.drawable.ic_home, 0xFFA78BFA.toInt(), 0x1A8B5CF6),
        Cat("ite", "Cyber / ITE", R.drawable.ic_shield, 0xFF22D3EE.toInt(), 0x1A06B6D4),
        Cat("kerja", "Ketenagakerjaan", R.drawable.ic_cat_build, 0xFFFB923C.toInt(), 0x1AF97316),
        Cat("tanah", "Pertanahan", R.drawable.ic_cat_place, 0xFF34D399.toInt(), 0x1A10B981),
        Cat("bisnis", "Bisnis", R.drawable.ic_cat_work, 0xFF818CF8.toInt(), 0x1A6366F1),
        Cat("pajak", "Pajak", R.drawable.ic_cat_receipt, 0xFFFBBF24.toInt(), 0x1AF59E0B),
        Cat("haki", "HAKI", R.drawable.ic_cat_copyright, 0xFFF472B6.toInt(), 0x1AEC4899),
        Cat("imigrasi", "Imigrasi", R.drawable.ic_cat_flight, 0xFF94A3B8.toInt(), 0x1A64748B)
    )

    private var _b: FragmentDashboardBinding? = null
    private val b get() = _b!!
    private val main get() = requireActivity() as MainActivity

    private var isMitra = false
    private var mitraStatus = ""
    private var notifs: List<NotifItem> = emptyList()
    private var readIds: MutableSet<String> = mutableSetOf()
    private var skipNextResume = true

    // ---------- lifecycle ----------

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        _b = FragmentDashboardBinding.bind(view)
        readIds = AppPrefs.readNotifs(requireContext())

        setupHeader()
        setupHero()
        buildCategories()
        setupActionCards()
        setupAbout()
        loadData()
    }

    override fun onResume() {
        super.onResume()
        if (skipNextResume) {
            skipNextResume = false
            return
        }
        // pengganti realtime: segarkan notifikasi saat kembali ke halaman ini
        refreshNotifications()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _b = null
    }

    // ---------- UI statis ----------

    private fun isNight() =
        (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
                Configuration.UI_MODE_NIGHT_YES

    private fun setupHeader() {
        val ctx = requireContext()
        b.btnMenu.setOnClickListener { main.openDrawer() }

        // toggle tema (setara .theme-toggle)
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

        b.btnBell.setOnClickListener { showNotifPanel() }
        b.btnLogout.setOnClickListener { main.confirmLogout() }

        setGreeting("Sultan")
    }

    private fun setGreeting(name: String) {
        val prefix = "Halo, "
        val s = SpannableString("$prefix$name 👋")
        s.setSpan(
            ForegroundColorSpan(0xFF60A5FA.toInt()),
            prefix.length, prefix.length + name.length,
            Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
        )
        b.tvGreeting.text = s
    }

    private fun setupHero() {
        b.heroBtnAi.setOnClickListener { main.showPage("konsultasi") }
        b.heroBtnMitra.setOnClickListener { main.showPage("mitra") }
    }

    private fun buildCategories() {
        for (c in cats) {
            val cb = ItemCategoryBinding.inflate(layoutInflater, b.catRow, false)
            cb.catLabel.text = c.label
            cb.catIcon.setImageResource(c.icon)
            cb.catIcon.imageTintList = ColorStateList.valueOf(c.fg)
            cb.catIconBox.tint(c.bg)
            cb.catCard.setOnClickListener { main.showPage("konsultasi", c.key) }
            b.catRow.addView(cb.root)
        }
    }

    private fun setupActionCards() {
        b.cardArsip.setOnClickListener { main.showPage("arsip") }
        b.cardInbox.setOnClickListener { main.showPage("chat") }
        b.btnUpgrade.setOnClickListener { main.showPage("upgrade") }
        b.cardMitra.setOnClickListener {
            if (isMitra && mitraStatus == "verified") main.showPage("dashboard-mitra")
            else main.showPage("daftar-mitra")
        }
    }

    private fun setupAbout() {
        val ctx = requireContext()

        val title = SpannableString("Tentang LawyersAI")
        val ai = title.length - 2
        title.setSpan(
            ForegroundColorSpan(ctx.getColor(R.color.t_accent)),
            ai, title.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
        )
        b.tvAboutTitle.text = title

        val sp = SpannableStringBuilder(
            HtmlCompat.fromHtml(
                "Platform yang menggabungkan <b>kecerdasan buatan</b> dengan keahlian hukum " +
                        "manusia untuk transparansi dan akurasi tinggi.",
                HtmlCompat.FROM_HTML_MODE_LEGACY
            )
        )
        sp.getSpans(0, sp.length, StyleSpan::class.java)
            .filter { it.style == Typeface.BOLD }
            .forEach {
                sp.setSpan(
                    ForegroundColorSpan(ctx.getColor(R.color.t_text2)),
                    sp.getSpanStart(it), sp.getSpanEnd(it), Spannable.SPAN_EXCLUSIVE_EXCLUSIVE
                )
            }
        b.tvAbout.text = sp
    }

    // ---------- data (setara fetchDashboardData) ----------

    private fun loadData() {
        val uid = SessionManager(requireContext()).userId()
        if (uid.isNullOrEmpty()) {
            b.loadOverlay.visibility = View.GONE
            return
        }

        viewLifecycleOwner.lifecycleScope.launch {
            val profD = async { SupabaseRest.getArray("profiles?select=*&id=eq.$uid") }
            val mitraD = async {
                SupabaseRest.getArray("mitra_ahli?select=id,status_verifikasi&user_id=eq.$uid")
            }
            val aiD = async { SupabaseRest.count("riwayat_konsultasi?select=id&user_id=eq.$uid") }
            val msgD = async { SupabaseRest.count("messages?select=id&sender_id=eq.$uid") }
            val unreadD = async {
                SupabaseRest.count("messages?select=id&receiver_id=eq.$uid&is_read=eq.false")
            }
            val notifD = async { fetchNotifications(uid) }

            val profile = profD.await()?.optJSONObject(0)
            val mitra = mitraD.await()?.optJSONObject(0)
            val aiCount = aiD.await() ?: 0
            val msgCount = msgD.await() ?: 0
            val unread = unreadD.await() ?: 0
            notifs = notifD.await()

            val nb = _b ?: return@launch

            if (mitra != null) {
                isMitra = true
                mitraStatus = mitra.str("status_verifikasi")
            }

            nb.tvStatChat.text = aiCount.toString()
            nb.tvStatMsg.text = msgCount.toString()

            var name = "Sultan"
            if (profile != null) {
                name = profile.str("full_name").ifBlank { "Sultan" }.split(" ")[0]
                setGreeting(name)
                if (profile.optBoolean("is_premium")) applyPremium(nb)
            }
            applyMitraCard(nb)

            if (unread > 0) {
                nb.tvInboxUnread.text = if (unread > 9) "9+" else unread.toString()
                nb.tvInboxUnread.visibility = View.VISIBLE
            } else {
                nb.tvInboxUnread.visibility = View.GONE
            }
            renderBadge()

            // sembunyikan loading
            nb.loadOverlay.animate().alpha(0f).setDuration(400).withEndAction {
                _b?.loadOverlay?.visibility = View.GONE
            }.start()

            // toast selamat datang (sekali per sesi aplikasi)
            if (!main.welcomed) {
                main.welcomed = true
                delay(900)
                if (isAdded) {
                    main.toast("info", "Selamat datang, $name!", "Sistem AI siap membantu kasus hukum kamu.", 5000)
                }
            }
        }
    }

    private fun applyPremium(nb: FragmentDashboardBinding) {
        val ctx = requireContext()
        val gold = 0xFFF59E0B.toInt()

        nb.tvMemberTag.text = "PRO Sultan"
        nb.tvMemberTag.setBackgroundResource(R.drawable.bg_pill_member_pro)
        nb.tvMemberTag.setTextColor(gold)
        ContextCompat.getDrawable(ctx, R.drawable.ic_crown)?.mutate()?.let { d ->
            d.setTint(gold)
            d.setBounds(0, 0, ctx.dp(10), ctx.dp(10))
            nb.tvMemberTag.setCompoundDrawablesRelative(d, null, null, null)
        }

        nb.tvStatPlan.text = "PRO Sultan"
        nb.btnUpgrade.text = "Aktif ✓"
        nb.btnUpgrade.isEnabled = false
        nb.btnUpgrade.alpha = 0.6f
    }

    private fun applyMitraCard(nb: FragmentDashboardBinding) {
        if (!isMitra) return
        nb.tvMitraLabel.text = "Status Mitra"
        nb.tvMitraTitle.text = "Mitra Ahli"
        nb.tvMitraDesc.text = "Cek dashboard & kasus"
        nb.ivMitra.setImageResource(R.drawable.ic_alert_success)
    }

    // ---------- notifikasi ----------

    private suspend fun fetchNotifications(uid: String): List<NotifItem> {
        val list = mutableListOf<NotifItem>()

        SupabaseRest.getArray(
            "messages?select=id,message_text,created_at&receiver_id=eq.$uid" +
                    "&is_read=eq.false&order=created_at.desc&limit=5"
        )?.let { arr ->
            for (i in 0 until arr.length()) {
                val m = arr.getJSONObject(i)
                list += NotifItem(
                    id = "msg_${m.str("id")}",
                    type = "unread",
                    icon = R.drawable.ic_chat,
                    iconBg = 0x263B82F6,
                    iconFg = 0xFF60A5FA.toInt(),
                    title = "Pesan baru dari Advokat",
                    body = m.str("message_text").take(60),
                    time = timeAgo(m.str("created_at")),
                    unread = true,
                    createdAt = m.str("created_at"),
                    target = "chat"
                )
            }
        }

        SupabaseRest.getArray(
            "riwayat_konsultasi?select=id,query,category,created_at&user_id=eq.$uid" +
                    "&order=created_at.desc&limit=3"
        )?.let { arr ->
            for (i in 0 until arr.length()) {
                val r = arr.getJSONObject(i)
                val id = "ai_${r.str("id")}"
                list += NotifItem(
                    id = id,
                    type = "success",
                    icon = R.drawable.ic_robot,
                    iconBg = 0x2610B981,
                    iconFg = 0xFF34D399.toInt(),
                    title = "Konsultasi AI — ${r.str("category").ifBlank { "Umum" }}",
                    body = r.str("query").take(60),
                    time = timeAgo(r.str("created_at")),
                    unread = id !in readIds,
                    createdAt = r.str("created_at"),
                    target = "arsip"
                )
            }
        }
        return list.sortedByDescending { it.createdAt }
    }

    private fun refreshNotifications() {
        val uid = SessionManager(requireContext()).userId() ?: return
        viewLifecycleOwner.lifecycleScope.launch {
            val fresh = fetchNotifications(uid)
            if (_b == null) return@launch
            notifs = fresh
            renderBadge()
            main.refreshInboxBadge()
        }
    }

    private fun isRead(n: NotifItem) = !n.unread || n.id in readIds

    private fun renderBadge() {
        val count = notifs.count { !isRead(it) }
        if (count > 0) {
            b.tvNotifBadge.text = if (count > 9) "9+" else count.toString()
            b.tvNotifBadge.visibility = View.VISIBLE
        } else {
            b.tvNotifBadge.visibility = View.GONE
        }
    }

    private fun showNotifPanel() {
        NotifDialog(
            requireContext(), notifs,
            isRead = { isRead(it) },
            onItemClick = { n ->
                readIds.add(n.id)
                AppPrefs.saveReadNotifs(requireContext(), readIds)
                renderBadge()
                main.showPage(n.target)
            },
            onMarkAll = { markAllRead() }
        ).show()
    }

    private fun markAllRead() {
        notifs.forEach { readIds.add(it.id) }
        AppPrefs.saveReadNotifs(requireContext(), readIds)
        renderBadge()

        val uid = SessionManager(requireContext()).userId() ?: return
        viewLifecycleOwner.lifecycleScope.launch {
            SupabaseRest.patch(
                "messages?receiver_id=eq.$uid&is_read=eq.false",
                JSONObject().put("is_read", true)
            )
            main.refreshInboxBadge()
            _b?.tvInboxUnread?.visibility = View.GONE
            main.toast("success", "Semua notifikasi ditandai dibaca")
        }
    }

    // ---------- util waktu ----------

    private fun timeAgo(iso: String): String {
        val t = runCatching {
            SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US).apply {
                timeZone = TimeZone.getTimeZone("UTC")
            }.parse(iso.take(19))?.time
        }.getOrNull() ?: return ""

        val diff = (System.currentTimeMillis() - t) / 1000
        return when {
            diff < 60 -> "Baru saja"
            diff < 3600 -> "${diff / 60} menit lalu"
            diff < 86400 -> "${diff / 3600} jam lalu"
            else -> "${diff / 86400} hari lalu"
        }
    }
}