package com.lumora.pro.stabilization

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StabilizerTest {
    private val lens = LensModel(focalRatio = 0.75, sensorOrientation = 90)
    private val out = DoubleArray(2)
    private val aspect = 9.0 / 16.0

    @Test
    fun withoutGyroDataOnlyTheCropIsApplied() {
        val stabilizer = Stabilizer(OrientationTrack())
        stabilizer.update(FrameTiming(0, 0, 0), StabilizerStrength.HIGH, lens, aspect)
        stabilizer.map(0.5, 0.5, out)
        assertEquals(0.5, out[0], 1e-9)
        stabilizer.map(0.0, 0.0, out)
        assertEquals(0.5 - 0.5 / 1.18, out[0], 1e-9)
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
        // Still for 200 ms, then turn right (negative rotation about device y in portrait).
        for (i in 0..40) track.addGyroSample(i * 5_000_000L, 0f, 0f, 0f)
        for (i in 41..46) track.addGyroSample(i * 5_000_000L, 0f, -0.6f, 0f)
        val stabilizer = Stabilizer(track)
        stabilizer.update(FrameTiming(200_000_000L, 0, 0), StabilizerStrength.HIGH, lens, aspect)
        stabilizer.update(FrameTiming(230_000_000L, 0, 0), StabilizerStrength.HIGH, lens, aspect)

        stabilizer.map(0.5, 0.5, out)
        // The scene moved left in the raw frame, so we must sample left of centre.
        assertTrue("expected < 0.5 but was ${out[0]}", out[0] < 0.499)
    }

    @Test
    fun largeRotationStaysInsideTheFrame() {
        val track = OrientationTrack()
        for (i in 0..200) track.addGyroSample(i * 5_000_000L, 3f, 2f, 1f)
        val stabilizer = Stabilizer(track)
        for (frame in 0..25) {
            val timing = FrameTiming(frame * 33_000_000L, 8_000_000L, 20_000_000L)
            stabilizer.update(timing, StabilizerStrength.HIGH, lens, aspect)
            stabilizer.map(0.0, 0.0, out)
            assertTrue(out[0] in 0.0..1.0 && out[1] in 0.0..1.0)
        }
    }
}
