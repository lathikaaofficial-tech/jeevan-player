package com.jeevan.media

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.view.Gravity
import android.view.WindowManager
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import java.util.concurrent.CopyOnWriteArrayList

/** Share files between nearby devices over Wi-Fi or hotspot with no internet, from any browser. */
class ShareActivity : BaseActivity() {
    private val files = CopyOnWriteArrayList<LanServer.SendFile>()
    private var server: LanServer? = null
    private lateinit var urlTv: TextView
    private lateinit var qr: ImageView
    private lateinit var sendCol: LinearLayout
    private lateinit var recvCol: LinearLayout
    private lateinit var recvHead: TextView
    private var received = 0

    override val swipeToSettings = false

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val p = pal
        // files chosen from a list screen
        if (intent.getBooleanExtra("send", false)) Shared.list.forEach { files.add(LanServer.SendFile(it.name, it.uri, it.size)) }

        urlTv = tv("Starting…", 16f, p.accent, 2).apply { gravity = Gravity.CENTER; setTextIsSelectable(true) }
        qr = ImageView(this).apply { setBackgroundColor(Color.WHITE); setPadding(dp(10), dp(10), dp(10), dp(10)) }
        sendCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        recvCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        recvHead = tv("Received on this phone", 13f, p.dim, 1).apply { setPadding(0, dp(18), 0, dp(6)); visibility = android.view.View.GONE }

        val top = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL; setPadding(dp(8), dp(4), dp(14), dp(4))
            addView(ibtn(R.drawable.ic_close, p.text, p.ripple, "Close") { finish() })
            addView(tv("Wi-Fi share", 18f, p.text, 2), LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(8) })
        }
        val qrCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL
            background = card(p.surface, dpf(24f), p); setPadding(dp(20), dp(20), dp(20), dp(20))
            addView(tv("Open this address on the other device", 13f, p.dim, 1).apply { gravity = Gravity.CENTER; setPadding(0, 0, 0, dp(12)) })
            addView(qr, LinearLayout.LayoutParams(dp(200), dp(200)))
            addView(urlTv, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(14) })
            addView(tv("Both devices must be on the same Wi-Fi, or join this phone's hotspot. No internet is needed. Works with any phone or computer that has a browser.",
                12.5f, p.dim).apply { gravity = Gravity.CENTER; setPadding(0, dp(10), 0, 0) })
        }
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(8), dp(16), dp(24))
            addView(qrCard)
            addView(tv("Shared from this phone", 13f, p.dim, 1).apply { setPadding(0, dp(18), 0, dp(6)) })
            addView(sendCol)
            addView(textBtn("Add files to share", p.onAccent, p.ripple, p.accent) {
                startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*").putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true), 31)
            }, LinearLayout.LayoutParams(-1, dp(46)).apply { topMargin = dp(8) })
            addView(recvHead); addView(recvCol)
        }
        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; background = p.backdrop()
            addView(top, LinearLayout.LayoutParams(-1, dp(56)))
            addView(ScrollView(this@ShareActivity).apply { isVerticalScrollBarEnabled = false; addView(col) }, LinearLayout.LayoutParams(-1, 0, 1f))
        })

        val token = (1..6).map { "abcdefghjkmnpqrstuvwxyz23456789".random() }.joinToString("")
        val srv = LanServer(this, token, { files }) { name ->
            runOnUiThread {
                received++
                recvHead.visibility = android.view.View.VISIBLE
                recvCol.addView(tv("✓  $name", 14f, pal.text).apply { setPadding(0, dp(4), 0, dp(4)) })
                toast("Received $name")
            }
        }
        server = srv
        if (!srv.start()) { urlTv.text = "Couldn't start the server"; return }
        val urls = srv.addresses()
        if (urls.isEmpty()) {
            urlTv.text = "Not connected to Wi-Fi.\nTurn on Wi-Fi or your hotspot, then reopen this screen."
        } else {
            urlTv.text = urls.joinToString("\n")
            makeQr(urls[0])
        }
        refreshList()
    }

    private fun makeQr(text: String) {
        try {
            val m = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 512, 512)
            val bmp = Bitmap.createBitmap(m.width, m.height, Bitmap.Config.RGB_565)
            for (x in 0 until m.width) for (y in 0 until m.height) bmp.setPixel(x, y, if (m.get(x, y)) Color.BLACK else Color.WHITE)
            qr.setImageBitmap(bmp)
        } catch (e: Exception) { }
    }

    private fun refreshList() {
        sendCol.removeAllViews()
        if (files.isEmpty()) sendCol.addView(tv("Nothing yet. Add files below, or use Share on any photo, video or song.", 13.5f, pal.dim))
        for (f in files) sendCol.addView(LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(tv(f.name, 14.5f, pal.text, 0, 1), LinearLayout.LayoutParams(0, -2, 1f))
            addView(tv(fmtSize(f.size), 12.5f, pal.dim).apply { setPadding(dp(8), 0, dp(8), 0) })
            addView(ibtn(R.drawable.ic_close, pal.dim, pal.ripple, "Stop sharing", 36, 8) { files.remove(f); refreshList() })
        }.apply { setPadding(0, dp(2), 0, dp(2)) })
    }

    override fun onResult(r: Int, res: Int, d: Intent?) {
        if (r != 31 || res != RESULT_OK || d == null) return
        val uris = ArrayList<Uri>()
        d.clipData?.let { cd -> for (i in 0 until cd.itemCount) uris.add(cd.getItemAt(i).uri) }
        if (uris.isEmpty()) d.data?.let { uris.add(it) }
        for (u in uris) {
            var name = u.lastPathSegment ?: "file"; var size = 0L
            try {
                contentResolver.query(u, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use {
                    if (it.moveToFirst()) { name = it.getString(0) ?: name; size = it.getLong(1) }
                }
            } catch (e: Exception) { }
            files.add(LanServer.SendFile(name, u, size))
        }
        refreshList()
    }

    override fun onDestroy() { server?.stop(); super.onDestroy() }
}
