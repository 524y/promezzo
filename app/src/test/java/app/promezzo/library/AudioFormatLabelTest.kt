package app.promezzo.library

import app.promezzo.library.AudioFormatLabel.Summary
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioFormatLabelTest {

    private fun track(
        mime: String? = "audio/flac",
        bitrate: Int? = null,
        rate: Int? = null,
        bits: Int? = null,
        id: Long = 1,
    ) = Track(
        id = id, uri = "content://media/$id", title = "t", artist = null, composer = null,
        album = "a", albumId = 1, albumArtist = null, discNumber = 1, trackNumber = id.toInt(),
        durationMs = 1000, mimeType = mime, bitrate = bitrate, relativePath = null,
        sampleRate = rate, bitsPerSample = bits,
    )

    @Test
    fun lossless_showsBitsAndRate() {
        assertEquals("FLAC 24bit/96kHz", AudioFormatLabel.of(track(rate = 96000, bits = 24)))
        assertEquals("FLAC 16bit/44.1kHz", AudioFormatLabel.of(track(rate = 44100, bits = 16)))
        assertEquals("WAV 32bit/192kHz", AudioFormatLabel.of(track("audio/x-wav", rate = 192000, bits = 32)))
        assertEquals("FLAC 88.2kHz", AudioFormatLabel.of(track(rate = 88200)))
    }

    @Test
    fun withoutFormatColumns_showsBitrate() {
        // Android 13 ではサンプリング周波数が取得できない
        assertEquals("FLAC 2304kbps", AudioFormatLabel.of(track(bitrate = 2_304_000)))
        assertEquals("FLAC", AudioFormatLabel.of(track()))
    }

    @Test
    fun lossy_showsBitrate() {
        assertEquals("MP3 320kbps", AudioFormatLabel.of(track("audio/mpeg", bitrate = 320_000, rate = 44100)))
        assertEquals("AAC 256kbps", AudioFormatLabel.of(track("audio/mp4", bitrate = 256_000)))
    }

    @Test
    fun m4a_isAlacWhenBitrateIsHigh() {
        assertEquals("ALAC 24bit/96kHz", AudioFormatLabel.of(track("audio/mp4", bitrate = 3_000_000, rate = 96000, bits = 24)))
        assertEquals("AAC", AudioFormatLabel.codec("audio/aac", 3_000_000))
        assertNull(AudioFormatLabel.of(track(mime = null)))
    }

    @Test
    fun hiRes() {
        assertTrue(AudioFormatLabel.isHiRes(track(rate = 44100, bits = 24)))
        assertTrue(AudioFormatLabel.isHiRes(track(rate = 96000, bits = 16)))
        assertFalse(AudioFormatLabel.isHiRes(track(rate = 48000, bits = 16)))
        assertFalse(AudioFormatLabel.isHiRes(track()))
    }

    @Test
    fun summary() {
        val a = track(rate = 96000, bits = 24, id = 1)
        val b = track(rate = 96000, bits = 24, id = 2)
        val c = track(rate = 44100, bits = 16, id = 3)
        val d = track("audio/mpeg", bitrate = 320_000, id = 4)
        assertEquals(Summary(listOf("FLAC 24bit/96kHz")), AudioFormatLabel.summary(listOf(a, b)))
        assertEquals(Summary(listOf("FLAC 24bit/96kHz", "FLAC 16bit/44.1kHz")), AudioFormatLabel.summary(listOf(a, c)))
        assertEquals(Summary(listOf("FLAC 24bit/96kHz", "FLAC 16bit/44.1kHz"), more = true), AudioFormatLabel.summary(listOf(a, c, d)))
        // Android 13 でビットレートだけが違う FLAC は「FLAC」にまとめる
        assertEquals(
            Summary(listOf("FLAC")),
            AudioFormatLabel.summary(listOf(track(bitrate = 900_000, id = 1), track(bitrate = 1_000_000, id = 2))),
        )
        assertNull(AudioFormatLabel.summary(listOf(track(mime = null))))
    }
}
