package com.lumora.pro.stabilization

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StabilizerTest {
    private val lens = LensModel(focalRatio = 0.75, sensorOrientation = 90)

    /** Index of the mesh centre vertex's x coordinate. */
    private val center = ((Stabilizer.ROWS / 2) * (Stabilizer.COLUMNS + 1) + Stabilizer.COLUMNS / 2) * 2

    @Test
    fun identityMeshMapsCentreToCentre() {
        val stabilizer = Stabilizer(OrientationTrack(), lens)
        assertEquals(0.5f, stabilizer.texCoords[center], 1e-4f)
        assertEquals(0.5f, stabilizer.texCoords[center + 1], 1e-4f)
    }

    @Test
    fun integratesConstantRotation() {
        val track = OrientationTrack()
        for (i in 0..100) track.addGyroSample(i * 5_000_000L, 1f, 0f, 0f)
        val expected = Quaternion.fromRotationVector(0.5, 0.0, 0.0)
        assertEquals(0.0, track.orientationAt(500_000_000L)!!.angleTo(expected), 1e-3)
    }

    @Test
    fun suddenShakeToTheRightIsCompensated() {
        val track = OrientationTrack()
        // Still for 200 ms, then turn towards landscape-right (negative rotation about device x).
        for (i in 0..40) track.addGyroSample(i * 5_000_000L, 0f, 0f, 0f)
        for (i in 41..46) track.addGyroSample(i * 5_000_000L, -0.6f, 0f, 0f)
        val stabilizer = Stabilizer(track, lens)
        stabilizer.update(FrameTiming(200_000_000L, 0, 0), StabilizerStrength.HIGH)
        stabilizer.update(FrameTiming(230_000_000L, 0, 0), StabilizerStrength.HIGH)

        // The scene moved left in the raw frame, so we must sample left of centre.
        // Source v (= output s) is stored flipped as 1 - v.
        val sourceS = 1 - stabilizer.texCoords[center + 1]
        assertTrue("expected < 0.5 but was $sourceS", sourceS < 0.499f)
    }

    @Test
    fun largeRotationNeverSamplesOutsideTheFrame() {
        val track = OrientationTrack()
        for (i in 0..200) track.addGyroSample(i * 5_000_000L, 3f, 2f, 1f)
        val stabilizer = Stabilizer(track, lens)
        for (frame in 0..25) {
            stabilizer.update(FrameTiming(frame * 33_000_000L, 8_000_000L, 20_000_000L), StabilizerStrength.HIGH)
            assertTrue(stabilizer.texCoords.all { it in 0f..1f })
        }
    }
}
