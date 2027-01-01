package com.mas.iptvmas

import android.graphics.Color
import android.net.Uri
import android.provider.OpenableColumns
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity

/** تبويب «المصادر»: Xtream أو رابط m3u أو ملف m3u أو رابط مباشر. */
class SourcesPage(
    private val act: AppCompatActivity,
    private val prefs: Prefs,
    private val onChanged: () -> Unit,
    private val onPlayDirect: (String, String) -> Unit
) : ScrollView(act) {

    private val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
    private val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT
    private lateinit var box: LinearLayout

    private val pickFile = act.registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) importFile(uri)
    }

    init {
        setBackgroundColor(Ui.BG)
        box = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            setPadding(Ui.dp(act, 12), Ui.dp(act, 10), Ui.dp(act, 12), Ui.dp(act, 24))
        }
        addView(box, LayoutParams(MATCH, WRAP))
        render()
    }

    fun render() {
        box.removeAllViews()
        val add = Ui.button(act, "＋  إضافة مصدر", true)
        add.setOnClickListener { addDialog(null) }
        box.addView(add, LinearLayout.LayoutParams(MATCH, WRAP).apply { bottomMargin = Ui.dp(act, 4) })

        val list = prefs.sources
        if (list.isEmpty()) {
            box.addView(
                Ui.tv(act, "مفيش مصادر لسه.\nاضغط «إضافة مصدر» واختار: سيرفر Xtream، أو رابط ملف m3u، أو ملف من الجهاز.", 12f, Ui.DIM)
                    .apply { setPadding(0, Ui.dp(act, 16), 0, 0) },
                LinearLayout.LayoutParams(MATCH, WRAP)
            )
            return
        }
        for (s in list) {
            val card = Ui.card(act)
            val head = LinearLayout(act).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                layoutDirection = View.LAYOUT_DIRECTION_RTL
            }
            val active = s.id == prefs.activeSourceId
            head.addView(
                Ui.tv(act, s.name, 15f, if (active) Ui.ACCENT2 else Ui.TEXT, true),
                LinearLayout.LayoutParams(0, WRAP, 1f)
            )
            if (active) head.addView(Ui.tv(act, "● شغّال", 11f, Ui.OK, true), LinearLayout.LayoutParams(WRAP, WRAP))
            card.addView(head, LinearLayout.LayoutParams(MATCH, WRAP))
            card.addView(
                Ui.tv(act, s.typeLabel() + "  ·  " + s.detail(), 11f, Ui.DIM).apply {
                    setPadding(0, Ui.dp(act, 4), 0, 0)
                },
                LinearLayout.LayoutParams(MATCH, WRAP)
            )
            val actions = LinearLayout(act).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutDirection = View.LAYOUT_DIRECTION_RTL
            }
            val use = Ui.button(act, if (s.type == "direct") "تشغيل" else "تحديد")
            use.setOnClickListener {
                prefs.activeSourceId = s.id
                onChanged()
                render()
                if (s.type == "direct") onPlayDirect(s.name, s.url)
            }
            val edit = Ui.button(act, "تعديل")
            edit.setOnClickListener { addDialog(s) }
            val del = Ui.button(act, "حذف")
            del.setOnClickListener { confirmDelete(s) }
            actions.addView(use, LinearLayout.LayoutParams(0, WRAP, 1f))
            actions.addView(edit, LinearLayout.LayoutParams(0, WRAP, 1f).apply { marginStart = Ui.dp(act, 6) })
            actions.addView(del, LinearLayout.LayoutParams(0, WRAP, 1f).apply { marginStart = Ui.dp(act, 6) })
            card.addView(actions, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = Ui.dp(act, 10) })
            box.addView(card, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = Ui.dp(act, 10) })
        }
    }

    private fun confirmDelete(s: Source) {
        AlertDialog.Builder(act)
            .setTitle("حذف " + s.name + "؟")
            .setMessage("هتتشال القنوات المحفوظة بتاعتها كمان.")
            .setPositiveButton("حذف") { _, _ ->
                prefs.removeSource(s.id)
                onChanged()
                render()
            }
            .setNegativeButton("إلغاء", null)
            .show()
    }

    private fun addDialog(existing: Source?) {
        val options = arrayOf(
            "سيرفر Xtream  (رابط + يوزر + باسورد)",
            "رابط ملف M3U / M3U8",
            "ملف M3U من الجهاز",
            "رابط تشغيل مباشر (قناة واحدة)"
        )
        AlertDialog.Builder(act)
            .setTitle(if (existing == null) "إضافة مصدر" else "تعديل " + existing.name)
            .setItems(options) { _, which ->
                when (which) {
                    0 -> xtreamDialog(existing)
                    1 -> urlDialog(existing, "m3u")
                    2 -> pickFile.launch(arrayOf("*/*"))
                    else -> urlDialog(existing, "direct")
                }
            }
            .show()
    }

    private fun wrap(children: List<View>): LinearLayout {
        val l = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            setPadding(Ui.dp(act, 18), Ui.dp(act, 10), Ui.dp(act, 18), Ui.dp(act, 6))
        }
        for (c in children) l.addView(c, LinearLayout.LayoutParams(MATCH, WRAP))
        return l
    }

    private fun xtreamDialog(existing: Source?) {
        val name = Ui.field(act, "اسم المصدر", existing?.name ?: "")
        val host = Ui.field(act, "السيرفر (رابط أو آيبي)", existing?.host ?: "")
        val port = Ui.field(act, "البورت (اختياري)", existing?.port ?: "", true)
        val user = Ui.field(act, "اليوزر", existing?.user ?: "")
        val pass = Ui.field(act, "الباسورد", existing?.pass ?: "")
        host.layoutDirection = View.LAYOUT_DIRECTION_LTR
        port.layoutDirection = View.LAYOUT_DIRECTION_LTR
        user.layoutDirection = View.LAYOUT_DIRECTION_LTR
        pass.layoutDirection = View.LAYOUT_DIRECTION_LTR
        val view = wrap(
            listOf(
                Ui.label(act, "الاسم"), name,
                Ui.label(act, "السيرفر"), host,
                Ui.label(act, "البورت"), port,
                Ui.label(act, "اليوزر"), user,
                Ui.label(act, "الباسورد"), pass
            )
        )
        AlertDialog.Builder(act)
            .setTitle("سيرفر Xtream")
            .setView(view)
            .setPositiveButton("حفظ") { _, _ ->
                val h = host.text.toString().trim()
                val u = user.text.toString().trim()
                if (h.isEmpty() || u.isEmpty()) {
                    toast("اكتب السيرفر واليوزر")
                    return@setPositiveButton
                }
                val s = Source(
                    id = existing?.id ?: newId(),
                    type = "xtream",
                    name = name.text.toString().trim().ifBlank { h },
                    host = h, port = port.text.toString().trim(),
                    user = u, pass = pass.text.toString().trim()
                )
                prefs.addSource(s)
                onChanged()
                render()
            }
            .setNegativeButton("إلغاء", null)
            .show()
    }

    private fun urlDialog(existing: Source?, type: String) {
        val name = Ui.field(act, "اسم المصدر", existing?.name ?: "")
        val url = Ui.field(act, if (type == "m3u") "https://…/list.m3u" else "https://…/stream.m3u8", existing?.url ?: "")
        url.layoutDirection = View.LAYOUT_DIRECTION_LTR
        val view = wrap(listOf(Ui.label(act, "الاسم"), name, Ui.label(act, "الرابط"), url))
        AlertDialog.Builder(act)
            .setTitle(if (type == "m3u") "رابط M3U" else "رابط مباشر")
            .setView(view)
            .setPositiveButton("حفظ") { _, _ ->
                val u = url.text.toString().trim()
                if (u.isEmpty()) {
                    toast("اكتب الرابط")
                    return@setPositiveButton
                }
                val s = Source(
                    id = existing?.id ?: newId(),
                    type = type,
                    name = name.text.toString().trim().ifBlank { u.substringAfterLast('/').substringBefore('?').ifBlank { "مصدر" } },
                    url = u
                )
                prefs.addSource(s)
                onChanged()
                render()
            }
            .setNegativeButton("إلغاء", null)
            .show()
    }

    private fun importFile(uri: Uri) {
        val label = displayName(uri)
        val text = try {
            act.contentResolver.openInputStream(uri)?.use { String(it.readBytes(), Charsets.UTF_8) }
        } catch (e: Exception) {
            null
        }
        if (text.isNullOrBlank()) {
            toast("تعذّر قراءة الملف")
            return
        }
        val ch = M3u.parse(text)
        if (ch.isEmpty()) {
            toast("الملف مفيهوش قنوات")
            return
        }
        val id = newId()
        val s = Source(id = id, type = "file", name = label, url = label)
        prefs.saveChannels(id, ch)
        prefs.addSource(s)
        onChanged()
        render()
        toast("تم تحميل " + ch.size + " قناة من الملف")
    }

    private fun displayName(uri: Uri): String = try {
        act.contentResolver.query(uri, null, null, null, null)?.use { c ->
            val i = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (i >= 0 && c.moveToFirst()) c.getString(i) else null
        } ?: "ملف.m3u"
    } catch (e: Exception) {
        "ملف.m3u"
    }

    private fun newId(): String = "s" + System.currentTimeMillis()

    private fun toast(t: String) {
        android.widget.Toast.makeText(act, t, android.widget.Toast.LENGTH_SHORT).show()
    }
}
