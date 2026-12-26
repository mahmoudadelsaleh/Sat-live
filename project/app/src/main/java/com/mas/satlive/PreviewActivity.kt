package com.mas.satlive

import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import org.videolan.libvlc.LibVLC
import org.videolan.libvlc.Media
import org.videolan.libvlc.MediaPlayer
import org.videolan.libvlc.util.VLCVideoLayout

/** معاينة رابط بث قبل حفظ البروفايل: تشغيل سريع مع زر إغلاق. */
class PreviewActivity : AppCompatActivity() {
    private var libVLC: LibVLC? = null
    private var player: MediaPlayer? = null

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val url = intent.getStringExtra("url") ?: ""
        val label = intent.getStringExtra("label") ?: url
        val root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        val video = VLCVideoLayout(this)
        root.addView(video, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(Color.parseColor("#99000000"))
            setPadding(24, 16, 24, 16)
        }
        bar.addView(TextView(this).apply {
            text = label
            setTextColor(Color.WHITE)
            textSize = 13f
            maxLines = 2
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        bar.addView(TextView(this).apply {
            text = "إغلاق ✕"
            setTextColor(Color.WHITE)
            textSize = 14f
            setPadding(24, 8, 24, 8)
            setOnClickListener { finish() }
        })
        root.addView(bar, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP))
        setContentView(root)

        val vlc = LibVLC(this, ArrayList())
        libVLC = vlc
        val p = MediaPlayer(vlc)
        player = p
        p.attachViews(video, null, false, false)
        val m = Media(vlc, Uri.parse(url))
        m.addOption(":network-caching=2000")
        m.addOption(":live-caching=2000")
        p.media = m
        m.release()
        p.play()
    }

    override fun onDestroy() {
        super.onDestroy()
        try { player?.stop(); player?.detachViews(); player?.release() } catch (e: Exception) { }
        try { libVLC?.release() } catch (e: Exception) { }
        player = null
        libVLC = null
    }
}
