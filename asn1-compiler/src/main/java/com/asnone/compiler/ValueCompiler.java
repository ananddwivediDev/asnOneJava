package com.asnone.compiler;

import com.asnone.core.type.*;
import com.asnone.core.value.*;
import com.asnone.diagnostics.DiagnosticCode;
import com.asnone.parser.ast.Ast;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.*;

/**
 * Type-directed compilation of ASN.1 value notation (DEFAULT values, value assignments,
 * constraint values) into the Java value model of {@link Values}.
 */
final class ValueCompiler {

    /** Well-known OID arc names (X.660 Annex A). */
    private static final Map<String, Integer> TOP_ARCS = Map.of(
            "itu-t", 0, "ccitt", 0, "iso", 1, "joint-iso-itu-t", 2, "joint-iso-ccitt", 2);
    private static final Map<String, Integer> ISO_ARCS = Map.of(
            "standard", 0, "registration-authority", 1, "member-body", 2, "identified-organization", 3);
    private static final Map<String, Integer> ITU_ARCS = Map.of(
            "recommendation", 0, "question", 1, "administration", 2, "network-operator", 3, "identified-organization", 4);

    private final Asn1Compiler c;
    private final Map<Ast.ValueAssignment, Object> done = new IdentityHashMap<>();
    private final Set<Ast.ValueAssignment> inProgress = Collections.newSetFromMap(new IdentityHashMap<>());

    ValueCompiler(Asn1Compiler compiler) {
        this.c = compiler;
    }

    /** Compiles (once) a value assignment. */
    Object compileAssignment(Ast.ValueAssignment va, ModuleScope s) {
        if (done.containsKey(va)) return done.get(va);
        if (!inProgress.add(va)) {
            c.report(DiagnosticCode.SEM_CIRCULAR_DEFINITION, va.location(), "Value '" + va.name() + "' is defined in terms of itself", null);
            return null;
        }
        Asn1Type t = c.valueTypes.get(va);
        Object v = t == null ? null : compile(va.value(), t, s, "value '" + va.name() + "'");
        inProgress.remove(va);
        done.put(va, v);
        return v;
    }

    /**
     * @param what description for messages, e.g. "DEFAULT of 'port'"
     * @return compiled value or null after reporting a problem
     */
    Object compile(Ast.ValueNode v, Asn1Type type, ModuleScope s, String what) {
        BuiltinType b;
        try {
            b = type.builtin();
        } catch (RuntimeException e) {
            return null; // unresolved type, already reported
        }
        TypeKind k = b.builtinKind();

        // value references are allowed for every type (except identifiers that are items of the type itself)
        if (v instanceof Ast.VIdent id && !isLocalIdentifier(id, b)) {
            var ref = c.resolveValueRef(id.module(), id.name(), s);
            if (ref == null) {
                c.report(DiagnosticCode.SEM_UNDEFINED_VALUE, v.location(), "Value '" + id + "' used in " + what + " is not defined",
                        Names.didYouMean(id.name(), s.values.keySet()));
                return null;
            }
            Object resolved = compileAssignment(ref.getKey(), ref.getValue());
            Asn1Type refType = c.valueTypes.get(ref.getKey());
            if (resolved != null && refType != null && !compatible(refType.kind(), k)) {
                c.report(DiagnosticCode.SEM_INVALID_VALUE, v.location(), "Value '" + id + "' is of type " + refType.typeName()
                        + " and cannot be used as a " + type.typeName() + " in " + what, null);
                return null;
            }
            return resolved;
        }

        switch (k) {
            case BOOLEAN:
                if (v instanceof Ast.VBoolean bo) return bo.value();
                return bad(v, type, what, "TRUE or FALSE");
            case NULL:
                if (v instanceof Ast.VNull) return Asn1Null.INSTANCE;
                return bad(v, type, what, "NULL");
            case INTEGER:
                if (v instanceof Ast.VNumber n) return n.value();
                if (v instanceof Ast.VIdent id && b instanceof IntegerType it) return it.valueOf(id.name()).orElse(null);
                return bad(v, type, what, "an integer");
            case ENUMERATED: {
                EnumeratedType et = (EnumeratedType) b;
                if (v instanceof Ast.VIdent id && et.valueOf(id.name()).isPresent()) return id.name();
                return bad(v, type, what, "one of " + et.allItems().stream().map(NamedNumber::name).toList());
            }
            case REAL:
                return real(v, type, what);
            case BIT_STRING:
                return bitString(v, (BitStringType) b, type, what);
            case OCTET_STRING:
                if (v instanceof Ast.VHString h) return Hex.decode(h.hex().length() % 2 == 0 ? h.hex() : h.hex() + "0");
                if (v instanceof Ast.VBString bs) return BitString.fromBinary(padTo8(bs.bits())).bytes();
                return bad(v, type, what, "'...'H or '...'B");
            case OBJECT_IDENTIFIER:
            case RELATIVE_OID:
                return oid(v, k == TypeKind.OBJECT_IDENTIFIER, s, type, what);
            case SEQUENCE:
            case SET:
                return sequence(v, (ConstructedType) b, s, type, what);
            case SEQUENCE_OF:
            case SET_OF: {
                if (!(v instanceof Ast.VBraced br)) return bad(v, type, what, "{ value, value, ... }");
                CollectionType ct = (CollectionType) b;
                List<Object> out = new ArrayList<>();
                for (List<Ast.ValueNode> el : br.elements()) {
                    Ast.ValueNode ev = el.size() == 2 && el.get(0) instanceof Ast.VIdent ? el.get(1) : el.size() == 1 ? el.get(0) : null;
                    if (ev == null) return bad(br, type, what, "one value per element");
                    Object o = compile(ev, ct.elementType(), s, what);
                    if (o == null) return null;
                    out.add(o);
                }
                return out;
            }
            case CHOICE: {
                if (!(v instanceof Ast.VChoice ch)) return bad(v, type, what, "alternative : value");
                ConstructedType ct = (ConstructedType) b;
                var comp = ct.component(ch.alternative());
                if (comp.isEmpty()) {
                    c.report(DiagnosticCode.SEM_INVALID_VALUE, v.location(), "'" + ch.alternative() + "' is not an alternative of "
                            + type.typeName() + " in " + what, Names.didYouMean(ch.alternative(), ct.components().stream().map(Component::name).toList()));
                    return null;
                }
                Object inner = compile(ch.value(), comp.get().type(), s, what);
                return inner == null ? null : new ChoiceValue(ch.alternative(), inner);
            }
            case ANY:
                c.report(DiagnosticCode.SEM_UNSUPPORTED, v.location(), "Values of open types (ANY) cannot be written in value notation (" + what + ")", null);
                return null;
            default:
                if (k.isCharacterString()) {
                    if (v instanceof Ast.VString str) return str.value();
                    return bad(v, type, what, "a \"string\"");
                }
                return bad(v, type, what, k.asn1Name() + " value");
        }
    }

    private static boolean isLocalIdentifier(Ast.VIdent id, BuiltinType b) {
        if (id.module() != null) return false;
        String n = id.name();
        if (b instanceof EnumeratedType et && et.valueOf(n).isPresent()) return true;
        if (b instanceof IntegerType it && it.valueOf(n).isPresent()) return true;
        if (b instanceof BitStringType) return false;
        return b.builtinKind() == TypeKind.REAL && (n.equals("PLUS-INFINITY") || n.equals("MINUS-INFINITY") || n.equals("NOT-A-NUMBER"));
    }

    private static boolean compatible(TypeKind a, TypeKind b) {
        if (a == b) return true;
        if (a.isCharacterString() && b.isCharacterString()) return true;
        return (a == TypeKind.SEQUENCE_OF || a == TypeKind.SET_OF) && (b == TypeKind.SEQUENCE_OF || b == TypeKind.SET_OF);
    }

    private Object real(Ast.ValueNode v, Asn1Type type, String what) {
        if (v instanceof Ast.VNumber n) return n.value().doubleValue();
        if (v instanceof Ast.VReal r) return r.value().doubleValue();
        if (v instanceof Ast.VIdent id) {
            switch (id.name()) {
                case "PLUS-INFINITY": return Double.POSITIVE_INFINITY;
                case "MINUS-INFINITY": return Double.NEGATIVE_INFINITY;
                case "NOT-A-NUMBER": return Double.NaN;
                default: break;
            }
        }
        if (v instanceof Ast.VBraced br && br.elements().size() == 3) {
            // { mantissa m, base b, exponent e }
            Map<String, BigInteger> parts = new HashMap<>();
            for (List<Ast.ValueNode> el : br.elements()) {
                if (el.size() == 2 && el.get(0) instanceof Ast.VIdent id && el.get(1) instanceof Ast.VNumber n) parts.put(id.name(), n.value());
            }
            BigInteger m = parts.get("mantissa"), base = parts.get("base"), e = parts.get("exponent");
            if (m != null && base != null && e != null && (base.intValue() == 2 || base.intValue() == 10)) {
                return new BigDecimal(m).multiply(new BigDecimal(base).pow(e.intValue(), java.math.MathContext.DECIMAL64)).doubleValue();
            }
        }
        return bad(v, type, what, "a real number, { mantissa m, base 2|10, exponent e }, PLUS-INFINITY or MINUS-INFINITY");
    }

    private Object bitString(Ast.ValueNode v, BitStringType bt, Asn1Type type, String what) {
        if (v instanceof Ast.VBString bs) return BitString.fromBinary(bs.bits());
        if (v instanceof Ast.VHString h) return BitString.fromHex(h.hex().length() % 2 == 0 ? h.hex() : h.hex() + "0", h.hex().length() * 4);
        if (v instanceof Ast.VBraced br) {
            List<Integer> bits = new ArrayList<>();
            for (List<Ast.ValueNode> el : br.elements()) {
                if (el.size() != 1 || !(el.get(0) instanceof Ast.VIdent id)) return bad(br, type, what, "{ namedBit, namedBit }");
                var bit = bt.bitOf(id.name());
                if (bit.isEmpty()) {
                    c.report(DiagnosticCode.SEM_INVALID_VALUE, id.location(), "'" + id.name() + "' is not a named bit of " + type.typeName(),
                            Names.didYouMean(id.name(), bt.namedBits().stream().map(NamedNumber::name).toList()));
                    return null;
                }
                bits.add(bit.get());
            }
            return bits.isEmpty() ? BitString.EMPTY : BitString.fromBits(bits);
        }
        return bad(v, type, what, "'0101'B, 'A0'H or { namedBit, ... }");
    }

    private Object oid(Ast.ValueNode v, boolean absolute, ModuleScope s, Asn1Type type, String what) {
        if (!(v instanceof Ast.VBraced br) || br.elements().size() != 1) {
            return bad(v, type, what, "{ arc arc ... } e.g. { iso(1) member-body(2) 840 }");
        }
        List<BigInteger> arcs = new ArrayList<>();
        List<Ast.ValueNode> comps = br.elements().get(0);
        for (int i = 0; i < comps.size(); i++) {
            Ast.ValueNode comp = comps.get(i);
            if (comp instanceof Ast.VNumber n) {
                arcs.add(n.value());
            } else if (comp instanceof Ast.VNamedNumber nn) {
                BigInteger num = c.simpleInteger(nn.number(), s);
                if (num == null) return null;
                arcs.add(num);
            } else if (comp instanceof Ast.VIdent id) {
                Integer wk = null;
                if (absolute && arcs.isEmpty()) wk = TOP_ARCS.get(id.name());
                else if (absolute && arcs.size() == 1 && arcs.get(0).intValue() == 1) wk = ISO_ARCS.get(id.name());
                else if (absolute && arcs.size() == 1 && arcs.get(0).intValue() == 0) wk = ITU_ARCS.get(id.name());
                if (wk != null) {
                    arcs.add(BigInteger.valueOf(wk));
                    continue;
                }
                var ref = c.resolveValueRef(id.module(), id.name(), s);
                if (ref == null) {
                    c.report(DiagnosticCode.SEM_UNDEFINED_VALUE, id.location(), "OID component '" + id.name() + "' in " + what
                            + " is neither a defined value nor a well-known arc name", Names.didYouMean(id.name(), s.values.keySet()));
                    return null;
                }
                Object o = compileAssignment(ref.getKey(), ref.getValue());
                if (o instanceof ObjectIdentifier prefix && i == 0) arcs.addAll(prefix.arcs());
                else if (o instanceof BigInteger bi) arcs.add(bi);
                else {
                    c.report(DiagnosticCode.SEM_INVALID_VALUE, id.location(), "OID component '" + id.name() + "' must be an OID (first position) or an integer", null);
                    return null;
                }
            } else {
                return bad(comp, type, what, "OID arc");
            }
        }
        ObjectIdentifier oid = new ObjectIdentifier(arcs);
        if (absolute && oid.absoluteOidProblem() != null) {
            c.report(DiagnosticCode.SEM_INVALID_VALUE, v.location(), "Invalid OBJECT IDENTIFIER " + oid + " in " + what + ": " + oid.absoluteOidProblem(), null);
            return null;
        }
        return oid;
    }

    private Object sequence(Ast.ValueNode v, ConstructedType ct, ModuleScope s, Asn1Type type, String what) {
        if (!(v instanceof Ast.VBraced br)) return bad(v, type, what, "{ field value, ... }");
        Map<String, Object> out = new LinkedHashMap<>();
        for (List<Ast.ValueNode> el : br.elements()) {
            if (el.size() != 2 || !(el.get(0) instanceof Ast.VIdent name)) return bad(br, type, what, "{ field value, ... }");
            var comp = ct.component(name.name());
            if (comp.isEmpty()) {
                c.report(DiagnosticCode.SEM_INVALID_VALUE, name.location(), "'" + name.name() + "' is not a component of " + type.typeName()
                        + " in " + what, Names.didYouMean(name.name(), ct.components().stream().map(Component::name).toList()));
                return null;
            }
            Object o = compile(el.get(1), comp.get().type(), s, what);
            if (o == null) return null;
            out.put(name.name(), o);
        }
        for (Component comp : ct.components()) {
            if (comp.mandatory() && !out.containsKey(comp.name())) {
                c.report(DiagnosticCode.SEM_INVALID_VALUE, v.location(), "Mandatory component '" + comp.name() + "' is missing in " + what, null);
                return null;
            }
        }
        return out;
    }

    private Object bad(Ast.ValueNode v, Asn1Type type, String what, String expected) {
        c.diagnostics.report(com.asnone.diagnostics.Diagnostic.builder(DiagnosticCode.SEM_INVALID_VALUE)
                .location(v == null ? null : v.location())
                .message("Invalid " + type.typeName() + " value in " + what)
                .expected(expected).actual(String.valueOf(v)).build());
        return null;
    }

    private static String padTo8(String bits) {
        int pad = (8 - bits.length() % 8) % 8;
        return bits + "0".repeat(pad);
    }
}
