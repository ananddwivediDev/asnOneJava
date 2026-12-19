package com.asnone.compiler;

import com.asnone.core.constraint.Constraint;
import com.asnone.core.tag.Tag;
import com.asnone.core.tag.TaggingMode;
import com.asnone.core.type.*;
import com.asnone.core.value.BitString;
import com.asnone.core.value.ChoiceValue;
import com.asnone.core.value.ObjectIdentifier;
import com.asnone.diagnostics.Diagnostic;
import com.asnone.diagnostics.DiagnosticCode;
import com.asnone.diagnostics.DiagnosticCollector;
import org.junit.jupiter.api.Test;

import java.math.BigInteger;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class CompilerTest {

    private DiagnosticCollector d;

    private CompiledSchema compile(String text) {
        d = new DiagnosticCollector();
        return Asn1Compiler.compileText(text, "t.asn", d);
    }

    private static ConstructedType seq(CompiledSchema s, String name) {
        return (ConstructedType) s.requireType(name).type().builtin();
    }

    @Test
    void undefinedTypeWithSuggestion() {
        compile("M DEFINITIONS ::= BEGIN A ::= SEQUENCE { x Adress } Address ::= INTEGER END");
        Diagnostic e = d.withCode(DiagnosticCode.SEM_UNDEFINED_TYPE).get(0);
        assertEquals(1, e.location().line());
        assertTrue(e.message().contains("'Adress'"));
        assertEquals("Did you mean 'Address'?", e.suggestion());
    }

    @Test
    void duplicatesAreReported() {
        compile("""
                M DEFINITIONS ::= BEGIN
                A ::= INTEGER
                A ::= BOOLEAN
                B ::= SEQUENCE { x INTEGER, x BOOLEAN }
                C ::= ENUMERATED { a(1), b(1) }
                END
                M DEFINITIONS ::= BEGIN END
                """);
        assertEquals(1, d.withCode(DiagnosticCode.SEM_DUPLICATE_DEFINITION).size(), d.toString());
        assertEquals(1, d.withCode(DiagnosticCode.SEM_DUPLICATE_COMPONENT).size(), d.toString());
        assertEquals(1, d.withCode(DiagnosticCode.SEM_DUPLICATE_NAMED_ITEM).size(), d.toString());
        assertEquals(1, d.withCode(DiagnosticCode.SEM_DUPLICATE_MODULE).size(), d.toString());
    }

    @Test
    void importsAcrossModulesAndExportChecks() {
        CompiledSchema s = compile("""
                Base DEFINITIONS ::= BEGIN
                EXPORTS Shared, limit;
                Shared ::= UTF8String (SIZE (1..limit))
                Hidden ::= INTEGER
                limit INTEGER ::= 8
                END
                App DEFINITIONS ::= BEGIN
                IMPORTS Shared, limit, Hidden, Missing FROM Base Thing FROM Nowhere;
                Msg ::= SEQUENCE { s Shared, n INTEGER (0..limit) }
                END
                """);
        assertEquals(1, d.withCode(DiagnosticCode.SEM_NOT_EXPORTED).size(), d.toString());
        assertEquals(1, d.withCode(DiagnosticCode.SEM_IMPORT_NOT_FOUND).size(), d.toString());
        assertEquals(1, d.withCode(DiagnosticCode.SEM_UNKNOWN_MODULE).size(), d.toString());
        Component sComp = seq(s, "App.Msg").component("s").orElseThrow();
        ReferenceType ref = assertInstanceOf(ReferenceType.class, sComp.type());
        assertEquals("Base", ref.target().moduleName());
        Constraint.Size size = assertInstanceOf(Constraint.Size.class, sComp.type().effectiveConstraints().get(0));
        assertEquals("SIZE(1..8)", size.body(), "value reference resolved across modules");
    }

    @Test
    void automaticTagging() {
        CompiledSchema s = compile("""
                M DEFINITIONS AUTOMATIC TAGS ::= BEGIN
                S ::= SEQUENCE { a INTEGER, b C, c BOOLEAN OPTIONAL, ..., d NULL }
                C ::= CHOICE { x INTEGER, y BOOLEAN }
                T ::= SEQUENCE { a [5] INTEGER, b BOOLEAN }
                END
                """);
        assertFalse(d.hasErrors(), d.toString());
        List<Component> cs = seq(s, "S").components();
        for (int i = 0; i < cs.size(); i++) {
            TaggedType tt = assertInstanceOf(TaggedType.class, cs.get(i).type());
            assertEquals(Tag.context(i), tt.tag());
        }
        assertEquals(TaggingMode.IMPLICIT, ((TaggedType) cs.get(0).type()).mode());
        assertEquals(TaggingMode.EXPLICIT, ((TaggedType) cs.get(1).type()).mode(), "CHOICE gets an EXPLICIT automatic tag");
        assertTrue(cs.get(3).extensionAddition());
        // a type with any textual tag is not automatically tagged
        assertEquals(Tag.universal(1), Types.outermostTag(seq(s, "T").components().get(1).type()));
    }

    @Test
    void implicitOnChoiceBecomesExplicit() {
        CompiledSchema s = compile("""
                M DEFINITIONS IMPLICIT TAGS ::= BEGIN
                C ::= CHOICE { a [0] INTEGER, b [1] BOOLEAN }
                S ::= SEQUENCE { x [0] C, y [1] IMPLICIT C }
                END
                """);
        List<Component> cs = seq(s, "S").components();
        assertEquals(TaggingMode.EXPLICIT, ((TaggedType) cs.get(0).type()).mode());
        assertEquals(TaggingMode.EXPLICIT, ((TaggedType) cs.get(1).type()).mode());
        assertEquals(1, d.withCode(DiagnosticCode.SEM_IMPLICIT_ON_CHOICE).size(), "only the written IMPLICIT is warned");
    }

    @Test
    void enumeratedNumbering() {
        CompiledSchema s = compile("M DEFINITIONS ::= BEGIN E ::= ENUMERATED { a, b(0), c, ..., d, e(10), f } END");
        EnumeratedType e = (EnumeratedType) s.requireType("E").type();
        assertEquals("[a(1), b(0), c(2)]", e.rootItems().toString());
        assertEquals("[d(3), e(10), f(11)]", e.additionItems().toString());
        assertTrue(e.isExtensible());
    }

    @Test
    void defaultsAndValues() {
        CompiledSchema s = compile("""
                M DEFINITIONS AUTOMATIC TAGS ::= BEGIN
                S ::= SEQUENCE {
                    i INTEGER DEFAULT 7,
                    e ENUMERATED { low, high } DEFAULT high,
                    b BIT STRING { r(0), w(1), x(2) } DEFAULT { r, x },
                    o OCTET STRING DEFAULT 'CAFE'H,
                    n UTF8String DEFAULT name,
                    c CHOICE { p INTEGER, q BOOLEAN } DEFAULT q : TRUE,
                    s SEQUENCE { a INTEGER, z BOOLEAN OPTIONAL } DEFAULT { a 1 },
                    l SEQUENCE OF INTEGER DEFAULT { 1, 2, 3 }
                }
                name UTF8String ::= "anon"
                rsa OBJECT IDENTIFIER ::= { iso(1) member-body(2) us(840) rsadsi(113549) }
                rsaEnc OBJECT IDENTIFIER ::= { rsa 1 1 }
                END
                """);
        assertFalse(d.hasErrors(), d.toString());
        ConstructedType t = seq(s, "S");
        assertEquals(BigInteger.valueOf(7), t.component("i").get().defaultValue());
        assertEquals("high", t.component("e").get().defaultValue());
        assertEquals(BitString.fromBinary("101"), t.component("b").get().defaultValue());
        assertArrayEquals(new byte[]{(byte) 0xCA, (byte) 0xFE}, (byte[]) t.component("o").get().defaultValue());
        assertEquals("anon", t.component("n").get().defaultValue());
        assertEquals(new ChoiceValue("q", true), t.component("c").get().defaultValue());
        Map<String, Object> sv = new LinkedHashMap<>();
        sv.put("a", BigInteger.ONE);
        assertEquals(sv, t.component("s").get().defaultValue());
        assertEquals(List.of(BigInteger.ONE, BigInteger.TWO, BigInteger.valueOf(3)), t.component("l").get().defaultValue());
        assertEquals(ObjectIdentifier.parse("1.2.840.113549.1.1"), s.findValue("rsaEnc").get().value());
    }

    @Test
    void invalidDefaultAndConstraints() {
        compile("""
                M DEFINITIONS ::= BEGIN
                S ::= SEQUENCE {
                    a INTEGER DEFAULT TRUE,
                    b UTF8String (0..5),
                    c INTEGER (10..1),
                    d BOOLEAN (SIZE (1)),
                    e INTEGER (FROM ("a"))
                }
                END
                """);
        assertEquals(1, d.withCode(DiagnosticCode.SEM_INVALID_DEFAULT).size(), d.toString());
        assertEquals(4, d.withCode(DiagnosticCode.SEM_INVALID_CONSTRAINT).size(), d.toString());
        assertTrue(d.withCode(DiagnosticCode.SEM_INVALID_CONSTRAINT).get(0).suggestion().contains("SIZE"));
    }

    @Test
    void circularDefinitionIsRejectedButRecursionThroughComponentsIsFine() {
        CompiledSchema s = compile("""
                M DEFINITIONS ::= BEGIN
                A ::= B
                B ::= [0] A
                Tree ::= SEQUENCE { value INTEGER, children SEQUENCE OF Tree OPTIONAL, left Tree OPTIONAL }
                END
                """);
        // the first member of the cycle that is checked is reported and broken; the cycle is then gone
        assertTrue(d.withCode(DiagnosticCode.SEM_CIRCULAR_DEFINITION).size() >= 1, d.toString());
        assertTrue(d.withCode(DiagnosticCode.SEM_CIRCULAR_DEFINITION).get(0).message().contains("->"));
        ConstructedType tree = seq(s, "Tree");
        assertTrue(s.requireType("Tree") == ((ReferenceType) tree.component("left").get().type()).target(), "recursive reference links to itself");
    }

    @Test
    void tagDistinctnessRules() {
        compile("""
                M DEFINITIONS ::= BEGIN
                C ::= CHOICE { a INTEGER, b INTEGER }
                S ::= SET { a INTEGER, b INTEGER }
                Q ::= SEQUENCE { a INTEGER OPTIONAL, b INTEGER }
                OkQ ::= SEQUENCE { a [0] INTEGER OPTIONAL, b INTEGER }
                NestedChoice ::= CHOICE { x INTEGER, y Inner }
                Inner ::= CHOICE { z INTEGER, w BOOLEAN }
                END
                """);
        assertEquals(3, d.withCode(DiagnosticCode.SEM_DUPLICATE_TAG).size(), d.toString());
        assertEquals(1, d.withCode(DiagnosticCode.SEM_AMBIGUOUS_TAGS).size(), d.toString());
    }

    @Test
    void componentsOfExpandsRootComponents() {
        CompiledSchema s = compile("""
                M DEFINITIONS AUTOMATIC TAGS ::= BEGIN
                Header ::= SEQUENCE { id INTEGER, ts GeneralizedTime OPTIONAL, ..., ext BOOLEAN }
                Msg ::= SEQUENCE { COMPONENTS OF Header, body OCTET STRING }
                Bad ::= SEQUENCE { COMPONENTS OF INTEGER }
                END
                """);
        assertEquals(1, d.withCode(DiagnosticCode.SEM_INVALID_COMPONENTS_OF).size(), d.toString());
        ConstructedType m = seq(s, "Msg");
        assertEquals(List.of("id", "ts", "body"), m.components().stream().map(Component::name).toList());
        assertEquals(Tag.context(2), Types.outermostTag(m.components().get(2).type()), "auto tags applied after COMPONENTS OF");
    }

    @Test
    void extensibilityImplied() {
        CompiledSchema s = compile("M DEFINITIONS EXTENSIBILITY IMPLIED ::= BEGIN S ::= SEQUENCE { a INTEGER } E ::= ENUMERATED { x } END");
        assertTrue(seq(s, "S").isExtensible());
        assertTrue(((EnumeratedType) s.requireType("E").type()).isExtensible());
    }

    @Test
    void sampleSpecCompilesCleanly() throws Exception {
        String text = java.nio.file.Files.readString(java.nio.file.Path.of(locateSample("user-message.asn")));
        CompiledSchema s = compile(text);
        assertFalse(d.hasErrors(), d.toString());
        assertEquals(5, s.allTypes().size());
    }

    static String locateSample(String name) {
        for (String p : new String[]{"samples/" + name, "../samples/" + name, "../../samples/" + name}) {
            if (java.nio.file.Files.exists(java.nio.file.Path.of(p))) return p;
        }
        throw new IllegalStateException("sample " + name + " not found from " + java.nio.file.Path.of("").toAbsolutePath());
    }
}
