package inc.yo.fotocopia.processing

import android.graphics.Bitmap
import org.opencv.android.Utils
import org.opencv.core.Mat
import org.opencv.core.MatOfPoint
import org.opencv.core.MatOfPoint2f
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc
import kotlin.math.max

/**
 * Detecta el contorno de una hoja de papel con visión por computador clásica (sin IA):
 * bordes de Canny → contornos → polígono de 4 lados más grande.
 */
object DocumentDetector {

    private const val WORK_SIDE = 500.0
    private const val MIN_AREA_RATIO = 0.15

    fun detect(bitmap: Bitmap): Quad? {
        val rgba = Mat()
        val gray = Mat()
        try {
            Utils.bitmapToMat(bitmap, rgba)
            Imgproc.cvtColor(rgba, gray, Imgproc.COLOR_RGBA2GRAY)
            return detectGray(gray)
        } finally {
            rgba.release()
            gray.release()
        }
    }

    /** [gray] es una imagen de un canal (CV_8UC1) ya orientada. */
    fun detectGray(gray: Mat): Quad? {
        val scale = WORK_SIDE / max(gray.cols(), gray.rows())
        val small = Mat()
        val blurred = Mat()
        val binary = Mat()
        val kernel = Imgproc.getStructuringElement(Imgproc.MORPH_RECT, Size(3.0, 3.0))
        try {
            Imgproc.resize(gray, small, Size(), scale, scale, Imgproc.INTER_AREA)
            Imgproc.GaussianBlur(small, blurred, Size(5.0, 5.0), 0.0)
            val minArea = small.cols() * small.rows() * MIN_AREA_RATIO

            // Intento 1: bordes.
            Imgproc.Canny(blurred, binary, 50.0, 150.0)
            Imgproc.dilate(binary, binary, kernel)
            findQuad(binary, minArea)?.let { return normalize(it, small) }

            // Intento 2: papel claro sobre fondo oscuro (umbral de Otsu).
            Imgproc.threshold(blurred, binary, 0.0, 255.0, Imgproc.THRESH_BINARY + Imgproc.THRESH_OTSU)
            Imgproc.morphologyEx(binary, binary, Imgproc.MORPH_CLOSE, kernel, org.opencv.core.Point(-1.0, -1.0), 3)
            findQuad(binary, minArea)?.let { return normalize(it, small) }

            return null
        } finally {
            small.release()
            blurred.release()
            binary.release()
            kernel.release()
        }
    }

    private fun findQuad(binary: Mat, minArea: Double): List<org.opencv.core.Point>? {
        val contours = ArrayList<MatOfPoint>()
        val hierarchy = Mat()
        Imgproc.findContours(binary, contours, hierarchy, Imgproc.RETR_LIST, Imgproc.CHAIN_APPROX_SIMPLE)
        hierarchy.release()
        try {
            val largest = contours
                .map { it to Imgproc.contourArea(it) }
                .filter { it.second >= minArea }
                .sortedByDescending { it.second }
                .take(10)
            for ((contour, _) in largest) {
                val curve = MatOfPoint2f(*contour.toArray())
                val approx = MatOfPoint2f()
                val perimeter = Imgproc.arcLength(curve, true)
                Imgproc.approxPolyDP(curve, approx, 0.02 * perimeter, true)
                val points = approx.toArray()
                curve.release()
                approx.release()
                if (points.size == 4 && Imgproc.isContourConvex(MatOfPoint(*points))) {
                    return points.toList()
                }
            }
            return null
        } finally {
            contours.forEach { it.release() }
        }
    }

    private fun normalize(points: List<org.opencv.core.Point>, image: Mat): Quad =
        Quad.ordered(points.map {
            Corner(
                (it.x / image.cols()).toFloat().coerceIn(0f, 1f),
                (it.y / image.rows()).toFloat().coerceIn(0f, 1f),
            )
        })
}
