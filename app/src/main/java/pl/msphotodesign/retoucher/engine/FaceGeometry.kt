package pl.msphotodesign.retoucher.engine

/**
 * Kontury twarzy w współrzędnych znormalizowanych (0..1) względem szerokości/wysokości obrazu,
 * dzięki czemu te same dane działają na podglądzie (proxy) i na oryginale w pełnej rozdzielczości.
 * Każda tablica to [x0, y0, x1, y1, ...].
 */
class FaceGeometry(
    val oval: FloatArray,
    val leftEye: FloatArray,
    val rightEye: FloatArray,
    val leftBrow: FloatArray,
    val rightBrow: FloatArray,
    val outerLip: FloatArray,
    val innerLip: FloatArray,
    val foreheadLine: FloatArray,
    val noseLine: FloatArray
) {
    val minX: Float
    val maxX: Float
    val minY: Float
    val maxY: Float

    init {
        var x0 = Float.MAX_VALUE
        var x1 = -Float.MAX_VALUE
        var y0 = Float.MAX_VALUE
        var y1 = -Float.MAX_VALUE
        var i = 0
        while (i < oval.size) {
            val x = oval[i]
            val y = oval[i + 1]
            if (x < x0) x0 = x
            if (x > x1) x1 = x
            if (y < y0) y0 = y
            if (y > y1) y1 = y
            i += 2
        }
        minX = x0
        maxX = x1
        minY = y0
        maxY = y1
    }

    val centerX: Float get() = (minX + maxX) / 2f
}
