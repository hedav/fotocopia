package inc.yo.fotocopia.processing

/** Un punto en coordenadas normalizadas (0..1) relativas a la imagen original. */
data class Corner(val x: Float, val y: Float)

/** Las 4 esquinas del documento, en orden: superior-izq, superior-der, inferior-der, inferior-izq. */
data class Quad(val tl: Corner, val tr: Corner, val br: Corner, val bl: Corner) {

    val corners: List<Corner> get() = listOf(tl, tr, br, bl)

    fun with(index: Int, corner: Corner): Quad = when (index) {
        0 -> copy(tl = corner)
        1 -> copy(tr = corner)
        2 -> copy(br = corner)
        else -> copy(bl = corner)
    }

    /** true si el cuadrilátero, medido en una imagen de [width]×[height], es más alto que ancho. */
    fun isPortrait(width: Int, height: Int): Boolean {
        fun d(a: Corner, b: Corner) = kotlin.math.hypot(((a.x - b.x) * width).toDouble(), ((a.y - b.y) * height).toDouble())
        val w = maxOf(d(tl, tr), d(bl, br))
        val h = maxOf(d(tl, bl), d(tr, br))
        return h > w * 1.1
    }

    /** Mezcla con [other]: t = 0 queda igual, t = 1 pasa a [other]. Suaviza el marco en vivo. */
    fun lerp(other: Quad, t: Float): Quad {
        fun mix(a: Corner, b: Corner) = Corner(a.x + (b.x - a.x) * t, a.y + (b.y - a.y) * t)
        return Quad(mix(tl, other.tl), mix(tr, other.tr), mix(br, other.br), mix(bl, other.bl))
    }

    /** Mayor desplazamiento entre esquinas correspondientes (coordenadas normalizadas). */
    fun distanceTo(other: Quad): Float =
        corners.zip(other.corners).maxOf { (a, b) -> kotlin.math.hypot(a.x - b.x, a.y - b.y) }

    fun serialize(): String = corners.joinToString(";") { "${it.x},${it.y}" }

    companion object {
        val FULL = Quad(Corner(0f, 0f), Corner(1f, 0f), Corner(1f, 1f), Corner(0f, 1f))

        fun parse(value: String?): Quad {
            val points = value?.split(";")?.mapNotNull { pair ->
                val parts = pair.split(",")
                if (parts.size != 2) return@mapNotNull null
                val x = parts[0].toFloatOrNull() ?: return@mapNotNull null
                val y = parts[1].toFloatOrNull() ?: return@mapNotNull null
                Corner(x, y)
            }
            if (points == null || points.size != 4) return FULL
            return Quad(points[0], points[1], points[2], points[3])
        }

        /** Ordena 4 puntos arbitrarios en sentido horario empezando por el superior-izquierdo. */
        fun ordered(points: List<Corner>): Quad {
            require(points.size == 4)
            val tl = points.minBy { it.x + it.y }
            val br = points.maxBy { it.x + it.y }
            val tr = points.minBy { it.y - it.x }
            val bl = points.maxBy { it.y - it.x }
            return Quad(tl, tr, br, bl)
        }
    }
}
