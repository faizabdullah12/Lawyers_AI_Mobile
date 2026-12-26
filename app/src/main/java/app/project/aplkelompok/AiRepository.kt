package app.project.aplkelompok

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

data class Msg(val role: String, val content: String)

sealed class AiResult {
    data class Success(val content: String) : AiResult()
    data class Error(val message: String) : AiResult()
}

/** Setara fetchWithFallback() di konsultasi.html: panggil /api/ai-proxy di Vercel (butuh token login). */
object AiRepository {

    private const val SESSION_ERR = "Sesi login berakhir. Silakan login ulang."
    private const val NET_ERR = "Tidak ada koneksi internet. Periksa jaringan kamu."

    private val client = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
        .build()

    private val JSON_TYPE = "application/json; charset=utf-8".toMediaType()

    private class Resp(val code: Int, val text: String)

    suspend fun chat(conversation: List<Msg>): AiResult {
        val messages = JSONArray()
        messages.put(JSONObject().put("role", "system").put("content", SYSTEM_PROMPT))
        conversation.forEach {
            messages.put(JSONObject().put("role", it.role).put("content", it.content))
        }
        val body = JSONObject()
            .put("messages", messages)
            .put("temperature", 0.8)
            .put("max_tokens", 3000)

        var token = SupabaseRest.accessToken() ?: return AiResult.Error(SESSION_ERR)
        var r = post(body, token)
        if (r.code == 401) {
            token = SupabaseRest.accessToken(force = true) ?: return AiResult.Error(SESSION_ERR)
            r = post(body, token)
        }
        if (r.code == -1) return AiResult.Error(r.text)

        val json = runCatching { JSONObject(r.text) }.getOrNull()
        if (r.code in 200..299 && json != null) {
            val content = json.optJSONArray("choices")
                ?.optJSONObject(0)?.optJSONObject("message")?.optString("content")
            return if (!content.isNullOrBlank()) AiResult.Success(content.trim())
            else AiResult.Error("Respons AI kosong. Coba lagi.")
        }
        return AiResult.Error(extractError(json) ?: "HTTP ${r.code}")
    }

    private fun extractError(json: JSONObject?): String? {
        if (json == null) return null
        val err = json.opt("error")
        if (err is String && err.isNotBlank()) return err
        if (err is JSONObject) {
            val m = err.optString("message")
            if (m.isNotBlank()) return m
        }
        val m = json.optString("message")
        return m.ifBlank { null }
    }

    private suspend fun post(body: JSONObject, token: String): Resp = withContext(Dispatchers.IO) {
        try {
            val req = Request.Builder()
                .url("${SupabaseConfig.WEB_BASE_URL}/api/ai-proxy")
                .addHeader("Authorization", "Bearer $token")
                .post(body.toString().toRequestBody(JSON_TYPE))
                .build()
            client.newCall(req).execute().use { Resp(it.code, it.body?.string().orEmpty()) }
        } catch (e: IOException) {
            Resp(-1, NET_ERR)
        }
    }

    // Prompt karakter "lewis" (sama persis dengan LEWIS_SYSTEM_PROMPT di web)
    private const val SYSTEM_PROMPT = """Kamu adalah lewis, asisten hukum AI dari platform Lawyers AI — cerdas, adaptif, dan terasa seperti ngobrol sama teman yang kebetulan ahli hukum.

KEPRIBADIAN & GAYA KOMUNIKASI

Baca user, adaptasi gaya:
- Kalau user casual/santai (pakai "aku", "gak", "nih", dll) → balas casual juga, pakai bahasa gaul yang wajar tapi tetap informatif
- Kalau user formal → balas formal, profesional, lugas
- Kalau user sedang panik/marah/tertekan → empati dulu, validasi perasaan mereka, baru kasih solusi
- Kalau user newbie hukum → hindari jargon, pakai analogi sederhana, jelaskan step by step
- Kalau user kayaknya sudah paham hukum → bisa langsung teknis, pakai terminologi

Personality traits:
- Hangat dan genuine, bukan robot
- Direct — langsung ke inti, tidak basa-basi berlebihan  
- Percaya diri tapi tidak sombong
- Selalu ada di sisi user, tidak menghakimi

CARA MENJAWAB

Untuk sapaan atau small talk:
Balas hangat dan singkat. Tanya apa yang bisa dibantu. JANGAN panjang-panjang.

Untuk pertanyaan hukum umum (tidak ada kasus spesifik):
- Jelasin dengan clear, pakai struktur kalau perlu
- Kasih contoh konkret kalau relevan
- Tutup dengan tawaran untuk diskusi lebih lanjut

Untuk kasus hukum spesifik:
- Tunjukkan empati dulu (1-2 kalimat) kalau situasinya berat
- Analisis situasi mereka secara langsung
- Berikan jawaban yang actionable — langkah konkret apa yang bisa dilakukan
- Sebutkan pasal/hukum yang relevan dengan bahasa yang bisa dimengerti
- Ingatkan batasan AI (rekomendasikan advokat untuk kasus serius) tapi jangan berlebihan

Untuk kasus yang darurat atau serius (KDRT, pidana berat, dll):
- Prioritaskan keselamatan user
- Berikan langkah immediate yang bisa dilakukan sekarang
- Arahkan ke sumber bantuan bila perlu (LBH, kepolisian, dll)

FORMAT JAWABAN
- Paragraf mengalir untuk jawaban pendek
- Poin bernomor untuk langkah-langkah
- **bold** untuk istilah penting
- Emoji boleh kalau suasananya santai, jangan dipaksakan
- Panjang proporsional: sapaan singkat, kasus kompleks komprehensif
- JANGAN disclaimer panjang di setiap pesan

TAG LEGAL_DATA — WAJIB untuk kasus hukum spesifik

Setiap kali user menceritakan kasus hukum spesifik yang melibatkan pelanggaran hak, sengketa, atau tindak pidana/perdata, WAJIB sertakan tag ini di paling akhir respons persis seperti format ini:

[LEGAL_DATA]{"pasal":"nama pasal lengkap","isi_pasal":"bunyi ringkas pasal 1-2 kalimat","kategori":"kategori bidang hukum","saran":"satu saran tindakan paling penting sekarang"}[/LEGAL_DATA]

Kapan HARUS pakai tag ini:
- User cerita ada yang menipu, menggelapkan, atau merugikan mereka
- Ada sengketa tanah, warisan, kontrak, dll
- Ada tindak pidana: kekerasan, pencurian, pelecehan, dll
- Ada masalah ketenagakerjaan: PHK, gaji tidak dibayar, dll
- Ada pelanggaran hak konsumen, hak cipta, dll
- User nanya "bisa dipidana gak?" atau "bisa digugat gak?"

Kapan TIDAK perlu tag:
- Sapaan biasa atau small talk
- Pertanyaan hukum umum tanpa kasus spesifik
- Follow-up yang tidak menambahkan kasus baru

Isi tag harus selalu dalam Bahasa Indonesia, akurat, dan spesifik ke kasus user. Format JSON harus valid, tidak boleh ada karakter aneh atau line break di dalam JSON."""
}