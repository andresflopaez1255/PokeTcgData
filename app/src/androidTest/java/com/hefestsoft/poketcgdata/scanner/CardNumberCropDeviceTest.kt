package com.hefestsoft.poketcgdata.scanner

import android.graphics.BitmapFactory
import android.graphics.Bitmap
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.hefestsoft.poketcgdata.utils.CardNumberCrop
import com.hefestsoft.poketcgdata.utils.ScannedCardInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
class CardNumberCropDeviceTest {
    @Test fun readsCardNumberFromReferenceImage() = checkReference(false)

    @Test fun readsNumberFromSmallerImage() = checkReference(true)

    private fun checkReference(smaller: Boolean) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val original = instrumentation.context.assets.open("ocr-fixtures/sv08.5-035.webp")
            .use { BitmapFactory.decodeStream(it) }
        val bitmap = if (smaller) Bitmap.createScaledBitmap(original, 360, 495, true) else original
        if (bitmap !== original) original.recycle()
        val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        val done = CountDownLatch(1)
        var result: ScannedCardInfo? = null
        try {
            instrumentation.runOnMainSync {
                CardNumberCrop.recognize(recognizer, bitmap, 0, ScannedCardInfo(name = "Duskull")) {
                    result = it
                    done.countDown()
                }
            }
            assertTrue("OCR timed out", done.await(30, TimeUnit.SECONDS))
            assertEquals("035", result?.localId)
            assertEquals("131", result?.setTotal)
        } finally {
            recognizer.close()
            if (done.count == 0L) bitmap.recycle()
        }
    }
}
