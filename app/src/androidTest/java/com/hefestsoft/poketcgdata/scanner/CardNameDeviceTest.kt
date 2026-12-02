package com.hefestsoft.poketcgdata.scanner

import android.graphics.BitmapFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.hefestsoft.poketcgdata.utils.CardOcrParser
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
class CardNameDeviceTest {
    @Test fun recognizesCharizardNameInReferenceImage() {
        val ctx = InstrumentationRegistry.getInstrumentation().context
        val bitmap = ctx.assets.open("ocr-fixtures/sv03.5-199.webp").use { BitmapFactory.decodeStream(it) }
        val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        try {
            val text = Tasks.await(recognizer.process(InputImage.fromBitmap(bitmap, 0)), 30, TimeUnit.SECONDS)
            val parsed = CardOcrParser.parse(text)
            assertTrue("Expected charizard in parsed name, got ${parsed?.name}", parsed?.name?.contains("charizard") == true)
        } finally { recognizer.close(); bitmap.recycle() }
    }
}
