package com.asnone.core;

import com.asnone.core.ber.BerPrimitives;
import com.asnone.core.json.Json;
import com.asnone.core.tag.Tag;
import com.asnone.core.value.*;
import org.junit.jupiter.api.Test;

import java.math.BigInteger;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class CoreModelTest {

    // ------------------------------------------------------------------ values

    @Test
    void hexDecodeAcceptsDumpsAndRejectsGarbage() {
        assertArrayEquals(new byte[]{0x30, 0x03, 0x02, 0x01, 0x05}, Hex.decode("30 03:02,01 0x05"));
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class, () -> Hex.decode("30 0G"));
        assertTrue(e.getMessage().contains("'G'"));
        assertThrows(IllegalArgumentException.class, () -> Hex.decode("303"));
    }

    @Test
    void bitStringBasics() {
        BitString b = BitString.fromBinary("1011");
        assertEquals(4, b.bitLength());
        assertEquals(4, b.unusedBits());
        assertTrue(b.get(0));
        assertFalse(b.get(1));
        assertEquals("1011", b.toBinaryString());
        assertEquals(BitString.fromBinary("101"), BitString.fromBinary("1010").trimTrailingZeros());
        assertEquals(BitString.fromBinary("101"), BitString.fromBits(List.of(0, 2)));
        assertThrows(IllegalArgumentException.class, () -> BitString.fromBinary("12"));
    }

    @Test
    void objectIdentifierRules() {
        ObjectIdentifier oid = ObjectIdentifier.parse("1.2.840.113549");
        assertEquals("1.2.840.113549", oid.toString());
        assertNull(oid.absoluteOidProblem());
        assertNotNull(ObjectIdentifier.parse("1.40").absoluteOidProblem());
        assertNotNull(ObjectIdentifier.parse("3.1").absoluteOidProblem());
        assertNotNull(ObjectIdentifier.of(1).absoluteOidProblem());
        assertThrows(IllegalArgumentException.class, () -> ObjectIdentifier.parse("1..2"));
    }

    @Test
    void deepEqualsUnderstandsBytesNumbersAndMaps() {
        assertTrue(Values.deepEquals(new byte[]{1, 2}, new byte[]{1, 2}));
        assertTrue(Values.deepEquals(5, BigInteger.valueOf(5)));
        assertTrue(Values.deepEquals(Map.of("a", List.of(1L)), Map.of("a", List.of(BigInteger.ONE))));
        assertFalse(Values.deepEquals(Map.of("a", 1), Map.of("b", 1)));
    }

    @Test
    void timeFormats() {
        assertNull(TimeFormats.checkUtcTime("261219174954Z", true));
        assertNotNull(TimeFormats.checkUtcTime("2612191749Z", true), "DER requires seconds");
        assertNull(TimeFormats.checkUtcTime("2612191749Z", false));
        assertNotNull(TimeFormats.checkUtcTime("261319174954Z", false), "month 13");
        assertNull(TimeFormats.checkGeneralizedTime("20261219174954.5Z", true));
        assertNotNull(TimeFormats.checkGeneralizedTime("20261219174954.50Z", true), "trailing zero in fraction");
    }

    @Test
    void characterSets() {
        assertEquals(-1, CharacterSets.firstInvalid(com.asnone.core.type.TypeKind.PRINTABLE_STRING, "Hello World 1+2=3?"));
        assertEquals(5, CharacterSets.firstInvalid(com.asnone.core.type.TypeKind.PRINTABLE_STRING, "Hello@x"));
        assertEquals(1, CharacterSets.firstInvalid(com.asnone.core.type.TypeKind.NUMERIC_STRING, "1a"));
        assertEquals(-1, CharacterSets.firstInvalid(com.asnone.core.type.TypeKind.UTF8_STRING, "पुणे €"));
    }

    // ------------------------------------------------------------------ BER primitives (X.690 vectors)

    @Test
    void identifierOctets() {
        assertArrayEquals(new byte[]{0x02}, BerPrimitives.identifier(Tag.universal(2), false));
        assertArrayEquals(new byte[]{0x30}, BerPrimitives.identifier(Tag.universal(16), true));
        assertArrayEquals(new byte[]{(byte) 0xA0}, BerPrimitives.identifier(Tag.context(0), true));
        assertArrayEquals(new byte[]{0x43}, BerPrimitives.identifier(Tag.application(3), false));
        assertArrayEquals(new byte[]{(byte) 0x9F, 0x64}, BerPrimitives.identifier(Tag.context(100), false));
        assertArrayEquals(new byte[]{(byte) 0xDF, (byte) 0x81, 0x00}, BerPrimitives.identifier(Tag.privateTag(128), false));
    }

    @Test
    void lengthOctets() {
        assertArrayEquals(new byte[]{0x7F}, BerPrimitives.definiteLength(127));
        assertArrayEquals(new byte[]{(byte) 0x81, (byte) 0xC8}, BerPrimitives.definiteLength(200));
        assertArrayEquals(new byte[]{(byte) 0x82, 0x01, 0x2C}, BerPrimitives.definiteLength(300));
    }

    @Test
    void integerContent() {
        assertEquals("00", Hex.encode(BerPrimitives.integerContent(BigInteger.ZERO)));
        assertEquals("7F", Hex.encode(BerPrimitives.integerContent(BigInteger.valueOf(127))));
        assertEquals("0080", Hex.encode(BerPrimitives.integerContent(BigInteger.valueOf(128))));
        assertEquals("0100", Hex.encode(BerPrimitives.integerContent(BigInteger.valueOf(256))));
        assertEquals("80", Hex.encode(BerPrimitives.integerContent(BigInteger.valueOf(-128))));
        assertEquals("FF7F", Hex.encode(BerPrimitives.integerContent(BigInteger.valueOf(-129))));
        assertTrue(BerPrimitives.integerNotMinimal(new byte[]{0, 0x7F}, 0, 2));
        assertTrue(BerPrimitives.integerNotMinimal(new byte[]{(byte) 0xFF, (byte) 0x80}, 0, 2));
        assertFalse(BerPrimitives.integerNotMinimal(new byte[]{0, (byte) 0x80}, 0, 2));
    }

    @Test
    void oidContent() {
        assertEquals("2A864886F70D", Hex.encode(BerPrimitives.oidContent(ObjectIdentifier.parse("1.2.840.113549"), false)));
        assertEquals("883703", Hex.encode(BerPrimitives.oidContent(ObjectIdentifier.parse("2.999.3"), false)), "X.690 8.19.5 example");
        assertEquals("2.999.3", BerPrimitives.decodeOid(Hex.decode("883703"), 0, 3, false).toString());
        assertThrows(IllegalArgumentException.class, () -> BerPrimitives.decodeOid(Hex.decode("2A86"), 0, 2, false));
        assertThrows(IllegalArgumentException.class, () -> BerPrimitives.decodeOid(Hex.decode("2A8001"), 0, 3, false));
    }

    @Test
    void realContentCanonicalAndRoundTrip() {
        assertEquals("800001", Hex.encode(BerPrimitives.realContent(1.0)));
        assertEquals("80FF01", Hex.encode(BerPrimitives.realContent(0.5)));
        assertEquals("C00001", Hex.encode(BerPrimitives.realContent(-1.0)));
        assertEquals("", Hex.encode(BerPrimitives.realContent(0.0)));
        assertEquals("40", Hex.encode(BerPrimitives.realContent(Double.POSITIVE_INFINITY)));
        for (double d : new double[]{1.0, -2.5, 3.14159, 1e300, 4.9e-324, 123456.789, Double.NEGATIVE_INFINITY}) {
            byte[] c = BerPrimitives.realContent(d);
            BerPrimitives.RealDecoding r = BerPrimitives.decodeReal(c, 0, c.length);
            assertEquals(d, r.value(), 0.0);
            assertTrue(r.canonical(), "canonical for " + d);
        }
        // decimal NR3 form "1.5E0"
        byte[] dec = new byte[]{0x03, '1', '.', '5', 'E', '0'};
        assertEquals(1.5, BerPrimitives.decodeReal(dec, 0, dec.length).value(), 0.0);
        assertFalse(BerPrimitives.decodeReal(dec, 0, dec.length).canonical());
    }

    // ------------------------------------------------------------------ JSON

    @Test
    void jsonRoundTrip() {
        Object v = Json.parse("{\"a\": [1, 2.5, true, null, \"x\\n\\u0041\"], \"b\": {}}");
        assertEquals("{\"a\":[1,2.5,true,null,\"x\\nA\"],\"b\":{}}", Json.write(v));
        Json.JsonException e = assertThrows(Json.JsonException.class, () -> Json.parse("{\"a\": }"));
        assertEquals(6, e.position());
        assertThrows(Json.JsonException.class, () -> Json.parse("{\"a\":1,\"a\":2}"));
    }
}
