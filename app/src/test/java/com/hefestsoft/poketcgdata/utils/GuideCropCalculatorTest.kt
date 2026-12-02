package com.hefestsoft.poketcgdata.utils

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class GuideCropCalculatorTest {

    @Test
    fun mapsCenterGuideIntoOrientedBitmapCoordinates() {
        val region = GuideCropCalculator.compute(
            bitmapWidth = 1000,
            bitmapHeight = 1000,
            previewWidth = 1000,
            previewHeight = 1000,
            guideLeft = 200,
            guideTop = 100,
            guideRight = 800,
            guideBottom = 900,
            marginFraction = 0.0f
        )
        assertNotNull(region)
        assertEquals(200, region!!.left)
        assertEquals(100, region.top)
        assertEquals(600, region.width)
        assertEquals(800, region.height)
    }

    @Test
    fun handlesFillCenterAspectRatioCropping() {
        // 4:3 bitmap (1600x1200) inside square 600x600 preview -> scale = 0.5, offsetX = -100, offsetY = 0
        val region = GuideCropCalculator.compute(
            bitmapWidth = 1600,
            bitmapHeight = 1200,
            previewWidth = 600,
            previewHeight = 600,
            guideLeft = 100,
            guideTop = 50,
            guideRight = 500,
            guideBottom = 550,
            marginFraction = 0.0f
        )
        assertNotNull(region)
        assertEquals(400, region!!.left)
        assertEquals(100, region.top)
        assertEquals(800, region.width)
        assertEquals(1000, region.height)
    }

    @Test
    fun slicesHeaderAndCodeMaskBandsFromGuideRegion() {
        val guide = GuideCropCalculator.CropRegion(left = 100, top = 200, width = 600, height = 800)
        val header = GuideCropCalculator.computeHeaderBand(guide)
        val codeMask = GuideCropCalculator.computeCodeMaskBand(guide)

        assertNotNull(header)
        assertEquals(100, header!!.left)
        assertEquals(200, header.top)
        assertEquals(600, header.width)
        assertEquals(192, header.height)

        assertNotNull(codeMask)
        assertEquals(100, codeMask!!.left)
        assertEquals(776, codeMask.top)
        assertEquals(600, codeMask.width)
        assertEquals(224, codeMask.height)

        val leftCorner = GuideCropCalculator.computeCodeCornerBand(guide, leftFraction = 0.0f, rightFraction = 0.62f, topFraction = 0.75f, bottomFraction = 1.0f)
        assertNotNull(leftCorner)
        assertEquals(100, leftCorner!!.left)
        assertEquals(800, leftCorner.top)
        assertEquals(372, leftCorner.width)
        assertEquals(200, leftCorner.height)
    }

    @Test
    fun rejectsEmptyOrInvalidInputs() {
        assertNull(GuideCropCalculator.compute(0, 100, 100, 100, 0, 0, 50, 50))
        assertNull(GuideCropCalculator.compute(100, 100, 100, 100, 10, 10, 10, 50))
        assertNull(GuideCropCalculator.computeCodeMaskBand(GuideCropCalculator.CropRegion(0, 0, 10, 10)))
    }
}
