package com.asnone.parser;

import com.asnone.core.tag.ModuleTagDefault;
import com.asnone.core.tag.TagClass;
import com.asnone.core.tag.TaggingMode;
import com.asnone.core.type.TypeKind;
import com.asnone.diagnostics.Diagnostic;
import com.asnone.diagnostics.DiagnosticCode;
import com.asnone.diagnostics.DiagnosticCollector;
import com.asnone.parser.ast.Ast;
import com.asnone.parser.lexer.Lexer;
import com.asnone.parser.lexer.Token;
import com.asnone.parser.lexer.TokenType;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ParserTest {

    private static List<Ast.ModuleNode> parse(String text, DiagnosticCollector d) {
        return Asn1Parser.parse(text, "test.asn", d);
    }

    private static Ast.TypeNode typeOf(Ast.ModuleNode m, String name) {
        return m.assignments().stream().filter(a -> a.name().equals(name)).map(a -> ((Ast.TypeAssignment) a).type())
                .findFirst().orElseThrow();
    }

    // ------------------------------------------------------------------ lexer

    @Test
    void lexerHandlesCommentsRangesAndLiterals() {
        DiagnosticCollector d = new DiagnosticCollector();
        String src = "A -- comment -- ::= /* nested /* block */ */ INTEGER (0..255) -- to eol\n" +
                "x '0101'B 'A0'H \"say \"\"hi\"\"\" 3.5 1e3 my-name";
        List<Token> t = new Lexer(src, "t", d).tokenize();
        assertTrue(d.isEmpty(), d.toString());
        assertEquals(List.of("A", "::=", "INTEGER", "(", "0", "..", "255", ")", "x", "0101", "A0", "say \"hi\"", "3.5", "1e3", "my-name", ""),
                t.stream().map(Token::text).toList());
        assertEquals(TokenType.BSTRING, t.get(9).type());
        assertEquals(TokenType.HSTRING, t.get(10).type());
        assertEquals(TokenType.REAL, t.get(12).type());
        assertEquals(2, t.get(8).location().line());
    }

    @Test
    void lexerReportsBadLiteralsWithPosition() {
        DiagnosticCollector d = new DiagnosticCollector();
        new Lexer("A ::= '012'B\n  \"open", "t", d).tokenize();
        assertEquals(2, d.errors().size(), d.toString());
        Diagnostic bad = d.withCode(DiagnosticCode.SYN_INVALID_LITERAL).get(0);
        assertEquals(1, bad.location().line());
        assertEquals(7, bad.location().column());
        assertEquals(2, d.withCode(DiagnosticCode.SYN_UNTERMINATED_STRING).get(0).location().line());
    }

    // ------------------------------------------------------------------ parser

    @Test
    void parsesModuleHeaderExportsImports() {
        DiagnosticCollector d = new DiagnosticCollector();
        var ms = parse("""
                M1 { iso(1) 2 3 } DEFINITIONS AUTOMATIC TAGS EXTENSIBILITY IMPLIED ::= BEGIN
                EXPORTS A, b;
                IMPORTS X, y FROM Other { 1 2 } Z FROM Third;
                A ::= INTEGER
                b INTEGER ::= 5
                END
                """, d);
        assertTrue(d.isEmpty(), d.toString());
        Ast.ModuleNode m = ms.get(0);
        assertEquals("M1", m.name());
        assertEquals(ModuleTagDefault.AUTOMATIC, m.tagDefault());
        assertTrue(m.extensibilityImplied());
        assertEquals(List.of("A", "b"), m.exports());
        assertEquals(2, m.imports().size());
        assertEquals(List.of("X", "y"), m.imports().get(0).symbols());
        assertEquals("Third", m.imports().get(1).moduleName());
        assertInstanceOf(Ast.ValueAssignment.class, m.assignments().get(1));
    }

    @Test
    void parsesAllTypeForms() {
        DiagnosticCollector d = new DiagnosticCollector();
        var m = parse("""
                T DEFINITIONS ::= BEGIN
                S ::= [APPLICATION 5] IMPLICIT SEQUENCE {
                    a INTEGER { low(0), high(10) } (0..10, ...),
                    b [0] EXPLICIT BOOLEAN OPTIONAL,
                    c BIT STRING { r(0), w(1) } DEFAULT { r },
                    d SEQUENCE SIZE (1..5) OF item UTF8String (SIZE (1..20)),
                    e SET OF OBJECT IDENTIFIER,
                    f CHOICE { x NULL, y REAL },
                    g ENUMERATED { red, green(5), ..., blue },
                    ...,
                    [[ i IA5String (FROM ("a".."z")) ]],
                    ...,
                    j Other.Type
                }
                END
                """, d).get(0);
        assertTrue(d.isEmpty(), d.toString());
        Ast.TypeNode s = typeOf(m, "S");
        assertEquals(Ast.Form.TAGGED, s.form);
        assertEquals(TagClass.APPLICATION, s.tag.tagClass());
        assertEquals(TaggingMode.IMPLICIT, s.tag.mode());
        Ast.TypeNode seq = s.base;
        assertEquals(Ast.Form.SEQUENCE, seq.form);
        assertTrue(seq.extensible);
        assertEquals(List.of("a", "b", "c", "d", "e", "f", "g", "i", "j"), seq.components.stream().map(Ast.ComponentNode::name).toList());
        assertTrue(seq.components.get(7).extensionAddition(), "version bracket content is an extension");
        assertFalse(seq.components.get(8).extensionAddition(), "after the second ... we are back in the root");
        assertInstanceOf(Ast.CExtensible.class, seq.components.get(0).type().constraints.get(0));
        assertEquals(Ast.Form.SEQUENCE_OF, seq.components.get(3).type().form);
        assertEquals("item", seq.components.get(3).type().elementName);
        assertInstanceOf(Ast.CSize.class, seq.components.get(3).type().constraints.get(0));
        Ast.TypeNode g = seq.components.get(6).type();
        assertEquals(2, g.namedNumbers.size());
        assertEquals(1, g.enumAdditions.size());
        assertEquals("Other", seq.components.get(8).type().refModule);
        assertEquals(TypeKind.REAL, seq.components.get(5).type().components.get(1).type().builtinKind);
    }

    @Test
    void parsesValues() {
        DiagnosticCollector d = new DiagnosticCollector();
        var m = parse("""
                V DEFINITIONS ::= BEGIN
                oid OBJECT IDENTIFIER ::= { iso(1) member-body(2) 840 113549 }
                neg INTEGER ::= -5
                r REAL ::= { mantissa 314, base 10, exponent -2 }
                seq S ::= { a 1, b { x TRUE }, c alt : NULL }
                END
                """, d).get(0);
        assertTrue(d.isEmpty(), d.toString());
        Ast.ValueAssignment oid = (Ast.ValueAssignment) m.assignments().get(0);
        Ast.VBraced br = assertInstanceOf(Ast.VBraced.class, oid.value());
        assertEquals(1, br.elements().size());
        assertEquals(4, br.elements().get(0).size());
        assertInstanceOf(Ast.VNamedNumber.class, br.elements().get(0).get(0));
        assertEquals("-5", ((Ast.ValueAssignment) m.assignments().get(1)).value().toString());
        Ast.VBraced seq = (Ast.VBraced) ((Ast.ValueAssignment) m.assignments().get(3)).value();
        assertInstanceOf(Ast.VChoice.class, seq.elements().get(2).get(1));
    }

    @Test
    void syntaxErrorHasLineColumnAndParsingRecovers() {
        DiagnosticCollector d = new DiagnosticCollector();
        var ms = parse("""
                E DEFINITIONS ::= BEGIN
                Good1 ::= INTEGER
                Bad ::= SEQUENCE { a INTEGER b BOOLEAN }
                Good2 ::= BOOLEAN
                Bad2 ::= SEQUENCE { Upper INTEGER }
                Good3 ::= NULL
                END
                """, d);
        assertEquals(2, d.errors().size(), d.toString());
        Diagnostic first = d.errors().get(0);
        assertEquals(DiagnosticCode.SYN_UNEXPECTED_TOKEN, first.code());
        assertEquals(3, first.location().line());
        assertEquals(30, first.location().column());
        assertTrue(first.message().contains("found 'b'"), first.message());
        assertTrue(d.errors().get(1).suggestion().contains("fieldName Upper"), d.errors().get(1).toString());
        List<String> names = ms.get(0).assignments().stream().map(Ast.Assignment::name).toList();
        assertEquals(List.of("Good1", "Good2", "Good3"), names, "valid assignments around errors are kept");
    }

    @Test
    void unsupportedConstructsAreSkippedWithWarnings() {
        DiagnosticCollector d = new DiagnosticCollector();
        var m = parse("""
                U DEFINITIONS ::= BEGIN
                ALGORITHM ::= CLASS { &id OBJECT IDENTIFIER UNIQUE, &Type OPTIONAL } WITH SYNTAX { ID &id }
                rsa ALGORITHM ::= { ID { 1 2 840 113549 1 1 1 } }
                Param { T } ::= SEQUENCE { v T }
                Ok ::= SEQUENCE { a INTEGER (CONSTRAINED BY { -- anything -- }) }
                END
                """, d).get(0);
        assertFalse(d.hasErrors(), d.toString());
        assertEquals(4, d.withCode(DiagnosticCode.SYN_UNSUPPORTED_CONSTRUCT).size(), d.toString());
        assertEquals(List.of("Ok"), m.assignments().stream().map(Ast.Assignment::name).toList());
    }

    @Test
    void missingEndIsReported() {
        DiagnosticCollector d = new DiagnosticCollector();
        parse("M DEFINITIONS ::= BEGIN A ::= INTEGER", d);
        assertTrue(d.errors().get(0).message().contains("not closed with END"));
    }

    @Test
    void multipleModulesInOneFile() {
        DiagnosticCollector d = new DiagnosticCollector();
        var ms = parse("A DEFINITIONS ::= BEGIN X ::= INTEGER END B DEFINITIONS ::= BEGIN Y ::= BOOLEAN END", d);
        assertEquals(2, ms.size());
        assertTrue(d.isEmpty());
    }
}
