package com.whatcode.run

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.whatcode.background.BackgroundKeeper
import com.whatcode.terminal.TerminalHub
import com.whatcode.terminal.terminalSettings
import com.whatcode.ui.AppTheme
import com.whatcode.ui.Icon
import com.whatcode.ui.Icons
import java.io.IOException

/** A QR code, black on white with its quiet zone, whatever the theme. */
internal class QrView(context: Context, private val code: QrCode.Matrix) : View(context) {
    private val paint = Paint().apply { color = Color.BLACK }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val most = (320 * resources.displayMetrics.density).toInt()
        val side = minOf(MeasureSpec.getSize(widthMeasureSpec), most)
        setMeasuredDimension(side, side)
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(Color.WHITE)
        // Whole pixels for each square, so that no gaps show between them.
        val cell = width / (code.size + 2 * QUIET)
        val start = (width - cell * code.size) / 2
        for (y in 0 until code.size) for (x in 0 until code.size) {
            if (!code[x, y]) continue
            val left = (start + x * cell).toFloat()
            val top = (start + y * cell).toFloat()
            canvas.drawRect(left, top, left + cell, top + cell, paint)
        }
    }

    private companion object {
        const val QUIET = 4
    }
}

/**
 * Share on LAN: shows the shared preview's address and QR code, and starts and stops sharing. It also says, for each
 * address a program in the terminal has printed, whether other devices can reach it.
 */
class LanShareActivity : Activity() {

    private lateinit var palette: AppTheme.Palette
    private lateinit var content: LinearLayout
    private val ui = Handler(Looper.getMainLooper())
    private var serial = 0

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AppTheme.applyWindow(this)
        palette = AppTheme.palette(this)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(palette.background)
        }
        val top = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(palette.surface)
        }
        top.addView(Icons.button(this, Icon.PREVIOUS, "Back", palette.text) { finish() }, LinearLayout.LayoutParams(dp(48), dp(48)))
        top.addView(TextView(this).apply {
            text = "Share on LAN"
            setTextColor(palette.text)
            textSize = 16f
            typeface = Typeface.DEFAULT_BOLD
        })
        root.addView(top, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(18), dp(12), dp(18), dp(24))
        }
        root.addView(ScrollView(this).apply { addView(content) }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        AppTheme.fitSystemBars(root)
        setContentView(root)
    }

    override fun onResume() {
        super.onResume()
        render()
    }

    private fun render() {
        val mine = ++serial
        content.removeAllViews()
        val cards = LanShare.cards()
        PreviewShare.dropIfMoved(cards)
        val host = LanShare.pick(cards)
        val share = PreviewShare.share
        val preview = PreviewShare.current()
        when {
            share != null -> {
                say("Other devices on this network can open this page while its preview is open.")
                content.addView(
                    QrView(this, QrCode.encode(share.url)).apply { contentDescription = "QR code of the address" },
                    LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT),
                )
                address(share.url)
                button("Copy address", primary = true) { copy(share.url) }
                button("Stop sharing") {
                    PreviewShare.stop()
                    render()
                }
                if (!terminalSettings(this).keepAlive) {
                    say("Keep running in the background is off, so sharing may stop after you leave the app.")
                }
            }
            preview != null && host != null -> {
                say("The preview of ${preview.root.name} can only be opened on this phone.")
                button("Share on LAN", primary = true) { confirm(preview) }
            }
            preview != null -> say("Connect to Wi-Fi or turn on the hotspot to share the preview.")
            else -> say("No web preview is open. Run a page, then choose Share on LAN in the web view's menu.")
        }
        devServers(mine, host?.hostAddress)
    }

    private fun confirm(preview: PreviewShare.Preview) {
        AppTheme.dialogBuilder(this)
            .setTitle("Share on LAN?")
            .setMessage(
                "Anyone on this network who has the address can read the files in ${preview.root.name}. Hidden files, " +
                    "key files and http-client variables are left out. The connection is not encrypted.",
            )
            .setPositiveButton("Share") { _, _ -> start() }
            .setNegativeButton("Cancel", null)
            .show().also { AppTheme.styleDialog(it, this) }
    }

    private fun start() {
        val host = LanShare.pick(LanShare.cards())
        try {
            if (host != null) PreviewShare.start(host)
        } catch (e: IOException) {
            Toast.makeText(this, "Could not share: ${e.message}", Toast.LENGTH_LONG).show()
        }
        BackgroundKeeper.poke()
        render()
    }

    /** Looks at what the terminal tabs have printed, and tries each address on a worker thread. */
    private fun devServers(mine: Int, host: String?) {
        val tabs = ArrayList(TerminalHub.sessions)
        Thread {
            val found = tabs.mapNotNull { LocalUrls.find(it.emulator.screenText()) }.distinct().mapNotNull { local ->
                val port = Regex(""":(\d{2,5})""").find(local)?.groupValues?.get(1)?.toIntOrNull() ?: return@mapNotNull null
                val state = LanShare.devServer(port, host) { h, p -> LanShare.accepts(h, p) }
                if (state == LanShare.DevServer.NOT_RUNNING) null else Triple(local, port, state)
            }.distinctBy { it.second }
            ui.post {
                if (mine != serial || isDestroyed) return@post
                for ((local, port, state) in found) {
                    say("In the terminal: $local")
                    if (state == LanShare.DevServer.ON_NETWORK) {
                        val url = "http://$host:$port/"
                        address(url)
                        content.addView(QrView(this, QrCode.encode(url)).apply { contentDescription = "QR code of $url" })
                        button("Copy address") { copy(url) }
                        say("This server already listens on the network, without a token. WhatCode cannot stop others from opening it; stop the program to do that.")
                    } else {
                        say(
                            "It listens only on this phone, so other devices cannot reach it and WhatCode cannot share it. " +
                                "Start it on all addresses (often --host 0.0.0.0) to reach it from the network.",
                        )
                    }
                }
            }
        }.start()
    }

    private fun say(words: String) {
        content.addView(
            TextView(this).apply {
                text = words
                setTextColor(palette.text)
                textSize = 14f
                setPadding(0, dp(10), 0, dp(10))
            },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT),
        )
    }

    private fun address(url: String) {
        content.addView(TextView(this).apply {
            text = url
            setTextColor(palette.text)
            textSize = 13f
            typeface = Typeface.MONOSPACE
            setTextIsSelectable(true)
            setPadding(0, dp(12), 0, dp(12))
        })
    }

    private fun button(words: String, primary: Boolean = false, tap: () -> Unit) {
        val button = Button(this).apply {
            text = words
            minHeight = dp(48)
            setOnClickListener { tap() }
        }
        AppTheme.button(this, button, palette, primary)
        content.addView(
            button,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8) },
        )
    }

    private fun copy(url: String) {
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("Address", url))
        if (Build.VERSION.SDK_INT < 33) Toast.makeText(this, "Address copied", Toast.LENGTH_SHORT).show()
    }

    companion object {
        fun open(context: Context) = context.startActivity(Intent(context, LanShareActivity::class.java))
    }
}
