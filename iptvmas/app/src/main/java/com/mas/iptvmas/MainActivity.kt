package com.mas.iptvmas

import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity

class MainActivity : AppCompatActivity() {

    private val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
    private val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

    private lateinit var prefs: Prefs
    private lateinit var pager: SimplePager
    private lateinit var channelsPage: ChannelsPage
    private lateinit var sourcesPage: SourcesPage
    private val tabs = ArrayList<TextView>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        window.statusBarColor = Ui.BG
        window.navigationBarColor = Ui.BG

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Ui.BG)
        }

        // ── الهيدر ──
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            setPadding(Ui.dp(this@MainActivity, 16), Ui.dp(this@MainActivity, 12), Ui.dp(this@MainActivity, 16), Ui.dp(this@MainActivity, 8))
        }
        val logo = ImageView(this).apply {
            setImageResource(R.drawable.dev_photo)
            scaleType = ImageView.ScaleType.CENTER_CROP
        }
        header.addView(logo, LinearLayout.LayoutParams(Ui.dp(this, 38), Ui.dp(this, 38)))
        val titles = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            setPadding(Ui.dp(this@MainActivity, 10), 0, 0, 0)
        }
        titles.addView(Ui.tv(this, "IPTVmas", 19f, Ui.TEXT, true))
        titles.addView(Ui.tv(this, "مشغل IPTV · قنوات الرسيفر · تصدير m3u", 10f, Ui.DIM))
        header.addView(titles, LinearLayout.LayoutParams(0, WRAP, 1f))
        root.addView(header, LinearLayout.LayoutParams(MATCH, WRAP))

        // ── الصفحات ──
        channelsPage = ChannelsPage(this, prefs,
            { list, index, title, sid -> openPlayer(list, index, title, sid) },
            { pager.goTo(1) })
        sourcesPage = SourcesPage(this, prefs,
            { channelsPage.reload() },
            { name, url -> openPlayer(listOf(Channel(name, url)), 0, name, "") })
        val receiverPage = ReceiverPage(this, prefs) { list, index, title -> openPlayer(list, index, title, "receiver") }
        val aboutPage = AboutPage(this, prefs)

        pager = SimplePager(this, listOf(channelsPage, sourcesPage, receiverPage, aboutPage))
        root.addView(pager, LinearLayout.LayoutParams(MATCH, 0, 1f))

        // ── شريط التبويبات ──
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(Color.parseColor("#120F2E"))
            layoutDirection = View.LAYOUT_DIRECTION_RTL
        }
        val labels = arrayOf("📺\nقنواتي", "🔗\nالمصادر", "📡\nالرسيفر", "ℹ\nحول")
        for (i in labels.indices) {
            val t = TextView(this).apply {
                text = labels[i]
                textSize = 10f
                gravity = Gravity.CENTER
                setPadding(0, Ui.dp(this@MainActivity, 9), 0, Ui.dp(this@MainActivity, 9))
                setTextColor(Ui.DIM)
                typeface = Typeface.DEFAULT_BOLD
                isFocusable = true
                setOnClickListener { pager.goTo(i) }
            }
            tabs.add(t)
            bar.addView(t, LinearLayout.LayoutParams(0, WRAP, 1f))
        }
        root.addView(bar, LinearLayout.LayoutParams(MATCH, WRAP))

        setContentView(root)
        pager.onPageChanged = { i -> selectTab(i) }
        selectTab(0)
    }

    private fun selectTab(i: Int) {
        for (k in tabs.indices) {
            tabs[k].setTextColor(if (k == i) Ui.ACCENT else Ui.DIM)
            tabs[k].background = if (k == i) Ui.round(this, Color.parseColor("#1D1846"), Ui.ACCENT, 12)
            else null
        }
    }

    private fun openPlayer(list: List<Channel>, index: Int, title: String, sourceId: String) {
        Playback.set(list, index, title, sourceId)
        startActivity(Intent(this, PlayerActivity::class.java))
    }

    override fun onResume() {
        super.onResume()
        if (::channelsPage.isInitialized) channelsPage.reload()
    }
}
