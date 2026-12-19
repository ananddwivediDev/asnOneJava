package com.asnone.core.tag;

/** How a tag is applied to its base type. */
public enum TaggingMode {
    /** The tag wraps the base type's encoding (an extra TLV layer). */
    EXPLICIT,
    /** The tag replaces the base type's outermost tag. */
    IMPLICIT
}
