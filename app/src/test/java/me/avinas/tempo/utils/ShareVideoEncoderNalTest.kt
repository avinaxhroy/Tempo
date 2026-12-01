package me.avinas.tempo.utils

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer

/**
 * The story's first second depends on this scan: the muxer drops leading samples
 * until one is flagged as a sync sample, and the Qualcomm encoder does not flag
 * the IDR it codes first, so the encoder flags it from the bytes instead.
 */
class ShareVideoEncoderNalTest {

    private val encoder = ShareVideoEncoder()

    @Test
    fun `an IDR behind a four-byte start code is found after the SEI`() {
        val sample = bufferOf(
            bytes(0, 0, 0, 1, 0x06, 0x05, 0x01), // SEI
            bytes(0, 0, 0, 1, 0x65, 0x88, 0x84, 0x00), // IDR slice
        )

        assertEquals(listOf(6, 5), encoder.nalTypes(sample, 0, sample.capacity()))
    }

    @Test
    fun `a P frame carries no IDR and is left unflagged`() {
        val sample = bufferOf(bytes(0, 0, 1, 0x41, 0x9a, 0x22))

        val types = encoder.nalTypes(sample, 0, sample.capacity())

        assertEquals(listOf(1), types)
        assertFalse(5 in types)
    }

    @Test
    fun `the scan stays inside the sample's own bytes`() {
        // A config sample sits in front of the slice: only [offset, offset + size)
        // may be read, or the encoder flags a keyframe that is not there.
        val sample = bufferOf(
            bytes(0, 0, 0, 1, 0x67, 0x42, 0x80), // SPS in the config buffer
            bytes(0, 0, 1, 0x41, 0x9a), // P slice
        )

        assertEquals(listOf(7), encoder.nalTypes(sample, 0, 7))
    }

    @Test
    fun `a payload full of zero bytes does not run off the end`() {
        val sample = bufferOf(ByteArray(16), bytes(0, 0))

        assertEquals(emptyList<Int>(), encoder.nalTypes(sample, 0, sample.capacity()))
        assertFalse(encoder.containsIdrSlice(sample, 0, sample.capacity()))
    }

    @Test
    fun `containsIdrSlice matches IDR after SEI and stops at first non-IDR slice`() {
        val idr = bufferOf(
            bytes(0, 0, 0, 1, 0x06, 0x05, 0x01), // SEI
            bytes(0, 0, 0, 1, 0x65, 0x88, 0x84, 0x00), // IDR
        )
        assertTrue(encoder.containsIdrSlice(idr, 0, idr.capacity()))

        val pFrame = bufferOf(
            bytes(0, 0, 0, 1, 0x06, 0x05), // SEI
            bytes(0, 0, 1, 0x41, 0x9a, 0x22), // P slice
            bytes(0, 0, 1, 0x65), // trailing bytes that must not be reached after non-IDR slice
        )
        assertFalse(encoder.containsIdrSlice(pFrame, 0, pFrame.capacity()))
    }

    @Test
    fun `direct RGBA buffer conversion handles padded rowStride and NV12 last-byte boundary`() {
        val width = 4
        val height = 4
        val srcRowStride = 20 // 4 * 4 = 16 bytes + 4 bytes GPU padding per row
        val rgba = ByteBuffer.allocate(height * srcRowStride)

        // Fill with a solid known RGB color (R=200, G=100, B=50, A=255)
        val r = 200
        val g = 100
        val b = 50
        for (y in 0 until height) {
            for (x in 0 until width) {
                val base = y * srcRowStride + x * 4
                rgba.put(base, r.toByte())
                rgba.put(base + 1, g.toByte())
                rgba.put(base + 2, b.toByte())
                rgba.put(base + 3, 0xFF.toByte())
            }
        }

        // Simulate Qualcomm NV12: U plane ends on last U (1 byte short of full UV buffer)
        val yBuf = ByteBuffer.allocate(width * height)
        val uvShared = ByteArray((width * height) / 2)
        val uBuf = ByteBuffer.wrap(uvShared, 0, uvShared.size - 1).slice()
        val vBuf = ByteBuffer.wrap(uvShared, 1, uvShared.size - 1).slice()

        val planes = ShareVideoEncoder.YuvFrameConverter.Planes(
            y = yBuf,
            u = uBuf,
            v = vBuf,
            yRowStride = width,
            uRowStride = width,
            vRowStride = width,
            uvPixelStride = 2,
            vPixelStride = 2,
        )

        ShareVideoEncoder.YuvFrameConverter(width, height).convertRgbaBuffer(planes, rgba, srcRowStride, 4)

        val expectedY = (((66 * r + 129 * g + 25 * b + 128) shr 8) + 16).toByte()
        val expectedU = (((-38 * r - 74 * g + 112 * b + 128) shr 8) + 128).toByte()
        val expectedV = (((112 * r - 94 * g - 18 * b + 128) shr 8) + 128).toByte()

        for (i in 0 until width * height) {
            assertEquals("Y mismatch at $i", expectedY, yBuf.get(i))
        }
        for (i in 0 until uvShared.size step 2) {
            assertEquals("U mismatch at $i", expectedU, uvShared[i])
            assertEquals("V mismatch at ${i + 1}", expectedV, uvShared[i + 1])
        }
    }

    @Test
    fun `direct RGBA buffer conversion handles planar I420 layout`() {
        val width = 4
        val height = 2
        val rgba = ByteBuffer.allocate(width * height * 4)
        val r = 40
        val g = 180
        val b = 220
        for (i in 0 until width * height) {
            rgba.put(r.toByte()).put(g.toByte()).put(b.toByte()).put(0xFF.toByte())
        }
        rgba.rewind()

        val yBuf = ByteBuffer.allocate(width * height)
        val uBuf = ByteBuffer.allocate((width / 2) * (height / 2))
        val vBuf = ByteBuffer.allocate((width / 2) * (height / 2))
        val planes = ShareVideoEncoder.YuvFrameConverter.Planes(
            y = yBuf,
            u = uBuf,
            v = vBuf,
            yRowStride = width,
            uRowStride = width / 2,
            vRowStride = width / 2,
            uvPixelStride = 1,
            vPixelStride = 1,
        )

        ShareVideoEncoder.YuvFrameConverter(width, height).convertRgbaBuffer(planes, rgba, width * 4, 4)

        val expectedY = (((66 * r + 129 * g + 25 * b + 128) shr 8) + 16).toByte()
        val expectedU = (((-38 * r - 74 * g + 112 * b + 128) shr 8) + 128).toByte()
        val expectedV = (((112 * r - 94 * g - 18 * b + 128) shr 8) + 128).toByte()

        for (i in 0 until width * height) assertEquals(expectedY, yBuf.get(i))
        for (i in 0 until (width / 2) * (height / 2)) {
            assertEquals(expectedU, uBuf.get(i))
            assertEquals(expectedV, vBuf.get(i))
        }
    }

    private fun bytes(vararg values: Int): ByteArray = ByteArray(values.size) { values[it].toByte() }

    private fun bufferOf(vararg parts: ByteArray): ByteBuffer {
        val buffer = ByteBuffer.allocate(parts.sumOf { it.size })
        parts.forEach { buffer.put(it) }
        buffer.position(0)
        return buffer
    }
}
