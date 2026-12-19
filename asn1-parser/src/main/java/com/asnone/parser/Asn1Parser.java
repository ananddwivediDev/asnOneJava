package com.asnone.parser;

import com.asnone.core.tag.ModuleTagDefault;
import com.asnone.core.tag.TagClass;
import com.asnone.core.tag.TaggingMode;
import com.asnone.core.type.TypeKind;
import com.asnone.diagnostics.Diagnostic;
import com.asnone.diagnostics.DiagnosticCode;
import com.asnone.diagnostics.DiagnosticCollector;
import com.asnone.diagnostics.SourceLocation;
import com.asnone.parser.ast.Ast.*;
import com.asnone.parser.lexer.Lexer;
import com.asnone.parser.lexer.Token;
import com.asnone.parser.lexer.TokenType;

import java.io.IOException;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Grammar-based recursive-descent parser for ASN.1 modules (X.680).
 * <p>
 * Supported: module headers with tag defaults and EXTENSIBILITY IMPLIED, EXPORTS/IMPORTS,
 * type and value assignments, all built-in types of X.680 used in practice, tagging,
 * extension markers and version brackets, COMPONENTS OF, OPTIONAL/DEFAULT, named numbers/bits,
 * subtype constraints (value range, single value, SIZE, FROM, union, intersection, EXCEPT,
 * extensible constraints) and the full value notation.
 * <p>
 * Recognised but skipped with a warning: information object classes, object sets,
 * parameterized assignments, macros, table constraints and other constraint kinds that can't
 * be evaluated. Errors never stop the parse: the parser re-synchronises at the next assignment
 * so every problem in a file is reported in one pass.
 */
public final class Asn1Parser {

    private static final Map<String, TypeKind> USEFUL_TYPES = Map.ofEntries(
            Map.entry("UTF8String", TypeKind.UTF8_STRING),
            Map.entry("NumericString", TypeKind.NUMERIC_STRING),
            Map.entry("PrintableString", TypeKind.PRINTABLE_STRING),
            Map.entry("TeletexString", TypeKind.TELETEX_STRING),
            Map.entry("T61String", TypeKind.TELETEX_STRING),
            Map.entry("VideotexString", TypeKind.VIDEOTEX_STRING),
            Map.entry("IA5String", TypeKind.IA5_STRING),
            Map.entry("GraphicString", TypeKind.GRAPHIC_STRING),
            Map.entry("VisibleString", TypeKind.VISIBLE_STRING),
            Map.entry("ISO646String", TypeKind.VISIBLE_STRING),
            Map.entry("GeneralString", TypeKind.GENERAL_STRING),
            Map.entry("UniversalString", TypeKind.UNIVERSAL_STRING),
            Map.entry("BMPString", TypeKind.BMP_STRING),
            Map.entry("UTCTime", TypeKind.UTC_TIME),
            Map.entry("GeneralizedTime", TypeKind.GENERALIZED_TIME),
            Map.entry("ObjectDescriptor", TypeKind.OBJECT_DESCRIPTOR),
            Map.entry("RELATIVE-OID", TypeKind.RELATIVE_OID));

    /** Upper-case words that are values, not types, inside constraints. */
    private static final Set<String> UPPER_VALUE_WORDS = Set.of(
            "TRUE", "FALSE", "NULL", "MIN", "MAX", "PLUS-INFINITY", "MINUS-INFINITY", "NOT-A-NUMBER");

    /** Thrown internally after a syntax error has been reported, to unwind to a recovery point. */
    private static final class ParseError extends RuntimeException {
        ParseError() {
            super(null, null, false, false);
        }
    }

    private final List<Token> tokens;
    private final DiagnosticCollector diagnostics;
    /** Names of information object classes skipped so far; objects of these classes are skipped too. */
    private final java.util.Set<String> skippedClasses = new java.util.HashSet<>(Set.of("TYPE-IDENTIFIER", "ABSTRACT-SYNTAX"));
    private int idx;

    private Asn1Parser(List<Token> tokens, DiagnosticCollector diagnostics) {
        this.tokens = tokens;
        this.diagnostics = diagnostics;
    }

    // ===================================================================== public API

    /** Parses all modules in {@code text}. Syntax problems are reported to {@code diagnostics}. */
    public static List<ModuleNode> parse(String text, String sourceName, DiagnosticCollector diagnostics) {
        List<Token> tokens = new Lexer(text, sourceName, diagnostics).tokenize();
        return new Asn1Parser(tokens, diagnostics).parseModules();
    }

    /** Reads (UTF-8) and parses a file. */
    public static List<ModuleNode> parseFile(Path file, DiagnosticCollector diagnostics) {
        try {
            return parse(Files.readString(file, StandardCharsets.UTF_8), file.getFileName().toString(), diagnostics);
        } catch (IOException e) {
            diagnostics.report(Diagnostic.builder(DiagnosticCode.IO_READ_FAILED)
                    .message("Cannot read ASN.1 file '" + file + "': " + e.getMessage()).build());
            return List.of();
        }
    }

    // ===================================================================== modules

    private List<ModuleNode> parseModules() {
        List<ModuleNode> modules = new ArrayList<>();
        while (!at(TokenType.EOF)) {
            int start = idx;
            try {
                modules.add(parseModule());
            } catch (ParseError e) {
                // skip to after the next END and try the next module
                while (!at(TokenType.EOF) && !peek().is("END")) idx++;
                if (!at(TokenType.EOF)) idx++;
                if (idx == start) idx++;
            }
        }
        return modules;
    }

    private ModuleNode parseModule() {
        Token nameTok = peek();
        if (!nameTok.isUpperIdentifier()) {
            throw error(nameTok, "a module name (starting with an upper-case letter)", "Every module starts with 'ModuleName DEFINITIONS ::= BEGIN'");
        }
        idx++;
        String oid = null;
        if (peek().is("{")) oid = captureBraced();
        expect("DEFINITIONS");
        ModuleTagDefault tagDefault = ModuleTagDefault.EXPLICIT;
        if (peek().is("EXPLICIT") || peek().is("IMPLICIT") || peek().is("AUTOMATIC")) {
            tagDefault = ModuleTagDefault.valueOf(next().text());
            expect("TAGS");
        }
        boolean extImplied = false;
        if (accept("EXTENSIBILITY")) {
            expect("IMPLIED");
            extImplied = true;
        }
        expect("::=");
        expect("BEGIN");

        List<String> exports = null;
        if (accept("EXPORTS")) {
            if (accept("ALL")) {
                expect(";");
            } else {
                exports = new ArrayList<>();
                while (!peek().is(";") && !at(TokenType.EOF)) {
                    exports.add(symbol());
                    if (!accept(",")) break;
                }
                expect(";");
            }
        }

        List<ImportNode> imports = new ArrayList<>();
        if (accept("IMPORTS")) {
            while (!peek().is(";") && !at(TokenType.EOF)) {
                List<String> symbols = new ArrayList<>();
                SourceLocation loc = peek().location();
                do {
                    symbols.add(symbol());
                } while (accept(","));
                expect("FROM");
                Token mod = next();
                if (!mod.isUpperIdentifier()) throw error(mod, "a module name after FROM", null);
                if (peek().is("{")) captureBraced(); // assigned OID
                imports.add(new ImportNode(symbols, mod.text(), loc));
            }
            expect(";");
        }

        List<Assignment> assignments = new ArrayList<>();
        while (!peek().is("END") && !at(TokenType.EOF)) {
            int start = idx;
            try {
                Assignment a = parseAssignment();
                if (a != null) assignments.add(a);
            } catch (ParseError e) {
                idx = nextAssignmentStart(Math.max(idx, start + 1));
            }
        }
        if (at(TokenType.EOF)) {
            diagnostics.report(Diagnostic.builder(DiagnosticCode.SYN_UNEXPECTED_TOKEN).location(peek().location())
                    .message("Module '" + nameTok.text() + "' is not closed with END")
                    .expected("END").actual("end of file").suggestion("Add END after the last assignment").build());
        } else {
            idx++; // END
        }
        return new ModuleNode(nameTok.text(), oid, tagDefault, extImplied, exports, imports, assignments, nameTok.location());
    }

    /** Import/export symbol; strips the {} of parameterized references. */
    private String symbol() {
        Token t = next();
        if (!t.isIdentifier()) throw error(t, "a symbol name", null);
        if (peek().is("{") && peek(1).is("}")) {
            idx += 2;
        }
        return t.text();
    }

    // ===================================================================== assignments

    private Assignment parseAssignment() {
        Token name = peek();
        if (!name.isIdentifier()) {
            throw error(name, "an assignment (Name ::= Type or name Type ::= value)", null);
        }

        if (name.isUpperIdentifier()) {
            if (peek(1).is("MACRO")) {
                warnUnsupported(name, "MACRO definition '" + name.text() + "'");
                skipMacro();
                return null;
            }
            if (peek(1).is("{")) {
                warnUnsupported(name, "parameterized assignment '" + name.text() + "'");
                skipCurrentAssignment();
                return null;
            }
            if (!peek(1).is("::=")) {
                // "Name CLASSNAME ::= {...}" (object set) or "Name Type ::= {...}" (value set)
                warnUnsupported(name, "object set / value set assignment '" + name.text() + "'");
                skipCurrentAssignment();
                return null;
            }
            idx += 2;
            if (peek().is("CLASS") || peek().is("TYPE-IDENTIFIER") || peek().is("ABSTRACT-SYNTAX")) {
                skippedClasses.add(name.text());
                warnUnsupported(name, "information object class '" + name.text() + "'");
                idx = nextAssignmentStart(idx);
                return null;
            }
            TypeNode type = parseType();
            return new TypeAssignment(name.text(), type, name.location());
        }

        // value assignment: name Type ::= value
        idx++;
        if (peek().isUpperIdentifier() && skippedClasses.contains(peek().text()) && peek(1).is("::=")) {
            warnUnsupported(name, "information object assignment '" + name.text() + "' of class " + peek().text());
            skipCurrentAssignment();
            return null;
        }
        TypeNode type = parseType();
        expect("::=");
        ValueNode value = parseValue();
        return new ValueAssignment(name.text(), type, value, name.location());
    }

    /** Skips to after the "::=" of the assignment being read, then to the start of the next assignment. */
    private void skipCurrentAssignment() {
        while (!at(TokenType.EOF) && !peek().is("::=") && !peek().is("END")) idx++;
        if (peek().is("::=")) idx++;
        idx = nextAssignmentStart(idx);
    }

    private void skipMacro() {
        while (!at(TokenType.EOF) && !peek().is("END")) idx++;
        if (!at(TokenType.EOF)) idx++;
    }

    // ===================================================================== types

    private TypeNode parseType() {
        Token t = peek();
        if (t.is("[")) {
            TagNode tag = parseTag();
            TypeNode base = parseType();
            return TypeNode.tagged(tag, base, t.location());
        }
        TypeNode type = parseTypeWithoutConstraints();
        while (peek().is("(")) {
            ConstraintNode c = parseConstraint();
            if (c != null) type.constraints.add(c);
        }
        return type;
    }

    private TagNode parseTag() {
        Token open = next(); // [
        TagClass cls = TagClass.CONTEXT_SPECIFIC;
        if (accept("UNIVERSAL")) cls = TagClass.UNIVERSAL;
        else if (accept("APPLICATION")) cls = TagClass.APPLICATION;
        else if (accept("PRIVATE")) cls = TagClass.PRIVATE;
        Token numTok = peek();
        ValueNode number;
        if (numTok.type() == TokenType.NUMBER) {
            idx++;
            number = new VNumber(new BigInteger(numTok.text()), numTok.location());
        } else if (numTok.isLowerIdentifier()) {
            idx++;
            number = new VIdent(null, numTok.text(), numTok.location());
        } else {
            throw error(numTok, "a tag number or value reference", "Tags look like [0], [APPLICATION 5] or [PRIVATE 1]");
        }
        expect("]");
        TaggingMode mode = null;
        if (accept("IMPLICIT")) mode = TaggingMode.IMPLICIT;
        else if (accept("EXPLICIT")) mode = TaggingMode.EXPLICIT;
        return new TagNode(cls, number, mode, open.location());
    }

    private TypeNode parseTypeWithoutConstraints() {
        Token t = next();
        SourceLocation loc = t.location();
        if (!t.isIdentifier()) throw error(t, "a type", null);
        String w = t.text();
        switch (w) {
            case "BOOLEAN": return TypeNode.builtin(TypeKind.BOOLEAN, loc);
            case "NULL": return TypeNode.builtin(TypeKind.NULL, loc);
            case "REAL": return TypeNode.builtin(TypeKind.REAL, loc);
            case "INTEGER": {
                TypeNode n = new TypeNode(Form.INTEGER, loc);
                if (peek().is("{")) parseNamedNumbers(n.namedNumbers);
                return n;
            }
            case "ENUMERATED": {
                TypeNode n = new TypeNode(Form.ENUMERATED, loc);
                parseEnumerations(n);
                return n;
            }
            case "BIT": {
                expect("STRING");
                TypeNode n = new TypeNode(Form.BIT_STRING, loc);
                if (peek().is("{")) parseNamedNumbers(n.namedNumbers);
                return n;
            }
            case "OCTET":
                expect("STRING");
                return TypeNode.builtin(TypeKind.OCTET_STRING, loc);
            case "OBJECT":
                expect("IDENTIFIER");
                return TypeNode.builtin(TypeKind.OBJECT_IDENTIFIER, loc);
            case "CHOICE": {
                TypeNode n = new TypeNode(Form.CHOICE, loc);
                parseComponents(n, true);
                return n;
            }
            case "SEQUENCE":
            case "SET":
                return parseSequenceOrSet(w, loc);
            case "ANY":
                if (accept("DEFINED")) {
                    expect("BY");
                    next();
                }
                return TypeNode.builtin(TypeKind.ANY, loc);
            case "EXTERNAL":
            case "INSTANCE":
            case "EMBEDDED":
            case "CHARACTER": {
                warnUnsupported(t, w + " type (decoded as an open type / ANY)");
                if (w.equals("EMBEDDED")) expect("PDV");
                if (w.equals("CHARACTER")) expect("STRING");
                if (w.equals("INSTANCE")) {
                    expect("OF");
                    next();
                }
                return TypeNode.builtin(TypeKind.ANY, loc);
            }
            default:
                break;
        }
        TypeKind useful = USEFUL_TYPES.get(w);
        if (useful != null) return TypeNode.builtin(useful, loc);
        if (t.isUpperIdentifier()) {
            String module = null;
            String name = w;
            if (peek().is(".") && peek(1).isUpperIdentifier()) {
                idx++;
                module = w;
                name = next().text();
            }
            if (peek().is(".") && peek(1).is("&")) {
                warnUnsupported(t, "information object class field type '" + w + ".&...' (decoded as an open type / ANY)");
                idx += 2;
                next();
                return TypeNode.builtin(TypeKind.ANY, loc);
            }
            if (peek().is("{")) {
                warnUnsupported(t, "instance of parameterized type '" + name + "{...}' (decoded as an open type / ANY)");
                captureBraced();
                return TypeNode.builtin(TypeKind.ANY, loc);
            }
            return TypeNode.reference(module, name, loc);
        }
        idx--;
        throw error(t, "a type", "Type names start with an upper-case letter; '" + w + "' looks like a value or field name");
    }

    private TypeNode parseSequenceOrSet(String w, SourceLocation loc) {
        boolean seq = w.equals("SEQUENCE");
        if (peek().is("{")) {
            TypeNode n = new TypeNode(seq ? Form.SEQUENCE : Form.SET, loc);
            parseComponents(n, false);
            return n;
        }
        TypeNode n = new TypeNode(seq ? Form.SEQUENCE_OF : Form.SET_OF, loc);
        if (peek().is("SIZE")) {
            Token sz = next();
            ConstraintNode inner = parseConstraint();
            if (inner != null) n.constraints.add(new CSize(inner, sz.location()));
        } else if (peek().is("(")) {
            ConstraintNode c = parseConstraint();
            if (c != null) n.constraints.add(c);
        }
        expect("OF");
        if (peek().isLowerIdentifier()) n.elementName = next().text();
        n.element = parseType();
        return n;
    }

    private void parseNamedNumbers(List<NamedNumberNode> out) {
        expect("{");
        do {
            Token name = next();
            if (!name.isLowerIdentifier()) throw error(name, "a named number like 'name(5)'", null);
            expect("(");
            ValueNode v = parseSignedNumberOrRef();
            expect(")");
            out.add(new NamedNumberNode(name.text(), v, name.location()));
        } while (accept(","));
        expect("}");
    }

    private ValueNode parseSignedNumberOrRef() {
        Token t = peek();
        if (t.is("-")) {
            idx++;
            Token n = next();
            if (n.type() != TokenType.NUMBER) throw error(n, "a number after '-'", null);
            return new VNumber(new BigInteger(n.text()).negate(), t.location());
        }
        if (t.type() == TokenType.NUMBER) {
            idx++;
            return new VNumber(new BigInteger(t.text()), t.location());
        }
        if (t.isLowerIdentifier()) {
            idx++;
            return new VIdent(null, t.text(), t.location());
        }
        throw error(t, "a number or value reference", null);
    }

    private void parseEnumerations(TypeNode n) {
        expect("{");
        boolean inExt = false;
        while (true) {
            Token t = peek();
            if (t.is("...")) {
                idx++;
                n.extensible = true;
                inExt = true;
                skipExceptionSpec();
            } else if (t.isLowerIdentifier()) {
                idx++;
                ValueNode v = null;
                if (accept("(")) {
                    v = parseSignedNumberOrRef();
                    expect(")");
                }
                (inExt ? n.enumAdditions : n.namedNumbers).add(new NamedNumberNode(t.text(), v, t.location()));
            } else {
                throw error(t, "an enumeration item (lower-case identifier) or '...'", null);
            }
            if (accept(",")) continue;
            expect("}");
            return;
        }
    }

    private void parseComponents(TypeNode n, boolean choice) {
        expect("{");
        if (accept("}")) return;
        int markers = 0;
        while (true) {
            Token t = peek();
            if (t.is("...")) {
                idx++;
                markers++;
                n.extensible = true;
                skipExceptionSpec();
            } else if (t.is("[[")) {
                idx++;
                if (peek().type() == TokenType.NUMBER && peek(1).is(":")) idx += 2;
                do {
                    n.components.add(parseComponent(true, choice));
                } while (accept(","));
                expect("]]");
            } else {
                n.components.add(parseComponent(markers == 1, choice));
            }
            if (accept(",")) continue;
            expect("}");
            return;
        }
    }

    private ComponentNode parseComponent(boolean extension, boolean choice) {
        Token t = peek();
        if (!choice && t.is("COMPONENTS")) {
            idx++;
            expect("OF");
            TypeNode type = parseType();
            return new ComponentNode(null, type, false, null, extension, true, t.location());
        }
        if (!t.isLowerIdentifier()) {
            throw error(t, choice ? "an alternative name (lower-case identifier)" : "a component name (lower-case identifier)",
                    t.isUpperIdentifier() ? "Every component needs a name: write 'fieldName " + t.text() + "'" : null);
        }
        idx++;
        TypeNode type = parseType();
        boolean optional = false;
        ValueNode def = null;
        if (!choice) {
            if (accept("OPTIONAL")) optional = true;
            else if (accept("DEFAULT")) def = parseValue();
        }
        return new ComponentNode(t.text(), type, optional, def, extension, false, t.location());
    }

    private void skipExceptionSpec() {
        if (accept("!")) {
            // ExceptionSpec: signed number, value reference, or Type : Value
            if (peek().is("-")) idx++;
            next();
            if (accept(":")) parseValue();
        }
    }

    // ===================================================================== constraints

    /** Parses {@code ( ... )}. Returns null for a bare {@code (...)} which constrains nothing. */
    private ConstraintNode parseConstraint() {
        Token open = next(); // (
        if (!open.is("(")) throw error(open, "'('", null);
        Token first = peek();
        if (first.is("{") || first.is("CONSTRAINED") || first.is("CONTAINING") || first.is("ENCODED")
                || first.is("WITH") || first.is("PATTERN") || first.is("@") || first.is("SETTINGS")) {
            String text = captureUntilClosingParen();
            warnUnsupported(first, "constraint (" + text + ") is not evaluated");
            return new CUnsupported(text, first.location());
        }
        if (first.is("...")) {
            idx++;
            skipExceptionSpec();
            ConstraintNode additions = null;
            if (accept(",")) additions = parseElementSetSpec();
            expect(")");
            return additions == null ? null : new CExtensible(additions, null, open.location());
        }
        ConstraintNode root = parseElementSetSpec();
        if (accept(",")) {
            expect("...");
            skipExceptionSpec();
            ConstraintNode additions = null;
            if (accept(",")) additions = parseElementSetSpec();
            root = new CExtensible(root, additions, open.location());
        }
        skipExceptionSpec();
        expect(")");
        return root;
    }

    private ConstraintNode parseElementSetSpec() {
        SourceLocation loc = peek().location();
        List<ConstraintNode> parts = new ArrayList<>();
        parts.add(parseIntersections());
        while (accept("|") || accept("UNION")) parts.add(parseIntersections());
        return parts.size() == 1 ? parts.get(0) : new CUnion(parts, loc);
    }

    private ConstraintNode parseIntersections() {
        SourceLocation loc = peek().location();
        List<ConstraintNode> parts = new ArrayList<>();
        parts.add(parseElementWithExcept());
        while (accept("^") || accept("INTERSECTION")) parts.add(parseElementWithExcept());
        return parts.size() == 1 ? parts.get(0) : new CIntersection(parts, loc);
    }

    private ConstraintNode parseElementWithExcept() {
        SourceLocation loc = peek().location();
        ConstraintNode e = parseElement();
        if (accept("EXCEPT")) return new CExcept(e, parseElement(), loc);
        return e;
    }

    private ConstraintNode parseElement() {
        Token t = peek();
        if (t.is("SIZE")) {
            idx++;
            ConstraintNode inner = parseConstraint();
            return new CSize(inner == null ? new CUnsupported("...", t.location()) : inner, t.location());
        }
        if (t.is("FROM")) {
            idx++;
            ConstraintNode inner = parseConstraint();
            return new CFrom(inner == null ? new CUnsupported("...", t.location()) : inner, t.location());
        }
        if (t.is("(")) {
            ConstraintNode inner = parseConstraint();
            return inner == null ? new CUnsupported("...", t.location()) : inner;
        }
        if (t.is("ALL")) {
            String text = captureUntilClosingParenKeepOpen();
            warnUnsupported(t, "ALL EXCEPT constraint is not evaluated");
            return new CUnsupported(text, t.location());
        }
        if (t.is("INCLUDES") || (t.isUpperIdentifier() && !UPPER_VALUE_WORDS.contains(t.text())
                && !(peek(1).is(".") && peek(2).isLowerIdentifier()))) {
            if (t.is("INCLUDES")) idx++;
            TypeNode type = parseTypeWithoutConstraints();
            warnUnsupported(t, "contained subtype constraint (" + type + ") is not evaluated");
            return new CUnsupported("INCLUDES " + type, t.location());
        }
        ValueNode lower = null;
        if (!accept("MIN")) lower = parseValue();
        boolean lowerExcl = accept("<");
        if (accept("..")) {
            boolean upperExcl = accept("<");
            ValueNode upper = null;
            if (!accept("MAX")) upper = parseValue();
            return new CRange(lower, lowerExcl, upper, upperExcl, t.location());
        }
        if (lowerExcl || lower == null) throw error(peek(), "'..' in value range", null);
        return new CSingle(lower, t.location());
    }

    // ===================================================================== values

    private ValueNode parseValue() {
        Token t = next();
        SourceLocation loc = t.location();
        switch (t.type()) {
            case NUMBER:
                return new VNumber(new BigInteger(t.text()), loc);
            case REAL:
                return new VReal(new BigDecimal(t.text()), loc);
            case CSTRING:
                return new VString(t.text(), loc);
            case BSTRING:
                return new VBString(t.text(), loc);
            case HSTRING:
                return new VHString(t.text(), loc);
            default:
                break;
        }
        if (t.is("-")) {
            Token n = next();
            if (n.type() == TokenType.NUMBER) return new VNumber(new BigInteger(n.text()).negate(), loc);
            if (n.type() == TokenType.REAL) return new VReal(new BigDecimal(n.text()).negate(), loc);
            throw error(n, "a number after '-'", null);
        }
        if (t.is("{")) return parseBraced(loc);
        if (t.isIdentifier()) {
            switch (t.text()) {
                case "TRUE": return new VBoolean(true, loc);
                case "FALSE": return new VBoolean(false, loc);
                case "NULL": return new VNull(loc);
                default: break;
            }
            if (t.isUpperIdentifier() && peek().is(".") && peek(1).isLowerIdentifier()) {
                idx++;
                return new VIdent(t.text(), next().text(), loc);
            }
            if (t.isLowerIdentifier() && peek().is(":")) {
                idx++;
                return new VChoice(t.text(), parseValue(), loc);
            }
            return new VIdent(null, t.text(), loc);
        }
        idx--;
        throw error(t, "a value", null);
    }

    private ValueNode parseBraced(SourceLocation loc) {
        List<List<ValueNode>> elements = new ArrayList<>();
        if (accept("}")) return new VBraced(elements, loc);
        while (true) {
            List<ValueNode> element = new ArrayList<>();
            while (!peek().is(",") && !peek().is("}")) {
                if (at(TokenType.EOF)) throw error(peek(), "'}'", null);
                Token t = peek();
                if (t.isLowerIdentifier() && peek(1).is("(")) {
                    idx += 2;
                    ValueNode num = parseSignedNumberOrRef();
                    expect(")");
                    element.add(new VNamedNumber(t.text(), num, t.location()));
                } else {
                    element.add(parseValue());
                }
            }
            elements.add(element);
            if (accept(",")) continue;
            expect("}");
            return new VBraced(elements, loc);
        }
    }

    // ===================================================================== token helpers

    private Token peek() {
        return tokens.get(Math.min(idx, tokens.size() - 1));
    }

    private Token peek(int ahead) {
        return tokens.get(Math.min(idx + ahead, tokens.size() - 1));
    }

    private Token next() {
        Token t = peek();
        if (t.type() != TokenType.EOF) idx++;
        return t;
    }

    private boolean at(TokenType type) {
        return peek().type() == type;
    }

    private boolean accept(String text) {
        if (peek().is(text)) {
            idx++;
            return true;
        }
        return false;
    }

    private void expect(String text) {
        Token t = peek();
        if (!t.is(text)) throw error(t, "'" + text + "'", null);
        idx++;
    }

    private ParseError error(Token found, String expected, String suggestion) {
        diagnostics.report(Diagnostic.builder(DiagnosticCode.SYN_UNEXPECTED_TOKEN).location(found.location())
                .message("Expected " + expected + " but found " + found)
                .expected(expected).actual(found.toString()).suggestion(suggestion).build());
        return new ParseError();
    }

    private void warnUnsupported(Token at, String what) {
        diagnostics.report(Diagnostic.builder(DiagnosticCode.SYN_UNSUPPORTED_CONSTRUCT).location(at.location())
                .message("Skipped " + what + ": not supported by this version of the toolkit").build());
    }

    /** Consumes a balanced {...} block and returns its text. */
    private String captureBraced() {
        StringBuilder sb = new StringBuilder();
        int depth = 0;
        do {
            Token t = next();
            if (t.type() == TokenType.EOF) throw error(t, "'}'", null);
            if (t.is("{")) depth++;
            if (t.is("}")) depth--;
            if (sb.length() > 0) sb.append(' ');
            sb.append(t.text());
        } while (depth > 0);
        return sb.toString();
    }

    /** Called after '(' was consumed: consumes up to and including the matching ')'. */
    private String captureUntilClosingParen() {
        StringBuilder sb = new StringBuilder();
        int depth = 1;
        while (true) {
            Token t = next();
            if (t.type() == TokenType.EOF) throw error(t, "')'", null);
            if (t.is("(")) depth++;
            if (t.is(")") && --depth == 0) return sb.toString();
            if (sb.length() > 0) sb.append(' ');
            sb.append(t.text());
        }
    }

    /** Like {@link #captureUntilClosingParen} but leaves the closing ')' for the caller. */
    private String captureUntilClosingParenKeepOpen() {
        StringBuilder sb = new StringBuilder();
        int depth = 0;
        while (!at(TokenType.EOF)) {
            Token t = peek();
            if (t.is("(")) depth++;
            if (t.is(")")) {
                if (depth == 0) return sb.toString();
                depth--;
            }
            if (t.is(",") && depth == 0) return sb.toString();
            idx++;
            if (sb.length() > 0) sb.append(' ');
            sb.append(t.text());
        }
        return sb.toString();
    }

    /**
     * Error recovery: index of the first token of the next assignment at or after {@code from}
     * (the first token on the line of the next "::="), or of the next END.
     */
    private int nextAssignmentStart(int from) {
        for (int j = from; j < tokens.size(); j++) {
            Token t = tokens.get(j);
            if (t.type() == TokenType.EOF) return j;
            if (t.is("END") && t.newlineBefore()) return j;
            if (t.is("::=")) {
                int k = j - 1;
                while (k > from && !tokens.get(k).newlineBefore()) k--;
                return Math.max(k, from);
            }
        }
        return tokens.size() - 1;
    }

}
