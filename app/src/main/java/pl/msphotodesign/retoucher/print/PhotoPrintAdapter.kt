package pl.msphotodesign.retoucher.print

import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.RectF
import android.net.Uri
import android.os.Bundle
import android.os.CancellationSignal
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.print.PageRange
import android.print.PrintAttributes
import android.print.PrintDocumentAdapter
import android.print.PrintDocumentInfo
import android.print.PrintManager
import android.print.pdf.PrintedPdfDocument
import pl.msphotodesign.retoucher.engine.ImageIO
import java.io.FileOutputStream
import kotlin.math.min

/**
 * Wydruk 2 zdjęć na 1 stronie (np. Canon SELPHY CP1500, papier pocztówkowy 100×148 mm).
 * Korzysta z systemowego dialogu drukowania Androida – drukarka (Wi‑Fi / USB) jest wybierana
 * w nim, przez zainstalowaną usługę druku (Canon Print Service, Mopria itp.).
 */
object PhotoPrinter {

    fun print(activity: Activity, photos: List<Uri>, duplicateSingle: Boolean) {
        val manager = activity.getSystemService(Context.PRINT_SERVICE) as PrintManager
        val attrs = PrintAttributes.Builder()
            // Pocztówka 100×148 mm – format papieru SELPHY (Postcard). Można zmienić w dialogu druku.
            .setMediaSize(PrintAttributes.MediaSize.JPN_HAGAKI.asPortrait())
            .setMinMargins(PrintAttributes.Margins.NO_MARGINS)
            .setColorMode(PrintAttributes.COLOR_MODE_COLOR)
            .build()
        manager.print("MS Photo Design", PhotoPrintAdapter(activity.applicationContext, photos, duplicateSingle), attrs)
    }
}

private class PhotoPrintAdapter(
    private val ctx: Context,
    photos: List<Uri>,
    private val duplicateSingle: Boolean
) : PrintDocumentAdapter() {

    /** Strony po 2 zdjęcia. */
    private val pages: List<List<Uri>> = photos.chunked(2)
    private var pdf: PrintedPdfDocument? = null
    private val main = Handler(Looper.getMainLooper())

    override fun onLayout(
        oldAttributes: PrintAttributes?,
        newAttributes: PrintAttributes,
        cancellationSignal: CancellationSignal,
        callback: LayoutResultCallback,
        extras: Bundle?
    ) {
        pdf?.close()
        pdf = PrintedPdfDocument(ctx, newAttributes)
        if (cancellationSignal.isCanceled) {
            callback.onLayoutCancelled()
            return
        }
        val info = PrintDocumentInfo.Builder("msphotodesign_wydruk.pdf")
            .setContentType(PrintDocumentInfo.CONTENT_TYPE_PHOTO)
            .setPageCount(pages.size)
            .build()
        callback.onLayoutFinished(info, true)
    }

    override fun onWrite(
        ranges: Array<out PageRange>,
        destination: ParcelFileDescriptor,
        cancellationSignal: CancellationSignal,
        callback: WriteResultCallback
    ) {
        val doc = pdf
        if (doc == null) {
            callback.onWriteFailed("Brak dokumentu")
            return
        }
        Thread {
            try {
                for (index in pages.indices) {
                    if (cancellationSignal.isCanceled) {
                        main.post { callback.onWriteCancelled() }
                        return@Thread
                    }
                    if (!inRanges(index, ranges)) continue
                    val page = doc.startPage(index)
                    drawPage(page.canvas, page.info.contentRect.let {
                        RectF(it.left.toFloat(), it.top.toFloat(), it.right.toFloat(), it.bottom.toFloat())
                    }, pages[index])
                    doc.finishPage(page)
                }
                FileOutputStream(destination.fileDescriptor).use { doc.writeTo(it) }
                main.post { callback.onWriteFinished(ranges.toList().toTypedArray()) }
            } catch (e: Throwable) {
                main.post { callback.onWriteFailed(e.message ?: "Błąd generowania wydruku") }
            }
        }.start()
    }

    override fun onFinish() {
        pdf?.close()
        pdf = null
    }

    private fun inRanges(index: Int, ranges: Array<out PageRange>): Boolean =
        ranges.any { it == PageRange.ALL_PAGES || (index >= it.start && index <= it.end) }

    private fun drawPage(canvas: android.graphics.Canvas, area: RectF, photos: List<Uri>) {
        val gap = 6f // pt (~2 mm) odstępu między zdjęciami
        val stacked = area.height() >= area.width()
        val cells = if (stacked) {
            val hh = (area.height() - gap) / 2f
            listOf(
                RectF(area.left, area.top, area.right, area.top + hh),
                RectF(area.left, area.bottom - hh, area.right, area.bottom)
            )
        } else {
            val hw = (area.width() - gap) / 2f
            listOf(
                RectF(area.left, area.top, area.left + hw, area.bottom),
                RectF(area.right - hw, area.top, area.right, area.bottom)
            )
        }
        val sources = if (photos.size == 1 && duplicateSingle) listOf(photos[0], photos[0]) else photos
        val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
        for ((i, uri) in sources.withIndex()) {
            val bmp = ImageIO.decodeOriented(ctx, uri, 2000)
            drawFitted(canvas, bmp, cells[i], paint)
            bmp.recycle()
        }
    }

    /** Wpisuje zdjęcie w komórkę (bez przycinania); obraca o 90°, jeśli dzięki temu będzie większe. */
    private fun drawFitted(canvas: android.graphics.Canvas, bmp: Bitmap, cell: RectF, paint: Paint) {
        val bw = bmp.width.toFloat()
        val bh = bmp.height.toFloat()
        val cw = cell.width()
        val chh = cell.height()
        val straight = min(cw / bw, chh / bh)
        val rotated = min(cw / bh, chh / bw)
        canvas.save()
        canvas.translate(cell.centerX(), cell.centerY())
        val scale: Float
        if (rotated > straight * 1.05f) {
            canvas.rotate(90f)
            scale = rotated
        } else {
            scale = straight
        }
        val dst = RectF(-bw * scale / 2f, -bh * scale / 2f, bw * scale / 2f, bh * scale / 2f)
        canvas.drawBitmap(bmp, null, dst, paint)
        canvas.restore()
    }
}
