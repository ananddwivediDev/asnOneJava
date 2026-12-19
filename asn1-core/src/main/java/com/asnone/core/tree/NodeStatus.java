package com.asnone.core.tree;

/** Validation status of a decoded field. */
public enum NodeStatus {
    /** Decoded and passed all checks. */
    VALID,
    /** Decoded with warnings (e.g. non-canonical in lenient mode, value in constraint extension). */
    WARNING,
    /** Decoded but invalid, or could not be decoded. */
    INVALID,
    /** OPTIONAL component not present. */
    ABSENT,
    /** Not present in the encoding; DEFAULT value applied. */
    DEFAULTED
}
