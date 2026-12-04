package inc.yo.fotocopia.processing

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import androidx.exifinterface.media.ExifInterface
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.util.UUID
import kotlin.math.max
import kotlin.math.roundToInt

/** Lectura/escritura de imágenes en el almacenamiento privado de la app. */
object ImageFiles {

    private const val MAX_ORIGINAL_SIDE = 3000

    fun newPageFile(context: Context, prefix: String): File {
        val dir = File(context.filesDir, "pages").apply { mkdirs() }
        return File(dir, "$prefix-${UUID.randomUUID()}.jpg")
    }

    /**
     * Copia una foto (cámara o galería) al almacenamiento de la app, aplicando la
     * orientación EXIF y limitando el tamaño. El resultado es la "foto original" de la página.
     */
    fun importImage(context: Context, open: () -> InputStream): File {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        open().use { BitmapFactory.decodeStream(it, null, bounds) }
        require(bounds.outWidth > 0 && bounds.outHeight > 0) { "No se pudo leer la imagen" }

        val options = BitmapFactory.Options().apply {
            inSampleSize = sampleSize(bounds.outWidth, bounds.outHeight, MAX_ORIGINAL_SIDE)
        }
        val decoded = open().use { BitmapFactory.decodeStream(it, null, options) }
            ?: error("No se pudo leer la imagen")
        val exif = open().use { ExifInterface(it) }

        val matrix = Matrix()
        if (exif.isFlipped) matrix.postScale(-1f, 1f)
        matrix.postRotate(exif.rotationDegrees.toFloat())
        val longest = max(decoded.width, decoded.height)
        if (longest > MAX_ORIGINAL_SIDE) {
            val s = MAX_ORIGINAL_SIDE.toFloat() / longest
            matrix.postScale(s, s)
        }
        val oriented = if (matrix.isIdentity) decoded
        else Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)

        val file = newPageFile(context, "original")
        saveJpeg(oriented, file, 92)
        if (oriented !== decoded) oriented.recycle()
        decoded.recycle()
        return file
    }

    /** Carga [path] reduciendo para que el lado mayor no pase de [maxSide]. */
    fun load(path: String, maxSide: Int): Bitmap {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)
        val options = BitmapFactory.Options().apply {
            inSampleSize = sampleSize(bounds.outWidth, bounds.outHeight, maxSide)
        }
        val bitmap = BitmapFactory.decodeFile(path, options) ?: error("No se pudo leer $path")
        val longest = max(bitmap.width, bitmap.height)
        if (longest <= maxSide) return bitmap
        val s = maxSide.toFloat() / longest
        return Bitmap.createScaledBitmap(bitmap, (bitmap.width * s).roundToInt(), (bitmap.height * s).roundToInt(), true)
            .also { bitmap.recycle() }
    }

    fun saveJpeg(bitmap: Bitmap, file: File, quality: Int = 90) {
        FileOutputStream(file).use { bitmap.compress(Bitmap.CompressFormat.JPEG, quality, it) }
    }

    private fun sampleSize(width: Int, height: Int, maxSide: Int): Int {
        var sample = 1
        while (max(width, height) / (sample * 2) >= maxSide) sample *= 2
        return sample
    }
}
