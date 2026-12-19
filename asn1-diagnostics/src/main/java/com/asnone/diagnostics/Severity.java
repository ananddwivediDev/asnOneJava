package com.asnone.diagnostics;

/**
 * Severity of a {@link Diagnostic}, ordered from least to most severe.
 */
public enum Severity {
    /** Informational message; never affects success. */
    INFO,
    /** Something suspicious that does not stop processing (e.g. non-canonical DER in lenient mode). */
    WARNING,
    /** A real problem; the operation result is unreliable or incomplete. */
    ERROR,
    /** Processing could not continue at all. */
    FATAL;

    /** @return true if this severity is ERROR or FATAL. */
    public boolean isError() {
        return this == ERROR || this == FATAL;
    }

    /** @return true if this severity is at least {@code other}. */
    public boolean atLeast(Severity other) {
        return compareTo(other) >= 0;
    }
}
