package com.asnone.core.type;

import com.asnone.diagnostics.SourceLocation;

/**
 * A named component of a SEQUENCE / SET, or an alternative of a CHOICE.
 *
 * @param name               identifier (field name)
 * @param type               component type (may be a {@link TaggedType})
 * @param optional           true if marked OPTIONAL
 * @param defaultValue       compiled DEFAULT value, or null
 * @param extensionAddition  true if declared after the extension marker {@code ...}
 * @param index              declaration order (0-based)
 * @param location           source location
 */
public record Component(
        String name,
        Asn1Type type,
        boolean optional,
        Object defaultValue,
        boolean extensionAddition,
        int index,
        SourceLocation location) {

    /** True if the component may be absent in an encoding (OPTIONAL, DEFAULT or extension addition). */
    public boolean mayBeAbsent() {
        return optional || defaultValue != null || extensionAddition;
    }

    public boolean hasDefault() {
        return defaultValue != null;
    }

    /** True if absence is an error. */
    public boolean mandatory() {
        return !mayBeAbsent();
    }
}
