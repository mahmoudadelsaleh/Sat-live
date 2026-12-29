package com.mas.satlive

import android.content.Context
import android.graphics.Color
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.button.MaterialButton

/**
 * محتوى «طريقة التشغيل» و«عن البرنامج والمطوّر» كـ View واحد.
 * نفس الكود يخدم الشاشة المستقلة والتاب داخل التمرير، فما فيش نسختين يختلفوا.
 */
object InfoPages {
    private val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
    private val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

    private fun dp(ctx: Context, v: Int) = UiKit.dp(ctx, v)

    private fun column(ctx: Context): LinearLayout = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL
        layoutDirection = View.LAYOUT_DIRECTION_RTL
        setPadding(dp(ctx, 18), dp(ctx, 14), dp(ctx, 18), dp(ctx, 30))
    }

    private fun head(ctx: Context, col: LinearLayout, t: String) {
        col.addView(TextView(ctx).apply {
            text = t; textSize = 16f; setTextColor(Color.parseColor("#FF9800"))
            setTypeface(typeface, android.graphics.Typeface.BOLD)
        }, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(ctx, 16) })
    }

    private fun para(ctx: Context, col: LinearLayout, t: String) {
        col.addView(TextView(ctx).apply {
            text = t; textSize = 14f; setTextColor(Color.WHITE); setLineSpacing(0f, 1.25f)
        }, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(ctx, 4) })
    }

    fun help(ctx: Context): View {
        val col = column(ctx)
        col.addView(TextView(ctx).apply {
            text = "طريقة التشغيل"; textSize = 24f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
        }, LinearLayout.LayoutParams(MATCH, WRAP))

        head(ctx, col, "١) البداية")
        para(ctx, col, "وصّل الهاتف بنفس شبكة الواي فاي للرسيفر (أو شغّل الهوت سبوت واجعل الرسيفر يتصل به). عند فتح التطبيق يبحث عن الرسيفر تلقائياً ثم يجلب القنوات بنفس ترتيبها. أول شاشة هي الريموت، واسحب الشاشة جانباً أو اضغط «المشاهدة» لتنتقل إلى القنوات.")
        head(ctx, col, "٢) الريموت")
        para(ctx, col, "على شكل الريموت الأصلي. الضغط المطوّل على الأسهم وVOL وPAGE يكرر الأمر. على الجانب لوحة معلومات القناة الحالية: الاسم والرقم والتردد والقمر والشعار (اضغط مطولاً على الشعار لاختيار صورة من الهاتف). زر «لون الريموت» يغيّر ألوانه.")
        head(ctx, col, "٣) مستوى الصوت")
        para(ctx, col, "الرسيفر لا يرسل مستوى صوته للتطبيق، فالرقم المعروض تقديري ويُحسب من ضغطات VOL داخل التطبيق.")
        head(ctx, col, "٤) المشاهدة")
        para(ctx, col, "اضغط اسم القناة لتشغيلها. ضغطة على الصورة تشغّل أو توقف (بتتنفّذ بعد ثانية عشان ما تتلخبطش مع الضغط المزدوج)، وضغطتان تكبّر الصورة داخل التاب وضغطتان تانيين ترجّعها، وثلاث ضغطات تقفل اللمس وثلاثة تفتحه. السهمان ‹ › يغيّران القناة، وزر ⧉ يصغّر الصورة (صورة داخل صورة). زر «تدوير تلقائي» يقلّب بين: تدوير تلقائي، أفقي مثبّت بكامل الشاشة، رأسي مثبّت أعلى الشاشة.")
        head(ctx, col, "٤-أ) التصنيفات المفضلة")
        para(ctx, col, "اضغط مطولاً على أي قناة لتصنيفها: أخبار، رياضة، دراما، أفلام، وثائقي (يمكن أكثر من تصنيف). الأزرار فوق القائمة تعرض كل تصنيف، و«★ المفضلة» تعرض كل ما صنّفته. السابقة والتالية يتنقلان داخل القائمة المعروضة.")
        head(ctx, col, "٤-ب) زر التشغيل والإيقاف")
        para(ctx, col, "زر ⏹ على الفيديو يبهت تلقائياً كي لا يزعج؛ المس الفيديو ليظهر. وفي صف الأزرار أسفل الفيديو زر «إيقاف/تشغيل» أيضاً.")
        head(ctx, col, "٥) وضعا التشغيل")
        para(ctx, col, "«مع التلفاز»: اختيار القناة يكتب رقمها على ريموت الرسيفر فتتغير على التلفاز أيضاً.\n«محلي فقط»: تتغير القناة على الهاتف دون لمس التلفاز.")
        head(ctx, col, "٦) نفس التردد")
        para(ctx, col, "القنوات الواقعة على نفس تردد قناة التلفاز تظهر بنقطة خضراء ●. الزر «نفس التردد» يعرضها وحدها، وهي الأقرب لأن تعمل على الهاتف دون التأثير على التلفاز.")
        head(ctx, col, "٧) إن كانت القناة تتقطع")
        para(ctx, col, "• زد حجم البفر من الضبط (٨٠٠٠ إلى ١٥٠٠٠)\n• استخدم «فحص جودة القنوات» من الضبط لمعرفة القنوات الثقيلة\n• قرّب الهاتف من الرسيفر أو استخدم شبكة 5GHz أو كابل للرسيفر\n• أغلق أي تنزيل أو تطبيق آخر يسحب البث من الرسيفر")
        head(ctx, col, "٧-أ) زر البفر")
        para(ctx, col, "في صفحة المشاهدة زر «بفر +١ث»: كل ضغطة تزيد البفر ثانية واحدة حتى ١٠ ضغطات (+١٠ ثوانٍ)، ويُعاد تشغيل القناة تلقائياً. الضغط المطوّل أو زر «تصفير» يعيده للصفر. استخدمه للقنوات التي تتقطع.")
        head(ctx, col, "٧-ب) ريموت Google TV")
        para(ctx, col, "تاب «ريموت جوجل تي في»: اضغط «بحث» أو اكتب آيبي التلفاز، ثم «إقران» وأدخل الكود الظاهر على الشاشة (مرة واحدة)، وبعدها يتحكم التطبيق بالتلفاز عبر الشبكة: أسهم، OK، رجوع، رئيسية، صوت، تشغيل، وفتح YouTube وNetflix.")
        head(ctx, col, "٧-ج) ذراع الألعاب")
        para(ctx, col, "من القائمة ☰ ← ذراع الألعاب: ذراع افتراضي بعصوين وأزرار وزنادين. يعمل بطريقتين: بلوتوث HID (ذراع حقيقي تناظري، يحتاج أندرويد 9+ ودعم هاتفك) أو عبر شبكة Google TV (أزرار رقمية). نمط «سباق» يوجّه بإمالة الهاتف ويعطي دواستين تناظريتين.")
        head(ctx, col, "٧-د) ريموت Qmax GX6605")
        para(ctx, col, "من القائمة ☰ ← ريموت Qmax GX6605. اكتب آيبي الرسيفر أو اضغط «بحث»، ثم «اتصال». الأرقام مضبوطة، وبقية الأزرار تُربط مرة واحدة بالضغط المطوّل على الزر: جرّب الأكواد بـ«التالي» حتى يتحرك الرسيفر ثم «حفظ».")
        head(ctx, col, "٧-هـ) الاشتراك والتفعيل")
        para(ctx, col, "يومان تجربة مجانية، ثم تفعيل بكود يصدره المطوّر لجهازك: من تاب «التفعيل» أرسل «كود الجهاز» عبر زر واتساب الأخضر، وسيرسل لك كود التفعيل فالصقه واضغط «تفعيل». الخطط: ٣ شهور ٢٠ جنيه، ٦ شهور ٣٠ جنيه، سنة ٥٠ جنيه، دائم ١٠٠ جنيه (السنة والدائم مع المشاهدة).")
        head(ctx, col, "٨) ضبط الطبق")
        para(ctx, col, "من القائمة ☰ ← ضبط الطبق. يقيس جودة البث (أخطاء الإرسال) ويعرضها كنسبة وبصفير. حرّك الطبق ببطء وانتظر ثانيتين بعد كل حركة. القراءة ١٠٠٪ تعني بثاً بلا أخطاء، فثبّت الطبق في منتصف المنطقة التي تبقى فيها ١٠٠٪.")
        head(ctx, col, "٩) مشاركة الصور والفيديو")
        para(ctx, col, "ترسل الملفات إلى أي جهاز عرض DLNA على الشبكة. قد لا يظهر الرسيفر في القائمة لأنه لا يعلن خدمة عرض.")
        head(ctx, col, "١٠) المساعدة")
        para(ctx, col, "من القائمة ☰ ← تشخيص الرسيفر، ثم انسخ النتيجة لإرسالها عند طلب الدعم. وإن لم تظهر القنوات: الضبط ← استيراد القنوات من الرسيفر.")
        head(ctx, col, "١١) الخروج")
        para(ctx, col, "زر ⏻ الأحمر أعلى الشاشة أو من القائمة ☰.")
        return col
    }

    fun about(ctx: Context, onHelp: (() -> Unit)? = null): View {
        val col = column(ctx)
        col.addView(TextView(ctx).apply {
            text = brandSpannable(); textSize = 30f; gravity = Gravity.CENTER
        }, LinearLayout.LayoutParams(MATCH, WRAP))
        val photoBox = FrameLayout(ctx)
        val ph = (ctx as? AppCompatActivity)?.let { RadioArt.circlePhoto(it) }
        if (ph != null) {
            photoBox.addView(ImageView(ctx).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                setImageBitmap(ph)
            }, FrameLayout.LayoutParams(dp(ctx, 92), dp(ctx, 92), Gravity.CENTER))
        } else {
            photoBox.addView(TextView(ctx).apply {
                text = "مكان صورتك"
                setTextColor(Color.parseColor("#B0BEC5"))
                textSize = 11f
                gravity = Gravity.CENTER
                background = android.graphics.drawable.GradientDrawable().apply {
                    shape = android.graphics.drawable.GradientDrawable.OVAL
                    setColor(Color.parseColor("#1A1A2E"))
                    setStroke(dp(ctx, 1), Color.parseColor("#55587A"))
                }
            }, FrameLayout.LayoutParams(dp(ctx, 92), dp(ctx, 92), Gravity.CENTER))
        }
        col.addView(photoBox, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(ctx, 6) })
        val ver = try { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName } catch (e: Exception) { "1.5" }
        col.addView(TextView(ctx).apply {
            text = "الإصدار $ver"; textSize = 13f; setTextColor(Color.LTGRAY); gravity = Gravity.CENTER
        }, LinearLayout.LayoutParams(MATCH, WRAP))

        head(ctx, col, "ما هو؟")
        para(ctx, col, "تطبيق لمشاهدة قنوات رسيفرات الأقمار الصناعية التي تبث على الشبكة (SAT>IP / منصة Availink) والتحكم بها من الهاتف عبر الواي فاي.")
        head(ctx, col, "المزايا")
        para(ctx, col, "• ريموت كامل على شكل الريموت الأصلي، بسبعة ألوان، يظهر كاملاً بلا تمرير\n• لوحة معلومات القناة الحالية: الاسم والرقم والتردد والقمر والشعار\n• جلب القنوات تلقائياً من الرسيفر بنفس ترتيبه\n• مشاهدة القنوات على الهاتف بمشغّل قوي، وتغيير قناة التلفاز من الهاتف\n• تمييز القنوات الواقعة على نفس تردد قناة التلفاز\n• مقياس لضبط الطبق بالصفير\n• تثبيت العرض أفقياً بكامل الشاشة أو رأسياً أعلى الشاشة\n• مشاركة الصور والفيديو إلى أجهزة DLNA\n• اكتشاف تلقائي لآيبي الرسيفر\n• مسح شبكة على مراحل: أجهزة ← IP ← منافذ ← بروتوكولات ← ريموت، مع مشاركة التقرير لأي تطبيق ذكاء اصطناعي")
        head(ctx, col, "الخصوصية")
        para(ctx, col, "التطبيق لا يجمع بيانات ولا يحتوي إعلانات، ويتصل فقط بالرسيفر وأجهزة شبكتك المحلية.")
        head(ctx, col, "تنبيه")
        para(ctx, col, "التطبيق مستقل وغير تابع لأي شركة. أسماء ECast وSat2IP وAvailink وVLC تعود لأصحابها وتُذكر لبيان التوافق فقط. قد تختلف الأجهزة في الدعم الكامل للمزايا.")
        head(ctx, col, "التراخيص")
        para(ctx, col, "يستخدم التطبيق مكتبة libVLC من مشروع VideoLAN (رخصة LGPL v2.1 أو أحدث). الشيفرة المصدرية للمكتبة متاحة على videolan.org.")
        head(ctx, col, "المطوّر")
        para(ctx, col, "أ. محمود عادل صالح\nمعلم رياضيات ومطوّر تقنيات تعليمية، يبني منصات وأدوات تعليمية للطلاب في المراحل الابتدائية والإعدادية والثانوية، ومنها التعليم الأزهري.\nهذا التطبيق أحد مشاريعه البرمجية.")
        if (onHelp != null) {
            col.addView(MaterialButton(ctx).apply {
                text = "طريقة التشغيل"
                setOnClickListener { Clicks.tick(ctx); onHelp() }
            }, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(ctx, 22) })
        }
        return col
    }
}
