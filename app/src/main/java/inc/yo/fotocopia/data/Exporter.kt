package inc.yo.fotocopia.data

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.pdf.PdfDocument
import android.net.Uri
import androidx.core.content.FileProvider
import inc.yo.fotocopia.processing.ImageFiles
import inc.yo.fotocopia.processing.ScanMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt

enum class PageSize(val label: String, val widthPt: Int, val heightPt: Int) {
    LETTER("Carta", 612, 792),
    A4("A4", 595, 842),
}

object Exporter {

    /** Resolución de las imágenes dentro del PDF. */
    private const val PDF_DPI = 200f

    /**
     * Si la proporción del escaneo difiere de la hoja en menos de esto, se estira para llenarla
     * (la foto de una hoja carta/A4 recortada); si no, se encaja centrada sin deformar.
     */
    private const val FILL_TOLERANCE = 0.18f

    suspend fun buildPdf(
        context: Context,
        repository: Repository,
        name: String,
        pages: List<PageEntity>,
        size: PageSize,
        /** null = cada página con su propio filtro. */
        mode: ScanMode? = null,
    ): File = withContext(Dispatchers.IO) {
        val pdf = PdfDocument()
        try {
            pages.forEachIndexed { index, page ->
                val bitmap = repository.renderPage(page, mode)
                val landscape = bitmap.width > bitmap.height
                val pageW = if (landscape) size.heightPt else size.widthPt
                val pageH = if (landscape) size.widthPt else size.heightPt
                val image = downscale(bitmap, pageW, pageH)

                val pdfPage = pdf.startPage(PdfDocument.PageInfo.Builder(pageW, pageH, index + 1).create())
                val imageRatio = image.width / image.height.toFloat()
                val pageRatio = pageW / pageH.toFloat()
                val target = if (abs(imageRatio - pageRatio) / pageRatio <= FILL_TOLERANCE) {
                    RectF(0f, 0f, pageW.toFloat(), pageH.toFloat())
                } else {
                    val scale = min(pageW / image.width.toFloat(), pageH / image.height.toFloat())
                    val w = image.width * scale
                    val h = image.height * scale
                    val left = (pageW - w) / 2f
                    val top = (pageH - h) / 2f
                    RectF(left, top, left + w, top + h)
                }
                pdfPage.canvas.drawColor(android.graphics.Color.WHITE)
                pdfPage.canvas.drawBitmap(image, null, target, Paint(Paint.FILTER_BITMAP_FLAG))
                pdf.finishPage(pdfPage)

                if (image !== bitmap) image.recycle()
                bitmap.recycle()
            }
            val suffix = when (mode) {
                ScanMode.COLOR -> " (color)"
                ScanMode.BW -> " (BN)"
                null -> ""
            }
            exportFile(context, "${safeName(name)}$suffix.pdf").also { file ->
                FileOutputStream(file).use { pdf.writeTo(it) }
            }
        } finally {
            pdf.close()
        }
    }

    suspend fun buildJpg(context: Context, repository: Repository, name: String, page: PageEntity): File =
        withContext(Dispatchers.IO) {
            val bitmap = repository.renderPage(page)
            exportFile(context, "${safeName(name)} - pág ${page.position + 1}.jpg").also {
                ImageFiles.saveJpeg(bitmap, it, 92)
                bitmap.recycle()
            }
        }

    fun share(context: Context, file: File, mime: String) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
        val intent = Intent(Intent.ACTION_SEND)
            .setType(mime)
            .putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        context.startActivity(Intent.createChooser(intent, "Compartir").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    /** Copia [file] a un destino elegido por el usuario (Descargas u otra carpeta). */
    suspend fun copyTo(context: Context, file: File, destination: Uri) = withContext(Dispatchers.IO) {
        context.contentResolver.openOutputStream(destination)?.use { out ->
            file.inputStream().use { it.copyTo(out) }
        } ?: error("No se pudo escribir el archivo")
    }

    fun safeName(name: String) = name.replace(Regex("[\\\\/:*?\"<>|]"), "_").ifBlank { "Escaneo" }

    private fun exportFile(context: Context, fileName: String): File {
        val dir = File(context.cacheDir, "exports").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() }
        return File(dir, fileName)
    }

    private fun downscale(bitmap: Bitmap, pageWPt: Int, pageHPt: Int): Bitmap {
        val maxW = pageWPt / 72f * PDF_DPI
        val maxH = pageHPt / 72f * PDF_DPI
        val s = min(maxW / bitmap.width, maxH / bitmap.height)
        if (s >= 1f) return bitmap
        return Bitmap.createScaledBitmap(bitmap, (bitmap.width * s).roundToInt(), (bitmap.height * s).roundToInt(), true)
    }
}
