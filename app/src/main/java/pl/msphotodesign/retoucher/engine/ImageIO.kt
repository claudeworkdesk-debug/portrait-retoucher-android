package pl.msphotodesign.retoucher.engine

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.exifinterface.media.ExifInterface
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.max
import kotlin.math.roundToInt

object ImageIO {

    const val ALBUM = "MSPhotoDesign"

    /**
     * Dekoduje obraz z poprawną orientacją EXIF.
     * @param maxDim  jeśli podane – dłuższy bok nie przekroczy tej wartości (proxy / detekcja);
     *                jeśli null – pełna rozdzielczość (z zabezpieczeniem [maxPixels]).
     */
    fun decodeOriented(ctx: Context, uri: Uri, maxDim: Int?, maxPixels: Long = 40_000_000L): Bitmap {
        val resolver = ctx.contentResolver
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        val w = bounds.outWidth
        val h = bounds.outHeight
        if (w <= 0 || h <= 0) throw IOException("Nie można odczytać zdjęcia")

        var sample = 1
        if (maxDim != null) {
            while (max(w, h) / (sample * 2) >= maxDim) sample *= 2
        } else {
            while (w.toLong() * h / (sample.toLong() * sample) > maxPixels) sample *= 2
        }

        val opts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
            inMutable = true
        }
        var bmp = resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
            ?: throw IOException("Nie można zdekodować zdjęcia")

        val orientation = resolver.openInputStream(uri)?.use {
            ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
        } ?: ExifInterface.ORIENTATION_NORMAL

        val m = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> m.setScale(-1f, 1f)
            ExifInterface.ORIENTATION_ROTATE_180 -> m.setRotate(180f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> {
                m.setRotate(180f)
                m.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                m.setRotate(90f)
                m.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_ROTATE_90 -> m.setRotate(90f)
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                m.setRotate(-90f)
                m.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_ROTATE_270 -> m.setRotate(-90f)
            else -> Unit
        }
        if (!m.isIdentity) {
            val rotated = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true)
            if (rotated !== bmp) bmp.recycle()
            bmp = rotated
        }

        if (maxDim != null && max(bmp.width, bmp.height) > maxDim) {
            val k = maxDim / max(bmp.width, bmp.height).toFloat()
            val scaled = Bitmap.createScaledBitmap(
                bmp, max(1, (bmp.width * k).roundToInt()), max(1, (bmp.height * k).roundToInt()), true
            )
            if (scaled !== bmp) bmp.recycle()
            bmp = scaled
        }
        if (!bmp.isMutable || bmp.config != Bitmap.Config.ARGB_8888) {
            val copy = bmp.copy(Bitmap.Config.ARGB_8888, true)
            bmp.recycle()
            bmp = copy
        }
        return bmp
    }

    /** Zapisuje JPG do galerii: MediaStore -> Pictures/MSPhotoDesign. */
    fun saveJpeg(ctx: Context, bmp: Bitmap, quality: Int = 96): Uri {
        val name = "MSPhotoDesign_" + SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date()) + ".jpg"
        val resolver = ctx.contentResolver

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, name)
                put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/" + ALBUM)
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                ?: throw IOException("Nie można utworzyć pliku w galerii")
            try {
                val out = resolver.openOutputStream(uri) ?: throw IOException("Nie można otworzyć pliku do zapisu")
                out.use {
                    if (!bmp.compress(Bitmap.CompressFormat.JPEG, quality, it)) throw IOException("Kompresja JPG nie powiodła się")
                }
                val done = ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }
                resolver.update(uri, done, null, null)
            } catch (e: Exception) {
                resolver.delete(uri, null, null)
                throw e
            }
            return uri
        }

        // Android 8–9: zapis do pliku + wpis w MediaStore (wymaga WRITE_EXTERNAL_STORAGE)
        @Suppress("DEPRECATION")
        val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), ALBUM)
        if (!dir.exists() && !dir.mkdirs()) throw IOException("Nie można utworzyć folderu $ALBUM")
        val file = File(dir, name)
        FileOutputStream(file).use {
            if (!bmp.compress(Bitmap.CompressFormat.JPEG, quality, it)) throw IOException("Kompresja JPG nie powiodła się")
        }
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, name)
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            @Suppress("DEPRECATION")
            put(MediaStore.Images.Media.DATA, file.absolutePath)
        }
        return resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: Uri.fromFile(file)
    }
}
