package app.project.aplkelompok

import android.content.Context
import androidx.appcompat.app.AppCompatDelegate

/** Preferensi non-auth: tema dan notifikasi yang sudah dibaca (tidak ikut terhapus saat logout). */
object AppPrefs {

    private fun p(c: Context) =
        c.applicationContext.getSharedPreferences("lai_prefs", Context.MODE_PRIVATE)

    fun theme(c: Context): String = p(c).getString("lawyers_ai_theme", "dark") ?: "dark"

    fun setTheme(c: Context, value: String) {
        p(c).edit().putString("lawyers_ai_theme", value).apply()
    }

    fun applyTheme(c: Context) {
        AppCompatDelegate.setDefaultNightMode(
            if (theme(c) == "light") AppCompatDelegate.MODE_NIGHT_NO
            else AppCompatDelegate.MODE_NIGHT_YES
        )
    }

    fun readNotifs(c: Context): MutableSet<String> =
        (p(c).getStringSet("lai_read_notifs", emptySet()) ?: emptySet()).toMutableSet()

    fun saveReadNotifs(c: Context, ids: Set<String>) {
        p(c).edit().putStringSet("lai_read_notifs", HashSet(ids)).apply()
    }
}