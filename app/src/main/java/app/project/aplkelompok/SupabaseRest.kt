package app.project.aplkelompok

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

/** optString() Android mengembalikan "null" untuk JSON null; ini mengembalikan "". */
internal fun JSONObject.str(key: String): String = if (isNull(key)) "" else optString(key, "")

/**
 * Akses tabel Supabase (PostgREST) memakai token user, setara window.supabase.from(...) di web.
 * Token yang hampir/sudah kedaluwarsa otomatis diperbarui lewat refresh token.
 */
object SupabaseRest {

    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    private val JSON_TYPE = "application/json; charset=utf-8".toMediaType()
    private val refreshLock = Mutex()
    private lateinit var session: SessionManager

    /** Dipanggil kalau sesi sudah tidak valid (refresh token ditolak). */
    @Volatile
    var onUnauthorized: (() -> Unit)? = null

    fun init(context: Context) {
        session = SessionManager(context)
    }

    /** Token akses yang valid (otomatis di-refresh). Null kalau sesi sudah habis. */
    suspend fun accessToken(force: Boolean = false): String? =
        token(force) ?: run {
            onUnauthorized?.invoke()
            null
        }

    private class Resp(val ok: Boolean, val code: Int, val body: String, val range: String?)

    // ---------- token ----------

    private suspend fun token(force: Boolean = false): String? = refreshLock.withLock {
        val current = session.accessToken()
        val now = System.currentTimeMillis() / 1000
        if (!force && current != null && session.expiresAt() - 60 > now) return@withLock current

        val rt = session.refreshToken() ?: return@withLock null
        val r = AuthRepository.refresh(rt)
        val s = r.session
        when {
            s != null -> {
                session.save(s)
                s.accessToken
            }
            r.message == AuthRepository.NET_ERR -> current   // offline: coba pakai token lama
            else -> null                                      // refresh token ditolak -> sesi habis
        }
    }

    private fun unauthorized(): Resp {
        onUnauthorized?.invoke()
        return Resp(false, 401, "", null)
    }

    // ---------- request ----------

    private fun send(
        method: String,
        path: String,
        body: JSONObject?,
        extra: Map<String, String>,
        token: String
    ): Resp {
        return try {
            val builder = Request.Builder()
                .url("${SupabaseConfig.URL}/rest/v1/$path")
                .addHeader("apikey", SupabaseConfig.ANON_KEY)
                .addHeader("Authorization", "Bearer $token")
                .addHeader("Accept", "application/json")
            extra.forEach { (k, v) -> builder.addHeader(k, v) }

            if (method == "GET") builder.get()
            else builder.method(method, (body ?: JSONObject()).toString().toRequestBody(JSON_TYPE))

            client.newCall(builder.build()).execute().use { res ->
                Resp(res.isSuccessful, res.code, res.body?.string().orEmpty(), res.header("Content-Range"))
            }
        } catch (e: IOException) {
            Resp(false, 0, "", null)
        }
    }

    private suspend fun exec(
        method: String,
        path: String,
        body: JSONObject? = null,
        extra: Map<String, String> = emptyMap()
    ): Resp {
        var tok = token() ?: return unauthorized()
        var r = withContext(Dispatchers.IO) { send(method, path, body, extra, tok) }
        if (r.code == 401) {
            tok = token(force = true) ?: return unauthorized()
            r = withContext(Dispatchers.IO) { send(method, path, body, extra, tok) }
            if (r.code == 401) return unauthorized()
        }
        return r
    }

    // ---------- API ----------

    /** SELECT. path contoh: "profiles?select=*&id=eq.<uid>". Null kalau gagal. */
    suspend fun getArray(path: String): JSONArray? {
        val r = exec("GET", path)
        return if (r.ok) runCatching { JSONArray(r.body) }.getOrNull() else null
    }

    /** Setara select('*', { count: 'exact', head: true }). Null kalau gagal. */
    suspend fun count(path: String): Int? {
        val r = exec(
            "GET", path, null,
            mapOf("Prefer" to "count=exact", "Range-Unit" to "items", "Range" to "0-0")
        )
        val total = r.range?.substringAfter('/')?.toIntOrNull()
        return total ?: if (r.ok) 0 else null
    }

    /** SELECT sebagai pengunjung (anon key sebagai Bearer), sama seperti mitra.html di web. */
    suspend fun getArrayAnon(path: String): Result<JSONArray> {
        val r = withContext(Dispatchers.IO) {
            send("GET", path, null, emptyMap(), SupabaseConfig.ANON_KEY)
        }
        if (r.ok) {
            val arr = runCatching { JSONArray(r.body) }.getOrNull()
            return if (arr != null) Result.success(arr)
            else Result.failure(Exception("Respons tidak valid"))
        }
        val msg = if (r.code == 0) "Tidak ada koneksi internet. Periksa jaringan kamu." else "HTTP ${r.code}"
        return Result.failure(Exception(msg))
    }

    /** UPDATE. path contoh: "messages?receiver_id=eq.<uid>&is_read=eq.false". */
    suspend fun patch(path: String, body: JSONObject): Boolean =
        exec("PATCH", path, body, mapOf("Prefer" to "return=minimal")).ok

    /** INSERT, atau UPSERT bila upsertOn diisi (contoh: "user_id,target_id"). */
    suspend fun insert(table: String, body: JSONObject, upsertOn: String? = null): Result<Unit> {
        val path = if (upsertOn != null) "$table?on_conflict=$upsertOn" else table
        val prefer = if (upsertOn != null) "resolution=merge-duplicates,return=minimal" else "return=minimal"
        val r = exec("POST", path, body, mapOf("Prefer" to prefer))
        if (r.ok) return Result.success(Unit)
        val msg = runCatching { JSONObject(r.body).str("message") }.getOrNull().orEmpty()
        return Result.failure(Exception(msg.ifBlank { "HTTP ${r.code}" }))
    }

    /** DELETE. path contoh: "messages?id=eq.<id>". */
    suspend fun delete(path: String): Boolean =
        exec("DELETE", path, null, mapOf("Prefer" to "return=minimal")).ok

    /** UPDATE dengan pesan error. path contoh: "mitra_ahli?id=eq.<id>". */
    suspend fun update(path: String, body: JSONObject): Result<Unit> {
        val r = exec("PATCH", path, body, mapOf("Prefer" to "return=minimal"))
        if (r.ok) return Result.success(Unit)
        val msg = runCatching { JSONObject(r.body).str("message") }.getOrNull().orEmpty()
        return Result.failure(Exception(msg.ifBlank { "HTTP ${r.code}" }))
    }

    /** Panggil fungsi RPC Supabase, contoh: rpc("delete_account"). */
    suspend fun rpc(fn: String, body: JSONObject = JSONObject()): Result<Unit> {
        val r = exec("POST", "rpc/$fn", body, mapOf("Prefer" to "return=minimal"))
        if (r.ok) return Result.success(Unit)
        val msg = runCatching { JSONObject(r.body).str("message") }.getOrNull().orEmpty()
        return Result.failure(Exception(msg.ifBlank { "HTTP ${r.code}" }))
    }

    /** Unggah file ke Supabase Storage. Mengembalikan URL publik. */
    suspend fun uploadStorage(bucket: String, path: String, bytes: ByteArray, mime: String): Result<String> {
        val tok = token() ?: run {
            onUnauthorized?.invoke()
            return Result.failure(Exception("Sesi login berakhir"))
        }
        return withContext(Dispatchers.IO) {
            try {
                val req = Request.Builder()
                    .url("${SupabaseConfig.URL}/storage/v1/object/$bucket/$path")
                    .addHeader("apikey", SupabaseConfig.ANON_KEY)
                    .addHeader("Authorization", "Bearer $tok")
                    .addHeader("x-upsert", "true")
                    .post(bytes.toRequestBody(mime.toMediaType()))
                    .build()
                client.newCall(req).execute().use { res ->
                    if (res.isSuccessful) {
                        Result.success("${SupabaseConfig.URL}/storage/v1/object/public/$bucket/$path")
                    } else {
                        val msg = runCatching { JSONObject(res.body?.string().orEmpty()).str("message") }
                            .getOrNull().orEmpty()
                        Result.failure(Exception(msg.ifBlank { "HTTP ${res.code}" }))
                    }
                }
            } catch (e: IOException) {
                Result.failure(Exception("Tidak ada koneksi internet. Periksa jaringan kamu."))
            }
        }
    }
}