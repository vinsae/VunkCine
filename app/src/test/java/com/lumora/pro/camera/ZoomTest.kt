package com.lumora.pro.camera

import org.junit.Assert.assertEquals
import org.junit.Test

class ZoomTest {
    private fun factors(choices: List<ZoomChoice>) = choices.map { it.factor }

    @Test
    fun digitalZoomOnlyPhoneStillGetsSteps() {
        assertEquals(listOf(1f, 2f, 5f), factors(zoomChoices(1f, 8f, emptyList(), null)))
    }

    @Test
    fun shortRangeOffersItsMaximum() {
        assertEquals(listOf(1f, 1.5f), factors(zoomChoices(1f, 1.5f, emptyList(), null)))
    }

    @Test
    fun separateUltraWideGetsItsOwnButton() {
        val choices = zoomChoices(1f, 4f, listOf(AuxLens("2", 0.6f)), null)
        assertEquals(listOf(0.6f, 1f, 2f), factors(choices))
        assertEquals("2", choices.first().cameraId)
    }

    @Test
    fun logicalCameraThatReachesTheLensNeedsNoDuplicate() {
        val choices = zoomChoices(0.6f, 4f, listOf(AuxLens("2", 0.6f)), null)
        assertEquals(listOf(0.6f, 1f, 2f), factors(choices))
        assertEquals(null, choices.first().cameraId)
    }

    @Test
    fun onAnAuxiliaryLensTheMainButtonsRemain() {
        assertEquals(listOf(0.6f, 1f, 2f), factors(zoomChoices(1f, 4f, listOf(AuxLens("2", 0.6f)), "2")))
    }
}
