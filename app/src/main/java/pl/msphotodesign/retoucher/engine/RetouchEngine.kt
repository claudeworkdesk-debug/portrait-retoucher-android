package pl.msphotodesign.retoucher.engine

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Silnik retuszu portretowego w stylu Retouch4me.
 *
 * Architektura (ta sama dla podglądu i eksportu, więc wynik jest identyczny):
 *  1. [analyze]   – jednorazowo na twarz: wycinek zdjęcia → płaszczyzny o obniżonej rozdzielczości
 *                   (max 900 px), maski z siatki twarzy, wieloskalowy Guided Filter, detekcja
 *                   połysku i pieprzyków. Wynik się cache'uje – ruch suwaka go nie unieważnia.
 *  2. [applyFace] – tanie składanie parametrów w płaszczyzny korekt + jeden przebieg po pikselach
 *                   wycinka w pełnej rozdzielczości (interpolacja dwuliniowa korekt).
 *     Wysokie częstotliwości (pory) pochodzą zawsze z oryginału, dlatego tekstura zostaje naturalna.
 *  3. [applyGlobal] – ekspozycja / kontrast / ciepło / nasycenie (LUT) na całym obrazie.
 */
object RetouchEngine {

    private const val K = 9 // liczba interleaved płaszczyzn korekt
    private const val LOW_MAX = 900f
    private const val INV255 = 1f / 255f

    class FaceAnalysis internal constructor(
        val cropX: Int, val cropY: Int, val cw: Int, val ch: Int,
        val lw: Int, val lh: Int,
        internal val g1: FloatArray,     // gładka luminancja (drobna skala) – punkt odniesienia tekstury
        internal val g3: FloatArray,     // luminancja wygładzona w dużej skali
        internal val gm: FloatArray,     // cel wieloskalowego wygładzania
        internal val lowT: FloatArray,   // regionalny, wyrównany ton skóry
        internal val cbd: FloatArray, internal val crd: FloatArray,
        internal val cbSm: FloatArray, internal val crSm: FloatArray,
        internal val skin: FloatArray, internal val tzone: FloatArray,
        internal val eyes: FloatArray, internal val teeth: FloatArray, internal val lips: FloatArray,
        internal val protect: FloatArray, // pieprzyki / piegi
        internal val shineW: FloatArray
    )

    // ------------------------------------------------------------------------------------------
    // ANALIZA
    // ------------------------------------------------------------------------------------------

    fun analyze(bmp: Bitmap, geo: FaceGeometry, check: () -> Unit): FaceAnalysis? {
        val iw = bmp.width
        val ih = bmp.height
        val ovalW = (geo.maxX - geo.minX) * iw
        val ovalH = (geo.maxY - geo.minY) * ih
        if (ovalW < 24f || ovalH < 24f) return null

        val x0 = floor(geo.minX * iw - ovalW * 0.12f).toInt().coerceAtLeast(0)
        val y0 = floor(geo.minY * ih - ovalH * 0.12f).toInt().coerceAtLeast(0)
        val x1 = ceil(geo.maxX * iw + ovalW * 0.12f).toInt().coerceAtMost(iw)
        val y1 = ceil(geo.maxY * ih + ovalH * 0.12f).toInt().coerceAtMost(ih)
        val cw = x1 - x0
        val ch = y1 - y0
        if (cw < 16 || ch < 16) return null

        val s = min(1f, LOW_MAX / max(cw, ch))
        val lw = max(16, (cw * s).roundToInt())
        val lh = max(16, (ch * s).roundToInt())
        val sx = lw / cw.toFloat()
        val sy = lh / ch.toFloat()
        val n = lw * lh

        // --- odczyt wycinka i zmniejszenie (uśrednianie bloków) do płaszczyzn L, Cb, Cr
        val ld = FloatArray(n)
        val cbd = FloatArray(n)
        val crd = FloatArray(n)
        run {
            val px = IntArray(cw * ch)
            bmp.getPixels(px, 0, cw, x0, y0, cw, ch)
            for (ly in 0 until lh) {
                if ((ly and 15) == 0) check()
                val ys0 = ly * ch / lh
                val ys1 = max(ys0 + 1, (ly + 1) * ch / lh)
                for (lx in 0 until lw) {
                    val xs0 = lx * cw / lw
                    val xs1 = max(xs0 + 1, (lx + 1) * cw / lw)
                    var sr = 0f
                    var sg = 0f
                    var sb = 0f
                    for (yy in ys0 until ys1) {
                        var idx = yy * cw + xs0
                        for (xx in xs0 until xs1) {
                            val c = px[idx++]
                            sr += (c shr 16) and 0xFF
                            sg += (c shr 8) and 0xFF
                            sb += c and 0xFF
                        }
                    }
                    val cnt = (ys1 - ys0) * (xs1 - xs0) * 255f
                    val r = sr / cnt
                    val g = sg / cnt
                    val b = sb / cnt
                    val i = ly * lw + lx
                    ld[i] = 0.299f * r + 0.587f * g + 0.114f * b
                    cbd[i] = -0.168736f * r - 0.331264f * g + 0.5f * b
                    crd[i] = 0.5f * r - 0.418688f * g - 0.081312f * b
                }
            }
        }
        check()

        val fwd = ovalW * sx // szerokość twarzy w pikselach płaszczyzn

        fun mapX(nx: Float) = (nx * iw - x0) * sx
        fun mapY(ny: Float) = (ny * ih - y0) * sy
        fun closed(p: FloatArray): Path {
            val path = Path()
            for (i in 0 until p.size / 2) {
                val x = mapX(p[2 * i])
                val y = mapY(p[2 * i + 1])
                if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            path.close()
            return path
        }
        fun open(p: FloatArray): Path {
            val path = Path()
            for (i in 0 until p.size / 2) {
                val x = mapX(p[2 * i])
                val y = mapY(p[2 * i + 1])
                if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            return path
        }
        fun fill(col: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = col
        }
        fun stroke(col: Int, width: Float) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            color = col
            strokeWidth = width
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }

        // --- maski anatomiczne
        val white = fill(Color.WHITE)
        val black = fill(Color.BLACK)
        val ovalPath = closed(geo.oval)
        val eyePaths = listOf(closed(geo.leftEye), closed(geo.rightEye))
        val browPaths = listOf(closed(geo.leftBrow), closed(geo.rightBrow))
        val outerLipPath = closed(geo.outerLip)
        val innerLipPath = closed(geo.innerLip)

        val skinRaw = renderMask(lw, lh) { c ->
            c.drawPath(ovalPath, white)
            c.drawPath(ovalPath, stroke(Color.BLACK, fwd * 0.03f)) // lekko zwężony obrys – bez włosów i krawędzi
            val eyeStroke = stroke(Color.BLACK, fwd * 0.02f)
            for (p in eyePaths) {
                c.drawPath(p, black)
                c.drawPath(p, eyeStroke)
            }
            val browStroke = stroke(Color.BLACK, fwd * 0.014f)
            for (p in browPaths) {
                c.drawPath(p, black)
                c.drawPath(p, browStroke)
            }
            c.drawPath(outerLipPath, black)
            c.drawPath(outerLipPath, stroke(Color.BLACK, fwd * 0.016f))
        }
        val skin = Filters.gauss(skinRaw, lw, lh, Filters.radius(fwd * 0.012f))

        val tzoneRaw = renderMask(lw, lh) { c ->
            c.drawPath(open(geo.foreheadLine), stroke(Color.WHITE, fwd * 0.38f))
            c.drawPath(open(geo.noseLine), stroke(Color.WHITE, fwd * 0.18f))
        }
        val tzone = Filters.gauss(tzoneRaw, lw, lh, Filters.radius(fwd * 0.03f))

        val small = Filters.radius(fwd * 0.004f)
        val eyes = Filters.gauss(renderMask(lw, lh) { c ->
            for (p in eyePaths) c.drawPath(p, white)
        }, lw, lh, small)
        val teeth = Filters.gauss(renderMask(lw, lh) { c ->
            c.drawPath(innerLipPath, white)
            c.drawPath(innerLipPath, stroke(Color.BLACK, fwd * 0.008f))
        }, lw, lh, small)
        val lips = Filters.gauss(renderMask(lw, lh) { c ->
            c.drawPath(outerLipPath, white)
            c.drawPath(innerLipPath, black)
        }, lw, lh, small)
        check()

        // --- wieloskalowy Guided Filter na luminancji
        val g1 = Filters.guidedSelf(ld, lw, lh, Filters.radius(fwd * 0.004f), 0.0004f)
        check()
        val g2 = Filters.guidedSelf(ld, lw, lh, max(2, (fwd * 0.012f).roundToInt()), 0.0025f)
        check()
        val g3 = Filters.guidedSelf(g2, lw, lh, max(4, (fwd * 0.04f).roundToInt()), 0.006f)
        check()
        val gm = FloatArray(n) { 0.4f * g2[it] + 0.6f * g3[it] }

        // --- regionalny ton skóry (cel Dodge & Burn i gaszenia połysku)
        val lowT = Filters.maskedGauss(g3, skin, lw, lh, Filters.radius(fwd * 0.10f))
        val crSm = Filters.maskedGauss(crd, skin, lw, lh, Filters.radius(fwd * 0.05f))
        val cbSm = Filters.maskedGauss(cbd, skin, lw, lh, Filters.radius(fwd * 0.05f))
        val lloc = Filters.maskedGauss(ld, skin, lw, lh, Filters.radius(fwd * 0.04f))
        check()

        // --- pieprzyki i piegi: małe, ciemne, brązowe (nie czerwone) plamki
        val protectRaw = FloatArray(n)
        for (i in 0 until n) {
            val dark = ((lloc[i] - ld[i] - 0.035f) / 0.07f).coerceIn(0f, 1f)
            val red = ((crd[i] - crSm[i] - 0.012f) / 0.02f).coerceIn(0f, 1f)
            protectRaw[i] = dark * (1f - 0.85f * red) * skin[i]
        }
        val protectBlur = Filters.box(protectRaw, lw, lh, Filters.radius(fwd * 0.006f))
        val protect = FloatArray(n) { min(1f, protectBlur[it] * 1.6f) }

        // --- połysk (nadmiar jasności względem otoczenia)
        val shineW = FloatArray(n) { ((g1[it] - lowT[it] - 0.02f) / 0.08f).coerceIn(0f, 1f) }

        return FaceAnalysis(
            x0, y0, cw, ch, lw, lh,
            g1, g3, gm, lowT, cbd, crd, cbSm, crSm,
            skin, tzone, eyes, teeth, lips, protect, shineW
        )
    }

    private fun renderMask(w: Int, h: Int, draw: (Canvas) -> Unit): FloatArray {
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        bmp.eraseColor(Color.BLACK)
        draw(Canvas(bmp))
        val px = IntArray(w * h)
        bmp.getPixels(px, 0, w, 0, 0, w, h)
        bmp.recycle()
        return FloatArray(w * h) { ((px[it] shr 16) and 0xFF) * INV255 }
    }

    // ------------------------------------------------------------------------------------------
    // ZASTOSOWANIE RETUSZU TWARZY
    // ------------------------------------------------------------------------------------------

    fun applyFace(bmp: Bitmap, a: FaceAnalysis, p: PersonParams, check: () -> Unit) {
        if (!p.isActive) return
        val lw = a.lw
        val lh = a.lh
        val n = lw * lh

        val gen = p.general / 100f
        val shine = p.shine / 100f
        val tone = p.tone / 100f
        val texAmt = p.texture / 50f * 0.9f
        val eyeAmt = p.eyes / 100f
        val teethAmt = p.teeth / 100f
        val lipAmt = p.lips / 100f

        // --- płaszczyzny korekt (niska rozdzielczość)
        val planes = FloatArray(n * K)
        for (i in 0 until n) {
            val sk = a.skin[i]
            val keep = if (p.preserveMoles) 1f - a.protect[i] else 1f
            val o = i * K

            // luminancja: wieloskalowe wygładzenie + gaszenie połysku
            val dMid = (a.gm[i] - a.g1[i]).coerceIn(-0.15f, 0.15f) * gen * sk * keep
            val zone = (0.4f + 0.6f * a.tzone[i]) * sk
            val dShine = -shine * zone * max(0f, a.g1[i] - a.lowT[i] - 0.02f)
            planes[o] = a.g1[i]
            planes[o + 1] = dMid + dShine
            planes[o + 2] = sk

            // chrominancja: wyrównanie zaczerwienień + przywrócenie koloru skóry w miejscu połysku
            val toneW = tone * sk * keep
            val sw = shine * zone * a.shineW[i] * 0.6f
            val dCr = (a.crSm[i] - a.crd[i]).coerceIn(-0.05f, 0.05f) * min(1f, toneW + sw)
            val dCb = (a.cbSm[i] - a.cbd[i]).coerceIn(-0.05f, 0.05f) * min(1f, toneW * 0.6f + sw)
            planes[o + 3] = dCb
            planes[o + 4] = dCr

            // automatyczny Dodge & Burn (warstwa szarości 0.5 = neutralna, używana w Soft Light)
            val dnb = ((a.lowT[i] - a.g3[i]) * 2.6f).coerceIn(-0.4f, 0.4f)
            planes[o + 5] = 0.5f + dnb * gen * sk * keep * 0.9f

            planes[o + 6] = eyeAmt * a.eyes[i]
            planes[o + 7] = teethAmt * a.teeth[i]
            planes[o + 8] = lipAmt * a.lips[i]
        }
        check()

        // --- przebieg w pełnej rozdzielczości
        val cw = a.cw
        val ch = a.ch
        val px = IntArray(cw * ch)
        bmp.getPixels(px, 0, cw, a.cropX, a.cropY, cw, ch)

        val xi0 = IntArray(cw)
        val xi1 = IntArray(cw)
        val xw = FloatArray(cw)
        for (x in 0 until cw) {
            val f = (x + 0.5f) * lw / cw - 0.5f
            val i0 = floor(f).toInt()
            xw[x] = f - i0
            xi0[x] = i0.coerceIn(0, lw - 1)
            xi1[x] = (i0 + 1).coerceIn(0, lw - 1)
        }

        val s = FloatArray(K)
        for (y in 0 until ch) {
            if ((y and 15) == 0) check()
            val fy = (y + 0.5f) * lh / ch - 0.5f
            val j0 = floor(fy).toInt()
            val wy = fy - j0
            val r0 = j0.coerceIn(0, lh - 1) * lw
            val r1 = (j0 + 1).coerceIn(0, lh - 1) * lw
            var idx = y * cw
            for (x in 0 until cw) {
                val wx = xw[x]
                val pa = (r0 + xi0[x]) * K
                val pb = (r0 + xi1[x]) * K
                val pc = (r1 + xi0[x]) * K
                val pd = (r1 + xi1[x]) * K
                for (k in 0 until K) {
                    val top = planes[pa + k] * (1f - wx) + planes[pb + k] * wx
                    val bot = planes[pc + k] * (1f - wx) + planes[pd + k] * wx
                    s[k] = top * (1f - wy) + bot * wy
                }

                val c = px[idx]
                var r = ((c shr 16) and 0xFF) * INV255
                var g = ((c shr 8) and 0xFF) * INV255
                var b = (c and 0xFF) * INV255

                // 1) luminancja: korekta nisko/średnioczęstotliwościowa + sterowana tekstura (pory z oryginału)
                val l0 = 0.299f * r + 0.587f * g + 0.114f * b
                val dl = s[1] + texAmt * s[2] * (l0 - s[0])
                r += dl; g += dl; b += dl

                // 2) chrominancja (Tone Balance / kolor skóry w miejscu połysku)
                val dcb = s[3]
                val dcr = s[4]
                r += 1.402f * dcr
                g -= 0.344136f * dcb + 0.714136f * dcr
                b += 1.772f * dcb

                r = clamp01(r); g = clamp01(g); b = clamp01(b)

                // 3) Dodge & Burn w trybie Soft Light
                val gd = s[5]
                if (gd > 0.502f || gd < 0.498f) {
                    r = softLight(r, gd); g = softLight(g, gd); b = softLight(b, gd)
                }

                // 4) detale: białka oczu
                val ew = s[6]
                if (ew > 0.003f) {
                    val lum = 0.299f * r + 0.587f * g + 0.114f * b
                    val sat = (max(r, max(g, b)) - min(r, min(g, b))) / (max(r, max(g, b)) + 0.001f)
                    val w = ew * smooth(0.28f, 0.5f, lum) * (1f - smooth(0.22f, 0.5f, sat))
                    if (w > 0f) {
                        r = lum + (r - lum) * (1f - 0.6f * w)
                        g = lum + (g - lum) * (1f - 0.6f * w)
                        b = lum + (b - lum) * (1f - 0.6f * w)
                        r += (1f - r) * 0.4f * w
                        g += (1f - g) * 0.4f * w
                        b += (1f - b) * 0.42f * w
                    }
                }
                // zęby
                val tw = s[7]
                if (tw > 0.003f) {
                    val lum = 0.299f * r + 0.587f * g + 0.114f * b
                    val sat = (max(r, max(g, b)) - min(r, min(g, b))) / (max(r, max(g, b)) + 0.001f)
                    val redness = (r - g) / (r + 0.001f)
                    val w = tw * smooth(0.35f, 0.55f, lum) * (1f - smooth(0.30f, 0.5f, sat)) *
                        (1f - smooth(0.18f, 0.32f, redness))
                    if (w > 0f) {
                        r = lum + (r - lum) * (1f - 0.75f * w)
                        g = lum + (g - lum) * (1f - 0.75f * w)
                        b = lum + (b - lum) * (1f - 0.75f * w)
                        r += (1f - r) * 0.25f * w
                        g += (1f - g) * 0.25f * w
                        b += (1f - b) * 0.30f * w
                    }
                }
                // usta
                val lwgt = s[8]
                if (lwgt > 0.003f) {
                    val lum = 0.299f * r + 0.587f * g + 0.114f * b
                    val boost = 1f + 0.7f * lwgt
                    r = lum + (r - lum) * boost + 0.03f * lwgt
                    g = lum + (g - lum) * boost
                    b = lum + (b - lum) * boost
                    val deepen = 1f - 0.08f * lwgt
                    r *= deepen; g *= deepen; b *= deepen
                }

                val ri = (clamp01(r) * 255f + 0.5f).toInt()
                val gi = (clamp01(g) * 255f + 0.5f).toInt()
                val bi = (clamp01(b) * 255f + 0.5f).toInt()
                px[idx] = (0xFF shl 24) or (ri shl 16) or (gi shl 8) or bi
                idx++
            }
        }
        bmp.setPixels(px, 0, cw, a.cropX, a.cropY, cw, ch)
    }

    private fun clamp01(v: Float): Float = if (v < 0f) 0f else if (v > 1f) 1f else v

    private fun smooth(e0: Float, e1: Float, x: Float): Float {
        val t = ((x - e0) / (e1 - e0)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    /** Soft Light (W3C): b – warstwa bazowa, g – warstwa D&B (0.5 = bez zmian). */
    private fun softLight(b: Float, g: Float): Float {
        return if (g <= 0.5f) {
            b - (1f - 2f * g) * b * (1f - b)
        } else {
            val d = if (b <= 0.25f) ((16f * b - 12f) * b + 4f) * b else sqrt(b)
            b + (2f * g - 1f) * (d - b)
        }
    }

    // ------------------------------------------------------------------------------------------
    // ŚWIATŁO I KOLOR (cały obraz)
    // ------------------------------------------------------------------------------------------

    fun applyGlobal(bmp: Bitmap, p: GlobalParams, check: () -> Unit) {
        if (p.isNeutral) return

        val ev = p.exposure / 50f            // ±1 EV
        val ct = (p.contrast / 50f).coerceIn(-1f, 1f)
        val wm = p.warmth / 50f
        val gainR = 2f.pow(ev) * (1f + 0.15f * wm)
        val gainG = 2f.pow(ev)
        val gainB = 2f.pow(ev) * (1f - 0.15f * wm)

        fun lut(gain: Float): IntArray = IntArray(256) { v ->
            var y = linearToSrgb(srgbToLinear(v / 255f) * gain).coerceIn(0f, 1f)
            val sCurve = y * y * (3f - 2f * y)
            y = (y + ct * (sCurve - y)).coerceIn(0f, 1f)
            (y * 255f + 0.5f).toInt()
        }

        val lr = lut(gainR)
        val lg = lut(gainG)
        val lb = lut(gainB)
        val satF = if (p.saturation >= 0f) 1f + p.saturation / 50f * 0.8f else 1f + p.saturation / 50f
        val satQ = (satF * 256f).roundToInt()
        val doSat = p.saturation != 0f

        val w = bmp.width
        val h = bmp.height
        val rowsPer = max(1, 1_000_000 / w)
        val buf = IntArray(w * rowsPer)
        var y0 = 0
        while (y0 < h) {
            check()
            val rows = min(rowsPer, h - y0)
            bmp.getPixels(buf, 0, w, 0, y0, w, rows)
            for (i in 0 until w * rows) {
                val c = buf[i]
                var r = lr[(c shr 16) and 0xFF]
                var g = lg[(c shr 8) and 0xFF]
                var b = lb[c and 0xFF]
                if (doSat) {
                    val gray = (77 * r + 150 * g + 29 * b) shr 8
                    r = (gray + (((r - gray) * satQ) shr 8)).coerceIn(0, 255)
                    g = (gray + (((g - gray) * satQ) shr 8)).coerceIn(0, 255)
                    b = (gray + (((b - gray) * satQ) shr 8)).coerceIn(0, 255)
                }
                buf[i] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
            }
            bmp.setPixels(buf, 0, w, 0, y0, w, rows)
            y0 += rows
        }
    }

    private fun srgbToLinear(x: Float): Float =
        if (x <= 0.04045f) x / 12.92f else ((x + 0.055f) / 1.055f).pow(2.4f)

    private fun linearToSrgb(x: Float): Float {
        val v = x.coerceIn(0f, 1f)
        return if (v <= 0.0031308f) v * 12.92f else 1.055f * v.pow(1f / 2.4f) - 0.055f
    }
}
