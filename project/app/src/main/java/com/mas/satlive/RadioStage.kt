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
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import kotlin.math.abs
import kotlin.math.sin

/**
 * شاشة الراديو: اسم المحطة، رقمها، مؤشر صوت متحرك، وكارت المطوّر (صورة واسم من DevInfo).
 * تُعرض فوق الفيديو حين يكون التشغيل على الراديو.
 */
class RadioStage(private val act: AppCompatActivity) : FrameLayout(act) {
    private val h = Handler(Looper.getMainLooper())
    private lateinit var tvName: TextView
    private lateinit var tvSub: TextView
    private lateinit var eq: EqBars
    private var playing = false

    private fun dp(v: Int) = (v * act.resources.displayMetrics.density).toInt()

    private inner class EqBars : View(act) {
        private val p = Paint(Paint.ANTI_ALIAS_FLAG)
        private val bars = 22
        private var phase = 0f
        private val tick = object : Runnable {
            override fun run() {
                phase += 0.22f
                invalidate()
                if (playing) h.postDelayed(this, 70)
            }
        }

        fun start() {
            h.removeCallbacks(tick)
            h.post(tick)
        }

        fun stop() {
            h.removeCallbacks(tick)
            invalidate()
        }

        override fun onDraw(c: Canvas) {
            val w = width.toFloat()
            val hh = height.toFloat()
            if (w <= 0f || hh <= 0f) return
            val gap = w / (bars * 2f)
            for (i in 0 until bars) {
                val wave = abs(sin(phase + i * 0.55f)) * (0.6f + 0.4f * abs(sin(phase * 0.6f + i * 0.3f)))
                val v = if (playing) (0.22f + 0.78f * wave) else 0.3f
                val bh = hh * v.coerceIn(0.12f, 1f)
                val x = i * (gap * 2f) + gap
                p.color = if (i % 3 == 0) Color.parseColor("#FFB74D") else Color.parseColor("#FF7043")
                p.alpha = if (playing) 220 else 120
                c.drawRoundRect(RectF(x, (hh - bh) / 2f, x + gap, (hh + bh) / 2f), gap / 2f, gap / 2f, p)
            }
        }
    }

    init {
        background = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(Color.parseColor("#1B1147"), Color.parseColor("#08070F"))
        ).apply { cornerRadius = dp(16).toFloat() }

        val col = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(14), dp(10), dp(14), dp(10))
        }

        val chip = TextView(act).apply {
            text = "📻  بث راديو مباشر"
            textSize = 11f
            setTextColor(Color.parseColor("#FFCC80"))
            gravity = Gravity.CENTER
            setPadding(dp(10), dp(3), dp(10), dp(3))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#33FF9800"))
                cornerRadius = dp(20).toFloat()
            }
        }
        col.addView(chip, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        tvName = TextView(act).apply {
            textSize = 22f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            typeface = Typeface.DEFAULT_BOLD
            maxLines = 2
            setShadowLayer(6f, 0f, 2f, Color.parseColor("#AA000000"))
        }
        col.addView(
            tvName,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(6) }
        )

        tvSub = TextView(act).apply {
            textSize = 11f
            setTextColor(Color.parseColor("#B0BEC5"))
            gravity = Gravity.CENTER
        }
        col.addView(
            tvSub,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(2) }
        )

        eq = EqBars()
        col.addView(
            eq,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(34)).apply { topMargin = dp(4) }
        )

        col.addView(
            devCard(),
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8) }
        )

        addView(
            col,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER
            )
        )
    }

    private fun devCard(): View {
        val card = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), dp(8), dp(10), dp(8))
            background = GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                intArrayOf(Color.parseColor("#33FFFFFF"), Color.parseColor("#14FFFFFF"))
            ).apply {
                cornerRadius = dp(16).toFloat()
                setStroke(dp(1), Color.parseColor("#40FFB74D"))
            }
        }
        val photo = ImageView(act).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            setImageBitmap(circlePhoto())
        }
        card.addView(photo, LinearLayout.LayoutParams(dp(48), dp(48)))

        val txt = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(10), 0, 0, 0)
        }
        txt.addView(TextView(act).apply {
            text = DevInfo.NAME
            textSize = 14f
            setTextColor(Color.WHITE)
            typeface = Typeface.DEFAULT_BOLD
        })
        txt.addView(TextView(act).apply {
            text = DevInfo.TAGLINE
            textSize = 10f
            setTextColor(Color.parseColor("#B0BEC5"))
            maxLines = 2
        })
        card.addView(txt, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        return card
    }

    private fun circlePhoto(): Bitmap? {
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
        return out
    }

    fun bind(name: String, sub: String) {
        tvName.text = name
        tvSub.text = sub
    }

    fun setPlaying(on: Boolean) {
        if (on == playing) return
        playing = on
        if (on) eq.start() else eq.stop()
    }
}
