package com.asnone.parser.ast;

import com.asnone.core.tag.ModuleTagDefault;
import com.asnone.core.tag.TagClass;
import com.asnone.core.tag.TaggingMode;
import com.asnone.core.type.TypeKind;
import com.asnone.diagnostics.SourceLocation;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.List;

/**
 * Abstract syntax tree produced by {@link com.asnone.parser.Asn1Parser}.
 * <p>
 * The AST mirrors the source text: references are unresolved names, tag modes may be absent
 * (module default not yet applied) and values are syntactic. The compiler turns it into the
 * {@link com.asnone.core.type.Asn1Type} intermediate representation.
 */
public final class Ast {

    private Ast() {
    }

    // =================================================================== module level
    /**
     * @param exports null = EXPORTS ALL (or no EXPORTS clause); otherwise the exported symbols
     */
    public record ModuleNode(String name, String oid, ModuleTagDefault tagDefault, boolean extensibilityImplied,
                             List<String> exports, List<ImportNode> imports, List<Assignment> assignments,
                             SourceLocation location) {
    }

    public record ImportNode(List<String> symbols, String moduleName, SourceLocation location) {
    }

    public sealed interface Assignment permits TypeAssignment, ValueAssignment {
        String name();

        SourceLocation location();
    }

    public record TypeAssignment(String name, TypeNode type, SourceLocation location) implements Assignment {
    }

    public record ValueAssignment(String name, TypeNode type, ValueNode value, SourceLocation location) implements Assignment {
    }

    // =================================================================== types
    /** Syntactic form of a type. */
    public enum Form {
        /** BOOLEAN, NULL, OCTET STRING, OID, REAL, strings, times, ANY. */
        BUILTIN,
        INTEGER, ENUMERATED, BIT_STRING,
        SEQUENCE, SET, CHOICE,
        SEQUENCE_OF, SET_OF,
        TAGGED,
        REFERENCE
    }

    /** One type expression. Only the fields relevant to {@link #form} are set. */
    public static final class TypeNode {
        public final Form form;
        public final SourceLocation location;
        /** For BUILTIN. */
        public TypeKind builtinKind;
        /** INTEGER named numbers, BIT STRING named bits, ENUMERATED root items. */
        public final List<NamedNumberNode> namedNumbers = new ArrayList<>();
        /** ENUMERATED extension additions. */
        public final List<NamedNumberNode> enumAdditions = new ArrayList<>();
        /** Extension marker present (ENUMERATED, SEQUENCE, SET, CHOICE). */
        public boolean extensible;
        /** SEQUENCE / SET / CHOICE components. */
        public final List<ComponentNode> components = new ArrayList<>();
        /** SEQUENCE OF / SET OF element. */
        public TypeNode element;
        public String elementName;
        /** TAGGED. */
        public TagNode tag;
        public TypeNode base;
        /** REFERENCE (module may be null). */
        public String refModule;
        public String refName;
        /** Constraints written after the type (and SIZE before OF). */
        public final List<ConstraintNode> constraints = new ArrayList<>();

        public TypeNode(Form form, SourceLocation location) {
            this.form = form;
            this.location = location;
        }

        public static TypeNode builtin(TypeKind k, SourceLocation loc) {
            TypeNode t = new TypeNode(Form.BUILTIN, loc);
            t.builtinKind = k;
            return t;
        }

        public static TypeNode reference(String module, String name, SourceLocation loc) {
            TypeNode t = new TypeNode(Form.REFERENCE, loc);
            t.refModule = module;
            t.refName = name;
            return t;
        }

        public static TypeNode tagged(TagNode tag, TypeNode base, SourceLocation loc) {
            TypeNode t = new TypeNode(Form.TAGGED, loc);
            t.tag = tag;
            t.base = base;
            return t;
        }

        @Override
        public String toString() {
            return switch (form) {
                case BUILTIN -> builtinKind.asn1Name();
                case REFERENCE -> (refModule == null ? "" : refModule + ".") + refName;
                case TAGGED -> tag + " " + base;
                case SEQUENCE_OF -> "SEQUENCE OF " + element;
                case SET_OF -> "SET OF " + element;
                default -> form.name().replace('_', ' ');
            };
        }
    }

    /**
     * @param mode null if not written (module default applies)
     */
    public record TagNode(TagClass tagClass, ValueNode number, TaggingMode mode, SourceLocation location) {
        @Override
        public String toString() {
            return "[" + (tagClass == TagClass.CONTEXT_SPECIFIC ? "" : tagClass + " ") + number + "]" + (mode == null ? "" : " " + mode);
        }
    }

    /**
     * @param componentsOf true for {@code COMPONENTS OF Type} (name is null)
     */
    public record ComponentNode(String name, TypeNode type, boolean optional, ValueNode defaultValue,
                                boolean extensionAddition, boolean componentsOf, SourceLocation location) {
    }

    /** {@code name(value)}; value is null for ENUMERATED items without explicit number. */
    public record NamedNumberNode(String name, ValueNode value, SourceLocation location) {
    }

    // =================================================================== constraints
    public sealed interface ConstraintNode permits CRange, CSingle, CSize, CFrom, CUnion, CIntersection, CExcept,
            CExtensible, CUnsupported {
        SourceLocation location();
    }

    /** lower/upper null = MIN/MAX. */
    public record CRange(ValueNode lower, boolean lowerExclusive, ValueNode upper, boolean upperExclusive,
                         SourceLocation location) implements ConstraintNode {
    }

    public record CSingle(ValueNode value, SourceLocation location) implements ConstraintNode {
    }

    public record CSize(ConstraintNode inner, SourceLocation location) implements ConstraintNode {
    }

    public record CFrom(ConstraintNode inner, SourceLocation location) implements ConstraintNode {
    }

    public record CUnion(List<ConstraintNode> elements, SourceLocation location) implements ConstraintNode {
    }

    public record CIntersection(List<ConstraintNode> elements, SourceLocation location) implements ConstraintNode {
    }

    public record CExcept(ConstraintNode include, ConstraintNode exclude, SourceLocation location) implements ConstraintNode {
    }

    public record CExtensible(ConstraintNode root, ConstraintNode additions, SourceLocation location) implements ConstraintNode {
    }

    /** Constraint kinds kept as text: table constraints, CONSTRAINED BY, CONTAINING, contained subtypes... */
    public record CUnsupported(String text, SourceLocation location) implements ConstraintNode {
    }

    // =================================================================== values
    public sealed interface ValueNode permits VNumber, VReal, VString, VBString, VHString, VBoolean, VNull, VIdent,
            VNamedNumber, VChoice, VBraced {
        SourceLocation location();
    }

    public record VNumber(BigInteger value, SourceLocation location) implements ValueNode {
        @Override public String toString() { return value.toString(); }
    }

    public record VReal(BigDecimal value, SourceLocation location) implements ValueNode {
        @Override public String toString() { return value.toString(); }
    }

    public record VString(String value, SourceLocation location) implements ValueNode {
        @Override public String toString() { return "\"" + value + "\""; }
    }

    public record VBString(String bits, SourceLocation location) implements ValueNode {
        @Override public String toString() { return "'" + bits + "'B"; }
    }

    public record VHString(String hex, SourceLocation location) implements ValueNode {
        @Override public String toString() { return "'" + hex + "'H"; }
    }

    public record VBoolean(boolean value, SourceLocation location) implements ValueNode {
        @Override public String toString() { return value ? "TRUE" : "FALSE"; }
    }

    public record VNull(SourceLocation location) implements ValueNode {
        @Override public String toString() { return "NULL"; }
    }

    /** Value reference, enumeration identifier, named number/bit, or special word (PLUS-INFINITY...). */
    public record VIdent(String module, String name, SourceLocation location) implements ValueNode {
        @Override public String toString() { return module == null ? name : module + "." + name; }
    }

    /** {@code name(number)} inside an OBJECT IDENTIFIER value. */
    public record VNamedNumber(String name, ValueNode number, SourceLocation location) implements ValueNode {
        @Override public String toString() { return name + "(" + number + ")"; }
    }

    /** {@code alternative : value}. */
    public record VChoice(String alternative, ValueNode value, SourceLocation location) implements ValueNode {
        @Override public String toString() { return alternative + " : " + value; }
    }

    /**
     * {@code { ... }}. Elements are separated by commas; each element is a list of
     * white-space separated primaries (e.g. {@code { a 1, b TRUE }} or {@code { iso(1) 2 840 }}).
     */
    public record VBraced(List<List<ValueNode>> elements, SourceLocation location) implements ValueNode {
        @Override public String toString() { return "{" + elements + "}"; }
    }
}
