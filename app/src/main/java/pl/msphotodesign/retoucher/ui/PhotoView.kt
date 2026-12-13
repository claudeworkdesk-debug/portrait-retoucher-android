package pl.msphotodesign.retoucher.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Podgląd zdjęcia: pinch-to-zoom, przesuwanie, pionowy suwak Before | After
 * oraz przytrzymanie palcem = podgląd oryginału.
 */
@Composable
fun PhotoView(
    original: Bitmap?,
    preview: Bitmap?,
    compareMode: Boolean,
    modifier: Modifier = Modifier
) {
    Box(
        modifier
            .background(Color(0xFF0C0C0E))
            .clipToBounds()
    ) {
        if (original == null || preview == null) {
            Text(
                "Otwórz zdjęcie, aby rozpocząć retusz",
                color = Palette.TextDim,
                fontSize = 14.sp,
                modifier = Modifier.align(Alignment.Center)
            )
            return@Box
        }
        PhotoCanvas(original, preview, compareMode)
    }
}

@Composable
private fun PhotoCanvas(original: Bitmap, preview: Bitmap, compareMode: Boolean) {
    val origImg: ImageBitmap = remember(original) { original.asImageBitmap() }
    val prevImg: ImageBitmap = remember(preview) { preview.asImageBitmap() }

    var zoom by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    var split by remember { mutableFloatStateOf(0.5f) }
    var holdOriginal by remember { mutableStateOf(false) }
    var boxSize by remember { mutableStateOf(IntSize.Zero) }

    LaunchedEffect(original) {
        zoom = 1f
        offset = Offset.Zero
    }

    val iw = original.width
    val ih = original.height
    val density = LocalDensity.current
    val hitHalfPx = with(density) { 24.dp.toPx() }

    fun fitScale(): Float =
        if (boxSize.width == 0 || boxSize.height == 0) 1f else min(boxSize.width / iw.toFloat(), boxSize.height / ih.toFloat())

    fun clampOffset(o: Offset, z: Float): Offset {
        val f = fitScale()
        val maxX = max(0f, (iw * f * z - boxSize.width) / 2f)
        val maxY = max(0f, (ih * f * z - boxSize.height) / 2f)
        return Offset(o.x.coerceIn(-maxX, maxX), o.y.coerceIn(-maxY, maxY))
    }

    Box(Modifier.fillMaxSize().onSizeChanged { boxSize = it }) {
        Canvas(
            Modifier
                .fillMaxSize()
                .pointerInput(original) {
                    detectTransformGestures { centroid, pan, gestureZoom, _ ->
                        val oldZ = zoom
                        val newZ = (oldZ * gestureZoom).coerceIn(1f, 12f)
                        val c = centroid - Offset(boxSize.width / 2f, boxSize.height / 2f)
                        val moved = (offset - c) * (newZ / oldZ) + c + pan
                        zoom = newZ
                        offset = clampOffset(moved, newZ)
                    }
                }
                .pointerInput(original) {
                    detectTapGestures(
                        onDoubleTap = { tap ->
                            if (zoom > 1.05f) {
                                zoom = 1f
                                offset = Offset.Zero
                            } else {
                                val newZ = 2.5f
                                val c = tap - Offset(boxSize.width / 2f, boxSize.height / 2f)
                                zoom = newZ
                                offset = clampOffset(c * (1f - newZ) , newZ)
                            }
                        },
                        onPress = {
                            // krótki dotyk nic nie robi; przytrzymanie > 250 ms pokazuje oryginał
                            val released = withTimeoutOrNull(250L) { tryAwaitRelease() }
                            if (released == null) {
                                holdOriginal = true
                                tryAwaitRelease()
                                holdOriginal = false
                            }
                        }
                    )
                }
        ) {
            val f = fitScale()
            val dw = iw * f * zoom
            val dh = ih * f * zoom
            val left = boxSize.width / 2f + offset.x - dw / 2f
            val top = boxSize.height / 2f + offset.y - dh / 2f
            val dstOffset = IntOffset(left.roundToInt(), top.roundToInt())
            val dstSize = IntSize(max(1, dw.roundToInt()), max(1, dh.roundToInt()))
            val srcSize = IntSize(iw, ih)

            if (holdOriginal) {
                drawImage(origImg, IntOffset.Zero, srcSize, dstOffset, dstSize, filterQuality = FilterQuality.High)
            } else {
                drawImage(prevImg, IntOffset.Zero, srcSize, dstOffset, dstSize, filterQuality = FilterQuality.High)
                if (compareMode) {
                    val x = split * boxSize.width
                    clipRect(left = 0f, top = 0f, right = x, bottom = boxSize.height.toFloat()) {
                        drawImage(origImg, IntOffset.Zero, srcSize, dstOffset, dstSize, filterQuality = FilterQuality.High)
                    }
                    drawLine(
                        Palette.Gold,
                        Offset(x, 0f),
                        Offset(x, boxSize.height.toFloat()),
                        strokeWidth = 2.dp.toPx()
                    )
                    drawCircle(Palette.Gold, radius = 14.dp.toPx(), center = Offset(x, boxSize.height / 2f))
                    drawCircle(Palette.Obsidian, radius = 11.dp.toPx(), center = Offset(x, boxSize.height / 2f))
                    drawLine(
                        Palette.Gold,
                        Offset(x - 4.dp.toPx(), boxSize.height / 2f),
                        Offset(x + 4.dp.toPx(), boxSize.height / 2f),
                        strokeWidth = 2.dp.toPx()
                    )
                }
            }
        }

        if (compareMode && !holdOriginal) {
            // uchwyt suwaka Before | After
            Box(
                Modifier
                    .offset { IntOffset((split * boxSize.width - hitHalfPx).roundToInt(), 0) }
                    .width(48.dp)
                    .fillMaxHeight()
                    .pointerInput(Unit) {
                        detectHorizontalDragGestures { change, dragAmount ->
                            change.consume()
                            if (boxSize.width > 0) {
                                split = (split + dragAmount / boxSize.width).coerceIn(0.02f, 0.98f)
                            }
                        }
                    }
            )
            Tag("Before", Modifier.align(Alignment.TopStart))
            Tag("After", Modifier.align(Alignment.TopEnd))
        }
        if (holdOriginal) {
            Tag("Oryginał", Modifier.align(Alignment.TopCenter))
        }
    }
}

@Composable
private fun Tag(text: String, modifier: Modifier) {
    Text(
        text,
        color = Palette.Text,
        fontSize = 11.sp,
        fontWeight = FontWeight.SemiBold,
        modifier = modifier
            .padding(8.dp)
            .background(Color(0xCC121214), RoundedCornerShape(6.dp))
            .padding(horizontal = 8.dp, vertical = 3.dp)
    )
}
