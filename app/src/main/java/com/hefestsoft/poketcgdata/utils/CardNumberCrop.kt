package com.hefestsoft.poketcgdata.utils

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.Matrix
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognizer

import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import androidx.core.graphics.createBitmap
import androidx.core.graphics.scale

/** Assumes the card is upright and occupies most of the image. */
internal object CardNumberCrop {
    internal fun top(height: Int): Int {
        require(height > 0)
        return (height * 0.55f).toInt().coerceIn(0, height - 1)
    }

    internal fun footerTop(height: Int): Int {
        require(height > 0)
        return (height * 0.74f).toInt().coerceIn(0, height - 1)
    }

    internal fun increaseContrast(source: Bitmap): Bitmap {
        val matrix = ColorMatrix(floatArrayOf(
            0.42f, 0.82f, 0.16f, 0f, -28f,
            0.42f, 0.82f, 0.16f, 0f, -28f,
            0.42f, 0.82f, 0.16f, 0f, -28f,
            0f, 0f, 0f, 1f, 0f
        ))
        return createBitmap(source.width, source.height).also { output ->
            Canvas(output).drawBitmap(source, 0f, 0f, Paint().apply {
                colorFilter = ColorMatrixColorFilter(matrix)
            })
        }
    }

    /** Turns light text on dark/foil borders into dark text on light background. */
    internal fun invertColors(source: Bitmap): Bitmap {
        val matrix = ColorMatrix(floatArrayOf(
            -0.30f, -0.59f, -0.11f, 0f, 255f,
            -0.30f, -0.59f, -0.11f, 0f, 255f,
            -0.30f, -0.59f, -0.11f, 0f, 255f,
            0f, 0f, 0f, 1f, 0f
        ))
        return createBitmap(source.width, source.height).also { output ->
            Canvas(output).drawBitmap(source, 0f, 0f, Paint().apply {
                colorFilter = ColorMatrixColorFilter(matrix)
            })
        }
    }

    /** Caller retains the source bitmap until callback. */
    fun recognize(
        recognizer: TextRecognizer,
        bitmap: Bitmap,
        rotationDegrees: Int,
        original: ScannedCardInfo?,
        callback: (ScannedCardInfo?) -> Unit
    ) {
        val oriented = try {
            if (rotationDegrees == 0) bitmap else Bitmap.createBitmap(
                bitmap, 0, 0, bitmap.width, bitmap.height,
                Matrix().apply { postRotate(rotationDegrees.toFloat()) }, true
            )
        } catch (_: Exception) {
            callback(original)
            return
        }

        val codes = mutableListOf<Pair<String, String>>()
        val detectedSetCode = AtomicReference(original?.setCode)
        val finished = AtomicBoolean(false)

        fun finish() {
            if (!finished.compareAndSet(false, true)) return
            if (oriented !== bitmap) oriented.recycle()
            val merged = mergeCardNumbers(original, synchronized(codes) { codes.toList() })
            val finalSetCode = detectedSetCode.get()
            callback(
                if (finalSetCode != null && merged?.setCode == null) {
                    (merged ?: ScannedCardInfo()).copy(setCode = finalSetCode)
                } else {
                    merged
                }
            )
        }

        fun runPass(widthFraction: Float, useContrast: Boolean, onDone: () -> Unit) {
            var crop: Bitmap? = null
            var input: Bitmap? = null
            try {
                val y = footerTop(oriented.height)
                val width = (oriented.width * widthFraction).toInt().coerceIn(1, oriented.width)
                crop = Bitmap.createBitmap(oriented, 0, y, width, oriented.height - y)
                val factor = if (crop.width < 1800) minOf(2.5f, 1800f / crop.width) else 1f
                input = if (factor > 1f) {
                    crop.scale(
                        (crop.width * factor).toInt().coerceAtLeast(1),
                        (crop.height * factor).toInt().coerceAtLeast(1)
                    )
                } else crop
                if (useContrast) {
                    val enhanced = increaseContrast(input)
                    if (input !== crop && input !== oriented && input !== bitmap) input.recycle()
                    input = enhanced
                }
                val cropBitmap = crop
                val inputBitmap = input
                recognizer.process(InputImage.fromBitmap(inputBitmap, 0))
                    .addOnCompleteListener { task ->
                        if (task.isSuccessful) {
                            val text = task.result.text
                            CardOcrParser.extractCodePair(text, allowSpaceSeparatedPair = true)?.let { pair ->
                                synchronized(codes) { codes.add(pair) }
                            }
                            if (detectedSetCode.get() == null) {
                                CardOcrParser.extractSetCode(text)?.let { sc ->
                                    detectedSetCode.compareAndSet(null, sc)
                                }
                            }
                        }
                        if (inputBitmap !== cropBitmap && inputBitmap !== oriented && inputBitmap !== bitmap) {
                            inputBitmap.recycle()
                        }
                        if (cropBitmap !== oriented && cropBitmap !== bitmap) {
                            cropBitmap.recycle()
                        }
                        onDone()
                    }
            } catch (_: Exception) {
                if (input != null && input !== crop && input !== oriented && input !== bitmap) input.recycle()
                if (crop != null && crop !== oriented && crop !== bitmap) crop.recycle()
                onDone()
            }
        }

        // Run focused footer-left and full-footer OCR concurrently for lower latency.
        val pending = AtomicInteger(2)
        val onParallelPassDone = {
            if (pending.decrementAndGet() == 0) {
                val hasAnyCode = synchronized(codes) { codes.isNotEmpty() } || original?.fullCode != null
                if (hasAnyCode) {
                    finish()
                } else {
                    runPass(widthFraction = 0.65f, useContrast = true) { finish() }
                }
            }
        }

        runPass(widthFraction = 0.62f, useContrast = false, onDone = onParallelPassDone)
        runPass(widthFraction = 1.0f, useContrast = false, onDone = onParallelPassDone)
    }
}

/** Use agreement across readings; suppress conflicting uncorroborated numbers. */
internal fun mergeCardNumbers(original: ScannedCardInfo?, cropCodes: List<Pair<String, String>>): ScannedCardInfo? {
    val fullCode = original?.let { info ->
        if (info.localId != null && info.setTotal != null) info.localId to info.setTotal else null
    }
    val all = listOfNotNull(fullCode) + cropCodes
    if (all.isEmpty()) return original
    val groups = all.groupBy { (id, total) -> normalizeLocalId(id) to normalizeLocalId(total) }
    val best = groups.maxByOrNull { it.value.size } ?: return original
    val winner = if (groups.size == 1 || best.value.size > all.size / 2) best.value.first() else null
    if (winner == null) return original?.copy(localId = null, setTotal = null)
    return (original ?: ScannedCardInfo()).copy(localId = winner.first, setTotal = winner.second)
}

/** Stop early only when the full-frame and focused OCR readings agree. */
internal fun corroboratesFullCode(original: ScannedCardInfo?, cropCode: Pair<String, String>?): Boolean {
    val local = original?.localId ?: return false
    val total = original.setTotal ?: return false
    val (cropLocal, cropTotal) = cropCode ?: return false
    return normalizeLocalId(local) == normalizeLocalId(cropLocal) &&
        normalizeLocalId(total) == normalizeLocalId(cropTotal)
}
