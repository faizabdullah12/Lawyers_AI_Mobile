package app.project.aplkelompok

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.IOException
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

sealed class AuthResult {
    data class Success(val session: AuthSession) : AuthResult()
    data class Error(val message: String) : AuthResult()
}

/** Hasil operasi auth selain login (daftar, OTP, reset sandi, dll). */
data class OpResult(
    val ok: Boolean,
    val message: String = "",
    val session: AuthSession? = null
)

object AuthRepository {

    const val NET_ERR = "Tidak ada koneksi internet. Periksa jaringan kamu."
    private const val UNKNOWN_ERR = "Terjadi kesalahan tak terduga. Silakan coba lagi."

    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    private val JSON_TYPE = "application/json; charset=utf-8".toMediaType()

    private class Resp(val ok: Boolean, val json: JSONObject?, val error: String)

    // ---------- HTTP helper ----------

    private suspend fun call(
        method: String,
        path: String,
        body: JSONObject?,
        bearer: String? = null
    ): Resp = withContext(Dispatchers.IO) {
        try {
            val rb = (body ?: JSONObject()).toString().toRequestBody(JSON_TYPE)
            val builder = Request.Builder()
                .url(SupabaseConfig.URL + path)
                .addHeader("apikey", SupabaseConfig.ANON_KEY)
                .addHeader("X-Client-Info", "lawyers-ai-android")
                .method(method, rb)
            if (!bearer.isNullOrEmpty()) builder.addHeader("Authorization", "Bearer $bearer")

            client.newCall(builder.build()).execute().use { res ->
                val text = res.body?.string().orEmpty()
                val json = runCatching { JSONObject(text) }.getOrNull()
                if (res.isSuccessful) Resp(true, json, "")
                else Resp(false, json, extractMessage(json))
            }
        } catch (e: IOException) {
            Resp(false, null, NET_ERR)
        } catch (e: Exception) {
            Resp(false, null, UNKNOWN_ERR)
        }
    }

    private fun extractMessage(json: JSONObject?): String {
        if (json == null) return ""
        return json.optString("msg")
            .ifBlank { json.optString("error_description") }
            .ifBlank { json.optString("message") }
            .ifBlank { json.optString("error") }
    }

    private fun parseSession(json: JSONObject?): AuthSession? {
        if (json == null || json.optString("access_token").isBlank()) return null
        val user = json.optJSONObject("user")
        return AuthSession(
            accessToken = json.optString("access_token"),
            refreshToken = json.optString("refresh_token"),
            expiresAt = System.currentTimeMillis() / 1000 + json.optLong("expires_in", 3600),
            userId = user?.optString("id").orEmpty(),
            email = user?.optString("email").orEmpty()
        )
    }

    // ---------- Login ----------

    /** Setara supabase.auth.signInWithPassword() */
    suspend fun signIn(email: String, password: String): AuthResult {
        val r = call(
            "POST", "/auth/v1/token?grant_type=password",
            JSONObject().put("email", email).put("password", password)
        )
        val session = if (r.ok) parseSession(r.json) else null
        return when {
            session != null -> AuthResult.Success(session)
            r.ok -> AuthResult.Error(UNKNOWN_ERR)
            else -> AuthResult.Error(mapLoginError(r.error))
        }
    }

    // Pesan error sama persis dengan login.html
    private fun mapLoginError(raw: String): String = when {
        raw.contains("Invalid login credentials") -> "Email atau password salah. Silakan coba lagi."
        raw.contains("Email not confirmed") -> "Email belum diverifikasi. Silakan cek email Anda."
        raw.isBlank() -> UNKNOWN_ERR
        else -> raw
    }

    // ---------- Daftar ----------

    /** Setara supabase.auth.signUp() dengan metadata full_name + role client */
    suspend fun signUp(fullName: String, email: String, password: String): OpResult {
        val r = call(
            "POST", "/auth/v1/signup",
            JSONObject()
                .put("email", email)
                .put("password", password)
                .put("data", JSONObject().put("full_name", fullName).put("role", "client"))
        )
        return OpResult(r.ok, r.error.ifBlank { if (r.ok) "" else UNKNOWN_ERR })
    }

    // ---------- OTP ----------

    /** Setara supabase.auth.verifyOtp({ email, token, type }). type: "signup" | "recovery" */
    suspend fun verifyOtp(email: String, token: String, type: String): OpResult {
        val r = call(
            "POST", "/auth/v1/verify",
            JSONObject().put("email", email).put("token", token).put("type", type)
        )
        return OpResult(r.ok, r.error, if (r.ok) parseSession(r.json) else null)
    }

    /** Kirim ulang OTP verifikasi pendaftaran */
    suspend fun resendSignup(email: String): OpResult {
        val r = call(
            "POST", "/auth/v1/resend",
            JSONObject().put("type", "signup").put("email", email)
        )
        return OpResult(r.ok, r.error)
    }

    // ---------- Reset sandi ----------

    /** Setara supabase.auth.resetPasswordForEmail() */
    suspend fun recover(email: String): OpResult {
        val redirect = URLEncoder.encode("${SupabaseConfig.WEB_BASE_URL}/reset-sandi.html", "UTF-8")
        val r = call(
            "POST", "/auth/v1/recover?redirect_to=$redirect",
            JSONObject().put("email", email)
        )
        return OpResult(r.ok, r.error.ifBlank { if (r.ok) "" else UNKNOWN_ERR })
    }

    /** Setara supabase.auth.updateUser({ password }) memakai token hasil OTP recovery */
    suspend fun updatePassword(accessToken: String, newPassword: String): OpResult {
        val r = call(
            "PUT", "/auth/v1/user",
            JSONObject().put("password", newPassword),
            bearer = accessToken
        )
        return OpResult(r.ok, r.error.ifBlank { if (r.ok) "" else UNKNOWN_ERR })
    }

    // ---------- Sesi ----------

    /** Setara supabase.auth.refreshSession(): tukar refresh token dengan access token baru. */
    suspend fun refresh(refreshToken: String): OpResult {
        val r = call(
            "POST", "/auth/v1/token?grant_type=refresh_token",
            JSONObject().put("refresh_token", refreshToken)
        )
        return OpResult(r.ok, r.error, if (r.ok) parseSession(r.json) else null)
    }

    /** Setara supabase.auth.signOut() (best effort). */
    suspend fun logout(accessToken: String) {
        call("POST", "/auth/v1/logout", null, accessToken)
    }
}