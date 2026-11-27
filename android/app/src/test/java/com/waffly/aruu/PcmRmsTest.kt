package com.waffly.aruu

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PcmRmsTest {
    private fun assertNear(expected: Float, actual: Float, tolerance: Float = 0.002f) {
        assertTrue("expected $expected, got $actual", abs(expected - actual) <= tolerance)
    }

    @Test fun measuresSigned16BitLittleEndianWithoutChangingInputPosition() {
        val pcm = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN)
            .putShort(16384).putShort((-16384).toShort()).apply { flip() }
        val originalPosition = pcm.position()
        assertNear(0.5f, PcmRms.measure(pcm, PcmSampleEncoding.S16_LE))
        assertEquals(originalPosition, pcm.position())
    }

    @Test fun measuresSigned16BitBigEndian() {
        val pcm = ByteBuffer.allocate(4).order(ByteOrder.BIG_ENDIAN)
            .putShort(16384).putShort((-16384).toShort()).apply { flip() }
        assertNear(0.5f, PcmRms.measure(pcm, PcmSampleEncoding.S16_BE))
    }

    @Test fun measuresPacked24BitBothByteOrders() {
        val little = ByteBuffer.wrap(byteArrayOf(0, 0, 0x40, 0, 0, 0xC0.toByte()))
        val big = ByteBuffer.wrap(byteArrayOf(0x40, 0, 0, 0xC0.toByte(), 0, 0))
        assertNear(0.5f, PcmRms.measure(little, PcmSampleEncoding.S24_LE))
        assertNear(0.5f, PcmRms.measure(big, PcmSampleEncoding.S24_BE))
    }

    @Test fun ignoresNonFiniteFloatSamples() {
        val pcm = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN)
            .putFloat(0.5f).putFloat(Float.NaN).apply { flip() }
        assertNear(0.353553f, PcmRms.measure(pcm, PcmSampleEncoding.F32_LE))
    }

    @Test fun measuresBigEndianDoubleSamples() {
        val pcm = ByteBuffer.allocate(16).order(ByteOrder.BIG_ENDIAN)
            .putDouble(0.25).putDouble(-0.25).apply { flip() }
        assertNear(0.25f, PcmRms.measure(pcm, PcmSampleEncoding.F64_BE))
    }

    @Test fun emptyBuffersProduceZeroEnergy() {
        assertEquals(0f, PcmRms.measure(ByteBuffer.allocate(0), PcmSampleEncoding.S16_LE))
    }
}
