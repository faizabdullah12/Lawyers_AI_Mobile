package app.project.aplkelompok

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** role: "user" | "ai" | "legal" | "error". Untuk "error", kategori berisi "429" bila server sibuk. */
data class ChatItem(val role: String, val text: String, val kategori: String = "")

data class Analysis(
    val summary: String,
    val pasal: String,
    val isiPasal: String,
    val kategori: String,
    val saran: String
)

/** Riwayat chat per akun (setara localStorage lawyers_ai_* di web, tapi dipisah per user). */
class ChatStore(ctx: Context, uid: String) {

    private val p = ctx.applicationContext.getSharedPreferences("lai_chat", Context.MODE_PRIVATE)
    private val kItems = "history_$uid"
    private val kAnalysis = "analysis_$uid"
    private val kConv = "conversation_$uid"

    fun loadItems(): MutableList<ChatItem> {
        val raw = p.getString(kItems, null) ?: return mutableListOf()
        return runCatching {
            val arr = JSONArray(raw)
            MutableList(arr.length()) { i ->
                val o = arr.getJSONObject(i)
                ChatItem(o.str("role"), o.str("text"), o.str("kategori"))
            }
        }.getOrElse { mutableListOf() }
    }

    fun saveItems(list: List<ChatItem>) {
        val arr = JSONArray()
        list.takeLast(80).forEach {
            arr.put(JSONObject().put("role", it.role).put("text", it.text).put("kategori", it.kategori))
        }
        p.edit().putString(kItems, arr.toString()).apply()
    }

    fun loadAnalysis(): Analysis? {
        val raw = p.getString(kAnalysis, null) ?: return null
        return runCatching {
            val o = JSONObject(raw)
            Analysis(
                o.str("summary"), o.str("pasal"), o.str("isi_pasal"),
                o.str("kategori").ifBlank { "Hukum Umum" }, o.str("saran")
            )
        }.getOrNull()
    }

    fun saveAnalysis(a: Analysis) {
        val o = JSONObject()
            .put("summary", a.summary).put("pasal", a.pasal).put("isi_pasal", a.isiPasal)
            .put("kategori", a.kategori).put("saran", a.saran)
        p.edit().putString(kAnalysis, o.toString()).apply()
    }

    fun loadConversation(): MutableList<Msg> {
        val raw = p.getString(kConv, null) ?: return mutableListOf()
        return runCatching {
            val arr = JSONArray(raw)
            MutableList(arr.length()) { i ->
                val o = arr.getJSONObject(i)
                Msg(o.str("role"), o.str("content"))
            }
        }.getOrElse { mutableListOf() }
    }

    fun saveConversation(list: List<Msg>) {
        val arr = JSONArray()
        list.takeLast(20).forEach {
            arr.put(JSONObject().put("role", it.role).put("content", it.content))
        }
        p.edit().putString(kConv, arr.toString()).apply()
    }

    fun clear() {
        p.edit().remove(kItems).remove(kAnalysis).remove(kConv).apply()
    }
}