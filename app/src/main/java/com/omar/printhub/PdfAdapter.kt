package com.omar.printhub

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import android.graphics.pdf.PdfDocument
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.Bundle
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.print.PageRange
import android.print.PrintAttributes
import android.print.PrintDocumentAdapter
import android.print.PrintDocumentInfo
import java.io.FileOutputStream

class PdfAdapter(
    private val ctx: Context,
    private val uri: Uri,
    private val name: String
) : PrintDocumentAdapter() {

    private var pageCount = PrintDocumentInfo.PAGE_COUNT_UNKNOWN

    override fun onLayout(
        old: PrintAttributes?, new: PrintAttributes, cancel: CancellationSignal,
        cb: LayoutResultCallback, extras: Bundle?
    ) {
        if (cancel.isCanceled) { cb.onLayoutCancelled(); return }
        try {
            ctx.contentResolver.openFileDescriptor(uri, "r")?.use { pfd ->
                val r = PdfRenderer(pfd); pageCount = r.pageCount; r.close()
            }
        } catch (_: Exception) { }
        val info = PrintDocumentInfo.Builder(name)
            .setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT)
            .setPageCount(pageCount)
            .build()
        cb.onLayoutFinished(info, old != new)
    }

    override fun onWrite(
        pages: Array<out PageRange>, dest: ParcelFileDescriptor,
        cancel: CancellationSignal, cb: WriteResultCallback
    ) {
        try {
            val all = pages.any { it == PageRange.ALL_PAGES } || pageCount <= 0
            if (all) {
                // نسخ مباشر: جودة vector كاملة
                ctx.contentResolver.openInputStream(uri)!!.use { i ->
                    FileOutputStream(dest.fileDescriptor).use { o -> i.copyTo(o) }
                }
            } else {
                // المستخدم اختار صفحات معينة: نرسم الصفحات دي بس
                val pfd = ctx.contentResolver.openFileDescriptor(uri, "r")!!
                val r = PdfRenderer(pfd)
                val doc = PdfDocument()
                var n = 0
                for (range in pages) {
                    for (p in range.start..minOf(range.end, r.pageCount - 1)) {
                        val pg = r.openPage(p)
                        try {
                            val s = 3f
                            val bmp = Bitmap.createBitmap(
                                (pg.width * s).toInt(), (pg.height * s).toInt(), Bitmap.Config.ARGB_8888
                            )
                            bmp.eraseColor(Color.WHITE)
                            pg.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT)
                            val page = doc.startPage(PdfDocument.PageInfo.Builder(pg.width, pg.height, ++n).create())
                            page.canvas.drawBitmap(bmp, null, Rect(0, 0, pg.width, pg.height), null)
                            doc.finishPage(page)
                            bmp.recycle()
                        } finally { pg.close() }
                    }
                }
                doc.writeTo(FileOutputStream(dest.fileDescriptor))
                doc.close(); r.close(); pfd.close()
            }
            cb.onWriteFinished(pages)
        } catch (e: Exception) {
            cb.onWriteFailed(e.message)
        }
    }
}
