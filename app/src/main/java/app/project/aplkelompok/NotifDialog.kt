package app.project.aplkelompok

import android.content.Context
import android.content.res.ColorStateList
import android.os.Bundle
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.appcompat.app.AppCompatDialog
import app.project.aplkelompok.databinding.DialogNotifBinding
import app.project.aplkelompok.databinding.ItemNotifBinding

/** Panel notifikasi (setara #notifPanel di index.html). */
class NotifDialog(
    private val ctx: Context,
    private val items: List<DashboardFragment.NotifItem>,
    private val isRead: (DashboardFragment.NotifItem) -> Boolean,
    private val onItemClick: (DashboardFragment.NotifItem) -> Unit,
    private val onMarkAll: () -> Unit
) : AppCompatDialog(ctx, R.style.Theme_LawyersAI_Dialog) {

    private lateinit var b: DialogNotifBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        b = DialogNotifBinding.inflate(LayoutInflater.from(ctx))
        setContentView(b.root)

        window?.let { w ->
            w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            w.setGravity(Gravity.TOP or Gravity.END)
            w.setDimAmount(0.25f)
            val lp = w.attributes
            lp.y = ctx.dp(56)
            w.attributes = lp
        }
        setCanceledOnTouchOutside(true)
        b.card.layoutParams.width = ctx.dialogWidth(360, 12)

        b.btnMarkAll.setOnClickListener {
            onMarkAll()
            render()
        }

        // batasi tinggi daftar maksimal 70% layar
        b.scroll.post {
            val max = (ctx.resources.displayMetrics.heightPixels * 0.7f).toInt() - ctx.dp(90)
            if (b.scroll.height > max) {
                b.scroll.layoutParams = b.scroll.layoutParams.apply { height = max }
            }
        }
        render()
    }

    private fun barColor(type: String) = when (type) {
        "unread" -> 0xFF3B82F6.toInt()
        "success" -> 0xFF10B981.toInt()
        "warning" -> 0xFFF59E0B.toInt()
        else -> 0xFF8B5CF6.toInt()
    }

    private fun render() {
        b.list.removeAllViews()
        if (items.isEmpty()) {
            b.emptyView.visibility = View.VISIBLE
            return
        }
        b.emptyView.visibility = View.GONE

        for (n in items) {
            val nb = ItemNotifBinding.inflate(LayoutInflater.from(ctx), b.list, false)
            val read = isRead(n)

            nb.notifBar.setBackgroundColor(barColor(n.type))
            nb.notifIconBox.tint(n.iconBg)
            nb.notifIcon.setImageResource(n.icon)
            nb.notifIcon.imageTintList = ColorStateList.valueOf(n.iconFg)

            nb.notifTitle.text = n.title
            nb.notifTitle.setTextColor(ctx.getColor(if (read) R.color.t_text3 else R.color.t_text1))
            nb.notifBody.text = n.body
            nb.notifTime.text = n.time
            nb.notifDot.visibility = if (read) View.GONE else View.VISIBLE

            nb.root.setOnClickListener {
                onItemClick(n)
                dismiss()
            }
            b.list.addView(nb.root)
        }
    }
}