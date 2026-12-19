package com.asnone.testsuite;

import com.asnone.cli.Asn1Cli;
import com.asnone.core.codec.DecodeOptions;
import com.asnone.core.codec.EncodingRule;
import com.asnone.core.codec.ValidationMode;
import com.asnone.core.tree.DecodeResult;
import com.asnone.core.tree.DecodedNode;
import com.asnone.core.value.ChoiceValue;
import com.asnone.core.value.Hex;
import com.asnone.core.value.Values;
import com.asnone.diagnostics.DiagnosticCode;
import com.asnone.diagnostics.DiagnosticCollector;
import com.asnone.toolkit.Asn1Toolkit;
import com.asnone.toolkit.EncodeResult;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class IntegrationTest {

    static byte[] resource(String name) {
        try (InputStream in = IntegrationTest.class.getResourceAsStream("/" + name)) {
            if (in == null) throw new IllegalStateException("missing test resource " + name);
            return in.readAllBytes();
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    static String text(String name) {
        return new String(resource(name), StandardCharsets.UTF_8);
    }

    static Asn1Toolkit userToolkit() {
        Asn1Toolkit tk = Asn1Toolkit.fromText(text("specs/user-message.asn"), "user-message.asn");
        assertTrue(tk.specificationValid(), tk.compileDiagnostics().toString());
        return tk;
    }

    // ------------------------------------------------------------------ sample specification

    @Test
    void sampleRoundTripsWithEveryRule() {
        Asn1Toolkit tk = userToolkit();
        String json = text("specs/user-message.json");
        for (EncodingRule rule : List.of(EncodingRule.BER, EncodingRule.DER, EncodingRule.CER)) {
            EncodeResult enc = tk.encodeJson("UserMessage", json, rule);
            assertTrue(enc.success(), rule + ": " + enc.diagnostics());
            DecodeResult dec = tk.decode("UserMessage", enc.bytes(), DecodeOptions.of(rule));
            assertTrue(dec.success(), rule + ": " + dec.diagnostics());
            Map<?, ?> v = (Map<?, ?>) dec.value();
            assertEquals("john@example.com", v.get("email"));
            assertEquals(new ChoiceValue("phone", "919876543210"), v.get("contact"));
            assertEquals("IN", ((Map<?, ?>) v.get("userAddress")).get("country"), "DEFAULT applied");
            assertEquals("UserMessage", dec.root().typeName());
        }
    }

    @Test
    void compareShowsDifferentEncodings() {
        Asn1Toolkit tk = userToolkit();
        DiagnosticCollector d = new DiagnosticCollector();
        Object v = tk.jsonToValue("UserMessage", text("specs/user-message.json"), d);
        assertFalse(d.hasErrors(), d.toString());
        var out = tk.compare("UserMessage", v, List.of(EncodingRule.BER, EncodingRule.DER, EncodingRule.CER, EncodingRule.PER_ALIGNED));
        assertArrayEquals(out.get(EncodingRule.BER).bytes(), out.get(EncodingRule.DER).bytes(),
                "for this value BER (definite lengths, no defaults given) equals DER");
        assertEquals((byte) 0x80, out.get(EncodingRule.CER).bytes()[1], "CER uses indefinite length");
        assertFalse(out.get(EncodingRule.PER_ALIGNED).success());
        assertEquals(DiagnosticCode.ENC_UNSUPPORTED_RULE, out.get(EncodingRule.PER_ALIGNED).diagnostics().errors().get(0).code());
    }

    @Test
    void jsonValidationErrorsArePrecise() {
        Asn1Toolkit tk = userToolkit();
        DiagnosticCollector d = tk.validateJson("UserMessage", """
                {"userId": 1, "userName": "00", "age": 500, "priority": "urgent",
                 "userAddress": {"city": ""}, "unknownField": 1, "roles": ["ok", "no_underscore"]}
                """, ValidationMode.STRICT);
        assertTrue(d.withCode(DiagnosticCode.ENC_UNKNOWN_FIELD).get(0).path().equals("$.unknownField"), d.toString());
        assertTrue(d.withCode(DiagnosticCode.ENC_INVALID_VALUE).get(0).message().contains("'urgent'"), d.toString());
        EncodeResult r = tk.encodeJson("UserMessage", """
                {"userId": 1, "userName": "00", "age": 500, "userAddress": {"city": ""}, "roles": ["no_underscore"]}
                """, EncodingRule.DER);
        assertFalse(r.success());
        assertEquals("Value 500 exceeds the permitted range (0..150)", r.diagnostics().withCode(DiagnosticCode.VAL_VALUE_OUT_OF_RANGE).get(0).message());
        assertEquals("$.userAddress.city", r.diagnostics().withCode(DiagnosticCode.VAL_SIZE_VIOLATION).get(0).path());
        assertEquals("$.roles[0]", r.diagnostics().withCode(DiagnosticCode.VAL_ALPHABET_VIOLATION).get(0).path());
    }

    @Test
    void describeTypesForUi() {
        Map<String, Object> m = userToolkit().describeType("UserMessage");
        Map<?, ?> type = (Map<?, ?>) m.get("type");
        assertEquals("TAGGED", type.get("category"));
        assertEquals("APPLICATION", type.get("tagClass"));
        List<?> comps = (List<?>) ((Map<?, ?>) type.get("base")).get("components");
        assertEquals(9, comps.size());
        assertEquals("DEFAULT", ((Map<?, ?>) comps.get(4)).get("presence"));
    }

    // ------------------------------------------------------------------ interoperability with OpenSSL

    @Test
    void decodesOpenSslCertificateAndReEncodesIdentically() {
        Asn1Toolkit tk = Asn1Toolkit.fromText(text("specs/pkix-subset.asn"), "pkix-subset.asn");
        assertTrue(tk.specificationValid(), tk.compileDiagnostics().toString());
        byte[] cert = resource("vectors/ec-selfsigned.cer");
        DecodeResult r = tk.decode("Certificate", cert, DecodeOptions.of(EncodingRule.DER));
        assertTrue(r.success(), r.diagnostics().toString());
        assertEquals(cert.length, r.bytesConsumed());
        Map<?, ?> tbs = (Map<?, ?>) ((Map<?, ?>) r.value()).get("tbsCertificate");
        assertEquals(java.math.BigInteger.TWO, tbs.get("version"), "v3 certificate");
        Map<?, ?> alg = (Map<?, ?>) tbs.get("signature");
        assertEquals("1.2.840.10045.4.3.2", alg.get("algorithm").toString(), "ecdsa-with-SHA256");
        DecodedNode subject = r.root().find("$.tbsCertificate.subject");
        assertNotNull(subject);
        assertEquals(140, subject.offset(), "offset matches 'openssl asn1parse'");

        EncodeResult again = tk.encode("Certificate", r.value(), EncodingRule.DER);
        assertTrue(again.success(), again.diagnostics().toString());
        assertEquals(Hex.encode(cert), Hex.encode(again.bytes()), "DER re-encoding must be byte-identical");
    }

    @Test
    void certificateWithStrayByteIsRejected() {
        Asn1Toolkit tk = Asn1Toolkit.fromText(text("specs/pkix-subset.asn"), "pkix-subset.asn");
        byte[] cert = resource("vectors/ec-selfsigned.cer").clone();
        cert[3] = (byte) (cert[3] + 1); // outer length one larger than the data
        DecodeResult r = tk.decode("Certificate", cert, DecodeOptions.of(EncodingRule.DER));
        assertFalse(r.success());
        assertEquals(DiagnosticCode.DEC_INVALID_LENGTH, r.diagnostics().errors().get(0).code());
    }

    // ------------------------------------------------------------------ CLI

    private static String[] run(String... args) {
        ByteArrayOutputStream out = new ByteArrayOutputStream(), err = new ByteArrayOutputStream();
        int rc = new Asn1Cli(new PrintStream(out, true, StandardCharsets.UTF_8), new PrintStream(err, true, StandardCharsets.UTF_8)).run(args);
        return new String[]{String.valueOf(rc), out.toString(StandardCharsets.UTF_8), err.toString(StandardCharsets.UTF_8)};
    }

    @Test
    void cliEndToEnd() throws IOException {
        Path dir = Files.createTempDirectory("asn1cli");
        Path spec = dir.resolve("user-message.asn");
        Files.write(spec, resource("specs/user-message.asn"));
        Path json = dir.resolve("v.json");
        Files.write(json, resource("specs/user-message.json"));
        Path der = dir.resolve("msg.der");

        String[] r = run("compile", spec.toString());
        assertEquals("0", r[0], r[2]);
        assertTrue(r[1].contains("OK: specification compiled"), r[1]);

        r = run("encode", spec.toString(), "--type", "UserMessage", "--value", json.toString(), "--out", der.toString());
        assertEquals("0", r[0], r[2]);
        assertTrue(Files.size(der) > 50);

        r = run("decode", spec.toString(), "--type", "UserMessage", "--in", der.toString(), "--json");
        assertEquals("0", r[0], r[2]);
        assertTrue(r[1].contains("\"success\": true"), r[1]);

        r = run("validate", spec.toString(), "--type", "UserMessage", "--value", "{\"userId\": 1}");
        assertEquals("1", r[0]);
        assertTrue(r[2].contains("Missing mandatory field: $.userName"), r[2]);

        Path report = dir.resolve("report.json");
        r = run("decode", spec.toString(), "--type", "UserMessage", "--hex", "61 03 02 01 01", "--report", report.toString());
        assertEquals("1", r[0]);
        assertTrue(Files.readString(report).contains("ASN-DEC-004"));

        r = run("inspect", "--hex", "30 06 02 01 05 01 01 FF");
        assertEquals("0", r[0], r[2]);
        assertTrue(r[1].contains("Value: 5"), r[1]);

        r = run("compare", spec.toString(), "--type", "UserMessage", "--value", json.toString());
        assertEquals("0", r[0], r[2]);
        assertTrue(r[1].contains("CER"), r[1]);

        assertEquals("0", run("rules")[0]);
        assertEquals("2", run("encode", spec.toString())[0], "missing --type is a usage error");
        assertEquals("2", run("frobnicate")[0]);
    }

    @Test
    void specificationErrorsViaToolkit() {
        Asn1Toolkit tk = Asn1Toolkit.fromText("Broken DEFINITIONS ::= BEGIN A ::= SEQUENCE { x Missing } END", "b.asn");
        assertFalse(tk.specificationValid());
        assertEquals(DiagnosticCode.SEM_UNDEFINED_TYPE, tk.compileDiagnostics().errors().get(0).code());
        assertFalse(Values.deepEquals(null, 1));
    }
}
