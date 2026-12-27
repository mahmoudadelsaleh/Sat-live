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
                text = brandSpannable(); textSize = 30f; gravity = Gravity.CENTER
            }, LinearLayout.LayoutParams(MATCH, WRAP))
            // صورة المطوّر: نفس صورة DevInfo (res/drawable/dev_photo). لو اتغيّرت بتتغيّر هنا وفي كارت الراديو.
            val photoBox = android.widget.FrameLayout(this)
            val ph = RadioArt.circlePhoto(this)
            if (ph != null) {
                photoBox.addView(android.widget.ImageView(this).apply {
                    scaleType = android.widget.ImageView.ScaleType.CENTER_CROP
                    setImageBitmap(ph)
                }, android.widget.FrameLayout.LayoutParams(dp(92), dp(92), Gravity.CENTER))
            } else {
                photoBox.addView(TextView(this).apply {
                    text = "مكان صورتك"
                    setTextColor(Color.parseColor("#B0BEC5"))
                    textSize = 11f
                    gravity = Gravity.CENTER
                    background = android.graphics.drawable.GradientDrawable().apply {
                        shape = android.graphics.drawable.GradientDrawable.OVAL
                        setColor(Color.parseColor("#1A1A2E"))
                        setStroke(dp(1), Color.parseColor("#55587A"))
                    }
                }, android.widget.FrameLayout.LayoutParams(dp(92), dp(92), Gravity.CENTER))
            }
            col.addView(photoBox, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(6) })
            val ver = try { packageManager.getPackageInfo(packageName, 0).versionName } catch (e: Exception) { "1.3" }
            col.addView(TextView(this).apply {
                text = "الإصدار $ver"; textSize = 13f; setTextColor(Color.LTGRAY); gravity = Gravity.CENTER
            }, LinearLayout.LayoutParams(MATCH, WRAP))

            head("ما هو؟")
            para("تطبيق لمشاهدة قنوات رسيفرات الأقمار الصناعية التي تبث على الشبكة (SAT>IP / منصة Availink) والتحكم بها من الهاتف عبر الواي فاي.")
            head("المزايا")
            para("• ريموت كامل على شكل الريموت الأصلي، بسبعة ألوان، يظهر كاملاً بلا تمرير\n• لوحة معلومات القناة الحالية: الاسم والرقم والتردد والقمر والشعار\n• جلب القنوات تلقائياً من الرسيفر بنفس ترتيبه\n• مشاهدة القنوات على الهاتف بمشغّل قوي، وتغيير قناة التلفاز من الهاتف\n• تمييز القنوات الواقعة على نفس تردد قناة التلفاز\n• مقياس لضبط الطبق بالصفير\n• تثبيت العرض أفقياً بكامل الشاشة أو رأسياً أعلى الشاشة\n• مشاركة الصور والفيديو إلى أجهزة DLNA\n• اكتشاف تلقائي لآيبي الرسيفر\n• مسح شبكة على مراحل: أجهزة ← IP ← منافذ ← بروتوكولات ← ريموت، مع مشاركة التقرير لأي تطبيق ذكاء اصطناعي")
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
            para("وصّل الهاتف بنفس شبكة الواي فاي للرسيفر (أو شغّل الهوت سبوت واجعل الرسيفر يتصل به). عند فتح التطبيق يبحث عن الرسيفر تلقائياً ثم يجلب القنوات بنفس ترتيبها. أول شاشة هي الريموت، واسحب الشاشة جانباً أو اضغط «المشاهدة» لتنتقل إلى القنوات.")
            head("٢) الريموت")
            para("على شكل الريموت الأصلي. الضغط المطوّل على الأسهم وVOL وPAGE يكرر الأمر. على الجانب لوحة معلومات القناة الحالية: الاسم والرقم والتردد والقمر والشعار (اضغط مطولاً على الشعار لاختيار صورة من الهاتف). زر «لون الريموت» يغيّر ألوانه.")
            head("٣) مستوى الصوت")
            para("الرسيفر لا يرسل مستوى صوته للتطبيق، فالرقم المعروض تقديري ويُحسب من ضغطات VOL داخل التطبيق.")
            head("٤) المشاهدة")
            para("اضغط اسم القناة لتشغيلها. زر ⛶ يعرض الفيديو بملء الشاشة أفقياً، والسهمان ‹ › يغيّران القناة. زر «تدوير تلقائي» يقلّب بين: تدوير تلقائي، أفقي مثبّت بكامل الشاشة، رأسي مثبّت أعلى الشاشة.")
            head("٤-أ) التصنيفات المفضلة")
            para("اضغط مطولاً على أي قناة لتصنيفها: أخبار، رياضة، دراما، أفلام، وثائقي (يمكن أكثر من تصنيف). الأزرار فوق القائمة تعرض كل تصنيف، و«★ المفضلة» تعرض كل ما صنّفته. السابقة والتالية يتنقلان داخل القائمة المعروضة.")
            head("٤-ب) زر التشغيل والإيقاف")
            para("زر ⏹ على الفيديو يبهت تلقائياً كي لا يزعج؛ المس الفيديو ليظهر. وفي صف الأزرار أسفل الفيديو زر «إيقاف/تشغيل» أيضاً.")
            head("٥) وضعا التشغيل")
            para("«مع التلفاز»: اختيار القناة يكتب رقمها على ريموت الرسيفر فتتغير على التلفاز أيضاً.\n«محلي فقط»: تتغير القناة على الهاتف دون لمس التلفاز.")
            head("٦) نفس التردد")
            para("القنوات الواقعة على نفس تردد قناة التلفاز تظهر بنقطة خضراء ●. الزر «نفس التردد» يعرضها وحدها، وهي الأقرب لأن تعمل على الهاتف دون التأثير على التلفاز.")
            head("٧) إن كانت القناة تتقطع")
            para("• زد حجم البفر من الإعدادات (٨٠٠٠ إلى ١٥٠٠٠)\n• استخدم «فحص جودة القنوات» من الإعدادات لمعرفة القنوات الثقيلة\n• قرّب الهاتف من الرسيفر أو استخدم شبكة 5GHz أو كابل للرسيفر\n• أغلق أي تنزيل أو تطبيق آخر يسحب البث من الرسيفر")
            head("٧-أ) زر البفر")
            para("في صفحة المشاهدة زر «بفر +١ث»: كل ضغطة تزيد البفر ثانية واحدة حتى ١٠ ضغطات (+١٠ ثوانٍ)، ويُعاد تشغيل القناة تلقائياً. الضغط المطوّل أو زر «تصفير» يعيده للصفر. استخدمه للقنوات التي تتقطع.")
            head("٧-ب) ريموت Google TV")
            para("من القائمة ← ريموت Google TV: اضغط «بحث» أو اكتب آيبي التلفاز، ثم «إقران» وأدخل الكود الظاهر على الشاشة (مرة واحدة)، وبعدها يتحكم التطبيق بالتلفاز عبر الشبكة: أسهم، OK، رجوع، رئيسية، صوت، تشغيل، وفتح YouTube وNetflix.")
            head("٧-ج) ذراع الألعاب")
            para("من القائمة ← ذراع الألعاب: ذراع افتراضي بعصوين وأزرار وزنادين. يعمل بطريقتين: بلوتوث HID (ذراع حقيقي تناظري، يحتاج أندرويد 9+ ودعم هاتفك) أو عبر شبكة Google TV (أزرار رقمية). نمط «سباق» يوجّه بإمالة الهاتف ويعطي دواستين تناظريتين.")
            head("٧-د) ريموت Qmax GX6605")
            para("من القائمة ← ريموت Qmax GX6605. اكتب آيبي الرسيفر أو اضغط «بحث»، ثم «اتصال». الأرقام مضبوطة، وبقية الأزرار تُربط مرة واحدة بالضغط المطوّل على الزر: جرّب الأكواد بـ«التالي» حتى يتحرك الرسيفر ثم «حفظ».")
            head("٧-هـ) الاشتراك والتفعيل")
            para("يومان تجربة مجانية، ثم تفعيل بكود يصدره المطوّر لجهازك: أرسل «كود الجهاز» عبر زر واتساب الأخضر، وسيرسل لك كود التفعيل فالصقه واضغط «تفعيل». الخطط: ٣ شهور ٢٠ جنيه، ٦ شهور ٣٠ جنيه، سنة ٥٠ جنيه، دائم ١٠٠ جنيه (السنة والدائم مع المشاهدة).")
            head("٨) ضبط الطبق")
            para("من القائمة ☰ ← ضبط الطبق. يقيس جودة البث (أخطاء الإرسال) ويعرضها كنسبة وبصفير. حرّك الطبق ببطء وانتظر ثانيتين بعد كل حركة. القراءة ١٠٠٪ تعني بثاً بلا أخطاء، فثبّت الطبق في منتصف المنطقة التي تبقى فيها ١٠٠٪.")
            head("٩) مشاركة الصور والفيديو")
            para("ترسل الملفات إلى أي جهاز عرض DLNA على الشبكة. قد لا يظهر الرسيفر في القائمة لأنه لا يعلن خدمة عرض.")
            head("١٠) المساعدة")
            para("من القائمة ← تشخيص الرسيفر، ثم انسخ النتيجة لإرسالها عند طلب الدعم. وإن لم تظهر القنوات: الإعدادات ← استيراد القنوات من الرسيفر.")
            head("١١) الخروج")
            para("زر ⏻ الأحمر أعلى الشاشة أو من القائمة ☰.")
        }
        setContentView(ScrollView(this).apply {
            setBackgroundColor(Color.parseColor("#0F0E2A"))
            addView(col)
        })
    }
}
