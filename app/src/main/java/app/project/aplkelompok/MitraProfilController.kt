package app.project.aplkelompok

import android.content.Context
import android.net.Uri
import android.view.View
import androidx.core.widget.doOnTextChanged
import app.project.aplkelompok.databinding.FragmentDashboardMitraBinding
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

/** Tab Profil dashboard advokat: edit data profesional + ganti foto. */
class MitraProfilController(
    private val ctx: Context,
    private val b: FragmentDashboardMitraBinding,
    private val host: DashboardMitraFragment,
    private val scope: CoroutineScope,
    private val mitra: JSONObject
) {
    private val mid: String = mitra.str("id")
    private var selectedSpec = ""
    private var available = mitra.optBoolean("is_available", true)

    private val specs = listOf(
        "Pidana",
        "Hukum Pidana",
        "Perdata",
        "Hukum Perdata",
        "Bisnis",
        "Hukum Bisnis",
        "Keluarga",
        "Hukum Keluarga",
        "Properti",
        "Ketenagakerjaan",
        "Hukum Pajak"
    )

    init {
        listOf(b.fNama, b.fNia, b.fPengalaman, b.fLulusan, b.fJurusan, b.fKab, b.fProvinsi, b.fBio)
            .forEach { it.setOnFocusChangeListener { v, f -> v.isActivated = f } }
        b.fBio.doOnTextChanged { t, _, _, _ -> b.tvBioCount.text = "${t?.length ?: 0}/500" }
        b.fSpesialisasi.setOnClickListener { chooseSpec() }
        b.btnSave.setOnClickListener { save() }
        b.btnReset.setOnClickListener {
            fill()
            b.tvSaveHint.text = ""
        }
        b.btnPickPhoto.setOnClickListener { host.pickPhoto() }
        b.availToggle.setOnClickListener { toggleAvail() }
        fill()
        renderAvail()
    }

    private fun renderAvail() {
        b.tvAvailLabel.text = if (available) "Menerima Klien Baru" else "Tidak Menerima Klien Baru"
        b.tvAvailLabel.setTextColor(ctx.getColor(if (available) R.color.emerald500 else R.color.t_text3))
        b.availKnob.background = ctx.getDrawable(if (available) R.drawable.bg_dot_green else R.drawable.bg_dot_blue)
        (b.availKnob.layoutParams as android.widget.FrameLayout.LayoutParams).gravity =
            if (available) android.view.Gravity.END else android.view.Gravity.START
    }

    private fun toggleAvail() {
        val next = !available
        b.availToggle.isEnabled = false
        scope.launch {
            val r = SupabaseRest.update(
                "mitra_ahli?id=eq.$mid",
                JSONObject().put("is_available", next).put("updated_at", nowIso())
            )
            b.availToggle.isEnabled = true
            r.onSuccess {
                available = next
                renderAvail()
                host.toast(
                    "success",
                    if (next) "Ketersediaan Aktif" else "Ketersediaan Nonaktif",
                    if (next) "Kamu ditandai menerima klien baru." else "Kamu ditandai tidak menerima klien baru."
                )
            }.onFailure { e ->
                host.toast("error", "Gagal Mengubah Ketersediaan", e.message ?: "")
            }
        }
    }

    /** Isi formulir dari data mitra terkini. */
    fun fill() {
        b.fNama.setText(mitra.str("nama_lengkap"))
        b.fNia.setText(mitra.str("nomor_nia"))
        b.fPengalaman.setText(mitra.str("pengalaman"))
        b.fLulusan.setText(mitra.str("lulusan"))
        b.fJurusan.setText(mitra.str("jurusan"))
        b.fKab.setText(mitra.str("kabupaten"))
        b.fProvinsi.setText(mitra.str("provinsi"))
        b.fBio.setText(mitra.str("bio_singkat"))
        setSpec(mitra.str("spesialisasi"))
        refreshCard()
    }

    private fun setSpec(v: String) {
        selectedSpec = v
        b.fSpesialisasi.text = v.ifBlank { "Pilih Spesialisasi" }
        b.fSpesialisasi.setTextColor(ctx.getColor(if (v.isBlank()) R.color.t_text4 else R.color.t_text1))
    }

    private fun chooseSpec() {
        val list = if (selectedSpec.isNotBlank() && selectedSpec !in specs) specs + selectedSpec else specs
        MaterialAlertDialogBuilder(ctx)
            .setTitle("Spesialisasi")
            .setItems(list.toTypedArray()) { _, i -> setSpec(list[i]) }
            .show()
    }

    /** Kartu nama + foto di bagian atas tab profil. */
    private fun refreshCard() {
        val nama = mitra.str("nama_lengkap").ifBlank { "Advokat" }
        b.tvProfilNama.text = nama
        val spec = mitra.str("spesialisasi")
        if (spec.isBlank()) b.tvProfilSpec.visibility = View.GONE
        else {
            b.tvProfilSpec.visibility = View.VISIBLE
            b.tvProfilSpec.text = spec
        }
        val fallback = clientAvatar(nama)
        ImageLoader.load(scope, mitra.str("foto_profil_url").ifBlank { fallback }, b.ivProfilAvatar, fallback = fallback)
        b.ivProfilAvatar.roundCorners(20)
    }

    private fun save() {
        val nama = b.fNama.text.toString().trim()
        if (nama.isEmpty()) {
            host.toast("warning", "Nama wajib diisi")
            return
        }
        val exp = b.fPengalaman.text.toString().trim().toIntOrNull()
        val updates = JSONObject()
            .put("nama_lengkap", nama)
            .put("nomor_nia", b.fNia.text.toString().trim())
            .put("spesialisasi", selectedSpec)
            .put("pengalaman", exp ?: JSONObject.NULL)
            .put("lulusan", b.fLulusan.text.toString().trim())
            .put("jurusan", b.fJurusan.text.toString().trim())
            .put("kabupaten", b.fKab.text.toString().trim())
            .put("provinsi", b.fProvinsi.text.toString().trim())
            .put("bio_singkat", b.fBio.text.toString().trim())

        b.btnSave.isEnabled = false
        b.btnSave.alpha = 0.6f
        b.tvSave.text = "Menyimpan..."
        scope.launch {
            val r = SupabaseRest.update("mitra_ahli?id=eq.$mid", updates)
            r.onSuccess {
                val keys = updates.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    mitra.put(k, updates.get(k))
                }
                refreshCard()
                host.updateHeader()
                b.tvSaveHint.text = "✓ Tersimpan"
                host.toast("success", "Profil berhasil diperbarui!")
            }.onFailure { e ->
                b.tvSaveHint.text = ""
                host.toast("error", "Gagal menyimpan profil", e.message ?: "")
            }
            b.btnSave.isEnabled = true
            b.btnSave.alpha = 1f
            b.tvSave.text = "Simpan Perubahan"
        }
    }

    // ---------- foto profil ----------

    fun upload(uri: Uri) {
        scope.launch {
            val mime = ctx.contentResolver.getType(uri) ?: "image/jpeg"
            if (!mime.startsWith("image/")) {
                host.toast("warning", "File harus berupa gambar")
                return@launch
            }
            val bytes = withContext(Dispatchers.IO) {
                runCatching { ctx.contentResolver.openInputStream(uri)?.use { it.readBytes() } }.getOrNull()
            }
            if (bytes == null) {
                host.toast("error", "Gagal membaca gambar")
                return@launch
            }
            if (bytes.size > 3 * 1024 * 1024) {
                host.toast("warning", "Foto terlalu besar", "Maksimal 3 MB")
                return@launch
            }

            host.toast("info", "Mengunggah foto...")
            val ext = mime.substringAfter('/').substringBefore('+').ifBlank { "jpg" }
            val path = "mitra/$mid/avatar-${System.currentTimeMillis()}.$ext"
            val up = SupabaseRest.uploadStorage("avatars", path, bytes, mime)
            up.onSuccess { url ->
                SupabaseRest.update("mitra_ahli?id=eq.$mid", JSONObject().put("foto_profil_url", url))
                    .onSuccess {
                        mitra.put("foto_profil_url", url)
                        refreshCard()
                        host.toast("success", "Foto profil diperbarui!")
                    }
                    .onFailure { e -> host.toast("error", "Foto terunggah, tapi gagal disimpan", e.message ?: "") }
            }.onFailure { e -> host.toast("error", "Gagal mengunggah foto", e.message ?: "") }
        }
    }
}
