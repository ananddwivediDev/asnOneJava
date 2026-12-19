package com.asnone.core.codec;

/**
 * STRICT: every deviation from the specification or the encoding rule is an ERROR.
 * LENIENT: recoverable deviations (non-canonical DER, unknown extra fields, values outside an
 * extensible root...) are WARNINGs and processing continues.
 */
public enum ValidationMode {
    STRICT,
    LENIENT
}
