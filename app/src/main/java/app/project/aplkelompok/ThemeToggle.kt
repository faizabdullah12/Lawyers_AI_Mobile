package app.project.aplkelompok

import android.content.res.Configuration
import android.view.View
import android.widget.TextView
import androidx.appcompat.app.AppCompatDelegate
import androidx.fragment.app.Fragment

/** Toggle tema terang/gelap (sama seperti di Beranda dan Chat AI). */
internal fun Fragment.bindThemeToggle(btn: View, knob: TextView) {
    val ctx = requireContext()
    val night = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES

    knob.text = if (night) "🌙" else "☀️"
    knob.translationX = if (night) 0f else ctx.dp(20).toFloat()
    btn.setOnClickListener {
        val next = if (night) "light" else "dark"
        AppPrefs.setTheme(ctx, next)
        AppCompatDelegate.setDefaultNightMode(
            if (next == "light") AppCompatDelegate.MODE_NIGHT_NO
            else AppCompatDelegate.MODE_NIGHT_YES
        )
    }
}