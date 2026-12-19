package com.asnone.diagnostics;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class DiagnosticsTest {

    @Test
    void builderDerivesFieldNameFromPath() {
        Diagnostic d = Diagnostic.builder(DiagnosticCode.VAL_MISSING_MANDATORY).path("$.userDetails.userId").build();
        assertEquals("userId", d.fieldName());
        assertEquals(Severity.ERROR, d.severity());
        assertEquals("Missing mandatory field", d.message(), "title is the default message");
    }

    @Test
    void formatContainsCodePathOffsetExpectedActual() {
        Diagnostic d = Diagnostic.builder(DiagnosticCode.DEC_TAG_MISMATCH).path("$.a").offset(0x12)
                .message("Invalid tag").expected("[1]").actual("[UNIVERSAL 2]").suggestion("fix it").build();
        String s = d.format();
        assertTrue(s.contains("ASN-DEC-003"), s);
        assertTrue(s.contains("[$.a]"), s);
        assertTrue(s.contains("@0x0012"), s);
        assertTrue(s.contains("expected: [1], actual: [UNIVERSAL 2]"), s);
        assertTrue(s.contains("-> fix it"), s);
    }

    @Test
    void collectorCountsAndListeners() {
        List<Diagnostic> seen = new ArrayList<>();
        DiagnosticCollector c = new DiagnosticCollector().addListener(seen::add);
        c.report(DiagnosticCode.DEC_UNKNOWN_EXTENSION, "info");
        c.report(Diagnostic.builder(DiagnosticCode.DEC_NON_CANONICAL).severity(Severity.WARNING).build());
        assertFalse(c.hasErrors());
        c.report(DiagnosticCode.DEC_TRUNCATED, "boom");
        assertTrue(c.hasErrors());
        assertEquals(3, seen.size());
        assertEquals(1, c.errors().size());
        assertEquals(1, c.warnings().size());
    }

    @Test
    void errorLimit() {
        DiagnosticCollector c = new DiagnosticCollector(2);
        c.report(DiagnosticCode.DEC_TRUNCATED, "1");
        assertFalse(c.limitReached());
        c.report(DiagnosticCode.DEC_TRUNCATED, "2");
        assertTrue(c.limitReached());
    }

    @Test
    void exceptionTypeFollowsCategory() {
        DiagnosticCollector c = new DiagnosticCollector();
        c.report(DiagnosticCode.SYN_UNEXPECTED_TOKEN, "bad");
        Asn1Exception e = assertThrows(Asn1Exception.class, () -> c.throwIfErrors("Parsing"));
        assertInstanceOf(Asn1SyntaxException.class, e);
        assertEquals(DiagnosticCode.SYN_UNEXPECTED_TOKEN, e.primary().code());
        assertTrue(e.getMessage().contains("ASN-SYN-001"));

        assertInstanceOf(Asn1DecodingException.class, Asn1Exception.of("x",
                List.of(Diagnostic.builder(DiagnosticCode.DEC_TRUNCATED).build())));
        assertInstanceOf(Asn1ValidationException.class, Asn1Exception.of("x",
                List.of(Diagnostic.builder(DiagnosticCode.VAL_SIZE_VIOLATION).build())));
    }

    @Test
    void reportExportsJsonMarkdownAndText() {
        DiagnosticCollector c = new DiagnosticCollector();
        c.report(Diagnostic.builder(DiagnosticCode.VAL_VALUE_OUT_OF_RANGE).path("$.age")
                .message("Value 500 exceeds the permitted range (0..255)").expected("(0..255)").actual("500")
                .location(new SourceLocation("a.asn", 3, 7)).build());
        DiagnosticReport r = c.toReport("Test \"report\"");
        String json = r.toJson();
        assertTrue(json.startsWith("{\"title\":\"Test \\\"report\\\"\""), json);
        assertTrue(json.contains("\"code\":\"ASN-VAL-004\""), json);
        assertTrue(json.contains("\"line\":3"), json);
        assertTrue(r.toMarkdown().contains("| ERROR | ASN-VAL-004 | $.age |"));
        assertTrue(r.toText().contains("error=1"));
    }

    @Test
    void allCodesHaveUniqueIds() {
        java.util.Set<String> ids = new java.util.HashSet<>();
        for (DiagnosticCode c : DiagnosticCode.values()) assertTrue(ids.add(c.id()), "duplicate id " + c.id());
    }
}
