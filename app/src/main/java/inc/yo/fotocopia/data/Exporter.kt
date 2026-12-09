package inc.yo.fotocopia.data

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.pdf.PdfDocument
import android.net.Uri
import androidx.core.content.FileProvider
import inc.yo.fotocopia.Settings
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
        watermark: String? = null,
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
                watermark?.let { drawWatermark(pdfPage.canvas, pageW.toFloat(), pageH.toFloat(), it) }
                pdf.finishPage(pdfPage)

                if (image !== bitmap) image.recycle()
                bitmap.recycle()
            }
            exportFile(context, "${safeName(name)}${suffix(mode)}.pdf").also { file ->
                FileOutputStream(file).use { pdf.writeTo(it) }
            }
        } finally {
            pdf.close()
        }
    }

    /** Tarjeta de identidad ISO/IEC 7810 ID-1 (cédula, DNI, licencia): 85,6 × 54 mm, en puntos PDF. */
    const val CARD_W_PT = 85.6f / 25.4f * 72f
    const val CARD_H_PT = 54f / 25.4f * 72f
    private const val CARD_GAP_PT = 28f
    private const val ID_DPI = 300f

    /**
     * Documento de identidad: frente y reverso en una sola hoja, a tamaño real × [scale]
     * (1,5 = "ampliada al 150 %"), centrados y uno debajo del otro.
     */
    suspend fun buildIdPdf(
        context: Context,
        repository: Repository,
        name: String,
        pages: List<PageEntity>,
        size: PageSize,
        mode: ScanMode? = null,
        scale: Float = 1f,
        watermark: String? = null,
    ): File = withContext(Dispatchers.IO) {
        val pdf = PdfDocument()
        try {
            val pdfPage = pdf.startPage(PdfDocument.PageInfo.Builder(size.widthPt, size.heightPt, 1).create())
            val canvas = pdfPage.canvas
            canvas.drawColor(android.graphics.Color.WHITE)
            val slots = idCardSlots(size, scale)
            pages.take(slots.size).forEachIndexed { index, page ->
                val rendered = repository.renderPage(page, mode)
                val card = if (rendered.height > rendered.width) rotate90(rendered).also { rendered.recycle() } else rendered
                val slot = slots[index]
                val image = downscaleTo(card, slot.width() / 72f * ID_DPI, slot.height() / 72f * ID_DPI)
                canvas.drawBitmap(image, null, fit(image, slot), Paint(Paint.FILTER_BITMAP_FLAG))
                if (image !== card) image.recycle()
                card.recycle()
            }
            watermark?.let { drawWatermark(canvas, size.widthPt.toFloat(), size.heightPt.toFloat(), it) }
            pdf.finishPage(pdfPage)
            exportFile(context, "${safeName(name)}${suffix(mode)}.pdf").also { file ->
                FileOutputStream(file).use { pdf.writeTo(it) }
            }
        } finally {
            pdf.close()
        }
    }

    /** PDF de un documento según su tipo (hojas o identidad), con su marca de agua. */
    suspend fun buildDocumentPdf(
        context: Context,
        repository: Repository,
        document: DocumentEntity,
        pages: List<PageEntity>,
        size: PageSize,
        mode: ScanMode? = null,
    ): File =
        if (document.kind == DocumentKind.ID.name) {
            buildIdPdf(context, repository, document.name, pages, size, mode, Settings.idScale(context), document.watermark)
        } else {
            buildPdf(context, repository, document.name, pages, size, mode, document.watermark)
        }

    /**
     * Estampa [text] repetido en diagonal, gris translúcido, sobre toda la hoja de [width]×[height]
     * (en las unidades del lienzo). [textSize] por defecto pensado para puntos PDF.
     */
    fun drawWatermark(canvas: android.graphics.Canvas, width: Float, height: Float, text: String, textSize: Float = 15f) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.argb(70, 40, 40, 40)
            this.textSize = textSize
            typeface = android.graphics.Typeface.create(android.graphics.Typeface.SANS_SERIF, android.graphics.Typeface.BOLD)
        }
        val line = text.replace('\n', ' ')
        val step = paint.measureText(line) + textSize * 3
        val rowGap = textSize * 5
        val diagonal = kotlin.math.hypot(width, height)
        canvas.save()
        canvas.rotate(-30f, width / 2, height / 2)
        var y = height / 2 - diagonal / 2
        var row = 0
        while (y < height / 2 + diagonal / 2) {
            // Filas alternadas desplazadas, como un sello repetido.
            var x = width / 2 - diagonal / 2 - (if (row % 2 == 0) 0f else step / 2)
            while (x < width / 2 + diagonal / 2) {
                canvas.drawText(line, x, y, paint)
                x += step
            }
            y += rowGap
            row++
        }
        canvas.restore()
    }

    /** Posición (en puntos) del frente y el reverso dentro de la hoja. */
    fun idCardSlots(size: PageSize, scale: Float): List<RectF> {
        val w = CARD_W_PT * scale
        val h = CARD_H_PT * scale
        val left = (size.widthPt - w) / 2f
        var top = (size.heightPt - (2 * h + CARD_GAP_PT)) / 2f
        return List(2) { RectF(left, top, left + w, top + h).also { top += h + CARD_GAP_PT } }
    }

    private fun fit(image: Bitmap, box: RectF): RectF {
        val s = min(box.width() / image.width, box.height() / image.height)
        val w = image.width * s
        val h = image.height * s
        return RectF(box.centerX() - w / 2, box.centerY() - h / 2, box.centerX() + w / 2, box.centerY() + h / 2)
    }

    private fun rotate90(bitmap: Bitmap): Bitmap =
        Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, android.graphics.Matrix().apply { postRotate(90f) }, true)

    private fun downscaleTo(bitmap: Bitmap, maxW: Float, maxH: Float): Bitmap {
        val s = min(maxW / bitmap.width, maxH / bitmap.height)
        if (s >= 1f) return bitmap
        return Bitmap.createScaledBitmap(bitmap, (bitmap.width * s).roundToInt(), (bitmap.height * s).roundToInt(), true)
    }

    private fun suffix(mode: ScanMode?) = when (mode) {
        ScanMode.COLOR -> " (color)"
        ScanMode.BW -> " (BN)"
        null -> ""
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
