package com.waffly.aruu

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.sqrt

/** PCM encodings understood by the read-only Ambient Mode level meter. */
internal enum class PcmSampleEncoding(val bytesPerSample: Int, val byteOrder: ByteOrder) {
    U8(1, ByteOrder.LITTLE_ENDIAN),
    S16_LE(2, ByteOrder.LITTLE_ENDIAN), S16_BE(2, ByteOrder.BIG_ENDIAN),
    S24_LE(3, ByteOrder.LITTLE_ENDIAN), S24_BE(3, ByteOrder.BIG_ENDIAN),
    S32_LE(4, ByteOrder.LITTLE_ENDIAN), S32_BE(4, ByteOrder.BIG_ENDIAN),
    F32_LE(4, ByteOrder.LITTLE_ENDIAN), F32_BE(4, ByteOrder.BIG_ENDIAN),
    F64_LE(8, ByteOrder.LITTLE_ENDIAN), F64_BE(8, ByteOrder.BIG_ENDIAN)
}

/** Measures RMS without changing the source buffer or its position. */
internal object PcmRms {
    fun measure(input: ByteBuffer, encoding: PcmSampleEncoding): Float {
        val size = input.remaining()
        val sampleCount = size / encoding.bytesPerSample
        if (sampleCount <= 0) return 0f

        val view = input.duplicate().order(encoding.byteOrder)
        val start = input.position()
        var sumSquares = 0.0
        for (i in 0 until sampleCount) {
            val offset = start + i * encoding.bytesPerSample
            val sample = when (encoding) {
                PcmSampleEncoding.U8 -> ((view.get(offset).toInt() and 0xff) - 128) / 128.0
                PcmSampleEncoding.S16_LE, PcmSampleEncoding.S16_BE -> view.getShort(offset).toDouble() / 32768.0
                PcmSampleEncoding.S24_LE, PcmSampleEncoding.S24_BE -> {
                    val b0 = view.get(offset).toInt() and 0xff
                    val b1 = view.get(offset + 1).toInt() and 0xff
                    val b2 = view.get(offset + 2).toInt() and 0xff
                    var value = if (encoding == PcmSampleEncoding.S24_BE) (b0 shl 16) or (b1 shl 8) or b2
                        else b0 or (b1 shl 8) or (b2 shl 16)
                    if ((value and 0x800000) != 0) value = value or -0x1000000
                    value.toDouble() / 8388608.0
                }
                PcmSampleEncoding.S32_LE, PcmSampleEncoding.S32_BE -> view.getInt(offset).toDouble() / 2147483648.0
                PcmSampleEncoding.F32_LE, PcmSampleEncoding.F32_BE -> view.getFloat(offset).toDouble()
                PcmSampleEncoding.F64_LE, PcmSampleEncoding.F64_BE -> view.getDouble(offset)
            }
            val safeSample = if (sample.isFinite()) sample.coerceIn(-1.0, 1.0) else 0.0
            sumSquares += safeSample * safeSample
        }
        return sqrt(sumSquares / sampleCount).toFloat().coerceIn(0f, 1f)
    }
}
