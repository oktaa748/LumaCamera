package com.luma.camera

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.segmentation.Segmentation
import com.google.mlkit.vision.segmentation.selfie.SelfieSegmenterOptions
import java.io.ByteArrayOutputStream
import java.util.concurrent.TimeUnit
import kotlin.math.max

/**
 * CPU-side still-image processing for the native Camera2 pipeline.
 * Input JPEG orientation is already set by Camera2Engine's JPEG_ORIENTATION request.
 */
internal object LumaPhotoProcessor {
    fun process(
        jpeg: ByteArray,
        filterMatrix: FloatArray,
        saturation: Float,
        contrast: Float,
        temperature: Float,
        tint: Float,
        portrait: Boolean
    ): Bitmap {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size, bounds)
        require(bounds.outWidth > 0 && bounds.outHeight > 0) { "JPEG tidak valid" }

        var sample = 1
        while (bounds.outWidth.toLong() * bounds.outHeight / (sample.toLong() * sample) > 16_000_000L) {
            sample *= 2
        }
        val source = BitmapFactory.decodeByteArray(
            jpeg, 0, jpeg.size, BitmapFactory.Options().apply { inSampleSize = sample }
        ) ?: error("Decode foto gagal")

        val output = Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888)
        val matrix = ColorMatrix(filterMatrix).apply {
            postConcat(ColorMatrix().apply { setSaturation(saturation.coerceIn(0f, 2f)) })
            val c = contrast.coerceIn(.5f, 2f)
            val offset = 128f * (1f - c)
            postConcat(ColorMatrix(floatArrayOf(
                c, 0f, 0f, 0f, offset + temperature.coerceIn(-100f, 100f) * .12f,
                0f, c, 0f, 0f, offset + tint.coerceIn(-100f, 100f) * .04f,
                0f, 0f, c, 0f, offset - temperature.coerceIn(-100f, 100f) * .12f,
                0f, 0f, 0f, 1f, 0f
            )))
        }
        Canvas(output).drawBitmap(
            source, 0f, 0f,
            Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
                colorFilter = ColorMatrixColorFilter(matrix)
            }
        )
        source.recycle()

        if (!portrait) return output
        return runCatching { portraitComposite(output) }.getOrElse { output }
    }

    private fun portraitComposite(foreground: Bitmap): Bitmap {
        val scale = minOf(1f, 720f / max(foreground.width, foreground.height))
        val small = Bitmap.createScaledBitmap(
            foreground,
            max(1, (foreground.width * scale).toInt()),
            max(1, (foreground.height * scale).toInt()),
            true
        )
        val segmenter = Segmentation.getClient(
            SelfieSegmenterOptions.Builder()
                .setDetectorMode(SelfieSegmenterOptions.SINGLE_IMAGE_MODE)
                .build()
        )
        val mask = try {
            Tasks.await(segmenter.process(InputImage.fromBitmap(small, 0)), 8, TimeUnit.SECONDS)
        } finally {
            segmenter.close()
            small.recycle()
        }

        val mw = mask.width
        val mh = mask.height
        val buffer = mask.buffer.apply { rewind() }
        val alpha = IntArray(mw * mh)
        var foregroundPixels = 0
        for (i in alpha.indices) {
            val confidence = buffer.float.coerceIn(0f, 1f)
            if (confidence > .5f) foregroundPixels++
            val a = (((confidence - .28f) / .55f).coerceIn(0f, 1f) * 255f).toInt()
            alpha[i] = a shl 24
        }
        if (foregroundPixels < alpha.size / 50) return foreground

        val maskBitmap = Bitmap.createBitmap(alpha, mw, mh, Bitmap.Config.ARGB_8888)
        val blurred = blurBackground(foreground)
        val canvas = Canvas(blurred)
        val layer = canvas.saveLayer(0f, 0f, foreground.width.toFloat(), foreground.height.toFloat(), null)
        canvas.drawBitmap(foreground, 0f, 0f, null)
        val maskPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
        }
        canvas.drawBitmap(maskBitmap, null, Rect(0, 0, foreground.width, foreground.height), maskPaint)
        maskPaint.xfermode = null
        canvas.restoreToCount(layer)
        maskBitmap.recycle()
        foreground.recycle()
        return blurred
    }

    private fun blurBackground(source: Bitmap): Bitmap {
        val w = source.width
        val h = source.height
        val small = Bitmap.createScaledBitmap(source, max(2, w / 18), max(2, h / 18), true)
        val result = Bitmap.createScaledBitmap(small, w, h, true)
        small.recycle()
        return result.copy(Bitmap.Config.ARGB_8888, true).also { result.recycle() }
    }

    /**
     * Averages a short burst for lower random noise. This does not align moving frames;
     * the user must hold the phone steady. Decode is capped at roughly 4 MP for memory safety.
     */
    fun mergeNight(jpegs: List<ByteArray>): ByteArray {
        require(jpegs.size >= 2) { "Night stack membutuhkan minimal dua frame" }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(jpegs.first(), 0, jpegs.first().size, bounds)
        require(bounds.outWidth > 0 && bounds.outHeight > 0) { "Frame Night tidak valid" }
        var sample = 1
        while (bounds.outWidth.toLong() * bounds.outHeight / (sample.toLong() * sample) > 4_000_000L) {
            sample *= 2
        }
        val options = BitmapFactory.Options().apply { inSampleSize = sample }
        val first = BitmapFactory.decodeByteArray(jpegs.first(), 0, jpegs.first().size, options)
            ?: error("Decode frame Night gagal")
        val width = first.width
        val height = first.height
        val count = width * height
        val sums = IntArray(count * 3)
        val pixels = IntArray(count)
        var accepted = 0

        fun accumulate(bitmap: Bitmap) {
            bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
            for (i in 0 until count) {
                val color = pixels[i]
                val offset = i * 3
                sums[offset] += (color shr 16) and 255
                sums[offset + 1] += (color shr 8) and 255
                sums[offset + 2] += color and 255
            }
            accepted++
        }

        accumulate(first)
        first.recycle()
        for (index in 1 until jpegs.size) {
            val bytes = jpegs[index]
            val frame = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options) ?: continue
            if (frame.width == width && frame.height == height) accumulate(frame)
            frame.recycle()
        }
        require(accepted >= 2) { "Frame Night yang valid kurang dari dua" }
        val lut = IntArray(256) { value ->
            (255.0 * Math.pow(value / 255.0, .82)).toInt().coerceIn(0, 255)
        }
        for (i in 0 until count) {
            val offset = i * 3
            pixels[i] = (0xFF shl 24) or
                (lut[sums[offset] / accepted] shl 16) or
                (lut[sums[offset + 1] / accepted] shl 8) or
                lut[sums[offset + 2] / accepted]
        }
        val merged = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        merged.setPixels(pixels, 0, width, 0, 0, width, height)
        return encodeJpeg(merged, 95).also { merged.recycle() }
    }

    fun encodeJpeg(bitmap: Bitmap, quality: Int = 95): ByteArray =
        ByteArrayOutputStream().use { out ->
            bitmap.compress(Bitmap.CompressFormat.JPEG, quality.coerceIn(80, 100), out)
            out.toByteArray()
        }
}
