package com.asnone.core.tree;

import com.asnone.core.tag.Tag;
import com.asnone.core.tag.TaggingMode;
import com.asnone.core.value.Hex;
import com.asnone.core.value.Values;
import com.asnone.diagnostics.Diagnostic;
import com.asnone.diagnostics.Severity;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * One field of a decoded structure, with both its interpreted value and the location of its
 * encoding in the input. This is what a UI tree view and hex viewer consume.
 * <p>
 * Offsets: {@code offset} is the first byte of the identifier octets; the value (content)
 * starts at {@code offset + headerLength}. For indefinite length, {@code contentLength} is -1
 * and {@code totalLength} includes the end-of-contents octets.
 */
public final class DecodedNode {

    private final String name;
    private final String path;
    private final String typeName;
    private final String kind;
    private Tag tag;
    private TaggingMode taggingMode;
    private boolean constructed;
    private long offset = -1;
    private int headerLength;
    private long contentLength;
    private long totalLength;
    private Object value;
    private NodeStatus status = NodeStatus.VALID;
    private final List<DecodedNode> children = new ArrayList<>();
    private final List<Diagnostic> diagnostics = new ArrayList<>();

    public DecodedNode(String name, String path, String typeName, String kind) {
        this.name = name;
        this.path = path;
        this.typeName = typeName;
        this.kind = kind;
    }

    // ------------------------------------------------------------------ accessors
    public String name() { return name; }
    /** Path like {@code $.userAddress.city} or {@code $.items[2]}. */
    public String path() { return path; }
    /** Declared type name, e.g. {@code UserMessage} or {@code INTEGER}. */
    public String typeName() { return typeName; }
    /** Built-in kind, e.g. {@code SEQUENCE}. */
    public String kind() { return kind; }
    public Tag tag() { return tag; }
    public TaggingMode taggingMode() { return taggingMode; }
    public boolean constructed() { return constructed; }
    public long offset() { return offset; }
    public int headerLength() { return headerLength; }
    public long contentLength() { return contentLength; }
    public long totalLength() { return totalLength; }
    public long contentOffset() { return offset < 0 ? -1 : offset + headerLength; }
    public Object value() { return value; }
    public NodeStatus status() { return status; }
    public List<DecodedNode> children() { return Collections.unmodifiableList(children); }
    public List<Diagnostic> diagnostics() { return Collections.unmodifiableList(diagnostics); }

    // ------------------------------------------------------------------ mutators (used by decoders)
    public DecodedNode tag(Tag t, boolean isConstructed) { this.tag = t; this.constructed = isConstructed; return this; }
    public DecodedNode taggingMode(TaggingMode m) { this.taggingMode = m; return this; }
    public DecodedNode span(long off, int header, long content, long total) {
        this.offset = off;
        this.headerLength = header;
        this.contentLength = content;
        this.totalLength = total;
        return this;
    }
    public DecodedNode value(Object v) { this.value = v; return this; }
    public DecodedNode status(NodeStatus s) { this.status = s; return this; }
    public DecodedNode addChild(DecodedNode c) { children.add(c); return this; }

    /** Attaches a diagnostic and downgrades the status accordingly. */
    public DecodedNode addDiagnostic(Diagnostic d) {
        diagnostics.add(d);
        if (d.severity().isError()) status = NodeStatus.INVALID;
        else if (d.severity() == Severity.WARNING && status == NodeStatus.VALID) status = NodeStatus.WARNING;
        return this;
    }

    /** Depth-first search by path. */
    public DecodedNode find(String p) {
        if (p.equals(path)) return this;
        for (DecodedNode c : children) {
            DecodedNode f = c.find(p);
            if (f != null) return f;
        }
        return null;
    }

    /** All nodes in depth-first order. */
    public List<DecodedNode> flatten() {
        List<DecodedNode> out = new ArrayList<>();
        flatten(out);
        return out;
    }

    private void flatten(List<DecodedNode> out) {
        out.add(this);
        for (DecodedNode c : children) c.flatten(out);
    }

    /** Raw hex of this node's full TLV, or empty if absent. */
    public String rawHex(byte[] input) {
        if (offset < 0 || input == null || offset + totalLength > input.length) return "";
        return Hex.spaced(input, (int) offset, (int) totalLength);
    }

    public String displayValue() {
        if (status == NodeStatus.ABSENT) return "<absent>";
        if (!children.isEmpty() && !(value instanceof com.asnone.core.value.ChoiceValue)) return "";
        Object v = value instanceof com.asnone.core.value.ChoiceValue cv ? cv.value() : value;
        if (!children.isEmpty()) return "";
        return Values.toDisplay(v);
    }

    /** Map form for JSON export (UI / REST). */
    public Map<String, Object> toMap(byte[] input, int maxHexBytes) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("name", name);
        m.put("path", path);
        m.put("type", typeName);
        m.put("kind", kind);
        if (tag != null) {
            m.put("tagClass", tag.tagClass().display());
            m.put("tagNumber", tag.number());
            m.put("constructed", constructed);
        }
        if (taggingMode != null) m.put("taggingMode", taggingMode.name());
        if (offset >= 0) {
            m.put("offset", offset);
            m.put("headerLength", headerLength);
            m.put("length", contentLength);
            m.put("totalLength", totalLength);
            if (input != null) {
                int n = (int) Math.min(totalLength, maxHexBytes);
                if (offset + n <= input.length) {
                    m.put("hex", Hex.spaced(input, (int) offset, n) + (n < totalLength ? " ..." : ""));
                }
            }
        }
        m.put("value", displayValue());
        m.put("status", status.name());
        if (!diagnostics.isEmpty()) {
            List<Object> ds = new ArrayList<>();
            for (Diagnostic d : diagnostics) ds.add(d.toMap());
            m.put("diagnostics", ds);
        }
        if (!children.isEmpty()) {
            List<Object> cs = new ArrayList<>();
            for (DecodedNode c : children) cs.add(c.toMap(input, maxHexBytes));
            m.put("children", cs);
        }
        return m;
    }

    /** Text tree in the style of the requirements document. */
    public String render() {
        StringBuilder sb = new StringBuilder();
        render(sb, "", true, true);
        return sb.toString();
    }

    private void render(StringBuilder sb, String indent, boolean last, boolean root) {
        String head = root ? "" : indent + "|-- ";
        sb.append(head).append(name).append(" [").append(typeName).append(']');
        if (status != NodeStatus.VALID) sb.append("  <").append(status).append('>');
        sb.append('\n');
        String childIndent = root ? "" : indent + (last ? "    " : "|   ");
        String detail = childIndent + (children.isEmpty() ? "    " : "|   ");
        if (tag != null) {
            sb.append(detail).append("Tag: ").append(tag.tagClass().display()).append(' ').append(tag.number())
              .append(constructed ? " (constructed)" : " (primitive)");
            if (taggingMode != null) sb.append(", ").append(taggingMode);
            sb.append('\n');
        }
        if (offset >= 0) {
            sb.append(detail).append(String.format("Offset: 0x%04X, Length: %s%n", offset,
                    contentLength < 0 ? "indefinite" : String.valueOf(contentLength)));
        }
        String dv = displayValue();
        if (!dv.isEmpty()) sb.append(detail).append("Value: ").append(dv).append('\n');
        for (Diagnostic d : diagnostics) sb.append(detail).append("! ").append(d.severity()).append(' ')
                .append(d.code().id()).append(": ").append(d.message()).append('\n');
        for (int i = 0; i < children.size(); i++) {
            children.get(i).render(sb, childIndent, i == children.size() - 1, false);
        }
    }
}
