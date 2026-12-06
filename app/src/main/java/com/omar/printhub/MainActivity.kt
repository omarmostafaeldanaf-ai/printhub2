package com.omar.printhub

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.print.PrintJob
import android.print.PrintManager
import android.provider.OpenableColumns
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.print.PrintHelper

class MainActivity : Activity() {

    private lateinit var status: TextView
    private val handler = Handler(Looper.getMainLooper())
    private var webView: WebView? = null
    private var external = false

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val pad = (24 * resources.displayMetrics.density).toInt()
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            setPadding(pad, pad, pad, pad)
        }
        status = TextView(this).apply {
            textSize = 18f; gravity = Gravity.CENTER; text = "اختار ملف للطباعة (PDF / صورة / نص)"
        }
        val pick = Button(this).apply { text = "اختيار ملف"; setOnClickListener { pickFile() } }
        root.addView(status); root.addView(pick)
        setContentView(root)
        handleIntent(intent)
    }

    override fun onNewIntent(i: Intent) {
        super.onNewIntent(i); handleIntent(i)
    }

    private fun handleIntent(i: Intent) {
        val uri: Uri? = when (i.action) {
            Intent.ACTION_VIEW -> i.data
            Intent.ACTION_SEND ->
                if (Build.VERSION.SDK_INT >= 33) i.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
                else @Suppress("DEPRECATION") i.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)
            else -> null
        }
        if (uri != null) {
            external = true
            printUri(uri, i.type)
        }
    }

    private fun pickFile() {
        val i = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
            putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("application/pdf", "image/*", "text/plain", "text/html"))
        }
        startActivityForResult(i, 1)
    }

    @Suppress("DEPRECATION")
    override fun onActivityResult(rc: Int, res: Int, data: Intent?) {
        super.onActivityResult(rc, res, data)
        if (rc == 1 && res == RESULT_OK) data?.data?.let { printUri(it, null) }
    }

    private fun displayName(uri: Uri): String {
        try {
            contentResolver.query(uri, null, null, null, null)?.use { c ->
                val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (c.moveToFirst() && idx >= 0) return c.getString(idx)
            }
        } catch (_: Exception) { }
        return uri.lastPathSegment ?: "document"
    }

    private fun printUri(uri: Uri, intentType: String?) {
        val mime = contentResolver.getType(uri) ?: intentType ?: ""
        val name = displayName(uri)
        val pm = getSystemService(PRINT_SERVICE) as PrintManager
        try {
            when {
                mime == "application/pdf" || name.endsWith(".pdf", true) -> {
                    val job = pm.print(name, PdfAdapter(this, uri, name), null)
                    watch(job)
                }
                mime.startsWith("image/") -> {
                    PrintHelper(this).apply { scaleMode = PrintHelper.SCALE_MODE_FIT }
                        .printBitmap(name, uri, PrintHelper.OnPrintFinishCallback { finishIfExternal() })
                    status.text = "جاري الطباعة..."
                }
                mime == "text/plain" || mime == "text/html" -> printText(uri, name, mime == "text/html", pm)
                else -> toast("نوع الملف ده مش مدعوم (PDF / صور / نص فقط)")
            }
        } catch (e: Exception) {
            toast("خطأ: ${e.message}")
        }
    }

    private fun printText(uri: Uri, name: String, html: Boolean, pm: PrintManager) {
        val raw = contentResolver.openInputStream(uri)!!.bufferedReader().use { it.readText() }
        val page = if (html) raw else
            "<html dir='auto'><body style='white-space:pre-wrap;font-size:14pt'>" +
                    TextUtils.htmlEncode(raw) + "</body></html>"
        val wv = WebView(this)
        webView = wv
        var started = false
        wv.webViewClient = object : WebViewClient() {
            override fun onPageFinished(v: WebView, url: String?) {
                if (started) return
                started = true
                watch(pm.print(name, v.createPrintDocumentAdapter(name), null))
            }
        }
        wv.loadDataWithBaseURL(null, page, "text/html", "UTF-8", null)
    }

    private fun watch(job: PrintJob) {
        status.text = "جاري الطباعة..."
        val r = object : Runnable {
            override fun run() {
                when {
                    job.isCompleted -> { toast("تمت الطباعة"); finishIfExternal() }
                    job.isFailed -> { toast("فشلت الطباعة"); finishIfExternal() }
                    job.isCancelled -> { toast("تم الإلغاء"); finishIfExternal() }
                    else -> handler.postDelayed(this, 1000)
                }
            }
        }
        handler.postDelayed(r, 1000)
    }

    private fun finishIfExternal() {
        if (external) finish() else status.text = "اختار ملف للطباعة"
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()
}
