package com.asnone.core.type;

import com.asnone.core.constraint.Constraint;

/** A built-in type without extra structure (BOOLEAN, OCTET STRING, NULL, OID, REAL, strings, times, ANY). */
public class BuiltinType extends Asn1Type {

    private final TypeKind kind;

    public BuiltinType(TypeKind kind) {
        this.kind = kind;
    }

    public TypeKind builtinKind() {
        return kind;
    }

    @Override
    public BuiltinType builtin() {
        return this;
    }

    @Override
    public String notation() {
        StringBuilder sb = new StringBuilder(kind.asn1Name());
        for (Constraint c : constraints()) sb.append(' ').append(c.notation());
        return sb.toString();
    }

    @Override
    public String typeName() {
        return kind.asn1Name();
    }
}
