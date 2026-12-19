package com.asnone.core.type;

import com.asnone.core.constraint.Constraint;

/**
 * Reference to a named type definition. The target is linked by the compiler, which
 * allows recursive definitions (the IR is a graph, not a tree).
 */
public class ReferenceType extends Asn1Type {

    private final String moduleName;
    private final String name;
    private TypeDefinition target;

    public ReferenceType(String moduleName, String name) {
        this.moduleName = moduleName;
        this.name = name;
    }

    public String moduleName() { return moduleName; }
    public String name() { return name; }

    public TypeDefinition target() {
        return target;
    }

    public void target(TypeDefinition t) {
        this.target = t;
    }

    public boolean isResolved() {
        return target != null;
    }

    @Override
    public Asn1Type next() {
        if (target == null) throw new IllegalStateException("Unresolved type reference '" + name + "'");
        return target.type();
    }

    @Override
    public BuiltinType builtin() {
        return next().builtin();
    }

    @Override
    public String notation() {
        StringBuilder sb = new StringBuilder(name);
        for (Constraint c : constraints()) sb.append(' ').append(c.notation());
        return sb.toString();
    }

    @Override
    public String typeName() {
        return name;
    }
}
