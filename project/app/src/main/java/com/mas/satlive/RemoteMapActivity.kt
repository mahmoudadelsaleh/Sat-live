package com.mas.satlive

import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import org.json.JSONObject

/**
 * الريموت المبرمج: خريطة أوامر JSON لكل بروفايل، مع أزرار جاهزة حسب البروتوكول،
 * وإمكانية تعديل أي زر أو إضافة أزرار جديدة.
 */
class RemoteMapActivity : AppCompatActivity() {
    private lateinit var store: Store
    private var profile: ReceiverProfile? = null
    private val cmds = LinkedHashMap<String, Cmd>()
    private lateinit var box: LinearLayout
    private lateinit var head: TextView

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun toast(t: String) = Toast.makeText(this, t, Toast.LENGTH_SHORT).show()

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        store = Store(this)
        val p = Profiles.active(this)
        profile = p
        if (p != null) cmds.putAll(p.commands)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            setBackgroundColor(Color.parseColor("#0F0E2A"))
            setPadding(dp(12), dp(12), dp(12), dp(12))
        }
        val bar = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        bar.addView(TextView(this).apply {
            text = "‹ رجوع"
            setTextColor(Color.parseColor("#FF9800"))
            textSize = 15f
            setPadding(dp(6), dp(6), dp(14), dp(6))
            setOnClickListener { finish() }
        })
        bar.addView(TextView(this).apply {
            text = "الريموت المبرمج"
            setTextColor(Color.WHITE)
            textSize = 19f
            typeface = Typeface.DEFAULT_BOLD
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        root.addView(bar)

        head = TextView(this).apply {
            textSize = 12f
            setTextColor(Color.parseColor("#B0BEC5"))
            setPadding(dp(4), dp(2), dp(4), dp(8))
        }
        root.addView(head)

        box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(ScrollView(this).apply { addView(box) }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        fun action(t: String, a: () -> Unit) = TextView(this).apply {
            text = t
            setTextColor(Color.WHITE)
            textSize = 13f
            gravity = Gravity.CENTER
            setPadding(dp(10), dp(11), dp(10), dp(11))
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(Color.parseColor("#3A3D5C"), Color.parseColor("#262840"))
            ).apply {
                cornerRadius = dp(16).toFloat()
                setStroke(dp(1), Color.parseColor("#55587A"))
            }
            setOnClickListener { a() }
        }
        root.addView(action("➕ إضافة زر جديد") { addKey() }, lp())
        root.addView(action("↺ استعادة الأوامر الجاهزة للبروتوكول") { resetPreset() }, lp())
        root.addView(action("🧾 تعديل الخريطة كـJSON") { editJson() }, lp())
        root.addView(action("💾 حفظ") { save() }, lp())
        setContentView(root)

        if (p == null) {
            toast("لا يوجد بروفايل نشط. أضف بروفايل أولاً.")
            head.text = "لا يوجد بروفايل نشط."
            return
        }
        head.text = p.name + " • " + Protocols.label(p.protocol) + "\n" + Profiles.noteFor(p.protocol)
        render()
    }

    private fun lp() = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
        topMargin = dp(8)
    }

    private fun render() {
        box.removeAllViews()
        for ((k, v) in cmds) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(12), dp(8), dp(12), dp(8))
                background = GradientDrawable().apply {
                    setColor(Color.parseColor("#1E1F2D"))
                    cornerRadius = dp(14).toFloat()
                }
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(6) }
            }
            val top = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            top.addView(TextView(this).apply {
                text = k
                setTextColor(Color.WHITE)
                textSize = 14f
                typeface = Typeface.DEFAULT_BOLD
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            top.addView(TextView(this).apply {
                text = if (v.kind == "tcp") "TCP" else v.method
                setTextColor(Color.parseColor("#4FC3F7"))
                textSize = 11f
            })
            row.addView(top)
            row.addView(TextView(this).apply {
                text = if (v.kind == "tcp") v.line else v.path
                setTextColor(Color.parseColor("#90A4AE"))
                textSize = 12f
            })
            val acts = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            acts.addView(TextView(this).apply {
                text = "تعديل"
                setTextColor(Color.parseColor("#FFB74D"))
                textSize = 12f
                setPadding(dp(8), dp(6), dp(8), dp(6))
                setOnClickListener { editKey(k) }
            })
            acts.addView(TextView(this).apply {
                text = "حذف"
                setTextColor(Color.parseColor("#EF9A9A"))
                textSize = 12f
                setPadding(dp(8), dp(6), dp(8), dp(6))
                setOnClickListener {
                    cmds.remove(k)
                    render()
                }
            })
            row.addView(acts)
            box.addView(row)
        }
        if (cmds.isEmpty()) {
            box.addView(TextView(this).apply {
                text = "لا توجد أوامر. اضغط «إضافة زر جديد» أو «استعادة الأوامر الجاهزة»."
                setTextColor(Color.parseColor("#B0BEC5"))
                textSize = 13f
                setPadding(dp(6), dp(12), dp(6), dp(6))
            })
        }
    }

    private fun editKey(key: String) {
        val cur = cmds[key] ?: Cmd()
        val ll = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            setPadding(dp(18), dp(6), dp(18), dp(6))
        }
        fun field(label: String, value: String, num: Boolean = false): EditText {
            ll.addView(TextView(this).apply {
                text = label
                textSize = 12f
                setTextColor(Color.parseColor("#B0BEC5"))
                setPadding(0, dp(8), 0, 0)
            })
            val e = EditText(this).apply {
                setText(value)
                setSingleLine()
                if (num) inputType = InputType.TYPE_CLASS_NUMBER
            }
            ll.addView(e)
            return e
        }
        var kind = cur.kind
        val fMethod = field("نوع الطلب (GET/POST)", cur.method)
        val fPath = field("مسار HTTP (مثال /api/ir/power أو /web/remotecontrol?command=103)", cur.path)
        val fLine = field("سطر TCP (لو الأمر على منفذ التحكم)", cur.line)
        val kindBtn = TextView(this).apply {
            text = "النوع: " + (if (kind == "tcp") "TCP" else "HTTP") + "  (اضغط للتغيير)"
            setTextColor(Color.WHITE)
            setTextSize(13f)
            setPadding(dp(10), dp(10), dp(10), dp(10))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#2A2C42"))
                cornerRadius = dp(12).toFloat()
            }
            setOnClickListener {
                kind = if (kind == "tcp") "http" else "tcp"
                text = "النوع: " + (if (kind == "tcp") "TCP" else "HTTP") + "  (اضغط للتغيير)"
            }
        }
        ll.addView(kindBtn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(10) })
        AlertDialog.Builder(this)
            .setTitle("تعديل الأمر: $key")
            .setView(ScrollView(this).apply { addView(ll) })
            .setPositiveButton("حفظ") { _, _ ->
                cmds[key] = Cmd(kind, fMethod.text.toString().trim().ifBlank { "GET" }, fPath.text.toString().trim(), fLine.text.toString())
                render()
            }
            .setNegativeButton("إلغاء", null)
            .show()
    }

    private fun addKey() {
        val e = EditText(this).apply { hint = "اسم الزر مثل channel_up"; setSingleLine() }
        AlertDialog.Builder(this)
            .setTitle("زر جديد")
            .setView(e)
            .setPositiveButton("التالي") { _, _ ->
                val k = e.text.toString().trim()
                if (k.isBlank()) {
                    toast("اكتب اسم الزر")
                } else {
                    cmds.putIfAbsent(k, Cmd())
                    editKey(k)
                }
            }
            .setNegativeButton("إلغاء", null)
            .show()
    }

    private fun resetPreset() {
        val p = profile ?: return
        AlertDialog.Builder(this)
            .setTitle("استعادة الأوامر الجاهزة")
            .setMessage("سيتم استبدال الأوامر الحالية بأوامر ${Protocols.label(p.protocol)} الجاهزة.")
            .setPositiveButton("استعادة") { _, _ ->
                cmds.clear()
                cmds.putAll(Profiles.commandsFor(p.protocol))
                render()
            }
            .setNegativeButton("إلغاء", null)
            .show()
    }

    private fun editJson() {
        val o = JSONObject()
        for ((k, v) in cmds) {
            o.put(k, JSONObject().put("kind", v.kind).put("method", v.method).put("path", v.path).put("line", v.line))
        }
        val e = EditText(this).apply {
            setText(o.toString(2))
            textSize = 11f
            gravity = Gravity.TOP or Gravity.START
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            minLines = 10
            setTextColor(Color.WHITE)
        }
        AlertDialog.Builder(this)
            .setTitle("خريطة الأوامر JSON")
            .setView(ScrollView(this).apply { addView(e) })
            .setPositiveButton("حفظ") { _, _ ->
                try {
                    val obj = JSONObject(e.text.toString())
                    val next = LinkedHashMap<String, Cmd>()
                    val it = obj.keys()
                    while (it.hasNext()) {
                        val k = it.next()
                        val v = obj.optJSONObject(k) ?: continue
                        next[k] = Cmd(
                            v.optString("kind", "http"),
                            v.optString("method", "GET"),
                            v.optString("path", ""),
                            v.optString("line", "")
                        )
                    }
                    cmds.clear()
                    cmds.putAll(next)
                    render()
                } catch (ex: Exception) {
                    toast("JSON غير صالح: " + (ex.message ?: ""))
                }
            }
            .setNegativeButton("إلغاء", null)
            .show()
    }

    private fun save() {
        val p = profile ?: return
        Profiles.upsert(this, p.copy(commands = LinkedHashMap(cmds)))
        toast("تم حفظ ${cmds.size} أمر في ${p.name}")
        finish()
    }
}
