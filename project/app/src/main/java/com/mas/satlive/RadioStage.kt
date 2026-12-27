package com.mas.satlive

import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity

/**
 * شاشة الراديو: اسم المحطة، رقمها، أشرطة صوت متحركة، وكارت المطوّر (صورة واسم من DevInfo).
 * تُعرض بدل الفيديو حين يكون التشغيل على الراديو، فالفيلم/القناة الأخيرة ما تفضلش مجمّدة ورا الكارت.
 */
class RadioStage(private val act: AppCompatActivity) : FrameLayout(act) {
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

        // شريط أشرطة عريض وقصير (نسبة ٢:٩) بشفافية متوسطة، تحت اسم المحطة وفوق كارت المطوّر
        eq = EqView(act, 26, 2f / 9f)
        val band = FrameLayout(act).apply {
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#22FFFFFF"))
                cornerRadius = dp(10).toFloat()
            }
            addView(
                eq,
                FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER)
            )
        }
        col.addView(
            band,
            LinearLayout.LayoutParams(dp(216), dp(48)).apply {
                topMargin = dp(8)
                gravity = Gravity.CENTER_HORIZONTAL
            }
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
            setImageBitmap(RadioArt.circlePhoto(act))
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

    fun bind(name: String, sub: String) {
        tvName.text = name
        tvSub.text = sub
    }

    fun setPlaying(on: Boolean) = eq.setPlaying(on)

    /** المؤقّت بيقف لما الشاشة مش ظاهرة (خلفية/شاشة مقفولة) — مفيش استهلاك بطارية. */
    fun setActive(on: Boolean) = eq.setActive(on)

    fun setVolume(v: Int) = eq.setVolume(v)
}
