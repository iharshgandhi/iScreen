package io.github.seancheung.airplayer.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class DmapParserTest {

    private fun tlv(tag: String, payload: ByteArray): ByteArray {
        val tagBytes = tag.toByteArray(Charsets.US_ASCII)
        require(tagBytes.size == 4) { "DMAP tag must be 4 bytes: $tag" }
        return ByteBuffer.allocate(8 + payload.size)
            .order(ByteOrder.BIG_ENDIAN)
            .put(tagBytes)
            .putInt(payload.size)
            .put(payload)
            .array()
    }

    private fun tlvStr(tag: String, value: String): ByteArray =
        tlv(tag, value.toByteArray(Charsets.UTF_8))

    private fun tlvInt(tag: String, widthBytes: Int, value: Long): ByteArray {
        val buf = ByteBuffer.allocate(widthBytes).order(ByteOrder.BIG_ENDIAN)
        when (widthBytes) {
            1 -> buf.put(value.toByte())
            2 -> buf.putShort(value.toShort())
            4 -> buf.putInt(value.toInt())
            8 -> buf.putLong(value)
            else -> error("Unsupported width: $widthBytes")
        }
        return tlv(tag, buf.array())
    }

    private fun concat(vararg chunks: ByteArray): ByteArray {
        val total = chunks.sumOf { it.size }
        val out = ByteArray(total)
        var offset = 0
        for (chunk in chunks) {
            System.arraycopy(chunk, 0, out, offset, chunk.size)
            offset += chunk.size
        }
        return out
    }

    @Test
    fun parsesNestedContainerAndTrackInfoFields() {
        val mlit = tlv(
            "mlit",
            concat(
                tlvStr("minm", "Midnight City"),
                tlvStr("asar", "M83"),
                tlvStr("asal", "Hurry Up, We're Dreaming"),
                tlvStr("asgn", "Electronic"),
                tlvInt("astm", 4, 243_500L),
                tlvInt("astn", 2, 2L),
                tlvInt("miid", 4, 42L),
            )
        )
        val root = tlv("mcon", tlv("mlcl", mlit))

        val parsed = DmapParser.parse(root)
        val info = TrackInfo.fromDmap(parsed)

        assertEquals("Midnight City", info.title)
        assertEquals("M83", info.artist)
        assertEquals("Hurry Up, We're Dreaming", info.album)
        assertEquals("Electronic", info.genre)
        assertEquals(243_500L, info.durationMs)
        assertNull(info.coverArt)
        assertNull(info.previousArt)
        assertEquals(0L, info.sequence)
    }

    @Test
    fun parsesIntegerWidthsIncludingUnsignedHighBitsAndZeroLength() {
        val payload = concat(
            tlvInt("asdk", 1, 0xFFL),
            tlvInt("astn", 2, 0x8001L),
            tlvInt("astm", 4, 0x8000_0001L),
            tlvInt("mper", 8, 0x7FFF_FFFF_FFFF_FFFFL),
            tlv("miid", ByteArray(0)),
        )

        val parsed = DmapParser.parse(payload)
        assertEquals(255L, parsed["asdk"])
        assertEquals(0x8001L, parsed["astn"])
        assertEquals(0x8000_0001L, parsed["astm"])
        assertEquals(0x7FFF_FFFF_FFFF_FFFFL, parsed["mper"])
        assertEquals(0L, parsed["miid"])
    }

    @Test
    fun parsesUtf8UnicodeEmptyStringsAndUnknownTags() {
        val payload = concat(
            tlvStr("minm", "東京タワー 🎵"),
            tlvStr("asar", ""),
            tlvStr("asal", "Café & Crème"),
            tlvStr("xxxx", "custom-value"),
        )

        val parsed = DmapParser.parse(payload)
        assertEquals("東京タワー 🎵", parsed["minm"])
        assertEquals("", parsed["asar"])
        assertEquals("Café & Crème", parsed["asal"])
        assertEquals("custom-value", parsed["xxxx"])

        val info = TrackInfo.fromDmap(parsed)
        assertEquals("東京タワー 🎵", info.title)
        assertEquals("", info.artist)
        assertEquals("Café & Crème", info.album)
        assertEquals("", info.genre)
        assertEquals(0L, info.durationMs)
    }

    @Test
    fun handlesEmptyTruncatedNegativeLengthAndOverrunSafely() {
        assertTrue(DmapParser.parse(ByteArray(0)).isEmpty())
        assertTrue(DmapParser.parse(byteArrayOf(0x6D, 0x69, 0x6E)).isEmpty())

        val validThenNegativeLen = concat(
            tlvStr("minm", "Valid"),
            ByteBuffer.allocate(8)
                .order(ByteOrder.BIG_ENDIAN)
                .put("asar".toByteArray(Charsets.US_ASCII))
                .putInt(-1)
                .array()
        )
        val parsedNeg = DmapParser.parse(validThenNegativeLen)
        assertEquals(1, parsedNeg.size)
        assertEquals("Valid", parsedNeg["minm"])

        val validThenOverrun = concat(
            tlvStr("minm", "BeforeOverrun"),
            ByteBuffer.allocate(10)
                .order(ByteOrder.BIG_ENDIAN)
                .put("asal".toByteArray(Charsets.US_ASCII))
                .putInt(999)
                .putShort(0x1234)
                .array()
        )
        val parsedOverrun = DmapParser.parse(validThenOverrun)
        assertEquals(1, parsedOverrun.size)
        assertEquals("BeforeOverrun", parsedOverrun["minm"])
    }

    @Test
    fun trackInfoFromDmapHandlesMissingFieldsAndMismatchedTypes() {
        val map = mapOf<String, Any>(
            "minm" to 12345L,
            "astm" to "not-a-long",
            "asar" to "Only Artist",
        )
        val info = TrackInfo.fromDmap(map)
        assertEquals("", info.title)
        assertEquals("Only Artist", info.artist)
        assertEquals("", info.album)
        assertEquals("", info.genre)
        assertEquals(0L, info.durationMs)
    }
}
