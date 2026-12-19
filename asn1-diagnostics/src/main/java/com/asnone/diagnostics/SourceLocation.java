package com.asnone.diagnostics;

/**
 * Position in an ASN.1 source file (1-based line and column).
 *
 * @param source file name or other source label (may be {@code "<input>"})
 * @param line   1-based line number
 * @param column 1-based column number
 */
public record SourceLocation(String source, int line, int column) {

    public static final SourceLocation UNKNOWN = new SourceLocation("<unknown>", 0, 0);

    @Override
    public String toString() {
        return source + ":" + line + ":" + column;
    }
}
