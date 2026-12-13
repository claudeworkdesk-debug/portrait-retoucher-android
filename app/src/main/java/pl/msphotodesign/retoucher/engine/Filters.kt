package pl.msphotodesign.retoucher.engine

import kotlin.math.max
import kotlin.math.roundToInt

/** Filtry na płaszczyznach float (jedna wartość na piksel). Wszystkie działają w czasie O(n) niezależnie od promienia. */
internal object Filters {

    /** Rozmycie pudełkowe o promieniu r z poprawną obsługą krawędzi (średnia z faktycznie istniejących pikseli). */
    fun box(src: FloatArray, w: Int, h: Int, r: Int): FloatArray {
        if (r <= 0) return src.copyOf()
        val tmp = FloatArray(w * h)
        val out = FloatArray(w * h)
        // poziomo
        for (y in 0 until h) {
            val o = y * w
            var sum = 0.0
            var cnt = 0
            for (x in 0..minOf(r, w - 1)) {
                sum += src[o + x]
                cnt++
            }
            for (x in 0 until w) {
                tmp[o + x] = (sum / cnt).toFloat()
                val add = x + r + 1
                if (add < w) {
                    sum += src[o + add]
                    cnt++
                }
                val rem = x - r
                if (rem >= 0) {
                    sum -= src[o + rem]
                    cnt--
                }
            }
        }
        // pionowo
        for (x in 0 until w) {
            var sum = 0.0
            var cnt = 0
            for (y in 0..minOf(r, h - 1)) {
                sum += tmp[y * w + x]
                cnt++
            }
            for (y in 0 until h) {
                out[y * w + x] = (sum / cnt).toFloat()
                val add = y + r + 1
                if (add < h) {
                    sum += tmp[add * w + x]
                    cnt++
                }
                val rem = y - r
                if (rem >= 0) {
                    sum -= tmp[rem * w + x]
                    cnt--
                }
            }
        }
        return out
    }

    /** Trzy przebiegi pudełka ≈ Gauss o sigma ≈ r. */
    fun gauss(src: FloatArray, w: Int, h: Int, r: Int): FloatArray {
        if (r <= 0) return src.copyOf()
        return box(box(box(src, w, h, r), w, h, r), w, h, r)
    }

    fun radius(v: Float): Int = max(1, v.roundToInt())

    /** Gauss ważony maską – uśrednia tylko po pikselach skóry (bez „krwawienia” z oczu, ust, tła). */
    fun maskedGauss(src: FloatArray, mask: FloatArray, w: Int, h: Int, r: Int): FloatArray {
        val n = w * h
        val num = FloatArray(n)
        for (i in 0 until n) num[i] = src[i] * mask[i]
        val a = gauss(num, w, h, r)
        val b = gauss(mask, w, h, r)
        val out = FloatArray(n)
        for (i in 0 until n) out[i] = if (b[i] > 1e-3f) a[i] / b[i] else src[i]
        return out
    }

    /** Guided Filter z obrazem prowadzącym = obraz wejściowy (edge-preserving smoothing). */
    fun guidedSelf(i: FloatArray, w: Int, h: Int, r: Int, eps: Float): FloatArray {
        val n = w * h
        val mean = box(i, w, h, r)
        val sq = FloatArray(n)
        for (k in 0 until n) sq[k] = i[k] * i[k]
        val meanSq = box(sq, w, h, r)
        val a = FloatArray(n)
        val b = FloatArray(n)
        for (k in 0 until n) {
            val v = max(0f, meanSq[k] - mean[k] * mean[k])
            val ak = v / (v + eps)
            a[k] = ak
            b[k] = mean[k] * (1f - ak)
        }
        val ma = box(a, w, h, r)
        val mb = box(b, w, h, r)
        val out = FloatArray(n)
        for (k in 0 until n) out[k] = ma[k] * i[k] + mb[k]
        return out
    }
}
