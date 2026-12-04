package inc.yo.fotocopia.processing

import android.graphics.Bitmap
import org.opencv.android.Utils
import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.MatOfPoint2f
import org.opencv.core.Point
import org.opencv.core.Scalar
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/** Modo del filtro de escáner. */
enum class ScanMode(val label: String) {
    COLOR("Color"),
    BW("B/N");

    companion object {
        fun parse(value: String?) = entries.firstOrNull { it.name == value } ?: COLOR
    }
}

/** Recorte con corrección de perspectiva, rotación y filtros que simulan un escáner de cama plana. */
object ScanPipeline {

    const val DEFAULT_INTENSITY = 0.5f
    private const val MAX_OUTPUT_SIDE = 2200.0
    private const val EDGE_TRIM = 0.01f

    /** Recorta y endereza el área [quad] de [source]. */
    fun warp(source: Bitmap, quad: Quad): Bitmap {
        val w = source.width.toDouble()
        val h = source.height.toDouble()
        val (tl, tr, br, bl) = quad.corners.map { Point(it.x * w, it.y * h) }

        val outW = max(distance(tl, tr), distance(bl, br))
        val outH = max(distance(tl, bl), distance(tr, br))
        val scale = min(1.0, MAX_OUTPUT_SIDE / max(outW, outH))
        val width = (outW * scale).roundToInt().coerceAtLeast(1)
        val height = (outH * scale).roundToInt().coerceAtLeast(1)

        val src = MatOfPoint2f(tl, tr, br, bl)
        val dst = MatOfPoint2f(
            Point(0.0, 0.0),
            Point(width - 1.0, 0.0),
            Point(width - 1.0, height - 1.0),
            Point(0.0, height - 1.0),
        )
        val transform = Imgproc.getPerspectiveTransform(src, dst)
        val input = Mat()
        val output = Mat()
        try {
            Utils.bitmapToMat(source, input)
            Imgproc.warpPerspective(input, output, transform, Size(width.toDouble(), height.toDouble()), Imgproc.INTER_CUBIC)
            return output.toBitmap()
        } finally {
            listOf(src, dst, transform, input, output).forEach { it.release() }
        }
    }

    /** Rota en múltiplos de 90° (sentido horario). */
    fun rotate(source: Bitmap, degrees: Int): Bitmap {
        val code = when (((degrees % 360) + 360) % 360) {
            90 -> Core.ROTATE_90_CLOCKWISE
            180 -> Core.ROTATE_180
            270 -> Core.ROTATE_90_COUNTERCLOCKWISE
            else -> return source
        }
        val input = Mat()
        val output = Mat()
        try {
            Utils.bitmapToMat(source, input)
            Core.rotate(input, output, code)
            return output.toBitmap()
        } finally {
            input.release()
            output.release()
        }
    }

    /** Aplica el filtro de escáner según [mode]. */
    fun scan(source: Bitmap, mode: ScanMode, intensity: Float): Bitmap {
        val trimmed = trimEdges(source)
        return when (mode) {
            ScanMode.COLOR -> scanColor(trimmed, intensity)
            ScanMode.BW -> photocopy(trimmed, intensity)
        }.also { if (trimmed !== source) trimmed.recycle() }
    }

    /** Quita un 1 % de borde: elimina el filo de mesa que queda si el recorte no es exacto. */
    private fun trimEdges(source: Bitmap): Bitmap {
        val dx = (source.width * EDGE_TRIM).roundToInt()
        val dy = (source.height * EDGE_TRIM).roundToInt()
        if (dx < 1 || dy < 1) return source
        return Bitmap.createBitmap(source, dx, dy, source.width - 2 * dx, source.height - 2 * dy)
    }

    /**
     * Iluminación a escala gruesa (~64 px de ancho): la luz cambia suave, así que se ignora
     * cualquier mancha de color o foto de hasta ~1/8 de la hoja en vez de "blanquearla".
     */
    private fun coarseBackground(channel: Mat, out: Mat) {
        val small = Mat()
        val kernel = Imgproc.getStructuringElement(Imgproc.MORPH_RECT, Size(9.0, 9.0))
        try {
            val scale = 64.0 / max(channel.cols(), channel.rows())
            Imgproc.resize(channel, small, Size(), scale, scale, Imgproc.INTER_AREA)
            Imgproc.dilate(small, small, kernel)
            Imgproc.GaussianBlur(small, small, Size(0.0, 0.0), 3.0)
            Imgproc.resize(small, out, channel.size(), 0.0, 0.0, Imgproc.INTER_CUBIC)
        } finally {
            small.release()
            kernel.release()
        }
    }

    /**
     * Escáner a color: iluminación pareja (sin sombras), papel blanco neutro,
     * colores vivos y trazos nítidos. [intensity] va de 0 (más claro) a 1 (más contraste).
     */
    fun scanColor(source: Bitmap, intensity: Float): Bitmap {
        val rgba = Mat()
        val rgb = Mat()
        val value = Mat()
        val background = Mat()
        val blurred = Mat()
        val hsv = Mat()
        val mask = Mat()
        val gray = Mat()
        val lut = Mat(1, 256, CvType.CV_8U)
        val channels = ArrayList<Mat>()
        try {
            Utils.bitmapToMat(source, rgba)
            Imgproc.cvtColor(rgba, rgb, Imgproc.COLOR_RGBA2RGB)

            // Iluminación a partir del brillo (máximo de canales): conserva las zonas de color.
            Core.split(rgb, channels)
            Core.max(channels[0], channels[1], value)
            Core.max(value, channels[2], value)
            coarseBackground(value, background)
            channels.forEach { Core.divide(it, background, it, 255.0) }
            Core.merge(channels, rgb)

            // Balance de blancos: el papel (zonas claras) queda neutro.
            Imgproc.cvtColor(rgb, gray, Imgproc.COLOR_RGB2GRAY)
            Imgproc.threshold(gray, mask, 180.0, 255.0, Imgproc.THRESH_BINARY)
            if (Core.countNonZero(mask) > 1000) {
                val mean = Core.mean(rgb, mask)
                val gains = DoubleArray(3) { (245.0 / mean.`val`[it].coerceAtLeast(1.0)).coerceIn(0.85, 1.3) }
                Core.multiply(rgb, Scalar(gains[0], gains[1], gains[2]), rgb)
            }

            // Enfoque ligero.
            Imgproc.GaussianBlur(rgb, blurred, Size(0.0, 0.0), 1.0)
            Core.addWeighted(rgb, 1.5, blurred, -0.5, 0.0, rgb)

            // Curva de tonos común a los 3 canales.
            val t = intensity.coerceIn(0f, 1f)
            val black = 10.0 + 50.0 * t
            val white = 215.0 + 25.0 * t
            val curve = ByteArray(256) { i ->
                val v = ((i - black) / (white - black)).coerceIn(0.0, 1.0).pow(1.1)
                (v * 255.0).roundToInt().toByte()
            }
            lut.put(0, 0, curve)
            Core.LUT(rgb, lut, rgb)

            // Saturación +10 %, como la tinta impresa vista por un escáner.
            Imgproc.cvtColor(rgb, hsv, Imgproc.COLOR_RGB2HSV)
            channels.forEach { it.release() }
            channels.clear()
            Core.split(hsv, channels)
            channels[1].convertTo(channels[1], -1, 1.1, 0.0)
            Core.merge(channels, hsv)
            Imgproc.cvtColor(hsv, rgb, Imgproc.COLOR_HSV2RGB)

            Imgproc.cvtColor(rgb, rgba, Imgproc.COLOR_RGB2RGBA)
            return rgba.toBitmap()
        } finally {
            channels.forEach { it.release() }
            listOf(rgba, rgb, value, background, blurred, hsv, mask, gray, lut).forEach { it.release() }
        }
    }

    /**
     * Escáner blanco y negro ("fotocopia"): elimina sombras e iluminación desigual dividiendo la imagen
     * entre una estimación del fondo del papel, y luego aplica una curva de tonos que
     * deja el papel blanco y la tinta negra. [intensity] va de 0 (más claro) a 1 (más oscuro).
     */
    fun photocopy(source: Bitmap, intensity: Float): Bitmap {
        val rgba = Mat()
        val gray = Mat()
        val background = Mat()
        val normalized = Mat()
        val blurred = Mat()
        val lut = Mat(1, 256, CvType.CV_8U)
        try {
            Utils.bitmapToMat(source, rgba)
            Imgproc.cvtColor(rgba, gray, Imgproc.COLOR_RGBA2GRAY)

            coarseBackground(gray, background)
            Core.divide(gray, background, normalized, 255.0)

            // Enfoque ligero para trazos nítidos.
            Imgproc.GaussianBlur(normalized, blurred, Size(0.0, 0.0), 1.2)
            Core.addWeighted(normalized, 1.6, blurred, -0.6, 0.0, normalized)

            // Curva de tonos: punto negro y blanco según la intensidad.
            val t = intensity.coerceIn(0f, 1f)
            val black = 40.0 + 100.0 * t
            val white = 200.0 + 45.0 * t
            val curve = ByteArray(256) { i ->
                val v = ((i - black) / (white - black)).coerceIn(0.0, 1.0).pow(1.3)
                (v * 255.0).roundToInt().toByte()
            }
            lut.put(0, 0, curve)
            Core.LUT(normalized, lut, gray)

            Imgproc.cvtColor(gray, rgba, Imgproc.COLOR_GRAY2RGBA)
            return rgba.toBitmap()
        } finally {
            listOf(rgba, gray, background, normalized, blurred, lut).forEach { it.release() }
        }
    }

    /** Proceso completo desde la foto original. */
    fun render(original: Bitmap, quad: Quad, rotation: Int, mode: ScanMode, intensity: Float): Bitmap {
        val warped = warp(original, quad)
        val rotated = rotate(warped, rotation)
        if (rotated !== warped) warped.recycle()
        return scan(rotated, mode, intensity).also { rotated.recycle() }
    }

    private fun distance(a: Point, b: Point) = hypot(a.x - b.x, a.y - b.y)

    private fun Mat.toBitmap(): Bitmap {
        val bitmap = Bitmap.createBitmap(cols(), rows(), Bitmap.Config.ARGB_8888)
        Utils.matToBitmap(this, bitmap)
        return bitmap
    }
}
