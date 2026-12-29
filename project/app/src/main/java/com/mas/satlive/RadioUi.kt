package com.mas.satlive

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.content.Context
import androidx.appcompat.app.AppCompatActivity
import kotlin.math.abs
import kotlin.math.sin

/** صورة المطوّر مقصوصة دايرة — تُستخدم في كارت الراديو والشارة الدائرية. */
object RadioArt {
    private var cached: Bitmap? = null

    fun circlePhoto(act: Context): Bitmap? {
        cached?.let { return it }
        val b = try {
            BitmapFactory.decodeResource(act.resources, DevInfo.PHOTO)
        } catch (e: Exception) {
            null
        } ?: return null
        val s = minOf(b.width, b.height)
        if (s <= 0) return null
        val out = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.shader = BitmapShader(
            Bitmap.createBitmap(b, (b.width - s) / 2, (b.height - s) / 2, s, s),
            Shader.TileMode.CLAMP,
            Shader.TileMode.CLAMP
        )
        c.drawCircle(s / 2f, s / 2f, s / 2f, p)
        cached = out
        return out
    }
}

/**
 * شريط إيكولايزر أفقي: شريط عريض وقصير (نسبة ٢:٩ تقريباً) بشفافية متوسطة.
 * libVLC ما بيعرضش طيف الترددات للتطبيق، فالحركة إجرائية من حالة التشغيل ومستوى الصوت،
 * مش FFT حقيقي — وده مذكور صريح في التقرير.
 * البطارية: المؤقّت بيشتغل بس لما الصوت شغّال والشريط ظاهر (setActive/setPlaying).
 */
class EqView(
    private val act: Context,
    private val bars: Int = 24,
    /** نسبة الارتفاع للعرض؛ 0 يعني نستخدم الارتفاع اللي بيحدده الأب. */
    private val ratio: Float = 0f
) : View(act) {
    private val h = Handler(Looper.getMainLooper())
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private var phase = 0f
    private var playing = false
    private var active = true
    private var volume = 16

    private val tick = object : Runnable {
        override fun run() {
            phase += 0.22f
            invalidate()
            if (playing && active) h.postDelayed(this, 70)
        }
    }

    fun setPlaying(on: Boolean) {
        if (on == playing) return
        playing = on
        sync()
    }

    /** يتوقف لما النافذة مش ظاهرة — مفيش استهلاك في الخلفية. */
    fun setActive(on: Boolean) {
        if (on == active) return
        active = on
        sync()
    }

    fun setVolume(v: Int) {
        volume = v.coerceIn(0, 32)
        invalidate()
    }

    fun release() = h.removeCallbacks(tick)

    private fun sync() {
        h.removeCallbacks(tick)
        if (playing && active) h.post(tick) else invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        if (ratio > 0f && w > 0) {
            setMeasuredDimension(w, (w * ratio).toInt().coerceAtLeast(1))
        } else {
            super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        sync()
    }

    override fun onDetachedFromWindow() {
        h.removeCallbacks(tick)
        super.onDetachedFromWindow()
    }

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        if (visibility != View.VISIBLE) h.removeCallbacks(tick) else sync()
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val hh = height.toFloat()
        if (w <= 0f || hh <= 0f) return
        val gap = w / (bars * 2f)
        val amp = 0.35f + 0.65f * (volume / 32f)
        for (i in 0 until bars) {
            val wave = abs(sin(phase + i * 0.55f)) * (0.6f + 0.4f * abs(sin(phase * 0.6f + i * 0.3f)))
            val v = if (playing && active) (0.16f + 0.84f * wave * amp) else 0.18f
            val bh = hh * v.coerceIn(0.08f, 1f)
            val x = i * (gap * 2f) + gap
            p.color = if (i % 3 == 0) Color.parseColor("#FFB74D") else Color.parseColor("#FF7043")
            // شفافية متوسطة: الشريط ما بيغطّيش اللي وراه
            p.alpha = if (playing && active) 165 else 90
            c.drawRoundRect(RectF(x, (hh - bh) / 2f, x + gap, (hh + bh) / 2f), gap / 2f, gap / 2f, p)
        }
    }
}

/**
 * كارت الراديو في صورة داخل صورة: خلفية غامقة، صورة المطوّر، اسم المحطة ورقمها، وشريط أشرطة.
 * بيغطي النافذة كلها عشان ما تفضلش أي صورة تلفزيون قديمة ظاهرة.
 */
class RadioPipCard(private val act: AppCompatActivity) : FrameLayout(act) {
    private lateinit var tvName: TextView
    private lateinit var tvSub: TextView
    private lateinit var eq: EqView

    private fun dp(v: Int) = (v * act.resources.displayMetrics.density).toInt()

    init {
        background = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(Color.parseColor("#1B1147"), Color.parseColor("#08070F"))
        )

        val col = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            gravity = Gravity.CENTER
            setPadding(dp(10), dp(6), dp(10), dp(6))
        }

        val box = FrameLayout(act)
        val photo = ImageView(act).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            RadioArt.circlePhoto(act)?.let { setImageBitmap(it) }
        }
        val glyph = TextView(act).apply {
            text = "📻"
            textSize = 22f
            gravity = Gravity.CENTER
            visibility = if (RadioArt.circlePhoto(act) != null) View.GONE else View.VISIBLE
        }
        box.addView(photo, FrameLayout.LayoutParams(dp(44), dp(44), Gravity.CENTER))
        box.addView(glyph, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.CENTER))
        col.addView(box, LinearLayout.LayoutParams(dp(44), dp(44)))

        tvName = TextView(act).apply {
            textSize = 15f
            setTextColor(Color.WHITE)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            maxLines = 2
        }
        col.addView(tvName, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(4) })

        tvSub = TextView(act).apply {
            textSize = 10f
            setTextColor(Color.parseColor("#FFCC80"))
            gravity = Gravity.CENTER
            maxLines = 1
        }
        col.addView(tvSub, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        eq = EqView(act, 18)
        val band = FrameLayout(act).apply {
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#22FFFFFF"))
                cornerRadius = dp(8).toFloat()
            }
            addView(eq, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(12), Gravity.CENTER))
        }
        col.addView(
            band,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(16)).apply { topMargin = dp(3) }
        )

        addView(col, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER))
    }

    fun bind(name: String, sub: String) {
        tvName.text = name
        tvSub.text = sub
    }

    fun setPlaying(on: Boolean) = eq.setPlaying(on)

    fun setActive(on: Boolean) = eq.setActive(on)

    fun setVolume(v: Int) = eq.setVolume(v)
}

/**
 * شارة الراديو العائمة: دايرة بحجم الأفاتار، شبه شفافة، وبتتبدّل بين صورة المطوّر
 * وكلمة «راديو» مع اسم المحطة ورقمها. بتتسحب لأي ركن، وتفتكر مكانها، وبتتطفي من الإعدادات.
 */
class RadioBadge(private val act: AppCompatActivity) : FrameLayout(act) {
    private lateinit var photo: ImageView
    private lateinit var tvText: TextView
    private val h = Handler(Looper.getMainLooper())
    private var name = ""
    private var sub = ""
    private var showPhoto = true
    private var playing = false

    var onCorner: ((Int) -> Unit)? = null
    var corner = 3
        private set

    private val size = 74

    private fun dp(v: Int) = (v * act.resources.displayMetrics.density).toInt()

    private val flip = object : Runnable {
        override fun run() {
            showPhoto = !showPhoto
            render()
            if (playing) h.postDelayed(this, 4000)
        }
    }

    init {
        background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(Color.parseColor("#B3141230"))
            setStroke(dp(1), Color.parseColor("#66FFB74D"))
        }
        photo = ImageView(act).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            val b = RadioArt.circlePhoto(act)
            if (b != null) setImageBitmap(b) else visibility = View.GONE
        }
        addView(photo, FrameLayout.LayoutParams(dp(size), dp(size), Gravity.CENTER))
        tvText = TextView(act).apply {
            textSize = 8.5f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            maxLines = 4
            setPadding(dp(8), dp(4), dp(8), dp(4))
        }
        addView(tvText, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER))

        setOnTouchListener { _, e -> drag(e) }
        render()
    }

    fun bind(n: String, s: String) {
        if (n == name && s == sub) return
        name = n
        sub = s
        render()
    }

    fun setPlaying(on: Boolean) {
        playing = on
        h.removeCallbacks(flip)
        if (on) h.postDelayed(flip, 4000) else { showPhoto = true; render() }
    }

    fun setActive(on: Boolean) {
        h.removeCallbacks(flip)
        if (on && playing) h.postDelayed(flip, 4000)
    }

    fun release() = h.removeCallbacks(flip)

    private fun render() {
        val hasPhoto = RadioArt.circlePhoto(act) != null
        photo.visibility = if (showPhoto && hasPhoto) View.VISIBLE else View.GONE
        tvText.visibility = if (showPhoto && hasPhoto) View.GONE else View.VISIBLE
        if (!showPhoto || !hasPhoto) {
            val num = sub.replace("محطة رقم ", "").replace("بث راديو مباشر", "")
            tvText.text = buildString {
                append("راديو")
                if (name.isNotBlank()) append("\n").append(name.take(18))
                if (num.isNotBlank()) append("\n").append("رقم ").append(num)
            }
            tvText.setTextColor(Color.WHITE)
        }
    }

    /** مكان الشارة داخل الأب: 0 أعلى يمين، 1 أعلى يسار، 2 أسفل يمين، 3 أسفل يسار. */
    fun applyCorner(c: Int) {
        corner = c.coerceIn(0, 3)
        val lp = layoutParams as? FrameLayout.LayoutParams ?: return
        val m = dp(8)
        lp.gravity = when (corner) {
            0 -> Gravity.TOP or Gravity.RIGHT
            1 -> Gravity.TOP or Gravity.LEFT
            2 -> Gravity.BOTTOM or Gravity.RIGHT
            else -> Gravity.BOTTOM or Gravity.LEFT
        }
        lp.setMargins(if (corner == 1 || corner == 3) m else 0, if (corner < 2) m else 0, if (corner == 0 || corner == 2) m else 0, if (corner >= 2) m else 0)
        lp.width = dp(size)
        lp.height = dp(size)
        layoutParams = lp
    }

    private var dx = 0f
    private var dy = 0f
    private var moved = false

    private fun drag(e: MotionEvent): Boolean {
        val parent = parent as? View ?: return false
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                dx = e.rawX
                dy = e.rawY
                moved = false
                animate().alpha(1f).setDuration(80).start()
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val lp = layoutParams as? FrameLayout.LayoutParams ?: return true
                val mx = (e.rawX - dx).toInt()
                val my = (e.rawY - dy).toInt()
                if (abs(mx) > dp(4) || abs(my) > dp(4)) moved = true
                lp.gravity = Gravity.TOP or Gravity.LEFT
                lp.leftMargin = (left + mx).coerceIn(0, (parent.width - width).coerceAtLeast(0))
                lp.topMargin = (top + my).coerceIn(0, (parent.height - height).coerceAtLeast(0))
                layoutParams = lp
                dx = e.rawX
                dy = e.rawY
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (moved) {
                    val cx = left + width / 2f
                    val cy = top + height / 2f
                    val rightSide = cx >= parent.width / 2f
                    val bottom = cy >= parent.height / 2f
                    val c = when {
                        !bottom && rightSide -> 0
                        !bottom && !rightSide -> 1
                        bottom && rightSide -> 2
                        else -> 3
                    }
                    applyCorner(c)
                    onCorner?.invoke(c)
                }
                animate().alpha(0.85f).setDuration(120).start()
                return true
            }
        }
        return false
    }
}
