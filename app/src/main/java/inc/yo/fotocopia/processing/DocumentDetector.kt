package inc.yo.fotocopia.processing

import android.graphics.Bitmap
import org.opencv.android.Utils
import org.opencv.core.Mat
import org.opencv.core.MatOfInt
import org.opencv.core.MatOfPoint
import org.opencv.core.MatOfPoint2f
import org.opencv.core.Point
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc
import kotlin.math.max

/**
 * Detecta el contorno de una hoja (o tarjeta) con visión por computador clásica, sin IA.
 *
 * Prueba varias estrategias en orden (bordes con sensibilidad automática, bordes suaves,
 * contraste por umbral) y en cada una busca el contorno grande más parecido a un cuadrilátero:
 * usa su envolvente convexa (ignora dedos o esquinas dobladas), varias tolerancias de
 * simplificación y, si la forma es casi rectangular, su rectángulo mínimo.
 */
object DocumentDetector {

    private const val WORK_SIDE = 500.0
    /** Área mínima (fracción de la imagen) para una hoja. */
    const val MIN_AREA_SHEET = 0.1

    /** Para tarjetas (DNI, cédula): ocupan poco del encuadre. */
    const val MIN_AREA_CARD = 0.03
    private val EPSILONS = doubleArrayOf(0.02, 0.03, 0.045, 0.06, 0.08)

    fun detect(bitmap: Bitmap, minAreaRatio: Double = MIN_AREA_SHEET): Quad? {
        val rgba = Mat()
        val gray = Mat()
        try {
            Utils.bitmapToMat(bitmap, rgba)
            Imgproc.cvtColor(rgba, gray, Imgproc.COLOR_RGBA2GRAY)
            return detectGray(gray, minAreaRatio)
        } finally {
            rgba.release()
            gray.release()
        }
    }

    /** [gray] es una imagen de un canal (CV_8UC1) ya orientada. */
    fun detectGray(gray: Mat, minAreaRatio: Double = MIN_AREA_SHEET): Quad? {
        val scale = WORK_SIDE / max(gray.cols(), gray.rows())
        val small = Mat()
        val blurred = Mat()
        val binary = Mat()
        val kernel = Imgproc.getStructuringElement(Imgproc.MORPH_RECT, Size(5.0, 5.0))
        try {
            Imgproc.resize(gray, small, Size(), scale, scale, Imgproc.INTER_AREA)
            Imgproc.GaussianBlur(small, blurred, Size(5.0, 5.0), 0.0)
            val minArea = small.cols() * small.rows() * minAreaRatio
            // En modo tarjeta solo vale una forma con proporción de DNI/cédula.
            val card = minAreaRatio < MIN_AREA_SHEET

            // 1) Bordes con umbrales según la luz de la escena (mediana del gris).
            val median = median(blurred)
            val lower = (0.66 * median).coerceIn(10.0, 120.0)
            val upper = (1.33 * median).coerceIn(30.0, 250.0)
            edges(blurred, binary, kernel, lower, upper)
            findQuad(binary, minArea, card)?.let { return normalize(it, small) }

            // 2) Bordes suaves: hoja clara sobre mesa clara, poca luz.
            edges(blurred, binary, kernel, 15.0, 45.0)
            findQuad(binary, minArea, card)?.let { return normalize(it, small) }

            // 3) Papel claro sobre fondo oscuro (umbral de Otsu).
            Imgproc.threshold(blurred, binary, 0.0, 255.0, Imgproc.THRESH_BINARY + Imgproc.THRESH_OTSU)
            Imgproc.morphologyEx(binary, binary, Imgproc.MORPH_CLOSE, kernel, Point(-1.0, -1.0), 2)
            findQuad(binary, minArea, card)?.let { return normalize(it, small) }

            return null
        } finally {
            small.release()
            blurred.release()
            binary.release()
            kernel.release()
        }
    }

    private fun edges(src: Mat, dst: Mat, kernel: Mat, lower: Double, upper: Double) {
        Imgproc.Canny(src, dst, lower, upper)
        // Cierra huecos del contorno (sombras, reflejos) para que quede una figura cerrada.
        Imgproc.morphologyEx(dst, dst, Imgproc.MORPH_CLOSE, kernel)
        Imgproc.dilate(dst, dst, kernel)
    }

    private fun median(gray: Mat): Double {
        val bytes = ByteArray((gray.total() * gray.channels()).toInt())
        gray.get(0, 0, bytes)
        val histogram = IntArray(256)
        bytes.forEach { histogram[it.toInt() and 0xFF]++ }
        var count = 0
        val half = bytes.size / 2
        for (v in 0..255) {
            count += histogram[v]
            if (count >= half) return v.toDouble()
        }
        return 127.0
    }

    private fun findQuad(binary: Mat, minArea: Double, card: Boolean): List<Point>? {
        val contours = ArrayList<MatOfPoint>()
        val hierarchy = Mat()
        Imgproc.findContours(binary, contours, hierarchy, Imgproc.RETR_LIST, Imgproc.CHAIN_APPROX_SIMPLE)
        hierarchy.release()
        try {
            val largest = contours
                .map { it to Imgproc.contourArea(it) }
                .filter { it.second >= minArea }
                .sortedByDescending { it.second }
                .take(8)
            for ((contour, area) in largest) {
                quadOf(contour, area)?.takeIf { !card || isCardShaped(it) }?.let { return it }
            }
            return null
        } finally {
            contours.forEach { it.release() }
        }
    }

    /** Intenta reducir [contour] a 4 esquinas; null si no se parece a una hoja. */
    private fun quadOf(contour: MatOfPoint, area: Double): List<Point>? {
        val hull = convexHull(contour)
        val curve = MatOfPoint2f(*hull)
        val approx = MatOfPoint2f()
        try {
            val perimeter = Imgproc.arcLength(curve, true)
            for (eps in EPSILONS) {
                Imgproc.approxPolyDP(curve, approx, eps * perimeter, true)
                val points = approx.toArray()
                if (points.size == 4 && Imgproc.isContourConvex(MatOfPoint(*points))) return points.toList()
                if (points.size < 4) break
            }
            // Casi rectangular (p. ej. tarjeta de esquinas redondeadas): rectángulo mínimo.
            val rect = Imgproc.minAreaRect(curve)
            val rectArea = rect.size.width * rect.size.height
            if (rectArea > 0 && area / rectArea > 0.88) {
                val box = arrayOfNulls<Point>(4)
                rect.points(box)
                return box.filterNotNull()
            }
            return null
        } finally {
            curve.release()
            approx.release()
        }
    }

    /** Proporción lado largo / lado corto de una tarjeta ID-1 (1,586), con margen por la perspectiva. */
    private fun isCardShaped(points: List<Point>): Boolean {
        fun d(a: Point, b: Point) = kotlin.math.hypot(a.x - b.x, a.y - b.y)
        val q = Quad.ordered(points.map { Corner(it.x.toFloat(), it.y.toFloat()) })
        val pts = q.corners.map { Point(it.x.toDouble(), it.y.toDouble()) }
        val w = (d(pts[0], pts[1]) + d(pts[3], pts[2])) / 2
        val h = (d(pts[0], pts[3]) + d(pts[1], pts[2])) / 2
        if (w <= 0 || h <= 0) return false
        val ratio = max(w, h) / kotlin.math.min(w, h)
        return ratio in 1.25..2.0
    }

    private fun convexHull(contour: MatOfPoint): Array<Point> {
        val indices = MatOfInt()
        try {
            Imgproc.convexHull(contour, indices)
            val points = contour.toArray()
            return indices.toArray().map { points[it] }.toTypedArray()
        } finally {
            indices.release()
        }
    }

    private fun normalize(points: List<Point>, image: Mat): Quad =
        Quad.ordered(points.map {
            Corner(
                (it.x / image.cols()).toFloat().coerceIn(0f, 1f),
                (it.y / image.rows()).toFloat().coerceIn(0f, 1f),
            )
        })
}
