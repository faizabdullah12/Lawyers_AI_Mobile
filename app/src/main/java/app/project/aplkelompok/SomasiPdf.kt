package app.project.aplkelompok

import android.content.ContentValues
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** Setara generatePDF() di konsultasi.html (jsPDF), digambar langsung di PdfDocument Android. */
class SomasiPdf(private val a: Analysis) {

    private val pw = 210f
    private val ph = 297f
    private val ml = 25f
    private val mr = 25f
    private val mt = 20f
    private val cw = pw - ml - mr

    private fun mm(v: Float) = v * 72f / 25.4f

    private lateinit var doc: PdfDocument
    private var page: PdfDocument.Page? = null
    private lateinit var c: Canvas
    private var pageNo = 0
    private var total = 0
    private var y = mt
    private var fontSize = 11f

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }

    private val pembukaan = "Dengan hormat,\n\nYang bertanda tangan di bawah ini, kami dari Lawyers AI, selaku kuasa hukum dan/atau pihak yang berkepentingan, dengan ini menyampaikan SOMASI (Surat Teguran Hukum) kepada Saudara/i sebagaimana tersebut di atas, berkenaan dengan hal-hal sebagai berikut:"
    private val penutup = "Apabila dalam batas waktu yang telah ditentukan Saudara/i tidak memenuhi tuntutan di atas, maka kami akan mengambil langkah-langkah hukum lebih lanjut, termasuk namun tidak terbatas pada gugatan perdata dan/atau laporan pidana kepada pihak berwajib sesuai ketentuan perundang-undangan yang berlaku di Negara Kesatuan Republik Indonesia.\n\nDemikian surat somasi ini kami sampaikan dengan sebenar-benarnya. Atas perhatian dan kerja sama Saudara/i, kami ucapkan terima kasih."

    /** Dua kali render: pertama untuk menghitung jumlah halaman (dipakai footer "Hal. i/n"). */
    fun build(): PdfDocument {
        val probe = render(0)
        val n = probe.pages.size
        probe.close()
        return render(n)
    }

    private fun render(totalPages: Int): PdfDocument {
        doc = PdfDocument()
        total = totalPages
        pageNo = 0
        startPage()
        write()
        endPage()
        return doc
    }

    // ---------- halaman ----------

    private fun startPage() {
        pageNo++
        page = doc.startPage(PdfDocument.PageInfo.Builder(595, 842, pageNo).create())
        c = page!!.canvas
        y = mt
    }

    private fun endPage() {
        footer()
        doc.finishPage(page)
    }

    private fun checkPage(need: Float = 10f) {
        if (y + need > ph - 20) {
            endPage()
            startPage()
        }
    }

    private fun footer() {
        stroke.strokeWidth = mm(0.3f)
        stroke.color = Color.rgb(37, 99, 235)
        c.drawLine(mm(ml), mm(ph - 14), mm(pw - mr), mm(ph - 14), stroke)

        font(7.5f, Typeface.ITALIC, 120, 120, 120)
        paint.textAlign = Paint.Align.CENTER
        c.drawText(
            "Lawyers AI  |  Dokumen ini dibuat secara otomatis dan bersifat draf. " +
                    "Harap dikonsultasikan dengan advokat berlisensi.  |  Hal. $pageNo/$total",
            mm(pw / 2), mm(ph - 9), paint
        )
        paint.textAlign = Paint.Align.LEFT
    }

    // ---------- util gambar ----------

    private fun font(size: Float, style: Int, r: Int, g: Int, b: Int) {
        fontSize = size
        paint.typeface = Typeface.create(Typeface.SANS_SERIF, style)
        paint.textSize = size
        paint.color = Color.rgb(r, g, b)
    }

    private fun text(s: String, x: Float, yy: Float = y) {
        c.drawText(s, mm(x), mm(yy), paint)
    }

    private fun textLines(lines: List<String>, x: Float, yy: Float = y) {
        val lh = fontSize * 1.15f
        lines.forEachIndexed { i, l -> c.drawText(l, mm(x), mm(yy) + i * lh, paint) }
    }

    private fun wrap(text: String, widthMm: Float): List<String> {
        val max = mm(widthMm)
        val out = mutableListOf<String>()
        for (para in text.split("\n")) {
            if (para.isEmpty()) {
                out.add("")
                continue
            }
            var line = ""
            for (word in para.split(" ")) {
                val test = if (line.isEmpty()) word else "$line $word"
                if (paint.measureText(test) <= max) {
                    line = test
                } else {
                    if (line.isNotEmpty()) out.add(line)
                    line = word
                }
            }
            out.add(line)
        }
        return out
    }

    private fun hline(x1: Float, x2: Float, lw: Float, r: Int, g: Int, b: Int) {
        stroke.strokeWidth = mm(lw)
        stroke.color = Color.rgb(r, g, b)
        c.drawLine(mm(x1), mm(y), mm(x2), mm(y), stroke)
    }

    private fun box(
        x: Float, yy: Float, w: Float, h: Float, rad: Float,
        fr: Int, fg: Int, fb: Int, sr: Int, sg: Int, sb: Int, lw: Float
    ) {
        val rect = RectF(mm(x), mm(yy), mm(x + w), mm(yy + h))
        fill.color = Color.rgb(fr, fg, fb)
        c.drawRoundRect(rect, mm(rad), mm(rad), fill)
        stroke.strokeWidth = mm(lw)
        stroke.color = Color.rgb(sr, sg, sb)
        c.drawRoundRect(rect, mm(rad), mm(rad), stroke)
    }

    private fun heading(t: String) {
        font(11f, Typeface.BOLD, 37, 99, 235)
        text(t, ml)
        y += 7
    }

    // ---------- isi surat ----------

    private fun write() {
        val tanggal = SimpleDateFormat("d MMMM yyyy", Locale("id", "ID")).format(Date())
        val nomor = "${(100..999).random()}/SOMASI/LAI/${Calendar.getInstance().get(Calendar.YEAR)}"

        // KOP SURAT
        hline(ml, pw - mr, 1.2f, 37, 99, 235)
        y += 6
        font(18f, Typeface.BOLD, 37, 99, 235)
        text("LAWYERS AI", ml)
        y += 7
        font(9f, Typeface.NORMAL, 80, 80, 80)
        text("Konsultan & Asisten Hukum Digital", ml)
        y += 5
        font(8f, Typeface.NORMAL, 120, 120, 120)
        text("Jl. Hukum Digital No. 1, Jakarta Pusat 10110  |  www.lawyers-ai.id  |  info@lawyers-ai.id", ml)
        y += 4
        hline(ml, pw - mr, 0.3f, 37, 99, 235)
        y += 8

        // IDENTITAS SURAT
        font(10f, Typeface.NORMAL, 30, 30, 30)
        val col2 = ml + 85
        text("Nomor     : $nomor", ml)
        text("Jakarta, $tanggal", col2)
        y += 6
        text("Lampiran  : -", ml)
        y += 6
        text("Hal       : ", ml)
        font(10f, Typeface.BOLD, 30, 30, 30)
        text("SOMASI (TEGURAN HUKUM)", ml + 22)
        font(10f, Typeface.NORMAL, 30, 30, 30)
        y += 10

        text("Kepada Yth.", ml)
        y += 6
        font(10f, Typeface.BOLD, 30, 30, 30)
        text("[NAMA PIHAK YANG DISOMASI]", ml)
        y += 6
        font(10f, Typeface.NORMAL, 30, 30, 30)
        text("[Jabatan / Instansi]", ml)
        y += 6
        text("[Alamat Lengkap]", ml)
        y += 6
        text("di —", ml)
        y += 6
        font(10f, Typeface.BOLD, 30, 30, 30)
        text("Tempat", ml)
        font(10f, Typeface.NORMAL, 30, 30, 30)
        y += 10

        hline(ml, pw - mr, 0.2f, 200, 200, 200)
        y += 8

        // PEMBUKAAN
        font(11f, Typeface.NORMAL, 30, 30, 30)
        val pembukaanLines = wrap(pembukaan, cw)
        checkPage(pembukaanLines.size * 6f + 10)
        textLines(pembukaanLines, ml)
        y += pembukaanLines.size * 6f + 8

        // I. DUDUK PERMASALAHAN
        checkPage(20f)
        heading("I.  DUDUK PERMASALAHAN")
        font(11f, Typeface.NORMAL, 30, 30, 30)
        val summaryPlain = a.summary.replace(Regex("<[^>]+>"), "").replace("**", "")
        val summaryLines = wrap(summaryPlain.ifBlank { "-" }, cw)
        checkPage(summaryLines.size * 6f + 6)
        textLines(summaryLines, ml)
        y += summaryLines.size * 6f + 8

        // II. DASAR HUKUM
        checkPage(30f)
        heading("II.  DASAR HUKUM")
        font(11f, Typeface.BOLD, 30, 30, 30)
        text(a.pasal.ifBlank { "-" }, ml)
        y += 6
        font(10f, Typeface.ITALIC, 60, 60, 60)
        val pasalLines = wrap("\"${a.isiPasal.ifBlank { "-" }}\"", cw - 8)
        checkPage(pasalLines.size * 5.5f + 12)
        box(ml, y - 3, cw, pasalLines.size * 5.5f + 6, 2f, 245, 247, 250, 200, 200, 200, 0.2f)
        textLines(pasalLines, ml + 4, y + 2)
        y += pasalLines.size * 5.5f + 10
        font(11f, Typeface.NORMAL, 30, 30, 30)
        text("Kategori Hukum  :  ", ml)
        font(11f, Typeface.BOLD, 30, 30, 30)
        text(a.kategori.ifBlank { "Hukum Umum" }, ml + 38)
        y += 10

        // III. TUNTUTAN DAN PERMINTAAN
        checkPage(40f)
        heading("III.  TUNTUTAN DAN PERMINTAAN")
        font(11f, Typeface.NORMAL, 30, 30, 30)
        val introLines = wrap("Berdasarkan uraian di atas, kami dengan ini menuntut dan meminta kepada Saudara/i untuk:", cw)
        textLines(introLines, ml)
        y += introLines.size * 6f + 4
        val saranRaw = a.saran.ifBlank { "Segera menyelesaikan permasalahan ini secara hukum." }
        val poinList = saranRaw.split(Regex("[.;]\\s+")).filter { it.trim().length > 10 }
        poinList.forEachIndexed { i, poin ->
            checkPage(12f)
            val t = poin.trim()
            val poinText = "${i + 1}.  $t${if (t.endsWith(".")) "" else "."}"
            val poinLines = wrap(poinText, cw - 8)
            textLines(poinLines, ml + 4)
            y += poinLines.size * 6f + 3
        }
        y += 4

        // Kotak batas waktu
        checkPage(20f)
        box(ml, y - 3, cw, 16f, 2f, 254, 242, 242, 220, 80, 80, 0.3f)
        font(10f, Typeface.BOLD, 180, 30, 30)
        text("BATAS WAKTU PEMENUHAN  :", ml + 4, y + 3)
        font(10f, Typeface.NORMAL, 100, 20, 20)
        text("Selambat-lambatnya 14 (empat belas) hari kalender sejak diterimanya surat ini.", ml + 4, y + 9)
        y += 22

        // IV. PENUTUP
        checkPage(40f)
        heading("IV.  PENUTUP")
        font(11f, Typeface.NORMAL, 30, 30, 30)
        val penutupLines = wrap(penutup, cw)
        checkPage(penutupLines.size * 6f + 6)
        textLines(penutupLines, ml)
        y += penutupLines.size * 6f + 12

        // TANDA TANGAN
        checkPage(50f)
        val x1 = ml
        val x2 = ml + 95
        font(10f, Typeface.NORMAL, 30, 30, 30)
        text("Jakarta, $tanggal", x1)
        text("Hormat kami,", x1, y + 6)
        text("Yang Menerima,", x2, y + 6)
        y += 30
        hline(x1, x1 + 70, 0.3f, 30, 30, 30)
        hline(x2, x2 + 70, 0.3f, 30, 30, 30)
        y += 5
        font(10f, Typeface.BOLD, 30, 30, 30)
        text("[NAMA PEMBUAT SOMASI]", x1)
        text("[NAMA PENERIMA]", x2)
        y += 5
        font(9f, Typeface.NORMAL, 80, 80, 80)
        text("Penggugat / Pelapor", x1)
        text("Tergugat / Terlapor", x2)
        y += 14

        // Kotak materai
        stroke.strokeWidth = mm(0.3f)
        stroke.color = Color.rgb(100, 100, 100)
        c.drawRect(mm(x1 + 15), mm(y - 38), mm(x1 + 43), mm(y - 18), stroke)
        font(7f, Typeface.ITALIC, 130, 130, 130)
        textLines(listOf("Materai", "Rp 10.000"), x1 + 22, y - 31)
    }
}

data class SavedPdf(val uri: Uri?, val label: String)

object PdfSaver {

    /** Android 10+: simpan ke folder Download (tanpa izin). Android 9 ke bawah: folder file app. */
    fun save(ctx: Context, doc: PdfDocument): SavedPdf {
        val name = "Somasi_LawyersAI_${System.currentTimeMillis()}.pdf"

        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, name)
                put(MediaStore.Downloads.MIME_TYPE, "application/pdf")
                put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
            }
            val uri = ctx.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: throw IllegalStateException("Gagal membuat file di folder Download")
            ctx.contentResolver.openOutputStream(uri)?.use { doc.writeTo(it) }
                ?: throw IllegalStateException("Gagal menulis file PDF")
            SavedPdf(uri, "Download/$name")
        } else {
            val dir = ctx.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: ctx.filesDir
            val f = File(dir, name)
            f.outputStream().use { doc.writeTo(it) }
            SavedPdf(null, f.absolutePath)
        }
    }
}