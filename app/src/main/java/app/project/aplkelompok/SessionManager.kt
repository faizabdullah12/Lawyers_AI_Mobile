package app.project.aplkelompok

import android.content.Context
import android.content.SharedPreferences

data class AuthSession(
    val accessToken: String,
    val refreshToken: String,
    val expiresAt: Long,
    val userId: String,
    val email: String
)

class SessionManager(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences("lawyers_ai_auth", Context.MODE_PRIVATE)

    fun save(s: AuthSession) {
        val e = prefs.edit()
            .putString("access_token", s.accessToken)
            .putString("refresh_token", s.refreshToken)
            .putLong("expires_at", s.expiresAt)
        // hasil refresh token kadang tidak membawa data user; jangan timpa dengan kosong
        if (s.userId.isNotEmpty()) e.putString("user_id", s.userId)
        if (s.email.isNotEmpty()) e.putString("email", s.email)
        e.apply()
    }

    fun isLoggedIn(): Boolean = !prefs.getString("refresh_token", null).isNullOrEmpty()

    fun accessToken(): String? = prefs.getString("access_token", null)
    fun refreshToken(): String? = prefs.getString("refresh_token", null)
    fun expiresAt(): Long = prefs.getLong("expires_at", 0L)
    fun userId(): String? = prefs.getString("user_id", null)
    fun email(): String? = prefs.getString("email", null)

    fun clear() = prefs.edit().clear().apply()
}