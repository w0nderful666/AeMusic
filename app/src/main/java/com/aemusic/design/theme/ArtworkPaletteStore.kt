package com.aemusic.design.theme

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.core.graphics.scale
import androidx.core.net.toUri
import androidx.palette.graphics.Palette
import com.aemusic.core.model.ArtworkRef
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import kotlin.math.abs
import coil3.BitmapImage
import coil3.imageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware

class ArtworkPaletteStore(private val context: Context) {
    private val cache = LruCache<String, ArtworkSwatches>(64)

    fun cached(artwork: ArtworkRef?): ArtworkSwatches? = (artwork as? ArtworkRef.Reference)?.key?.let(cache::get)

    suspend fun swatches(artwork: ArtworkRef): ArtworkSwatches? {
        val reference = (artwork as? ArtworkRef.Reference)?.key ?: return null
        cache.get(reference)?.let { return it }
        return withContext(Dispatchers.IO) {
            try {
                loadBitmap(reference)?.let(::extractArtworkSwatches)?.also { cache.put(reference, it) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            } catch (_: OutOfMemoryError) {
                null
            }
        }
    }
    private suspend fun loadBitmap(reference: String): Bitmap? = if (reference.startsWith("http://") || reference.startsWith("https://")) {
        try {
            val request = ImageRequest.Builder(context)
                .data(reference)
                .size(160)
                .allowHardware(false)
                .build()
            ((context.imageLoader.execute(request) as? SuccessResult)?.image as? BitmapImage)?.bitmap
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }
    } else try {
        val uri = reference.toUri()
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        val options = BitmapFactory.Options().apply { inSampleSize = artworkSampleSize(bounds.outWidth, bounds.outHeight, 320) }
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
    } catch (_: SecurityException) { null } catch (_: IOException) { null } catch (_: IllegalArgumentException) { null } catch (_: OutOfMemoryError) { null }
}

enum class ArtworkColorStrategy { BALANCED, DOMINANT, VIBRANT, MUTED }

data class ArtworkSwatches(
    val dominant: Color,
    val chromaticColors: List<Color>,
    val vibrant: Color? = null,
    val muted: Color? = null,
    val edgeColors: List<Color?> = emptyList(),
) {
    fun colors(strategy: ArtworkColorStrategy): List<Color> {
        val lead = chromaticColors.firstOrNull() ?: dominant
        return when (strategy) {
            ArtworkColorStrategy.BALANCED -> {
                val hue = lead.toHsl()[0]
                val companion = chromaticColors.firstOrNull { hueDistance(hue, it.toHsl()[0]) >= 38f } ?: lead
                listOf(lead, companion, lead, dominant)
            }
            ArtworkColorStrategy.DOMINANT -> listOf(dominant)
            ArtworkColorStrategy.VIBRANT -> {
                val highlight = vibrant ?: chromaticColors.maxByOrNull { it.toHsl()[1] } ?: dominant
                val hue = highlight.toHsl()[0]
                val companion = chromaticColors.firstOrNull { hueDistance(hue, it.toHsl()[0]) >= 38f } ?: highlight
                listOf(highlight, companion, highlight, lead)
            }
            ArtworkColorStrategy.MUTED -> {
                val shade = muted ?: lead
                listOf(lerp(shade, Color.Gray, 0.60f))
            }
        }
    }
}

private fun hueDistance(first: Float, second: Float): Float = abs(first - second).let { minOf(it, 360f - it) }

internal fun extractArtworkSwatches(bitmap: Bitmap): ArtworkSwatches? {
    if (bitmap.isRecycled || bitmap.width <= 0 || bitmap.height <= 0) return null
    val softwareBitmap = if (bitmap.config == Bitmap.Config.HARDWARE) {
        runCatching { bitmap.copy(Bitmap.Config.ARGB_8888, false) }.getOrNull() ?: return null
    } else {
        bitmap
    }
    return try {
        val sampled = softwareBitmap.scale(48, 48)
        val pixels = IntArray(sampled.width * sampled.height)
        sampled.getPixels(pixels, 0, sampled.width, 0, 0, sampled.width, sampled.height)
        if (sampled !== softwareBitmap) sampled.recycle()
        val edgeColors = artworkEdgeColors(pixels, 48)

        // Palette quantizes RGB, so compact the visible pixels before giving it the sample.
        var visible = 0
        for (pixel in pixels) {
            if (android.graphics.Color.alpha(pixel) >= 128) pixels[visible++] = pixel or 0xFF000000.toInt()
        }
        if (visible == 0) return null
        val sample = Bitmap.createBitmap(pixels, visible, 1, Bitmap.Config.ARGB_8888)
        val palette = try {
            Palette.from(sample).clearFilters().maximumColorCount(24).generate()
        } finally {
            sample.recycle()
        }
        val dominant = palette.dominantSwatch ?: return null
        val chromatic = palette.swatches.filter { swatch ->
            val hsl = swatch.hsl
            swatch.population >= visible * 0.025f && hsl[1] >= 0.18f && hsl[2] in 0.12f..0.91f
        }.sortedByDescending { it.population }
        val vibrant = listOfNotNull(palette.vibrantSwatch, palette.lightVibrantSwatch, palette.darkVibrantSwatch)
            .firstOrNull { selected -> chromatic.any { it.rgb == selected.rgb } }
        val muted = listOfNotNull(palette.mutedSwatch, palette.lightMutedSwatch, palette.darkMutedSwatch)
            .firstOrNull { it.population >= visible * 0.025f }
        ArtworkSwatches(
            Color(dominant.rgb), chromatic.map { Color(it.rgb) }, vibrant?.let { Color(it.rgb) }, muted?.let { Color(it.rgb) }, edgeColors,
        )
    } finally {
        if (softwareBitmap !== bitmap && !softwareBitmap.isRecycled) softwareBitmap.recycle()
    }
}

/** Returns the outer strips by quadrant: upper left, upper right, lower left, lower right. */
internal fun artworkEdgeColors(pixels: IntArray, side: Int): List<Color?> {
    val strip = (side / 8).coerceAtLeast(1)
    val channels = Array(4) { IntArray(4) }
    for (y in 0 until side) for (x in 0 until side) {
        if (x in strip until side - strip && y in strip until side - strip) continue
        val pixel = pixels[y * side + x]
        if (pixel ushr 24 < 128) continue
        val quadrant = (if (y < side / 2) 0 else 2) + (if (x < side / 2) 0 else 1)
        val sums = channels[quadrant]
        sums[0] += (pixel ushr 16) and 255
        sums[1] += (pixel ushr 8) and 255
        sums[2] += pixel and 255
        sums[3]++
    }
    return channels.map { (red, green, blue, count) ->
        if (count == 0) null else Color(red / count, green / count, blue / count)
    }
}

internal fun artworkSampleSize(width: Int, height: Int, target: Int): Int {
    var size = 1
    while (width / (size * 2) >= target && height / (size * 2) >= target) size *= 2
    return size
}
