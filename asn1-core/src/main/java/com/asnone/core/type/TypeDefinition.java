package com.asnone.core.type;

import com.asnone.diagnostics.SourceLocation;

/**
 * A named type assignment {@code Name ::= Type} inside a module.
 */
public final class TypeDefinition {

    private final String moduleName;
    private final String name;
    private final SourceLocation location;
    private Asn1Type type;

    public TypeDefinition(String moduleName, String name, SourceLocation location) {
        this.moduleName = moduleName;
        this.name = name;
        this.location = location;
    }

    public String moduleName() { return moduleName; }
    public String name() { return name; }
    public SourceLocation location() { return location; }

    /** Qualified name {@code Module.Type}. */
    public String qualifiedName() {
        return moduleName + "." + name;
    }

    public Asn1Type type() {
        return type;
    }

    public void type(Asn1Type t) {
        this.type = t;
    }

    @Override
    public String toString() {
        return name + " ::= " + (type == null ? "?" : type.notation());
    }
}
