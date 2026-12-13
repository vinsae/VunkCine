package com.lumora.pro.stabilization

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class ImageStabilizationTest {
    private val width = 128
    private val height = 224

    /** A larger random scene made of 5 px tiles; frames are windows into it. */
    private val tiles = Random(7).let { random -> IntArray(64 * 64) { random.nextInt(256) } }

    private fun frame(left: Int, top: Int) = IntArray(width * height) { i ->
        val x = left + i % width
        val y = top + i / width
        tiles[(y / 5) * 64 + x / 5]
    }

    @Test
    fun measuresHowTheContentMoved() {
        val estimator = MotionEstimator(width, height)
        assertNull(estimator.next(frame(40, 40)))
        // Moving the window left and down moves the content right and up.
        val motion = estimator.next(frame(37, 45))
        assertNotNull(motion)
        assertEquals(3f, motion!!.dx, 0.6f)
        assertEquals(-5f, motion.dy, 0.6f)
    }

    @Test
    fun aMovingSubjectDoesNotDragTheResult() {
        val estimator = MotionEstimator(width, height)
        estimator.next(frame(40, 40))
        val next = frame(38, 40)
        // Replace one corner block with unrelated content.
        for (y in 0 until 56) for (x in 0 until 42) next[y * width + x] = (x * 37 + y * 91) % 256
        val motion = estimator.next(next)!!
        assertEquals(2f, motion.dx, 0.6f)
        assertEquals(0f, motion.dy, 0.6f)
    }

    @Test
    fun aFlatPictureGivesNoMeasurement() {
        val estimator = MotionEstimator(width, height)
        estimator.next(IntArray(width * height) { 128 })
        assertNull(estimator.next(IntArray(width * height) { 128 }))
    }

    @Test
    fun offsetStaysInsideTheCropMarginAndReturnsToCentre() {
        val stabilizer = ImageStabilizer()
        stabilizer.update(0.5f, -0.5f, 0.033, StabilizerStrength.MEDIUM)
        val limit = 0.5f * (1 - 1 / 1.10f)
        assertEquals(limit, stabilizer.offsetX, 1e-4f)
        assertEquals(-limit, stabilizer.offsetY, 1e-4f)
        repeat(300) { stabilizer.update(0f, 0f, 0.033, StabilizerStrength.MEDIUM) }
        assertTrue(stabilizer.offsetX < 0.001f && stabilizer.offsetY > -0.001f)
    }
}
