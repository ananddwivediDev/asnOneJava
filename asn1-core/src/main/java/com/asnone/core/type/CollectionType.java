package com.asnone.core.type;

import com.asnone.core.constraint.Constraint;

/** SEQUENCE OF / SET OF. */
public class CollectionType extends BuiltinType {

    private Asn1Type elementType;
    private final String elementName;

    public CollectionType(TypeKind kind, Asn1Type elementType, String elementName) {
        super(kind);
        if (kind != TypeKind.SEQUENCE_OF && kind != TypeKind.SET_OF) {
            throw new IllegalArgumentException("CollectionType requires SEQUENCE OF or SET OF, got " + kind);
        }
        this.elementType = elementType;
        this.elementName = elementName;
    }

    public Asn1Type elementType() {
        return elementType;
    }

    public void elementType(Asn1Type t) {
        this.elementType = t;
    }

    /** Optional element identifier ({@code SEQUENCE OF item Foo}), or null. */
    public String elementName() {
        return elementName;
    }

    @Override
    public String notation() {
        StringBuilder sb = new StringBuilder(builtinKind() == TypeKind.SEQUENCE_OF ? "SEQUENCE" : "SET");
        for (Constraint c : constraints()) sb.append(' ').append(c.notation());
        sb.append(" OF ");
        if (elementName != null) sb.append(elementName).append(' ');
        return sb.append(elementType == null ? "?" : elementType.typeName()).toString();
    }

    @Override
    public String typeName() {
        return notation();
    }
}
