package app.project.aplkelompok

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.appcompat.app.AppCompatDialog
import app.project.aplkelompok.databinding.DialogAnalisisBinding

/** Panel kanan di web (Analisis Dasar Hukum + Draf Somasi), ditampilkan sebagai dialog di HP. */
class AnalisisDialog(
    private val ctx: Context,
    private val analysis: Analysis?,
    private val onPdf: () -> Unit
) : AppCompatDialog(ctx, R.style.Theme_LawyersAI_Dialog) {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val b = DialogAnalisisBinding.inflate(LayoutInflater.from(ctx))
        setContentView(b.root)

        window?.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        window?.setDimAmount(0.65f)
        setCanceledOnTouchOutside(true)
        b.card.layoutParams.width = ctx.dialogWidth(400, 20)

        // batasi tinggi dialog maksimal 85% layar
        b.card.post {
            val max = (ctx.resources.displayMetrics.heightPixels * 0.85f).toInt()
            if (b.card.height > max) {
                b.card.layoutParams = b.card.layoutParams.apply { height = max }
            }
        }

        if (analysis != null) {
            b.pasalWait.visibility = View.GONE
            b.pasalCard.visibility = View.VISIBLE
            b.tvPasal.text = analysis.pasal
            b.tvIsiPasal.text = "\"${analysis.isiPasal}\""
            b.tvKategori.text = analysis.kategori.ifBlank { "Hukum Umum" }

            b.btnPdf.setBackgroundResource(R.drawable.bg_btn_pdf_ready)
            b.ivPdf.setImageResource(R.drawable.ic_cat_doc)
            b.ivPdf.imageTintList = ColorStateList.valueOf(Color.WHITE)
            b.tvPdf.text = "Download Somasi"
            b.tvPdf.setTextColor(Color.WHITE)
            b.btnPdf.isClickable = true
            b.btnPdf.setOnClickListener {
                dismiss()
                onPdf()
            }
        }
    }
}