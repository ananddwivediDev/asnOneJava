package com.asnone.core.type;

import com.asnone.core.constraint.Constraint;
import com.asnone.diagnostics.SourceLocation;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Node of the compiled intermediate representation (IR) of an ASN.1 type.
 * <p>
 * The IR is independent of ASN.1 syntax and of any encoding rule. Encoders, decoders and
 * validators only consume this model. Concrete subclasses:
 * <ul>
 *   <li>{@link BuiltinType} - primitive, string, time, NULL, OID, REAL, ANY</li>
 *   <li>{@link IntegerType}, {@link EnumeratedType}, {@link BitStringType} - with named items</li>
 *   <li>{@link ConstructedType} - SEQUENCE, SET, CHOICE</li>
 *   <li>{@link CollectionType} - SEQUENCE OF, SET OF</li>
 *   <li>{@link TaggedType} - a tag applied to a base type</li>
 *   <li>{@link ReferenceType} - a reference to a named {@link TypeDefinition}</li>
 * </ul>
 * Instances are mutable while the compiler builds them and must be treated as immutable after
 * {@link CompiledSchema} is returned; this makes them safe to share between threads.
 */
public abstract class Asn1Type {

    private final List<Constraint> constraints = new ArrayList<>();
    private SourceLocation location;

    /** Built-in kind after following tags and references. */
    public TypeKind kind() {
        return builtin().builtinKind();
    }

    /** The built-in type at the bottom of the tag/reference chain. */
    public abstract BuiltinType builtin();

    /** Human readable type notation, e.g. {@code [1] IMPLICIT INTEGER} or {@code UserMessage}. */
    public abstract String notation();

    /** Constraints written directly on this type node. */
    public List<Constraint> constraints() {
        return Collections.unmodifiableList(constraints);
    }

    public Asn1Type addConstraint(Constraint c) {
        constraints.add(c);
        return this;
    }

    /**
     * All constraints that apply: own constraints plus those of referenced/tagged base types.
     * Order: innermost (base) first.
     */
    public List<Constraint> effectiveConstraints() {
        List<Constraint> out = new ArrayList<>();
        Asn1Type inner = next();
        if (inner != null) out.addAll(inner.effectiveConstraints());
        out.addAll(constraints);
        return out;
    }

    /** Next type in the tag/reference chain, or null for built-in types. */
    public Asn1Type next() {
        return null;
    }

    /** Name of the closest named type definition in the chain, or the built-in name. */
    public String typeName() {
        return notation();
    }

    public SourceLocation location() {
        return location;
    }

    public Asn1Type location(SourceLocation loc) {
        this.location = loc;
        return this;
    }

    @Override
    public String toString() {
        return notation();
    }
}
