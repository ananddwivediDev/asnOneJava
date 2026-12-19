package com.asnone.compiler;

import com.asnone.core.constraint.Constraint;
import com.asnone.core.type.Asn1Type;
import com.asnone.core.type.BuiltinType;
import com.asnone.core.type.TypeKind;
import com.asnone.diagnostics.DiagnosticCode;
import com.asnone.parser.ast.Ast;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.List;

/** Compiles constraint AST nodes into {@link Constraint}s with all values resolved. */
final class ConstraintCompiler {

    /** What the values inside a constraint denote. */
    private enum Ctx { VALUE, SIZE, ALPHABET }

    private final Asn1Compiler c;
    private final ValueCompiler values;

    ConstraintCompiler(Asn1Compiler compiler, ValueCompiler values) {
        this.c = compiler;
        this.values = values;
    }

    Constraint compile(Ast.ConstraintNode node, Asn1Type type, ModuleScope s) {
        return compile(node, type, s, Ctx.VALUE);
    }

    private Constraint compile(Ast.ConstraintNode node, Asn1Type type, ModuleScope s, Ctx ctx) {
        BuiltinType b;
        try {
            b = type.builtin();
        } catch (RuntimeException e) {
            return null;
        }
        TypeKind k = b.builtinKind();
        if (node instanceof Ast.CUnsupported u) return new Constraint.Unsupported(u.text());
        if (node instanceof Ast.CSize sz) {
            if (ctx != Ctx.VALUE || !k.hasSize()) {
                invalid(node, "SIZE constraint cannot be applied to " + k.asn1Name()
                        + (ctx != Ctx.VALUE ? " inside another SIZE/FROM" : ""), "SIZE applies to strings, BIT/OCTET STRING and SEQUENCE OF / SET OF");
                return null;
            }
            Constraint inner = compile(sz.inner(), type, s, Ctx.SIZE);
            return inner == null ? null : new Constraint.Size(inner);
        }
        if (node instanceof Ast.CFrom fr) {
            if (ctx != Ctx.VALUE || !k.isCharacterString()) {
                invalid(node, "FROM (permitted alphabet) cannot be applied to " + k.asn1Name(), "FROM applies to character string types");
                return null;
            }
            Constraint inner = compile(fr.inner(), type, s, Ctx.ALPHABET);
            return inner == null ? null : new Constraint.PermittedAlphabet(inner);
        }
        if (node instanceof Ast.CUnion u) {
            List<Constraint> parts = compileAll(u.elements(), type, s, ctx);
            return parts == null ? null : new Constraint.Union(parts);
        }
        if (node instanceof Ast.CIntersection in) {
            List<Constraint> parts = compileAll(in.elements(), type, s, ctx);
            return parts == null ? null : new Constraint.Intersection(parts);
        }
        if (node instanceof Ast.CExcept ex) {
            Constraint a = compile(ex.include(), type, s, ctx);
            Constraint e = compile(ex.exclude(), type, s, ctx);
            return a == null || e == null ? null : new Constraint.Except(a, e);
        }
        if (node instanceof Ast.CExtensible ext) {
            Constraint root = compile(ext.root(), type, s, ctx);
            Constraint add = ext.additions() == null ? null : compile(ext.additions(), type, s, ctx);
            return root == null ? null : new Constraint.Extensible(root, add);
        }
        if (node instanceof Ast.CSingle sv) {
            Object v = endpoint(sv.value(), type, s, ctx, node);
            return v == null ? null : new Constraint.SingleValue(v);
        }
        if (node instanceof Ast.CRange r) {
            if (ctx == Ctx.VALUE && k != TypeKind.INTEGER && k != TypeKind.REAL) {
                invalid(node, "Value range constraint cannot be applied to " + k.asn1Name(),
                        k.hasSize() ? "Did you mean SIZE(" + r.lower() + ".." + r.upper() + ")?" : null);
                return null;
            }
            Object lo = r.lower() == null ? null : endpoint(r.lower(), type, s, ctx, node);
            Object hi = r.upper() == null ? null : endpoint(r.upper(), type, s, ctx, node);
            if ((r.lower() != null && lo == null) || (r.upper() != null && hi == null)) return null;
            if (lo != null && hi != null && compare(lo, hi) > 0) {
                invalid(node, "Range " + lo + ".." + hi + " is empty: lower bound is greater than upper bound", "Swap the bounds");
                return null;
            }
            if (ctx == Ctx.SIZE && lo instanceof BigInteger bl && bl.signum() < 0) {
                invalid(node, "SIZE lower bound must not be negative: " + bl, null);
                return null;
            }
            return new Constraint.ValueRange(new Constraint.Bound(lo, r.lowerExclusive()), new Constraint.Bound(hi, r.upperExclusive()));
        }
        return null;
    }

    private List<Constraint> compileAll(List<Ast.ConstraintNode> nodes, Asn1Type type, ModuleScope s, Ctx ctx) {
        List<Constraint> out = new ArrayList<>();
        for (Ast.ConstraintNode n : nodes) {
            Constraint x = compile(n, type, s, ctx);
            if (x == null) return null;
            out.add(x);
        }
        return out;
    }

    private Object endpoint(Ast.ValueNode v, Asn1Type type, ModuleScope s, Ctx ctx, Ast.ConstraintNode node) {
        switch (ctx) {
            case SIZE: {
                BigInteger bi = c.simpleInteger(v, s);
                return bi;
            }
            case ALPHABET: {
                if (v instanceof Ast.VString str) return str.value();
                if (v instanceof Ast.VIdent id) {
                    var ref = c.resolveValueRef(id.module(), id.name(), s);
                    if (ref != null) {
                        Object o = values.compileAssignment(ref.getKey(), ref.getValue());
                        if (o instanceof String str) return str;
                    }
                }
                invalid(node, "Permitted alphabet values must be strings like \"a\"..\"z\" or \"0123456789\", found " + v, null);
                return null;
            }
            default:
                return values.compile(v, type, s, "constraint");
        }
    }

    @SuppressWarnings("unchecked")
    private static int compare(Object a, Object b) {
        if (a instanceof BigInteger x && b instanceof BigInteger y) return x.compareTo(y);
        if (a instanceof Number x && b instanceof Number y) return Double.compare(x.doubleValue(), y.doubleValue());
        if (a instanceof String x && b instanceof String y) return x.compareTo(y);
        return 0;
    }

    private void invalid(Ast.ConstraintNode node, String message, String suggestion) {
        c.report(DiagnosticCode.SEM_INVALID_CONSTRAINT, node.location(), message, suggestion);
    }
}
