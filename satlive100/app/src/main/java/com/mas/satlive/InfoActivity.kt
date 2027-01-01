package com.mas.satlive

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.button.MaterialButton

/** صفحتا «طريقة التشغيل» و«عن البرنامج والمطوّر». */
class InfoActivity : AppCompatActivity() {
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val about = intent.getStringExtra("mode") == "about"
        val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
        val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            setPadding(dp(18), dp(18), dp(18), dp(30))
        }
        fun head(t: String) = col.addView(TextView(this).apply {
            text = t; textSize = 16f; setTextColor(Color.parseColor("#FF9800"))
            setTypeface(typeface, android.graphics.Typeface.BOLD)
        }, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(16) })
        fun para(t: String) = col.addView(TextView(this).apply {
            text = t; textSize = 14f; setTextColor(Color.WHITE); setLineSpacing(0f, 1.25f)
        }, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(4) })

        if (about) {
            col.addView(TextView(this).apply {
                text = "SATipMAS"; textSize = 28f; gravity = Gravity.CENTER
            }, LinearLayout.LayoutParams(MATCH, WRAP))
            val ver = try { packageManager.getPackageInfo(packageName, 0).versionName } catch (e: Exception) { "1.3" }
            col.addView(TextView(this).apply {
                text = "الإصدار $ver"; textSize = 13f; setTextColor(Color.LTGRAY); gravity = Gravity.CENTER
            }, LinearLayout.LayoutParams(MATCH, WRAP))

            head("ما هو؟")
            para("تطبيق لمشاهدة قنوات رسيفرات الأقمار الصناعية التي تبث على الشبكة (SAT>IP / منصة Availink) والتحكم بها من الهاتف عبر الواي فاي.")
            head("المزايا")
            para("• ريموت كامل على شكل الريموت الأصلي بسبعة ألوان، يظهر كاملاً بلا تمرير\n• نافذة مشاهدة صغيرة في تاب الريموت، وقنوات ومحطات تحتها\n• تاب مشاهدة كله فيديو بملء الشاشة العرضية، وشريط أيقونات يظهر ٣ ثوانٍ\n• لوحة جانبية شفافة ٣٠٪ للقنوات والمحطات\n• جلب كل القنوات ومحطات الراديو أول تشغيل، بلا تكرار\n• تشغيل القناة التي على الرسيفر عند الفتح، ومتابعة آيبي الرسيفر تلقائياً\n• تمييز القناة الشغالة بإطار أخضر وقنوات نفس التردد بإطار أصفر\n• بفر بضغطة وفحص قنوات ثانية لكل قناة\n• تاب IPTV: سيرفر وبورت ويوزر وباسورد أو رابط مباشر أو ملف m3u\n• التشغيل في الخلفية بنافذة عائمة صغيرة\n• مفضلة وتصنيفات تُعدَّل من القائمة\n• مقياس لضبط الطبق بالصفير، ومشاركة الملفات إلى DLNA\n• اكتشاف تلقائي لآيبي الرسيفر")
            head("الخصوصية")
            para("التطبيق لا يجمع بيانات ولا يحتوي إعلانات، ويتصل فقط بالرسيفر وأجهزة شبكتك المحلية.")
            head("تنبيه")
            para("التطبيق مستقل وغير تابع لأي شركة. أسماء ECast وSat2IP وAvailink وVLC تعود لأصحابها وتُذكر لبيان التوافق فقط. قد تختلف الأجهزة في الدعم الكامل للمزايا.")
            head("التراخيص")
            para("يستخدم التطبيق مكتبة libVLC من مشروع VideoLAN (رخصة LGPL v2.1 أو أحدث). الشيفرة المصدرية للمكتبة متاحة على videolan.org.")
            head("المطوّر")
            para("أ. محمود عادل صالح\nمعلم رياضيات ومطوّر تقنيات تعليمية، يبني منصات وأدوات تعليمية للطلاب في المراحل الابتدائية والإعدادية والثانوية، ومنها التعليم الأزهري.\nهذا التطبيق أحد مشاريعه البرمجية.")
            col.addView(MaterialButton(this).apply {
                text = "طريقة التشغيل"
                setOnClickListener { startActivity(Intent(this@InfoActivity, InfoActivity::class.java).putExtra("mode", "help")) }
            }, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(22) })
        } else {
            col.addView(TextView(this).apply {
                text = "طريقة التشغيل"; textSize = 24f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
            }, LinearLayout.LayoutParams(MATCH, WRAP))

            head("١) البداية")
            para("وصّل الهاتف بنفس شبكة الواي فاي للرسيفر (أو شغّل الهوت سبوت واجعل الرسيفر يتصل به). عند أول فتح يبحث التطبيق عن الرسيفر، ويجلب كل القنوات ثم محطات الراديو، ويشغّل القناة التي يعرضها الرسيفر الآن. أول شاشة هي الريموت.")
            head("٢) تبويبات التطبيق")
            para("الريموت · المشاهدة · IPTV · التفعيل · ريمونتات. اسحب شريط التبويبات جانباً لو ما ظهرش كله.")
            head("٣) تاب الريموت")
            para("الريموت على شكل الريموت الأصلي، والضغط المطوّل على الأسهم وVOL وPAGE يكرر الأمر. على الجانب: نافذة مشاهدة صغيرة للقناة الحالية (لمسة توقف ولمسة تعمل)، وتحتها زر لون الريموت — كل ضغطة تغيّر اللون مباشرة من غير قائمة — ثم زرَّي 📺 قنوات و 📻 محطات، وتحتهم القائمة بخط صغير: الرقم ثم الاسم.")
            head("٤) تاب المشاهدة")
            para("التاب كله نافذة الفيديو، عرضي بكامل الشاشة. المس الشاشة يظهر شريط أيقونات صغير ويختفي بعد ٣ ثوانٍ: 📺 قنوات، 📻 محطات، ▼ و▲ لتغيير القناة، ⏸ تشغيل/إيقاف، ⏱ بفر، ⛶ مقاس الصورة، 🔒 قفل، ✕ رجوع للريموت. القنوات والمحطات تفتح في لوحة جانبية شفافة عرضها ٣٠٪ من الشاشة.")
            head("٥) القفل والإيماءات")
            para("🔒 يقفل لمس الشاشة ويبقى ظاهراً باهتاً في الأسفل، وفتحه بضغطة مطولة عليه. السحب الرأسي على يمين الشاشة للصوت ويساره للسطوع، والنقر المزدوج يوقف ويعمل.")
            head("٦) مستوى الصوت")
            para("الرسيفر لا يرسل مستوى صوته للتطبيق، فالرقم المعروض تقديري ويُحسب من ضغطات VOL داخل التطبيق.")
            head("٧) وضعا التشغيل")
            para("«مع التلفاز»: اختيار القناة يكتب رقمها على ريموت الرسيفر فتتغير على التلفاز أيضاً.\n«محلي فقط»: تتغير القناة على الهاتف دون لمس التلفاز.")
            head("٨) نفس التردد")
            para("في القوائم: القناة الشغالة بإطار أخضر، وكل قناة على نفس ترددها بإطار أصفر. زر «نفس التردد» في الإعدادات يعرض قنوات التردد وحدها.")
            head("٩) البفر والفحص")
            para("⏱ في شريط المشاهدة: كل ضغطة تزيد البفر ثانية، وعند الضغطة العاشرة يرجع للصفر تلقائياً، والضغط المطوّل يصفّره فوراً. و«فحص جودة القنوات» في الإعدادات يقيس كل قناة في ثانية واحدة ويعلّم الثقيلة.")
            head("١٠) إن كانت القناة تتقطع")
            para("• زد البفر من زر ⏱\n• شغّل فحص القنوات واعرف الثقيلة\n• قرّب الهاتف من الرسيفر أو استخدم 5GHz أو كابل\n• لو تغيّر آيبي الرسيفر التطبيق يتبعه تلقائياً، ولو لم يجده افتح الإعدادات ← بحث تلقائي")
            head("١١) تاب IPTV")
            para("سيرفر وبورت ويوزر وباسورد (Xtream) ويجلب القنوات، أو رابط مباشر، أو ملف m3u/m3u8 من الجهاز. كله يشتغل على نفس المشغل المدمج.")
            head("١٢) التشغيل في الخلفية")
            para("لو خرجت من التطبيق وهو شغال، الفيديو يكمل في نافذة عائمة صغيرة (صورة داخل صورة) للقنوات والمحطات.")
            head("١٣) المفضلة والتصنيفات")
            para("ضغطة مطولة على أي قناة: «★ أضف إلى المفضلة» أو «🏷 تعديل التصنيفات». فلتر ★ يعرض المفضلة.")
            head("١٤) الاشتراك")
            para("أسبوع تجربة بالمشاهدة، ثم: ٣ شهور ١٠ جنيه، ٦ شهور ٢٠، سنة ٣٠، دائم ٤٠، وكلها بالمشاهدة، وكود تمديد أسبوع. التفعيل من تاب التفعيل: أرسل كود الجهاز للمطوّر عبر واتساب، ثم الصق الكود واضغط تفعيل.\nبعد انتهاء الاشتراك: القناة الشغالة تكمل، وريموت الرسيفر يفضل شغال في الصوت وتغيير القناة وTV/RADIO، وأي زر آخر يقول «غير مشترك»، والقوائم والتنقل بيفتحوا صفحة التفعيل، والنافذة تبقى صغيرة.")
            head("١٥) تاب ريمونتات")
            para("ريموت Qmax GX6605، ريموت Google TV، ذراع الألعاب، ضبط الطبق، مشاركة الصور والفيديو، تشخيص الرسيفر، طريقة التشغيل، وعن البرنامج.")
            head("١٦) ضبط الطبق")
            para("يقيس جودة البث (أخطاء الإرسال) كنسبة وبصفير. حرّك الطبق ببطء وانتظر ثانيتين بعد كل حركة. ١٠٠٪ تعني بثاً بلا أخطاء.")
            head("١٧) الخروج والإعدادات")
            para("الإعدادات من ☰، وزر «إغلاق البرنامج» آخر زر في الإعدادات.")
        }
        setContentView(ScrollView(this).apply {
            setBackgroundColor(Color.parseColor("#0F0E2A"))
            addView(col)
        })
    }
}
