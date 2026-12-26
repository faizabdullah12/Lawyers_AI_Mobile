package app.project.aplkelompok

import android.content.Context
import android.graphics.Typeface
import android.text.Spanned
import android.text.SpannableStringBuilder
import android.text.style.ForegroundColorSpan
import android.text.style.LeadingMarginSpan
import android.text.style.RelativeSizeSpan
import android.text.style.StyleSpan

/** Setara renderMarkdown() di web: **tebal**, daftar bernomor, dan poin "-" / "•". */
object Markdown {

    private val numRe = Regex("^(\\d+)\\.\\s+(.+)$")
    private val bulletRe = Regex("^[-•]\\s+(.+)$")
    private val boldRe = Regex("\\*\\*(.+?)\\*\\*")
    private const val FL = Spanned.SPAN_EXCLUSIVE_EXCLUSIVE

    fun render(ctx: Context, text: String): CharSequence {
        val accent = ctx.getColor(R.color.t_accent)
        val strong = ctx.getColor(R.color.t_text1)
        val indent = ctx.dp(22)
        val sb = SpannableStringBuilder()
        val lines = text.split("\n")

        lines.forEachIndexed { i, line ->
            val start = sb.length
            val num = numRe.find(line)
            val bul = bulletRe.find(line)

            when {
                num != null -> {
                    appendAccent(sb, num.groupValues[1] + ".  ", accent)
                    appendInline(sb, num.groupValues[2], strong)
                    sb.setSpan(LeadingMarginSpan.Standard(0, indent), start, sb.length, FL)
                }
                bul != null -> {
                    appendAccent(sb, "•  ", accent)
                    appendInline(sb, bul.groupValues[1], strong)
                    sb.setSpan(LeadingMarginSpan.Standard(0, indent), start, sb.length, FL)
                }
                else -> appendInline(sb, line, strong)
            }

            if (i < lines.lastIndex) {
                val s = sb.length
                sb.append("\n")
                if (line.isBlank()) sb.setSpan(RelativeSizeSpan(0.55f), s, sb.length, FL)
            }
        }
        return sb
    }

    private fun appendAccent(sb: SpannableStringBuilder, t: String, color: Int) {
        val s = sb.length
        sb.append(t)
        sb.setSpan(StyleSpan(Typeface.BOLD), s, sb.length, FL)
        sb.setSpan(ForegroundColorSpan(color), s, sb.length, FL)
    }

    private fun appendInline(sb: SpannableStringBuilder, t: String, strong: Int) {
        var last = 0
        for (m in boldRe.findAll(t)) {
            sb.append(t.substring(last, m.range.first))
            val s = sb.length
            sb.append(m.groupValues[1])
            sb.setSpan(StyleSpan(Typeface.BOLD), s, sb.length, FL)
            sb.setSpan(ForegroundColorSpan(strong), s, sb.length, FL)
            last = m.range.last + 1
        }
        sb.append(t.substring(last))
    }
}