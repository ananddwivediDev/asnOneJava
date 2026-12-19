package com.asnone.validation;

import com.asnone.compiler.Asn1Compiler;
import com.asnone.core.codec.ValidationMode;
import com.asnone.core.type.Asn1Type;
import com.asnone.core.type.CompiledSchema;
import com.asnone.core.value.BitString;
import com.asnone.core.value.ChoiceValue;
import com.asnone.diagnostics.Diagnostic;
import com.asnone.diagnostics.DiagnosticCode;
import com.asnone.diagnostics.DiagnosticCollector;
import com.asnone.diagnostics.Severity;
import org.junit.jupiter.api.Test;

import java.math.BigInteger;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class ValidatorTest {

    private static final CompiledSchema S;

    static {
        DiagnosticCollector d = new DiagnosticCollector();
        S = Asn1Compiler.compileText("""
                V DEFINITIONS AUTOMATIC TAGS ::= BEGIN
                Msg ::= SEQUENCE {
                    userDetails  User,
                    level        INTEGER (0..255),
                    code         PrintableString (SIZE (2..4)),
                    tags         SEQUENCE SIZE (1..3) OF IA5String,
                    lower        IA5String (FROM ("a".."z")) OPTIONAL,
                    color        Color OPTIONAL,
                    pick         Pick OPTIONAL,
                    ext          INTEGER (0..10, ...) OPTIONAL,
                    ratio        REAL (0.0..1.0) OPTIONAL,
                    bits         BIT STRING (SIZE (8)) OPTIONAL,
                    digits       NumericString OPTIONAL,
                    when         UTCTime OPTIONAL,
                    either       INTEGER (1 | 3 | 5..7) OPTIONAL,
                    notZero      INTEGER (MIN..MAX EXCEPT 0) OPTIONAL
                }
                User ::= SEQUENCE { userId INTEGER, name UTF8String OPTIONAL }
                Color ::= ENUMERATED { red, green }
                Pick ::= CHOICE { a INTEGER, b BOOLEAN }
                END
                """, "v.asn", d);
        if (d.hasErrors()) throw new IllegalStateException(d.toString());
    }

    private static Map<String, Object> validMsg() {
        Map<String, Object> user = new LinkedHashMap<>();
        user.put("userId", BigInteger.ONE);
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("userDetails", user);
        m.put("level", BigInteger.valueOf(10));
        m.put("code", "AB");
        m.put("tags", List.of("x"));
        return m;
    }

    private static DiagnosticCollector validate(Object v, ValidationMode mode) {
        Asn1Type t = S.requireType("Msg").type();
        DiagnosticCollector d = new DiagnosticCollector();
        new ValueValidator(mode).validate(t, v, d);
        return d;
    }

    private static Diagnostic only(DiagnosticCollector d, DiagnosticCode code) {
        List<Diagnostic> l = d.withCode(code);
        assertEquals(1, l.size(), "expected one " + code + " in:\n" + d);
        return l.get(0);
    }

    @Test
    void validValuePasses() {
        DiagnosticCollector d = validate(validMsg(), ValidationMode.STRICT);
        assertTrue(d.isEmpty(), d.toString());
    }

    @Test
    void missingMandatoryNestedField() {
        Map<String, Object> m = validMsg();
        ((Map<String, Object>) m.get("userDetails")).remove("userId");
        Diagnostic e = only(validate(m, ValidationMode.STRICT), DiagnosticCode.VAL_MISSING_MANDATORY);
        assertEquals("$.userDetails.userId", e.path());
        assertEquals("userId", e.fieldName());
        assertTrue(e.message().startsWith("Missing mandatory field: $.userDetails.userId"), e.message());
    }

    @Test
    void integerOutOfRangeMessage() {
        Map<String, Object> m = validMsg();
        m.put("level", BigInteger.valueOf(500));
        Diagnostic e = only(validate(m, ValidationMode.STRICT), DiagnosticCode.VAL_VALUE_OUT_OF_RANGE);
        assertEquals("Value 500 exceeds the permitted range (0..255)", e.message());
        assertEquals("(0..255)", e.expected());
        assertEquals("500", e.actual());
    }

    @Test
    void unexpectedFieldStrictVsLenient() {
        Map<String, Object> m = validMsg();
        m.put("unknownField", 1);
        Diagnostic strict = only(validate(m, ValidationMode.STRICT), DiagnosticCode.VAL_UNEXPECTED_FIELD);
        assertEquals(Severity.ERROR, strict.severity());
        assertTrue(strict.message().contains("'unknownField' is not defined in the ASN.1 specification"));
        Diagnostic lenient = only(validate(m, ValidationMode.LENIENT), DiagnosticCode.VAL_UNEXPECTED_FIELD);
        assertEquals(Severity.WARNING, lenient.severity());
    }

    @Test
    void sizeAndAlphabetConstraints() {
        Map<String, Object> m = validMsg();
        m.put("code", "ABCDE");
        m.put("tags", List.of());
        m.put("lower", "abcD");
        m.put("digits", "12a");
        DiagnosticCollector d = validate(m, ValidationMode.STRICT);
        assertEquals(2, d.withCode(DiagnosticCode.VAL_SIZE_VIOLATION).size(), d.toString());
        assertTrue(d.withCode(DiagnosticCode.VAL_SIZE_VIOLATION).get(0).message().contains("Size 5 characters"));
        List<Diagnostic> alpha = d.withCode(DiagnosticCode.VAL_ALPHABET_VIOLATION);
        assertEquals(2, alpha.size(), d.toString());
        assertTrue(alpha.stream().anyMatch(x -> x.message().contains("'D'") && x.message().contains("index 3")), d.toString());
        assertTrue(alpha.stream().anyMatch(x -> x.path().equals("$.digits")), d.toString());
    }

    @Test
    void enumerationChoiceAndTypeMismatch() {
        Map<String, Object> m = validMsg();
        m.put("color", "blue");
        m.put("pick", new ChoiceValue("c", 1));
        m.put("level", "ten");
        DiagnosticCollector d = validate(m, ValidationMode.STRICT);
        only(d, DiagnosticCode.VAL_INVALID_ENUMERATION);
        only(d, DiagnosticCode.VAL_INVALID_CHOICE);
        Diagnostic tm = only(d, DiagnosticCode.VAL_TYPE_MISMATCH);
        assertEquals("$.level", tm.path());
    }

    @Test
    void extensibleConstraintGivesInfoOnly() {
        Map<String, Object> m = validMsg();
        m.put("ext", BigInteger.valueOf(99));
        DiagnosticCollector d = validate(m, ValidationMode.STRICT);
        assertFalse(d.hasErrors(), d.toString());
        assertEquals(Severity.INFO, only(d, DiagnosticCode.VAL_EXTENSION_VALUE).severity());
    }

    @Test
    void unionsExceptRealsBitsAndTimes() {
        Map<String, Object> m = validMsg();
        m.put("either", BigInteger.valueOf(4));
        m.put("notZero", BigInteger.ZERO);
        m.put("ratio", 1.5);
        m.put("bits", BitString.fromBinary("101"));
        m.put("when", "991340");
        DiagnosticCollector d = validate(m, ValidationMode.STRICT);
        assertTrue(d.all().stream().anyMatch(x -> x.path().equals("$.either")), d.toString());
        assertTrue(d.all().stream().anyMatch(x -> x.path().equals("$.notZero")), d.toString());
        assertTrue(d.all().stream().anyMatch(x -> x.path().equals("$.ratio")), d.toString());
        assertTrue(d.withCode(DiagnosticCode.VAL_SIZE_VIOLATION).get(0).message().contains("3 bits"), d.toString());
        assertEquals("$.when", only(d, DiagnosticCode.VAL_INVALID_FORMAT).path());

        m.put("either", BigInteger.valueOf(6));
        m.put("notZero", BigInteger.TEN);
        m.put("ratio", 0.25);
        m.remove("bits");
        m.remove("when");
        assertTrue(validate(m, ValidationMode.STRICT).isEmpty());
    }

    @Test
    void customRulePlugin() {
        ValueValidator v = new ValueValidator(ValidationMode.STRICT).withRule((type, value, path, diag) -> {
            if ("$.code".equals(path) && "XX".equals(value)) {
                diag.report(Diagnostic.builder(DiagnosticCode.VAL_CONSTRAINT_VIOLATION).path(path).message("XX is reserved").build());
            }
        });
        Map<String, Object> m = validMsg();
        m.put("code", "XX");
        DiagnosticCollector d = new DiagnosticCollector();
        assertFalse(v.validate(S.requireType("Msg").type(), m, d));
        assertEquals("XX is reserved", d.errors().get(0).message());
    }
}
