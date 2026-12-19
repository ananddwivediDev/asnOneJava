package com.asnone.diagnostics;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * One immutable diagnostic message: <em>what</em> failed, <em>where</em> and <em>why</em>.
 *
 * @param code       catalog code (category and stable id)
 * @param severity   effective severity (may differ from the code default, e.g. lenient mode)
 * @param message    human readable explanation
 * @param fieldName  name of the affected field, or null
 * @param path       JSON-path-like location in a value, e.g. {@code $.userDetails.userId}, or null
 * @param expected   expected value / constraint / tag, or null
 * @param actual     actual value found, or null
 * @param location   location in ASN.1 source, or null
 * @param byteOffset offset in binary input, or -1 if not applicable
 * @param suggestion how to fix the problem, or null
 */
public record Diagnostic(
        DiagnosticCode code,
        Severity severity,
        String message,
        String fieldName,
        String path,
        String expected,
        String actual,
        SourceLocation location,
        long byteOffset,
        String suggestion) {

    public static Builder builder(DiagnosticCode code) {
        return new Builder(code);
    }

    public DiagnosticCategory category() {
        return code.category();
    }

    /** Single-line rendering, e.g. {@code ERROR ASN-DEC-004 [$.a.b] @0x0004: message (expected: x, actual: y)}. */
    public String format() {
        StringBuilder sb = new StringBuilder();
        sb.append(severity).append(' ').append(code.id());
        if (path != null) sb.append(" [").append(path).append(']');
        if (location != null) sb.append(" at ").append(location);
        if (byteOffset >= 0) sb.append(String.format(" @0x%04X", byteOffset));
        sb.append(": ").append(message);
        if (expected != null || actual != null) {
            sb.append(" (");
            if (expected != null) sb.append("expected: ").append(expected);
            if (expected != null && actual != null) sb.append(", ");
            if (actual != null) sb.append("actual: ").append(actual);
            sb.append(')');
        }
        if (suggestion != null) sb.append(" -> ").append(suggestion);
        return sb.toString();
    }

    /** Ordered map view, convenient for JSON export. */
    public Map<String, Object> toMap() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("code", code.id());
        m.put("name", code.name());
        m.put("category", code.category().name());
        m.put("severity", severity.name());
        m.put("message", message);
        if (fieldName != null) m.put("field", fieldName);
        if (path != null) m.put("path", path);
        if (expected != null) m.put("expected", expected);
        if (actual != null) m.put("actual", actual);
        if (location != null) {
            Map<String, Object> loc = new LinkedHashMap<>();
            loc.put("source", location.source());
            loc.put("line", location.line());
            loc.put("column", location.column());
            m.put("location", loc);
        }
        if (byteOffset >= 0) m.put("byteOffset", byteOffset);
        if (suggestion != null) m.put("suggestion", suggestion);
        return m;
    }

    @Override
    public String toString() {
        return format();
    }

    /** Fluent builder; only {@code code} and {@code message} are required. */
    public static final class Builder {
        private final DiagnosticCode code;
        private Severity severity;
        private String message;
        private String fieldName;
        private String path;
        private String expected;
        private String actual;
        private SourceLocation location;
        private long byteOffset = -1;
        private String suggestion;

        private Builder(DiagnosticCode code) {
            this.code = code;
            this.severity = code.defaultSeverity();
        }

        public Builder severity(Severity s) { this.severity = s; return this; }
        public Builder message(String m) { this.message = m; return this; }
        public Builder field(String f) { this.fieldName = f; return this; }
        public Builder path(String p) { this.path = p; return this; }
        public Builder expected(Object e) { this.expected = e == null ? null : String.valueOf(e); return this; }
        public Builder actual(Object a) { this.actual = a == null ? null : String.valueOf(a); return this; }
        public Builder location(SourceLocation l) { this.location = l; return this; }
        public Builder offset(long o) { this.byteOffset = o; return this; }
        public Builder suggestion(String s) { this.suggestion = s; return this; }

        public Diagnostic build() {
            String msg = message != null ? message : code.title();
            String field = fieldName;
            if (field == null && path != null) {
                int i = Math.max(path.lastIndexOf('.'), path.lastIndexOf('['));
                field = i >= 0 ? path.substring(i + 1).replace("]", "") : null;
                if ("$".equals(field)) field = null;
            }
            return new Diagnostic(code, severity, msg, field, path, expected, actual, location, byteOffset, suggestion);
        }
    }
}
