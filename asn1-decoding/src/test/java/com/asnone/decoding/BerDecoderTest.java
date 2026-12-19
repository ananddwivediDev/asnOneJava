package com.asnone.decoding;

import com.asnone.compiler.Asn1Compiler;
import com.asnone.core.codec.DecodeOptions;
import com.asnone.core.codec.EncodeOptions;
import com.asnone.core.codec.EncodingRule;
import com.asnone.core.codec.ValidationMode;
import com.asnone.core.tag.TagClass;
import com.asnone.core.tag.TaggingMode;
import com.asnone.core.tree.DecodeResult;
import com.asnone.core.tree.DecodedNode;
import com.asnone.core.tree.NodeStatus;
import com.asnone.core.type.CompiledSchema;
import com.asnone.core.value.*;
import com.asnone.diagnostics.Diagnostic;
import com.asnone.diagnostics.DiagnosticCode;
import com.asnone.diagnostics.DiagnosticCollector;
import com.asnone.diagnostics.Severity;
import com.asnone.encoding.BerEncoder;
import org.junit.jupiter.api.Test;

import java.math.BigInteger;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

class BerDecoderTest {

    private static final CompiledSchema S;

    static {
        DiagnosticCollector d = new DiagnosticCollector();
        S = Asn1Compiler.compileText("""
                D DEFINITIONS IMPLICIT TAGS ::= BEGIN
                UserMessage ::= SEQUENCE {
                    userId    INTEGER (0..65535),
                    userName  [1] OCTET STRING,
                    nick      [2] UTF8String OPTIONAL,
                    level     [3] INTEGER DEFAULT 1
                }
                Ext ::= SEQUENCE { a INTEGER, ..., b [0] BOOLEAN }
                Closed ::= SEQUENCE { a INTEGER }
                Pair ::= SEQUENCE { a INTEGER, b BOOLEAN }
                Flag ::= BOOLEAN
                Octets ::= OCTET STRING
                Ints ::= SET OF INTEGER
                S ::= SET { x [0] INTEGER, y [1] BOOLEAN OPTIONAL }
                Ch ::= CHOICE { i [0] INTEGER, s [1] IA5String }
                Wrapped ::= [5] EXPLICIT INTEGER
                Color ::= ENUMERATED { red, green, ... }
                Fixed ::= ENUMERATED { red, green }
                Deep ::= SEQUENCE { next Deep OPTIONAL }
                Everything ::= SEQUENCE {
                    b BOOLEAN, i INTEGER, r REAL, bits BIT STRING, o OCTET STRING, n NULL,
                    oid OBJECT IDENTIFIER, rel RELATIVE-OID, e Color, u UTF8String, p PrintableString,
                    ia [0] IA5String, bmp BMPString, uni UniversalString, utc UTCTime, gt GeneralizedTime,
                    seqof SEQUENCE OF INTEGER, ch [1] Ch, any ANY
                }
                END
                """, "d.asn", d);
        if (d.hasErrors()) throw new IllegalStateException(d.toString());
    }

    private static DecodeResult decode(EncodingRule rule, String type, String hex) {
        return new BerDecoder(rule).decode(S.requireType(type).type(), Hex.decode(hex), DecodeOptions.of(rule));
    }

    private static DecodeResult decode(DecodeOptions o, String type, String hex) {
        return new BerDecoder(o.rule()).decode(S.requireType(type).type(), Hex.decode(hex), o);
    }

    private static Diagnostic only(DecodeResult r, DiagnosticCode code) {
        List<Diagnostic> l = r.diagnostics().withCode(code);
        assertEquals(1, l.size(), "expected one " + code + ":\n" + r.diagnostics());
        return l.get(0);
    }

    private static Map<String, Object> map(Object... kv) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) m.put((String) kv[i], kv[i + 1]);
        return m;
    }

    @Test
    void decodesValueTreeWithOffsets() {
        // 30 0D | 02 02 30 39 | 81 04 4A 6F 68 6E | 83 01 05
        DecodeResult r = decode(EncodingRule.DER, "UserMessage", "30 0D 02 02 30 39 81 04 4A 6F 68 6E 83 01 05");
        assertTrue(r.success(), r.diagnostics().toString());
        Map<?, ?> v = (Map<?, ?>) r.value();
        assertEquals(BigInteger.valueOf(12345), v.get("userId"));
        assertArrayEquals("John".getBytes(), (byte[]) v.get("userName"));
        assertEquals(BigInteger.valueOf(5), v.get("level"));
        DecodedNode root = r.root();
        assertEquals(15, root.totalLength());
        DecodedNode userId = root.find("$.userId");
        assertEquals(2, userId.offset());
        assertEquals(2, userId.contentLength());
        assertEquals(TagClass.UNIVERSAL, userId.tag().tagClass());
        DecodedNode userName = root.find("$.userName");
        assertEquals(6, userName.offset());
        assertEquals(TagClass.CONTEXT_SPECIFIC, userName.tag().tagClass());
        assertEquals(1, userName.tag().number());
        assertEquals(TaggingMode.IMPLICIT, userName.taggingMode());
        assertEquals("81 04 4A 6F 68 6E", userName.rawHex(Hex.decode("30 0D 02 02 30 39 81 04 4A 6F 68 6E 83 01 05")));
        assertEquals(NodeStatus.ABSENT, root.find("$.nick").status());
        assertTrue(root.render().contains("userName [OCTET STRING]"), root.render());
    }

    @Test
    void defaultAppliedWhenAbsent() {
        DecodeResult r = decode(EncodingRule.DER, "UserMessage", "30 08 02 02 30 39 81 02 4A 6F");
        assertTrue(r.success(), r.diagnostics().toString());
        assertEquals(BigInteger.ONE, ((Map<?, ?>) r.value()).get("level"));
        assertEquals(NodeStatus.DEFAULTED, r.root().find("$.level").status());
    }

    @Test
    void missingMandatoryField() {
        DecodeResult r = decode(EncodingRule.DER, "UserMessage", "30 04 02 02 30 39");
        Diagnostic e = only(r, DiagnosticCode.DEC_MISSING_MANDATORY);
        assertEquals("$.userName", e.path());
        assertTrue(e.message().startsWith("Missing mandatory field: $.userName"), e.message());
        assertEquals(6, e.byteOffset());
        assertEquals(NodeStatus.INVALID, r.root().find("$.userName").status());
    }

    @Test
    void invalidTagMessage() {
        DecodeResult r = decode(EncodingRule.DER, "Ch", "02 01 05");
        Diagnostic e = only(r, DiagnosticCode.DEC_UNKNOWN_CHOICE);
        assertTrue(e.message().contains("UNIVERSAL tag [2]"), e.message());

        r = decode(EncodingRule.DER, "Wrapped", "A1 03 02 01 05");
        e = only(r, DiagnosticCode.DEC_TAG_MISMATCH);
        assertEquals("Invalid tag: expected CONTEXT-SPECIFIC tag [5] (EXPLICIT) for INTEGER, received CONTEXT-SPECIFIC tag [1]", e.message());
        assertEquals(0, e.byteOffset());
    }

    @Test
    void invalidLengthMessage() {
        DecodeResult r = decode(EncodingRule.DER, "Octets", "04 04 01 02");
        Diagnostic e = only(r, DiagnosticCode.DEC_INVALID_LENGTH);
        assertTrue(e.message().contains("declares 4 content bytes but only 2 are available"), e.message());
        assertEquals("at least 4 bytes", e.expected());
        assertEquals("2 bytes", e.actual());
    }

    @Test
    void truncatedAndTrailingData() {
        DecodeResult bad = decode(EncodingRule.DER, "Pair", "30 06 02 01 05 01");
        only(bad, DiagnosticCode.DEC_INVALID_LENGTH);
        assertEquals(0, bad.diagnostics().withCode(DiagnosticCode.DEC_TRAILING_DATA).size(), "no bogus trailing-data report");
        only(decode(EncodingRule.DER, "Pair", "30"), DiagnosticCode.DEC_TRUNCATED);
        DecodeResult r = decode(EncodingRule.DER, "Flag", "01 01 FF 00");
        Diagnostic e = only(r, DiagnosticCode.DEC_TRAILING_DATA);
        assertEquals(3, e.byteOffset());
        assertTrue(decode(DecodeOptions.of(EncodingRule.DER).withAllowTrailingData(true), "Flag", "01 01 FF 00").success());
        assertEquals(DiagnosticCode.DEC_TRUNCATED, decode(EncodingRule.DER, "Flag", "").diagnostics().errors().get(0).code());
    }

    @Test
    void extensionsAndUnexpectedElements() {
        // unknown element at the end of an extensible SEQUENCE: INFO and skipped
        DecodeResult r = decode(EncodingRule.DER, "Ext", "30 08 02 01 01 80 01 FF 81 00");
        assertTrue(r.success(), r.diagnostics().toString());
        assertEquals(Severity.INFO, only(r, DiagnosticCode.DEC_UNKNOWN_EXTENSION).severity());
        assertEquals(Boolean.TRUE, ((Map<?, ?>) r.value()).get("b"));
        // same in a non-extensible type: error (strict) / warning (lenient)
        r = decode(EncodingRule.DER, "Closed", "30 05 02 01 01 81 00");
        Diagnostic e = only(r, DiagnosticCode.DEC_UNEXPECTED_ELEMENT);
        assertEquals(Severity.ERROR, e.severity());
        assertTrue(e.message().startsWith("Unexpected field"), e.message());
        r = decode(DecodeOptions.of(EncodingRule.DER).withMode(ValidationMode.LENIENT), "Closed", "30 05 02 01 01 81 00");
        assertTrue(r.success());
        assertEquals(BigInteger.ONE, ((Map<?, ?>) r.value()).get("a"));
    }

    @Test
    void derCanonicalChecksStrictAndLenient() {
        // BOOLEAN 0x01, non-minimal length, DEFAULT encoded, unsorted SET OF
        assertTrue(decode(EncodingRule.BER, "Flag", "01 01 01").success(), "BER allows any non-zero TRUE");
        Diagnostic e = only(decode(EncodingRule.DER, "Flag", "01 01 01"), DiagnosticCode.DEC_NON_CANONICAL);
        assertTrue(e.message().contains("0xFF"), e.message());
        only(decode(EncodingRule.DER, "Flag", "01 81 01 FF"), DiagnosticCode.DEC_NON_CANONICAL);
        only(decode(EncodingRule.DER, "UserMessage", "30 0B 02 02 30 39 81 02 4A 6F 83 01 01"), DiagnosticCode.DEC_NON_CANONICAL);
        only(decode(EncodingRule.DER, "Ints", "31 06 02 01 02 02 01 01"), DiagnosticCode.DEC_NON_CANONICAL);
        only(decode(EncodingRule.DER, "S", "31 06 81 01 FF 80 01 01"), DiagnosticCode.DEC_NON_CANONICAL);
        DecodeResult lenient = decode(DecodeOptions.of(EncodingRule.DER).withMode(ValidationMode.LENIENT), "Flag", "01 01 01");
        assertTrue(lenient.success());
        assertEquals(Severity.WARNING, lenient.diagnostics().all().get(0).severity());
        assertEquals(NodeStatus.WARNING, lenient.root().status());
    }

    @Test
    void berIndefiniteLengthAndSegmentedStrings() {
        DecodeResult r = decode(EncodingRule.BER, "Pair", "30 80 02 01 05 01 01 FF 00 00");
        assertTrue(r.success(), r.diagnostics().toString());
        assertEquals(10, r.root().totalLength());
        assertEquals(-1, r.root().contentLength());
        r = decode(EncodingRule.BER, "Octets", "24 80 04 02 01 02 24 80 04 01 03 00 00 00 00");
        assertTrue(r.success(), r.diagnostics().toString());
        assertArrayEquals(new byte[]{1, 2, 3}, (byte[]) r.value());
        only(decode(EncodingRule.DER, "Pair", "30 80 02 01 05 01 01 FF 00 00"), DiagnosticCode.DEC_NON_CANONICAL);
        only(decode(EncodingRule.BER, "Pair", "30 80 02 01 05 01 01 FF"), DiagnosticCode.DEC_TRUNCATED);
    }

    @Test
    void cerRoundTripOfLargeString() {
        byte[] big = new byte[2500];
        new Random(1).nextBytes(big);
        DiagnosticCollector d = new DiagnosticCollector();
        byte[] cer = new BerEncoder(EncodingRule.CER).encode(S.requireType("Octets").type(), big, EncodeOptions.of(EncodingRule.CER), d);
        DecodeResult r = new BerDecoder(EncodingRule.CER).decode(S.requireType("Octets").type(), cer, DecodeOptions.of(EncodingRule.CER));
        assertTrue(r.success(), r.diagnostics().toString());
        assertArrayEquals(big, (byte[]) r.value());
    }

    @Test
    void roundTripAllTypesWithAllRules() {
        Map<String, Object> v = map(
                "b", true, "i", new BigInteger("-123456789012345678901234567890"), "r", -2.75,
                "bits", BitString.fromBinary("1100101"), "o", new byte[]{0, 1, 2}, "n", Asn1Null.INSTANCE,
                "oid", ObjectIdentifier.parse("2.25.329800735698586629295641978511506172918"),
                "rel", ObjectIdentifier.parse("8571.3.2"), "e", "green", "u", "पुणे ✓", "p", "Hello World",
                "ia", "a@b.c", "bmp", "Ωmega", "uni", "𝄞 clef", "utc", "261219174954Z", "gt", "20261219174954.123Z",
                "seqof", List.of(BigInteger.ONE, BigInteger.TEN), "ch", new ChoiceValue("s", "x"),
                "any", new RawValue(Hex.decode("02 01 07")));
        for (EncodingRule rule : List.of(EncodingRule.BER, EncodingRule.DER, EncodingRule.CER)) {
            DiagnosticCollector d = new DiagnosticCollector();
            byte[] enc = new BerEncoder(rule).encode(S.requireType("Everything").type(), v, EncodeOptions.of(rule), d);
            assertFalse(d.hasErrors(), rule + ": " + d);
            DecodeResult r = new BerDecoder(rule).decode(S.requireType("Everything").type(), enc, DecodeOptions.of(rule));
            assertTrue(r.success(), rule + ": " + r.diagnostics());
            assertTrue(Values.deepEquals(v, r.value()), rule + " round trip: " + Values.toDisplay(r.value()));
        }
    }

    @Test
    void enumeratedUnknownValues() {
        DecodeResult r = decode(EncodingRule.DER, "Color", "0A 01 07");
        assertTrue(r.success(), r.diagnostics().toString());
        assertEquals("unknown(7)", r.value());
        only(decode(EncodingRule.DER, "Fixed", "0A 01 07"), DiagnosticCode.DEC_INVALID_VALUE);
    }

    @Test
    void constraintViolationIsAttachedToNode() {
        DecodeResult r = decode(EncodingRule.DER, "UserMessage", "30 0A 02 03 01 00 00 81 03 61 62 63");
        Diagnostic e = only(r, DiagnosticCode.VAL_VALUE_OUT_OF_RANGE);
        assertEquals("Value 65536 exceeds the permitted range (0..65535)", e.message());
        assertEquals(2, e.byteOffset(), "validator diagnostics get the field offset");
        assertEquals(NodeStatus.INVALID, r.root().find("$.userId").status());
        assertTrue(decode(DecodeOptions.of(EncodingRule.DER).withValidate(false), "UserMessage", "30 0A 02 03 01 00 00 81 03 61 62 63").success());
    }

    @Test
    void invalidPrimitiveContents() {
        only(decode(EncodingRule.DER, "Flag", "01 02 FF FF"), DiagnosticCode.DEC_INVALID_VALUE);
        Diagnostic e = only(decode(EncodingRule.BER, "Pair", "30 07 02 02 00 05 01 01 FF"), DiagnosticCode.DEC_INVALID_VALUE);
        assertTrue(e.message().contains("minimum number of octets"), e.message());
        only(decode(EncodingRule.DER, "Pair", "30 06 22 01 05 01 01 FF"), DiagnosticCode.DEC_FORM_MISMATCH);
    }

    @Test
    void depthLimitProtectsAgainstHostileInput() {
        StringBuilder hex = new StringBuilder();
        int depth = 40;
        for (int i = 0; i < depth; i++) hex.append(String.format("30 %02X ", 2 * (depth - 1 - i)));
        DecodeResult r = decode(DecodeOptions.of(EncodingRule.DER).withMaxDepth(20), "Deep", hex.toString());
        assertTrue(r.diagnostics().withCode(DiagnosticCode.DEC_DEPTH_EXCEEDED).size() >= 1, r.diagnostics().toString());
        assertTrue(decode(EncodingRule.DER, "Deep", hex.toString()).success());
    }

    @Test
    void traceRecordsSteps() {
        DecodeResult r = decode(DecodeOptions.of(EncodingRule.DER).withTrace(true), "Pair", "30 06 02 01 05 01 01 FF");
        assertEquals(3, r.trace().size(), r.trace().toString());
        assertTrue(r.trace().get(1).startsWith("0x0002 [UNIVERSAL 2] primitive len=1 -> $.a"), r.trace().get(1));
    }

    @Test
    void inspectorShowsStructureWithoutSchema() {
        // SEQUENCE { INTEGER 5, OCTET STRING containing SEQUENCE { BOOLEAN TRUE }, [3] 'hi' }
        DecodeResult r = TlvInspector.inspect(Hex.decode("30 0E 02 01 05 04 05 30 03 01 01 FF 83 02 68 69"));
        assertTrue(r.success(), r.diagnostics().toString());
        DecodedNode root = r.root();
        assertEquals("SEQUENCE", root.name());
        assertEquals(3, root.children().size());
        assertEquals(BigInteger.valueOf(5), root.children().get(0).value());
        DecodedNode octets = root.children().get(1);
        assertEquals("SEQUENCE", octets.children().get(0).name(), "encapsulated TLV is expanded");
        assertTrue(String.valueOf(root.children().get(2).value()).contains("\"hi\""));
        assertFalse(TlvInspector.inspect(Hex.decode("30 05 02 01")).success());
    }
}
