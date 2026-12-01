package com.compileerezacheng.trainus.ui.workout

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val artWorker = Dispatchers.Default.limitedParallelism(2)
private val transparentArt = object : LruCache<Int, ImageBitmap>(24 * 1024 * 1024) {
    override fun sizeOf(key: Int, value: ImageBitmap): Int = value.width * value.height * 4
}

@Composable
internal fun TransparentExerciseArt(resource: Int, modifier: Modifier) {
    val resources = LocalContext.current.resources
    val art by key(resource) {
        produceState(transparentArt.get(resource), resource) {
            value = withContext(artWorker) {
                transparentArt.get(resource) ?: BitmapFactory.decodeResource(
                    resources, resource, BitmapFactory.Options().apply { inScaled = false },
                )?.let { original ->
                    val image = original.withTransparentMatte().asImageBitmap()
                    transparentArt.put(resource, image)
                    image
                }
            }
        }
    }
    val image = art
    if (image == null) Box(modifier)
    else Image(image, contentDescription = null, modifier = modifier, contentScale = ContentScale.Fit)
}

private fun Bitmap.withTransparentMatte(): Bitmap {
    val pixels = IntArray(width * height)
    getPixels(pixels, 0, width, 0, 0, width, height)
    val sample = 8
    if (width < sample * 2 || height < sample * 2) return this

    // The catalog uses pale matte artwork. Interpolate the original background from its corners.
    val topLeft = sampleCorner(pixels, width, 0, 0, sample)
    val topRight = sampleCorner(pixels, width, width - sample, 0, sample)
    val bottomLeft = sampleCorner(pixels, width, 0, height - sample, sample)
    val bottomRight = sampleCorner(pixels, width, width - sample, height - sample, sample)
    val left = FloatArray(3)
    val right = FloatArray(3)
    for (y in 0 until height) {
        val vertical = y.toFloat() / (height - 1)
        for (channel in 0..2) {
            left[channel] = topLeft[channel] + (bottomLeft[channel] - topLeft[channel]) * vertical
            right[channel] = topRight[channel] + (bottomRight[channel] - topRight[channel]) * vertical
        }
        val floorShadow = (1f - abs(vertical - .935f) * 15f).coerceAtLeast(0f)
        val clear = 13f + floorShadow * 15f
        for (x in 0 until width) {
            val horizontal = x.toFloat() / (width - 1)
            val i = y * width + x
            var difference = 0f
            for (channel in 0..2) {
                val expected = left[channel] + (right[channel] - left[channel]) * horizontal
                val actual = (pixels[i] shr (16 - 8 * channel)) and 255
                difference = maxOf(difference, abs(actual - expected))
            }
            val alpha = ((difference - clear) / (17f + floorShadow * 4f)).coerceIn(0f, 1f)
            pixels[i] = (pixels[i] and 0x00FFFFFF) or ((alpha * 255).roundToInt() shl 24)
        }
    }
    restoreForegroundHighlights(pixels, width, height)
    return Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)
}

private fun sampleCorner(pixels: IntArray, width: Int, left: Int, top: Int, sample: Int): FloatArray {
    val sums = FloatArray(3)
    for (y in top until top + sample) {
        for (x in left until left + sample) {
            val pixel = pixels[y * width + x]
            for (channel in 0..2) sums[channel] += (pixel shr (16 - 8 * channel)) and 255
        }
    }
    return FloatArray(3) { sums[it] / (sample * sample) }
}

private fun restoreForegroundHighlights(pixels: IntArray, width: Int, height: Int) {
    val queued = BooleanArray(pixels.size)
    val region = IntArray(pixels.size)
    for (seed in pixels.indices) {
        if (queued[seed] || pixels[seed].ushr(24) > 242) continue
        var head = 0
        var tail = 0
        var clearPixels = 0
        var touchesBorder = false
        fun enqueue(index: Int) {
            if (!queued[index] && pixels[index].ushr(24) <= 242) {
                region[tail++] = index
                queued[index] = true
            }
        }
        enqueue(seed)
        while (head < tail) {
            val index = region[head++]
            val x = index % width
            val y = index / width
            if (pixels[index].ushr(24) == 0) clearPixels++
            if (x == 0 || x == width - 1 || y == 0 || y == height - 1) touchesBorder = true
            if (x > 0) enqueue(index - 1)
            if (x < width - 1) enqueue(index + 1)
            if (y > 0) enqueue(index - width)
            if (y < height - 1) enqueue(index + width)
        }
        // Steel and skin highlights can be as pale as the backdrop. Keep those enclosed details.
        if (!touchesBorder && (tail < 600 || clearPixels < tail * .82f)) {
            for (i in 0 until tail) {
                val index = region[i]
                pixels[index] = pixels[index] or (255 shl 24)
            }
        }
    }
}
