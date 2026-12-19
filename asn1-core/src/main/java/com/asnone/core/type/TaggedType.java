package com.asnone.core.type;

import com.asnone.core.tag.Tag;
import com.asnone.core.tag.TaggingMode;

/** A tag applied to a base type, e.g. {@code [1] IMPLICIT INTEGER}. The mode is always resolved by the compiler. */
public class TaggedType extends Asn1Type {

    private final Tag tag;
    private TaggingMode mode;
    private final Asn1Type base;

    public TaggedType(Tag tag, TaggingMode mode, Asn1Type base) {
        this.tag = tag;
        this.mode = mode;
        this.base = base;
    }

    public Tag tag() { return tag; }
    public TaggingMode mode() { return mode; }

    /** Used by the compiler only, to finalize the mode once references are resolved (CHOICE/ANY force EXPLICIT). */
    public void mode(TaggingMode m) { this.mode = m; }
    public Asn1Type base() { return base; }

    @Override
    public Asn1Type next() {
        return base;
    }

    @Override
    public BuiltinType builtin() {
        return base.builtin();
    }

    @Override
    public String notation() {
        return tag + " " + mode + " " + base.typeName();
    }

    @Override
    public String typeName() {
        return notation();
    }
}
