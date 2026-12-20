package app.promezzo.dsp

import org.junit.Assert.assertEquals
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class PcmDecoderTest {

    private fun decode(bytes: ByteArray, format: SampleFormat, order: ByteOrder = ByteOrder.LITTLE_ENDIAN): FloatArray {
        val dst = FloatArray(bytes.size / format.bytesPerSample)
        val src = ByteBuffer.wrap(bytes)
        PcmDecoder.decode(src, format, order, dst)
        assertEquals("position は変更しない", 0, src.position())
        return dst
    }

    private fun bytes(vararg v: Int) = ByteArray(v.size) { v[it].toByte() }

    @Test
    fun s16_littleEndian() {
        val out = decode(bytes(0x00, 0x80, 0xFF, 0x7F, 0x00, 0x40), SampleFormat.S16)
        assertEquals(-1f, out[0], 0f)
        assertEquals(32767f / 32768f, out[1], 0f)
        assertEquals(0.5f, out[2], 0f)
    }

    @Test
    fun s16_bigEndian() {
        val out = decode(bytes(0xC0, 0x00), SampleFormat.S16, ByteOrder.BIG_ENDIAN)
        assertEquals(-0.5f, out[0], 0f)
    }

    @Test
    fun s24_keepsLowBits() {
        // 0x000001（24bit の最小単位）と 0x800000（-1）と 0x400000（0.5）
        val out = decode(bytes(0x01, 0x00, 0x00, 0x00, 0x00, 0x80, 0x00, 0x00, 0x40), SampleFormat.S24)
        assertEquals(1f / 8388608f, out[0], 0f)
        assertEquals(-1f, out[1], 0f)
        assertEquals(0.5f, out[2], 0f)
    }

    @Test
    fun s24_bigEndian() {
        val out = decode(bytes(0xC0, 0x00, 0x00, 0x00, 0x00, 0x01), SampleFormat.S24, ByteOrder.BIG_ENDIAN)
        assertEquals(-0.5f, out[0], 0f)
        assertEquals(1f / 8388608f, out[1], 0f)
    }

    @Test
    fun s32_and_u8() {
        assertEquals(-1f, decode(bytes(0x00, 0x00, 0x00, 0x80), SampleFormat.S32)[0], 0f)
        assertEquals(0.5f, decode(bytes(0x00, 0x00, 0x00, 0x40), SampleFormat.S32)[0], 0f)
        val u8 = decode(bytes(0x00, 0x80, 0xC0), SampleFormat.U8)
        assertEquals(-1f, u8[0], 0f)
        assertEquals(0f, u8[1], 0f)
        assertEquals(0.5f, u8[2], 0f)
    }

    @Test
    fun f32() {
        val buf = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).putFloat(0.25f).putFloat(-1.5f)
        val out = decode(buf.array(), SampleFormat.F32)
        assertEquals(0.25f, out[0], 0f)
        assertEquals(-1.5f, out[1], 0f)
    }
}
