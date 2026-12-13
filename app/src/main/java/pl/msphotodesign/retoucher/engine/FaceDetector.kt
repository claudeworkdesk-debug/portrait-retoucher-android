package pl.msphotodesign.retoucher.engine

import android.graphics.Bitmap
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.facemesh.FaceMesh
import com.google.mlkit.vision.facemesh.FaceMeshDetection
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.atan2

/** Wykrywanie twarzy w pełni offline (ML Kit Face Mesh, 468 punktów). */
object FaceDetector {

    private val detector by lazy { FaceMeshDetection.getClient() }

    // Indeksy siatki 468 punktów (topologia MediaPipe/ML Kit).
    private val OVAL = intArrayOf(
        10, 338, 297, 332, 284, 251, 389, 356, 454, 323, 361, 288, 397, 365, 379, 378,
        400, 377, 152, 148, 176, 149, 150, 136, 172, 58, 132, 93, 234, 127, 162, 21, 54, 103, 67, 109
    )
    private val LEFT_EYE = intArrayOf(263, 249, 390, 373, 374, 380, 381, 382, 362, 466, 388, 387, 386, 385, 384, 398)
    private val RIGHT_EYE = intArrayOf(33, 7, 163, 144, 145, 153, 154, 155, 133, 246, 161, 160, 159, 158, 157, 173)
    private val LEFT_BROW = intArrayOf(276, 283, 282, 295, 285, 300, 293, 334, 296, 336)
    private val RIGHT_BROW = intArrayOf(46, 53, 52, 65, 55, 70, 63, 105, 66, 107)
    private val LIP_OUTER = intArrayOf(61, 146, 91, 181, 84, 17, 314, 405, 321, 375, 291, 409, 270, 269, 267, 0, 37, 39, 40, 185)
    private val LIP_INNER = intArrayOf(78, 95, 88, 178, 87, 14, 317, 402, 318, 324, 308, 415, 310, 311, 312, 13, 82, 81, 80, 191)
    private val FOREHEAD = intArrayOf(10, 151, 9, 8)
    private val NOSE = intArrayOf(168, 6, 197, 195, 5, 4, 1)

    suspend fun detect(bitmap: Bitmap): List<FaceGeometry> {
        val meshes: List<FaceMesh> = suspendCancellableCoroutine { cont ->
            detector.process(InputImage.fromBitmap(bitmap, 0))
                .addOnSuccessListener { result -> cont.resume(result) }
                .addOnFailureListener { e -> cont.resumeWithException(e) }
        }
        return meshes
            .mapNotNull { toGeometry(it, bitmap.width, bitmap.height) }
            .sortedBy { it.centerX }
    }

    private fun toGeometry(mesh: FaceMesh, w: Int, h: Int): FaceGeometry? {
        val points = mesh.allPoints
        if (points.size < 468) return null
        val xs = FloatArray(468)
        val ys = FloatArray(468)
        for (p in points) {
            val i = p.index
            if (i in 0 until 468) {
                xs[i] = p.position.x / w
                ys[i] = p.position.y / h
            }
        }
        return FaceGeometry(
            oval = ring(xs, ys, OVAL),
            leftEye = ring(xs, ys, LEFT_EYE),
            rightEye = ring(xs, ys, RIGHT_EYE),
            leftBrow = ring(xs, ys, LEFT_BROW),
            rightBrow = ring(xs, ys, RIGHT_BROW),
            outerLip = ring(xs, ys, LIP_OUTER),
            innerLip = ring(xs, ys, LIP_INNER),
            foreheadLine = line(xs, ys, FOREHEAD),
            noseLine = line(xs, ys, NOSE)
        )
    }

    private fun line(xs: FloatArray, ys: FloatArray, ids: IntArray): FloatArray {
        val out = FloatArray(ids.size * 2)
        for (k in ids.indices) {
            out[2 * k] = xs[ids[k]]
            out[2 * k + 1] = ys[ids[k]]
        }
        return out
    }

    /** Porządkuje punkty konturu kątowo wokół środka ciężkości – daje zawsze poprawny, zamknięty wielokąt. */
    private fun ring(xs: FloatArray, ys: FloatArray, ids: IntArray): FloatArray {
        var cx = 0f
        var cy = 0f
        for (id in ids) {
            cx += xs[id]
            cy += ys[id]
        }
        cx /= ids.size
        cy /= ids.size
        val sorted = ids.sortedBy { atan2((ys[it] - cy).toDouble(), (xs[it] - cx).toDouble()) }
        val out = FloatArray(sorted.size * 2)
        for (k in sorted.indices) {
            out[2 * k] = xs[sorted[k]]
            out[2 * k + 1] = ys[sorted[k]]
        }
        return out
    }
}
