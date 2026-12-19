package com.asnone.diagnostics;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * Exportable, immutable snapshot of diagnostics (text, JSON or Markdown).
 */
public record DiagnosticReport(String title, List<Diagnostic> diagnostics) {

    public Map<Severity, Long> countsBySeverity() {
        Map<Severity, Long> counts = new EnumMap<>(Severity.class);
        for (Severity s : Severity.values()) counts.put(s, 0L);
        for (Diagnostic d : diagnostics) counts.merge(d.severity(), 1L, Long::sum);
        return counts;
    }

    public String toText() {
        StringBuilder sb = new StringBuilder();
        sb.append("== ").append(title).append(" ==").append('\n');
        Map<Severity, Long> c = countsBySeverity();
        sb.append(String.format("fatal=%d error=%d warning=%d info=%d%n",
                c.get(Severity.FATAL), c.get(Severity.ERROR), c.get(Severity.WARNING), c.get(Severity.INFO)));
        for (Diagnostic d : diagnostics) sb.append(d.format()).append('\n');
        return sb.toString();
    }

    public String toMarkdown() {
        StringBuilder sb = new StringBuilder("# ").append(title).append("\n\n");
        sb.append("| Severity | Code | Path | Offset | Message | Expected | Actual |\n");
        sb.append("|---|---|---|---|---|---|---|\n");
        for (Diagnostic d : diagnostics) {
            sb.append("| ").append(d.severity())
              .append(" | ").append(d.code().id())
              .append(" | ").append(nz(d.path()))
              .append(" | ").append(d.byteOffset() >= 0 ? String.format("0x%04X", d.byteOffset()) : "")
              .append(" | ").append(d.message().replace("|", "\\|"))
              .append(" | ").append(nz(d.expected()))
              .append(" | ").append(nz(d.actual()))
              .append(" |\n");
        }
        return sb.toString();
    }

    /** JSON export without external libraries. */
    public String toJson() {
        StringBuilder sb = new StringBuilder();
        sb.append("{\"title\":").append(quote(title)).append(",\"counts\":{");
        Map<Severity, Long> c = countsBySeverity();
        boolean first = true;
        for (Map.Entry<Severity, Long> e : c.entrySet()) {
            if (!first) sb.append(',');
            first = false;
            sb.append(quote(e.getKey().name())).append(':').append(e.getValue());
        }
        sb.append("},\"diagnostics\":[");
        for (int i = 0; i < diagnostics.size(); i++) {
            if (i > 0) sb.append(',');
            writeMap(sb, diagnostics.get(i).toMap());
        }
        return sb.append("]}").toString();
    }

    @SuppressWarnings("unchecked")
    private static void writeMap(StringBuilder sb, Map<String, Object> m) {
        sb.append('{');
        boolean first = true;
        for (Map.Entry<String, Object> e : m.entrySet()) {
            if (!first) sb.append(',');
            first = false;
            sb.append(quote(e.getKey())).append(':');
            Object v = e.getValue();
            if (v instanceof Map<?, ?> nested) writeMap(sb, (Map<String, Object>) nested);
            else if (v instanceof Number) sb.append(v);
            else sb.append(quote(String.valueOf(v)));
        }
        sb.append('}');
    }

    static String quote(String s) {
        StringBuilder sb = new StringBuilder("\"");
        for (char ch : s.toCharArray()) {
            switch (ch) {
                case '"' -> sb.append("\\\"");
                case '\\' -> sb.append("\\\\");
                case '\n' -> sb.append("\\n");
                case '\r' -> sb.append("\\r");
                case '\t' -> sb.append("\\t");
                default -> {
                    if (ch < 0x20) sb.append(String.format("\\u%04x", (int) ch));
                    else sb.append(ch);
                }
            }
        }
        return sb.append('"').toString();
    }

    private static String nz(String s) {
        return s == null ? "" : s.replace("|", "\\|");
    }
}
