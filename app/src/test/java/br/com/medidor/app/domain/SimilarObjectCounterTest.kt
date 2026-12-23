package br.com.medidor.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SimilarObjectCounterTest {
    private fun region(
        width: Int, height: Int, red: Int, green: Int, blue: Int,
        filled: Int = width * height
    ) = CountRegion(
        left = 0, top = 0, right = width - 1, bottom = height - 1,
        area = filled,
        meanRed = red, meanGreen = green, meanBlue = blue
    )

    @Test fun sameColorAndShapeCanMatchAtDifferentSizes() {
        val selected = SimilarObjectCounter.appearance(region(12, 12, 195, 25, 20))!!
        assertTrue(SimilarObjectCounter.matches(selected, region(18, 17, 170, 40, 26)))
        assertFalse(SimilarObjectCounter.matches(selected, region(12, 12, 15, 20, 200)))
        assertFalse(SimilarObjectCounter.matches(selected, region(24, 6, 195, 25, 20)))
    }

    @Test fun unlikeFillDensityRejected() {
        val solid = SimilarObjectCounter.appearance(region(20, 20, 35, 50, 65))!!
        assertFalse(SimilarObjectCounter.matches(solid, region(20, 20, 35, 50, 65, 120)))
    }

    @Test fun noColorDescriptorMeansNoSelectionOrMatch() {
        val unknown = CountRegion(0, 0, 10, 10, 100)
        assertEquals(null, SimilarObjectCounter.appearance(unknown))
        val sample = SimilarObjectCounter.appearance(region(9, 9, 110, 120, 130))!!
        assertFalse(SimilarObjectCounter.matches(sample, unknown))
    }
}
