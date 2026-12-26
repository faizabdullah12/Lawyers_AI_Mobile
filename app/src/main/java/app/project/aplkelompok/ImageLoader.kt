package app.project.aplkelompok

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Outline
import android.util.LruCache
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.ImageView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

/** Pemuat gambar sederhana (cukup untuk avatar). */
object ImageLoader {

    private val client = OkHttpClient()
    private val cache = LruCache<String, Bitmap>(24)

    fun load(scope: CoroutineScope, url: String, view: ImageView, fallback: String? = null) {
        cache.get(url)?.let {
            view.setImageBitmap(it)
            return
        }
        view.tag = url
        scope.launch {
            val bmp = withContext(Dispatchers.IO) {
                runCatching {
                    client.newCall(Request.Builder().url(url).build()).execute().use { r ->
                        if (r.isSuccessful) BitmapFactory.decodeStream(r.body?.byteStream()) else null
                    }
                }.getOrNull()
            }
            if (bmp != null) {
                cache.put(url, bmp)
                if (view.tag == url) view.setImageBitmap(bmp)
            } else if (fallback != null && fallback != url && view.tag == url) {
                load(scope, fallback, view)
            }
        }
    }
}

/** Sudut membulat untuk ImageView/View apa pun. */
internal fun View.roundCorners(dpValue: Int) {
    val r = context.dp(dpValue).toFloat()
    outlineProvider = object : ViewOutlineProvider() {
        override fun getOutline(v: View, o: Outline) {
            o.setRoundRect(0, 0, v.width, v.height, r)
        }
    }
    clipToOutline = true
}