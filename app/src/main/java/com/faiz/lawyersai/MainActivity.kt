package com.faiz.lawyersai

import android.content.Intent
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.View
import android.widget.LinearLayout
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.GravityCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.faiz.lawyersai.databinding.ActivityMainBinding
import com.faiz.lawyersai.databinding.ItemNavBinding
import com.faiz.lawyersai.databinding.ItemToastBinding
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.net.URLEncoder

/**
 * Cangkang aplikasi: sidebar (drawer) + satu halaman aktif (fragment).
 * Semua halaman berikutnya (Chat AI, Mitra, Chat, Arsip, ...) menjadi fragment di sini
 * sehingga sidebar, toast, dan sesi dipakai bersama.
 */
class MainActivity : AppCompatActivity() {

    private lateinit var b: ActivityMainBinding
    private lateinit var session: SessionManager

    private var currentKey = "beranda"
    private val navViews = mutableMapOf<String, ItemNavBinding>()

    /** Toast selamat datang cukup sekali per sesi aplikasi. */
    var welcomed = false

    private data class Nav(val key: String, val label: String, val icon: Int)

    private val navs = listOf(
        Nav("beranda", "Beranda", R.drawable.ic_home),
        Nav("konsultasi", "Chat AI", R.drawable.ic_robot),
        Nav("mitra", "Partner Ahli", R.drawable.ic_person),
        Nav("chat", "Chat Konsultasi", R.drawable.ic_chat),
        Nav("arsip", "Arsip Kasus", R.drawable.ic_folder_open),
        Nav("upgrade", "Upgrade PRO", R.drawable.ic_crown)
    )

    // ---------- lifecycle ----------

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        session = SessionManager(this)
        if (!session.isLoggedIn()) {
            goLogin()
            return
        }

        // Android 15+ menggambar app di bawah status bar; sisakan ruang untuk status bar, navigasi, dan keyboard
        WindowCompat.setDecorFitsSystemWindows(window, false)
        b = ActivityMainBinding.inflate(layoutInflater)
        setContentView(b.root)
        ViewCompat.setOnApplyWindowInsetsListener(b.root) { _, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime()
            )
            // Padding dipasang di isi halaman & sidebar, BUKAN di DrawerLayout
            // (DrawerLayout memotong anaknya kalau punya padding).
            b.mainContainer.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            b.sidebar.root.setPadding(0, bars.top, 0, bars.bottom)
            insets
        }

        styleSystemBars()
        b.drawer.setScrimColor(0xA6000000.toInt())

        buildNav()
        b.sidebar.sbPremium.setOnClickListener { showPage("upgrade") }
        b.sidebar.sbProfile.setOnClickListener { showPage("profile") }
        b.sidebar.sbAvatar.roundCorners(10)

        // sesi habis (refresh token ditolak) -> kembali ke login
        SupabaseRest.onUnauthorized = { runOnUiThread { goLogin(clearSession = true) } }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                when {
                    b.drawer.isDrawerOpen(GravityCompat.START) -> b.drawer.closeDrawers()
                    currentKey == "profil-advokat" -> showPage("mitra")
                    currentKey != "beranda" -> showPage("beranda")
                    else -> {
                        isEnabled = false
                        onBackPressedDispatcher.onBackPressed()
                    }
                }
            }
        })

        if (savedInstanceState == null) {
            showPage("beranda")
        } else {
            currentKey = savedInstanceState.getString("key") ?: "beranda"
            welcomed = savedInstanceState.getBoolean("welcomed", false)
            updateNavActive()
        }

        loadSidebarUser()
        refreshInboxBadge()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString("key", currentKey)
        outState.putBoolean("welcomed", welcomed)
    }

    override fun onDestroy() {
        super.onDestroy()
        SupabaseRest.onUnauthorized = null
    }

    // ---------- tampilan ----------

    private fun styleSystemBars() {
        val night = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
                Configuration.UI_MODE_NIGHT_YES
        window.statusBarColor = getColor(R.color.t_bg_base)
        window.navigationBarColor = getColor(R.color.t_bg_base)
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = !night
            isAppearanceLightNavigationBars = !night
        }
    }

    fun openDrawer() = b.drawer.openDrawer(GravityCompat.START)

    // ---------- navigasi ----------

    private fun buildNav() {
        navs.forEach { n ->
            val nb = ItemNavBinding.inflate(layoutInflater, b.sidebar.sidebarNav, false)
            nb.navLabel.text = n.label
            nb.navIcon.setImageResource(n.icon)
            nb.navItem.setOnClickListener { showPage(n.key) }
            b.sidebar.sidebarNav.addView(nb.root)
            navViews[n.key] = nb
        }
    }

    private fun updateNavActive() {
        // halaman profil advokat tetap menandai menu Partner Ahli
        val activeKey = if (currentKey == "profil-advokat") "mitra" else currentKey
        navViews.forEach { (key, nb) ->
            if (key == "advokat") return@forEach
            val active = key == activeKey
            nb.navItem.isActivated = active
            nb.navIconBox.isActivated = active
            val color = getColor(if (active) R.color.t_accent else R.color.t_text3)
            nb.navLabel.setTextColor(color)
            nb.navIcon.imageTintList = ColorStateList.valueOf(color)
        }
    }

    fun showPage(key: String, arg: String? = null) {
        currentKey = if (key == "advokat") "dashboard-mitra" else key

        val fragment: Fragment = when (currentKey) {
            "beranda" -> DashboardFragment()
            "konsultasi" -> KonsultasiFragment.newInstance(arg)
            "mitra" -> MitraFragment()
            "chat" -> ChatFragment.newInstance(arg)
            "profil-advokat" -> ProfilAdvokatFragment.newInstance(arg)
            else -> {
                val (title, stage) = pageInfo(currentKey)
                PlaceholderFragment.newInstance(title, stage)
            }
        }
        supportFragmentManager.beginTransaction()
            .replace(R.id.content, fragment)
            .commit()

        updateNavActive()
        b.drawer.closeDrawers()
    }

    private fun pageInfo(key: String): Pair<String, String> = when (key) {
        "konsultasi" -> "Chat AI" to "Tahap 4"
        "mitra" -> "Partner Ahli" to "Tahap 5"
        "chat" -> "Chat Konsultasi" to "Tahap 6"
        "arsip" -> "Arsip Kasus" to "Tahap 7"
        "upgrade" -> "Upgrade PRO" to "Tahap 7"
        "profile" -> "Profil" to "Tahap 7"
        "dashboard-mitra" -> "Dashboard Mitra" to "Tahap 6"
        "daftar-mitra" -> "Daftar Mitra" to "Tahap 6"
        "pengaduan" -> "Pengaduan" to "Tahap 7"
        else -> key to "tahap berikutnya"
    }

    // ---------- data sidebar ----------

    private fun loadSidebarUser() {
        val uid = session.userId() ?: return
        lifecycleScope.launch {
            val prof = SupabaseRest
                .getArray("profiles?select=full_name,avatar_url,is_premium&id=eq.$uid")
                ?.optJSONObject(0)

            if (prof != null) {
                val name = prof.str("full_name")
                    .ifBlank { session.email()?.substringBefore('@') ?: "User" }
                val avatar = prof.str("avatar_url").ifBlank {
                    "https://ui-avatars.com/api/?name=${URLEncoder.encode(name, "UTF-8")}" +
                            "&background=1E3A5F&color=60A5FA&bold=true"
                }
                b.sidebar.sbName.text = name
                ImageLoader.load(lifecycleScope, avatar, b.sidebar.sbAvatar)
                if (prof.optBoolean("is_premium")) b.sidebar.sbPremiumTag.text = "PRO"
            } else {
                b.sidebar.sbName.text = session.email()?.substringBefore('@') ?: "User"
            }

            // menu Advokat Panel hanya untuk mitra terverifikasi
            val mitra = SupabaseRest
                .getArray("mitra_ahli?select=id,status_verifikasi&user_id=eq.$uid")
                ?.optJSONObject(0)
            if (mitra != null && mitra.str("status_verifikasi") == "verified") addAdvokatPanel()
        }
    }

    private fun addAdvokatPanel() {
        if (navViews.containsKey("advokat")) return
        val amber = 0xFFF59E0B.toInt()

        val nb = ItemNavBinding.inflate(layoutInflater, b.sidebar.sidebarNav, false)
        nb.navLabel.text = "Advokat Panel"
        nb.navLabel.setTextColor(amber)
        nb.navIcon.setImageResource(R.drawable.ic_scale)
        nb.navIcon.imageTintList = ColorStateList.valueOf(amber)

        nb.navItem.background = GradientDrawable().apply {
            setColor(0x12F59E0B)
            setStroke(dp(1), 0x24F59E0B)
            cornerRadius = dp(14).toFloat()
        }
        nb.navIconBox.background = GradientDrawable().apply {
            setColor(0x24F59E0B)
            cornerRadius = dp(10).toFloat()
        }
        (nb.root.layoutParams as LinearLayout.LayoutParams).topMargin = dp(6)

        nb.navItem.setOnClickListener { showPage("dashboard-mitra") }
        b.sidebar.sidebarNav.addView(nb.root)
        navViews["advokat"] = nb
    }

    /** Badge merah jumlah pesan belum dibaca di menu Chat Konsultasi. */
    fun refreshInboxBadge() {
        val uid = session.userId() ?: return
        lifecycleScope.launch {
            val count = SupabaseRest
                .count("messages?select=id&receiver_id=eq.$uid&is_read=eq.false") ?: return@launch
            val badge = navViews["chat"]?.navBadge ?: return@launch
            if (count > 0) {
                badge.text = if (count > 9) "9+" else count.toString()
                badge.visibility = View.VISIBLE
            } else {
                badge.visibility = View.GONE
            }
        }
    }

    // ---------- toast (setara window.showToast) ----------

    fun toast(type: String, title: String, body: String = "", duration: Long = 4500L) {
        val (icon, color) = when (type) {
            "success" -> R.drawable.ic_alert_success to 0xFF10B981.toInt()
            "error" -> R.drawable.ic_cancel to 0xFFEF4444.toInt()
            "warning" -> R.drawable.ic_alert_warning to 0xFFF59E0B.toInt()
            else -> R.drawable.ic_alert_info to 0xFF60A5FA.toInt()
        }
        val tb = ItemToastBinding.inflate(layoutInflater, b.toastBox, false)
        tb.toastIconBox.tint((0x26 shl 24) or (color and 0x00FFFFFF))
        tb.toastIcon.setImageResource(icon)
        tb.toastIcon.imageTintList = ColorStateList.valueOf(color)
        tb.toastTitle.text = title
        if (body.isBlank()) tb.toastMsg.visibility = View.GONE else tb.toastMsg.text = body

        fun remove() {
            if (tb.root.parent != null) b.toastBox.removeView(tb.root)
        }
        tb.root.setOnClickListener { remove() }
        tb.toastClose.setOnClickListener { remove() }

        tb.root.alpha = 0f
        tb.root.translationX = dp(56).toFloat()
        b.toastBox.addView(tb.root)
        tb.root.animate().alpha(1f).translationX(0f).setDuration(350).start()
        tb.root.postDelayed({ remove() }, duration)
    }

    // ---------- logout ----------

    fun confirmLogout() {
        laiConfirm(
            type = LaiType.LOGOUT,
            title = "Keluar dari Lawyers AI?",
            message = "Sesi kamu akan diakhiri. Sampai jumpa lagi!",
            confirmText = "Ya, Keluar",
            cancelText = "Batal"
        ) { performLogout() }
    }

    private fun performLogout() {
        lifecycleScope.launch {
            session.accessToken()?.let { token ->
                withTimeoutOrNull(3000) { AuthRepository.logout(token) }
            }
            goLogin(clearSession = true)
        }
    }

    private fun goLogin(clearSession: Boolean = false) {
        if (clearSession) session.clear()
        startActivity(
            Intent(this, LoginActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        )
        finish()
    }
}