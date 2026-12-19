package com.asnone.encoding;

import com.asnone.compiler.Asn1Compiler;
import com.asnone.core.codec.EncodeOptions;
import com.asnone.core.codec.EncodingRule;
import com.asnone.core.type.CompiledSchema;
import com.asnone.core.value.*;
import com.asnone.diagnostics.Diagnostic;
import com.asnone.diagnostics.DiagnosticCode;
import com.asnone.diagnostics.DiagnosticCollector;
import org.junit.jupiter.api.Test;

import java.math.BigInteger;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/** Expected bytes come from X.690 examples or were cross-checked with {@code openssl asn1parse}. */
class BerEncoderTest {

    private static final CompiledSchema S;

    static {
        DiagnosticCollector d = new DiagnosticCollector();
        S = Asn1Compiler.compileText("""
                E DEFINITIONS IMPLICIT TAGS ::= BEGIN
                Bool ::= BOOLEAN
                Int ::= INTEGER
                Nul ::= NULL
                Oid ::= OBJECT IDENTIFIER
                Bits ::= BIT STRING
                Named ::= BIT STRING { a(0), b(1), c(2), d(3) }
                Octets ::= OCTET STRING
                Utf ::= UTF8String
                Bmp ::= BMPString
                Real ::= REAL
                Utc ::= UTCTime
                Color ::= ENUMERATED { red(0), green(1), blue(2) }
                Pair ::= SEQUENCE { a INTEGER, b BOOLEAN }
                Imp ::= [0] INTEGER
                Exp ::= [0] EXPLICIT INTEGER
                App ::= [APPLICATION 3] INTEGER
                High ::= [100] INTEGER
                Unordered ::= SET { z [2] INTEGER, a [1] BOOLEAN, m [0] NULL }
                Ints ::= SET OF INTEGER
                WithDefault ::= SEQUENCE { v INTEGER DEFAULT 3, w BOOLEAN }
                Strict ::= SEQUENCE { must INTEGER, maybe [0] INTEGER OPTIONAL }
                Ch ::= CHOICE { i [0] INTEGER, s [1] IA5String }
                SetWithChoice ::= SET { c Ch, x [5] NULL }
                Big ::= SEQUENCE OF INTEGER
                END
                """, "e.asn", d);
        if (d.hasErrors()) throw new IllegalStateException(d.toString());
    }

    private static String enc(EncodingRule r, String type, Object v) {
        DiagnosticCollector d = new DiagnosticCollector();
        byte[] b = new BerEncoder(r).encode(S.requireType(type).type(), v, EncodeOptions.of(r), d);
        assertFalse(d.hasErrors(), d.toString());
        return Hex.spaced(b, 0, b.length);
    }

    private static String der(String type, Object v) {
        return enc(EncodingRule.DER, type, v);
    }

    private static Map<String, Object> map(Object... kv) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) m.put((String) kv[i], kv[i + 1]);
        return m;
    }

    @Test
    void primitives() {
        assertEquals("01 01 FF", der("Bool", true));
        assertEquals("01 01 00", der("Bool", false));
        assertEquals("02 01 05", der("Int", BigInteger.valueOf(5)));
        assertEquals("02 02 00 80", der("Int", 128));
        assertEquals("02 01 80", der("Int", -128L));
        assertEquals("05 00", der("Nul", Asn1Null.INSTANCE));
        assertEquals("06 06 2A 86 48 86 F7 0D", der("Oid", ObjectIdentifier.parse("1.2.840.113549")));
        assertEquals("03 02 04 B0", der("Bits", BitString.fromBinary("1011")));
        assertEquals("03 07 04 0A 3B 5F 29 1C D0", der("Bits", BitString.fromHex("0A3B5F291CD0", 44)), "X.690 8.6.4.2 example");
        assertEquals("03 01 00", der("Bits", BitString.EMPTY));
        assertEquals("04 02 CA FE", der("Octets", new byte[]{(byte) 0xCA, (byte) 0xFE}));
        assertEquals("0C 03 E2 82 AC", der("Utf", "€"));
        assertEquals("1E 02 00 41", der("Bmp", "A"));
        assertEquals("09 03 80 00 01", der("Real", 1.0));
        assertEquals("09 00", der("Real", 0.0));
        assertEquals("0A 01 02", der("Color", "blue"));
        assertEquals("17 0D 32 36 31 32 31 39 31 37 34 39 35 34 5A", der("Utc", "261219174954Z"));
    }

    @Test
    void sequenceAndTagging() {
        assertEquals("30 06 02 01 05 01 01 FF", der("Pair", map("a", 5, "b", true)));
        assertEquals("80 01 05", der("Imp", 5));
        assertEquals("A0 03 02 01 05", der("Exp", 5));
        assertEquals("43 01 05", der("App", 5));
        assertEquals("9F 64 01 05", der("High", 5));
    }

    @Test
    void longLengthForm() {
        byte[] data = new byte[200];
        String hex = der("Octets", data);
        assertTrue(hex.startsWith("04 81 C8 00"), hex);
        assertTrue(der("Octets", new byte[300]).startsWith("04 82 01 2C"));
    }

    @Test
    void derSortsSetComponentsAndSetOf() {
        Map<String, Object> v = map("z", 1, "a", true, "m", Asn1Null.INSTANCE);
        assertEquals("31 08 80 00 81 01 FF 82 01 01", der("Unordered", v));
        assertEquals("31 08 82 01 01 81 01 FF 80 00", enc(EncodingRule.BER, "Unordered", v), "BER keeps declaration order");
        assertEquals("31 09 02 01 01 02 01 02 02 01 03", der("Ints", List.of(3, 1, 2)));
        assertEquals("31 09 02 01 03 02 01 01 02 01 02", enc(EncodingRule.BER, "Ints", List.of(3, 1, 2)));
        // untagged CHOICE in a SET sorts by the chosen alternative's tag (DER 10.3)
        assertEquals("31 05 81 01 78 85 00", der("SetWithChoice", map("x", Asn1Null.INSTANCE, "c", new ChoiceValue("s", "x"))));
    }

    @Test
    void defaultValuesOmittedInDerButKeptInBer() {
        Map<String, Object> v = map("v", 3, "w", true);
        assertEquals("30 03 01 01 FF", der("WithDefault", v));
        assertEquals("30 06 02 01 03 01 01 FF", enc(EncodingRule.BER, "WithDefault", v));
        assertEquals("30 06 02 01 04 01 01 FF", der("WithDefault", map("v", 4, "w", true)));
    }

    @Test
    void namedBitStringTrailingZerosRemovedInDer() {
        assertEquals("03 02 05 A0", der("Named", BitString.fromBinary("1010000")));
        assertEquals("03 02 01 A0", enc(EncodingRule.BER, "Named", BitString.fromBinary("1010000")));
    }

    @Test
    void cerUsesIndefiniteLengthAndSegments() {
        assertEquals("30 80 02 01 05 01 01 FF 00 00", enc(EncodingRule.CER, "Pair", map("a", 5, "b", true)));
        byte[] big = new byte[2500];
        Arrays.fill(big, (byte) 0x11);
        DiagnosticCollector d = new DiagnosticCollector();
        byte[] out = new BerEncoder(EncodingRule.CER).encode(S.requireType("Octets").type(), big, EncodeOptions.of(EncodingRule.CER), d);
        assertEquals("24 80 04 82 03 E8 11", Hex.spaced(out, 0, 7));
        assertEquals("04 82 03 E8", Hex.spaced(out, 2 + 4 + 1000, 4));
        assertEquals("04 82 01 F4", Hex.spaced(out, 2 + 2 * 1004, 4));
        assertEquals(2 + 3 * 4 + 2500 + 2, out.length);
        assertEquals("00 00", Hex.spaced(out, out.length - 2, 2));
    }

    @Test
    void choiceEncoding() {
        assertEquals("80 01 07", der("Ch", new ChoiceValue("i", 7)));
        assertEquals("81 02 68 69", der("Ch", new ChoiceValue("s", "hi")));
    }

    @Test
    void errorsAreDetailed() {
        DiagnosticCollector d = new DiagnosticCollector();
        byte[] out = new BerEncoder(EncodingRule.DER).encode(S.requireType("Strict").type(), map("maybe", 1),
                EncodeOptions.of(EncodingRule.DER).withValidate(false), d);
        assertNull(out);
        Diagnostic e = d.errors().get(0);
        assertEquals(DiagnosticCode.ENC_MISSING_MANDATORY, e.code());
        assertEquals("$.must", e.path());

        d = new DiagnosticCollector();
        new BerEncoder(EncodingRule.DER).encode(S.requireType("Strict").type(), map("must", 1, "extra", 2),
                EncodeOptions.of(EncodingRule.DER).withValidate(false), d);
        assertEquals(DiagnosticCode.ENC_UNKNOWN_FIELD, d.errors().get(0).code());
        assertTrue(d.errors().get(0).message().startsWith("Unexpected field: 'extra'"));

        d = new DiagnosticCollector();
        new BerEncoder(EncodingRule.DER).encode(S.requireType("Utc").type(), "2612191749Z", EncodeOptions.of(EncodingRule.DER), d);
        assertTrue(d.errors().get(0).message().contains("YYMMDDhhmmssZ"), d.toString());

        // validation runs first, so a wrong Java type surfaces as a validation exception (still an Asn1Exception)
        com.asnone.diagnostics.Asn1Exception ex = assertThrows(com.asnone.diagnostics.Asn1Exception.class,
                () -> new BerEncoder(EncodingRule.DER).encodeOrThrow(S.requireType("Int").type(), "x"));
        assertTrue(ex.getMessage().contains("VAL-003") || ex.getMessage().contains("ENC-001"), ex.getMessage());
    }

    @Test
    void largePayload() {
        List<Object> l = new ArrayList<>();
        for (int i = 0; i < 20_000; i++) l.add(BigInteger.valueOf(i));
        DiagnosticCollector d = new DiagnosticCollector();
        byte[] out = new BerEncoder(EncodingRule.DER).encode(S.requireType("Big").type(), l, EncodeOptions.of(EncodingRule.DER), d);
        assertFalse(d.hasErrors());
        assertEquals("30 83", Hex.spaced(out, 0, 2), "3-octet length for > 64 KiB");
    }

    @Test
    void compareEncodingsPadsShorter() {
        assertTrue(BerEncoder.compareEncodings(new byte[]{1}, new byte[]{1, 0}) == 0);
        assertTrue(BerEncoder.compareEncodings(new byte[]{1}, new byte[]{1, 1}) < 0);
    }
}
