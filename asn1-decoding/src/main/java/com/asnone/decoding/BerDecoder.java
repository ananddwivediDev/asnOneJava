package com.asnone.decoding;

import com.asnone.core.ber.BerPrimitives;
import com.asnone.core.codec.Asn1Decoder;
import com.asnone.core.codec.DecodeOptions;
import com.asnone.core.codec.EncodingRule;
import com.asnone.core.tag.Tag;
import com.asnone.core.tag.TaggingMode;
import com.asnone.core.tree.DecodeResult;
import com.asnone.core.tree.DecodedNode;
import com.asnone.core.tree.NodeStatus;
import com.asnone.core.type.*;
import com.asnone.core.value.*;
import com.asnone.diagnostics.Diagnostic;
import com.asnone.diagnostics.DiagnosticCode;
import com.asnone.diagnostics.DiagnosticCollector;
import com.asnone.diagnostics.Severity;
import com.asnone.validation.ValueValidator;

import java.io.ByteArrayOutputStream;
import java.math.BigInteger;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.util.*;

/**
 * Schema-driven decoder for BER, DER and CER.
 * <p>
 * Produces both the reconstructed value and a {@link DecodedNode} tree with byte offsets, header
 * lengths, tags, tagging modes and a per-field status. DER and CER inputs are additionally
 * checked for canonical form (minimal lengths, BOOLEAN 0xFF, DEFAULT omission, SET and SET OF
 * ordering, unused bits, time formats...). In STRICT mode such deviations are errors; in
 * LENIENT mode they are warnings.
 * <p>
 * The decoder recovers where the TLV structure allows it: an element with a wrong tag or a bad
 * value is reported and skipped, and decoding continues with the next element. A broken TLV
 * header stops the enclosing structure only.
 * <p>
 * Stateless and thread-safe (all state lives in a per-call context).
 */
public final class BerDecoder implements Asn1Decoder {

    private final EncodingRule rule;

    public BerDecoder(EncodingRule rule) {
        if (rule != EncodingRule.BER && rule != EncodingRule.DER && rule != EncodingRule.CER) {
            throw new IllegalArgumentException("BerDecoder supports BER, DER and CER, not " + rule);
        }
        this.rule = rule;
    }

    @Override
    public DecodeResult decode(Asn1Type type, byte[] input, DecodeOptions options) {
        Ctx ctx = new Ctx(input, options, rule);
        DecodedNode root;
        Cursor cur = new Cursor(0, input.length, false);
        boolean failed = false;
        try {
            root = ctx.decode(type, cur, Types.displayName(type), "$", null, null, 0);
        } catch (TlvReader.TlvException e) {
            ctx.d.report(e.diagnostic());
            root = new DecodedNode(Types.displayName(type), "$", Types.displayName(type), type.kind().asn1Name());
            root.addDiagnostic(e.diagnostic());
            failed = true;
        }
        if (!failed && !options.allowTrailingData() && cur.pos < input.length && !ctx.d.hasFatal()) {
            ctx.report(Diagnostic.builder(DiagnosticCode.DEC_TRAILING_DATA).offset(cur.pos).path("$")
                    .message((input.length - cur.pos) + " byte(s) follow the end of the top-level " + root.typeName() + " value")
                    .expected("end of data at offset " + cur.pos).actual(input.length + " bytes in total")
                    .suggestion("Check that the input contains exactly one value, or enable allowTrailingData").build(), root);
        }
        if (options.validate() && root.value() != null) ctx.validate(type, root);
        return new DecodeResult(root.value(), root, ctx.d, List.copyOf(ctx.trace), cur.pos);
    }

    /** Position inside a constructed encoding. {@code end} is exclusive. */
    private static final class Cursor {
        long pos;
        final long end;
        final boolean indefinite;

        Cursor(long pos, long end, boolean indefinite) {
            this.pos = pos;
            this.end = end;
            this.indefinite = indefinite;
        }
    }

    /** Per-call state. */
    private static final class Ctx {
        final byte[] in;
        final DecodeOptions o;
        final EncodingRule rule;
        final boolean canonical;
        final DiagnosticCollector d = new DiagnosticCollector();
        final List<String> trace = new ArrayList<>();
        final TlvReader reader;
        /** Diagnostic reported by the TLV reader for the header being read; attached to the next node. */
        final List<Diagnostic> headerFindings = new ArrayList<>();

        Ctx(byte[] in, DecodeOptions o, EncodingRule rule) {
            this.in = in;
            this.o = o;
            this.rule = rule;
            this.canonical = rule != EncodingRule.BER;
            this.reader = new TlvReader(in, canonical, diag -> headerFindings.add(adjust(diag)));
        }

        // ------------------------------------------------------------- reporting

        Diagnostic adjust(Diagnostic diag) {
            if (diag.code() == DiagnosticCode.DEC_NON_CANONICAL && !o.strict()) {
                return Diagnostic.builder(diag.code()).severity(Severity.WARNING).message(diag.message() + " (not allowed in " + rule + ")")
                        .path(diag.path()).offset(diag.byteOffset()).expected(diag.expected()).actual(diag.actual())
                        .suggestion(diag.suggestion()).build();
            }
            if (diag.code() == DiagnosticCode.DEC_NON_CANONICAL && !diag.message().contains(rule.name())) {
                return Diagnostic.builder(diag.code()).severity(diag.severity()).message(diag.message() + " (not allowed in " + rule + ")")
                        .path(diag.path()).offset(diag.byteOffset()).expected(diag.expected()).actual(diag.actual())
                        .suggestion(diag.suggestion()).build();
            }
            return diag;
        }

        void report(Diagnostic diag, DecodedNode node) {
            Diagnostic a = adjust(diag);
            d.report(a);
            if (node != null) node.addDiagnostic(a);
        }

        void nonCanonical(long offset, String path, String msg, DecodedNode node) {
            if (!canonical) return;
            report(Diagnostic.builder(DiagnosticCode.DEC_NON_CANONICAL).offset(offset).path(path).message(msg).build(), node);
        }

        /** Severity for recoverable structural problems: ERROR in strict mode, WARNING in lenient. */
        Severity soft() {
            return o.strict() ? Severity.ERROR : Severity.WARNING;
        }

        void trace(String fmt, Object... args) {
            if (o.trace()) trace.add(String.format(fmt, args));
        }

        TlvHeader header(Cursor cur, String path) {
            headerFindings.clear();
            return reader.readHeader(cur.pos, cur.end, path);
        }

        void attachHeaderFindings(DecodedNode node) {
            for (Diagnostic f : headerFindings) {
                d.report(f);
                node.addDiagnostic(f);
            }
            headerFindings.clear();
        }

        boolean hasMore(Cursor c) {
            if (c.indefinite) return !(reader.isEoc(c.pos, c.end)) && c.pos < c.end;
            return c.pos < c.end;
        }

        /** After the children of an indefinite-length TLV: consume the EOC octets. */
        void closeIndefinite(Cursor c, DecodedNode node, String path) {
            if (!c.indefinite) return;
            if (reader.isEoc(c.pos, c.end)) {
                c.pos += 2;
            } else {
                report(Diagnostic.builder(DiagnosticCode.DEC_TRUNCATED).offset(c.pos).path(path)
                        .message("Missing end-of-contents octets (00 00) of indefinite-length encoding").expected("00 00")
                        .actual(c.pos < in.length ? String.format("0x%02X", in[(int) c.pos]) : "end of data").build(), node);
            }
        }

        // ------------------------------------------------------------- dispatch

        /**
         * Decodes one value of {@code t} at {@code cur.pos} and advances the cursor.
         *
         * @param implicitTag tag replacing the outermost tag (IMPLICIT tagging), or null
         * @param implicitMode tagging mode to display on the node, or null
         */
        DecodedNode decode(Asn1Type t, Cursor cur, String name, String path, Tag implicitTag, TaggingMode implicitMode, int depth) {
            if (depth > o.maxDepth()) {
                throw new TlvReader.TlvException(Diagnostic.builder(DiagnosticCode.DEC_DEPTH_EXCEEDED).offset(cur.pos).path(path)
                        .message("Nesting depth exceeds the limit of " + o.maxDepth())
                        .suggestion("Increase DecodeOptions.maxDepth if the data is trusted").build());
            }
            String typeName = Types.displayName(t);
            Asn1Type x = t;
            while (x instanceof ReferenceType) x = x.next();

            if (x instanceof TaggedType tt) {
                Tag expected = implicitTag != null ? implicitTag : tt.tag();
                if (tt.mode() == TaggingMode.IMPLICIT) {
                    return renamed(decode(tt.base(), cur, name, path, expected, implicitMode != null ? implicitMode : TaggingMode.IMPLICIT, depth + 1), typeName);
                }
                return explicit(tt, expected, cur, name, path, typeName, implicitMode, depth);
            }
            BuiltinType b = (BuiltinType) x;
            TypeKind k = b.builtinKind();
            if (k == TypeKind.CHOICE) return choice((ConstructedType) b, cur, name, path, typeName, depth);
            if (k == TypeKind.ANY) return any(cur, name, path, typeName);

            Tag expected = implicitTag != null ? implicitTag : k.universalTag();
            TlvHeader h = header(cur, path);
            DecodedNode node = new DecodedNode(name, path, typeName, k.asn1Name());
            node.tag(h.tag(), h.constructed()).taggingMode(implicitMode);
            attachHeaderFindings(node);
            trace("0x%04X %s %s len=%s -> %s %s", h.offset(), h.tag(), h.constructed() ? "constructed" : "primitive",
                    h.indefinite() ? "indefinite" : h.length(), path, typeName);

            if (!h.tag().equals(expected)) {
                long end = reader.endOf(h, cur.end, path, 0);
                node.span(h.offset(), h.headerLength(), h.length(), end - h.offset());
                report(Diagnostic.builder(DiagnosticCode.DEC_TAG_MISMATCH).offset(h.offset()).path(path)
                        .message("Invalid tag: expected " + expected.describe() + " for " + typeName + ", received " + h.tag().describe())
                        .expected(expected).actual(h.tag()).build(), node);
                cur.pos = end;
                return node;
            }
            if (canonical && rule == EncodingRule.CER && h.constructed() && !h.indefinite()) {
                nonCanonical(h.offset(), path, "Constructed encodings must use the indefinite length form", node);
            }
            if (rule == EncodingRule.DER && h.indefinite()) {
                nonCanonical(h.offset(), path, "Indefinite length is not allowed", node);
            }

            switch (k) {
                case SEQUENCE, SET, SEQUENCE_OF, SET_OF -> constructed(b, h, cur, node, path, depth);
                default -> primitive(b, h, cur, node, path, depth);
            }
            return node;
        }

        private DecodedNode renamed(DecodedNode n, String typeName) {
            if (n.typeName().equals(typeName)) return n;
            DecodedNode r = new DecodedNode(n.name(), n.path(), typeName, n.kind());
            copyInto(n, r);
            return r;
        }

        private void copyInto(DecodedNode from, DecodedNode to) {
            to.tag(from.tag(), from.constructed()).taggingMode(from.taggingMode())
                    .span(from.offset(), from.headerLength(), from.contentLength(), from.totalLength())
                    .value(from.value());
            for (DecodedNode c : from.children()) to.addChild(c);
            for (Diagnostic dg : from.diagnostics()) to.addDiagnostic(dg);
            to.status(from.status());
        }

        private DecodedNode explicit(TaggedType tt, Tag expected, Cursor cur, String name, String path, String typeName,
                                     TaggingMode shownMode, int depth) {
            TlvHeader h = header(cur, path);
            DecodedNode node = new DecodedNode(name, path, typeName, tt.base().kind().asn1Name());
            node.tag(h.tag(), h.constructed()).taggingMode(shownMode != null ? shownMode : TaggingMode.EXPLICIT);
            attachHeaderFindings(node);
            trace("0x%04X %s EXPLICIT len=%s -> %s %s", h.offset(), h.tag(), h.indefinite() ? "indefinite" : h.length(), path, typeName);
            long end = reader.endOf(h, cur.end, path, 0);
            node.span(h.offset(), h.headerLength(), h.length(), end - h.offset());
            if (!h.tag().equals(expected)) {
                report(Diagnostic.builder(DiagnosticCode.DEC_TAG_MISMATCH).offset(h.offset()).path(path)
                        .message("Invalid tag: expected " + expected.describe() + " (EXPLICIT) for " + typeName + ", received " + h.tag().describe())
                        .expected(expected).actual(h.tag()).build(), node);
                cur.pos = end;
                return node;
            }
            if (!h.constructed()) {
                report(Diagnostic.builder(DiagnosticCode.DEC_FORM_MISMATCH).offset(h.offset()).path(path)
                        .message("EXPLICIT tag " + h.tag() + " must use the constructed form, but the primitive bit is set")
                        .expected("constructed").actual("primitive").build(), node);
                cur.pos = end;
                return node;
            }
            if (rule == EncodingRule.DER && h.indefinite()) nonCanonical(h.offset(), path, "Indefinite length is not allowed", node);
            if (rule == EncodingRule.CER && !h.indefinite()) nonCanonical(h.offset(), path, "Constructed encodings must use the indefinite length form", node);
            Cursor inner = new Cursor(h.contentStart(), h.indefinite() ? cur.end : h.contentEnd(), h.indefinite());
            DecodedNode child = decode(tt.base(), inner, "<content>", path, null, null, depth + 1);
            node.addChild(child).value(child.value());
            if (child.status() == NodeStatus.INVALID) node.status(NodeStatus.INVALID);
            if (hasMore(inner) && !inner.indefinite) {
                report(Diagnostic.builder(DiagnosticCode.DEC_UNEXPECTED_ELEMENT).severity(soft()).offset(inner.pos).path(path)
                        .message("EXPLICIT tag " + h.tag() + " contains extra data after its single value")
                        .actual((inner.end - inner.pos) + " extra byte(s)").build(), node);
            }
            if (inner.indefinite) {
                while (hasMore(inner)) {
                    TlvHeader extra = header(inner, path);
                    inner.pos = reader.endOf(extra, inner.end, path, 0);
                    report(Diagnostic.builder(DiagnosticCode.DEC_UNEXPECTED_ELEMENT).severity(soft()).offset(extra.offset()).path(path)
                            .message("EXPLICIT tag " + h.tag() + " contains extra element " + extra.tag()).build(), node);
                }
                closeIndefinite(inner, node, path);
            }
            cur.pos = end;
            return node;
        }

        // ------------------------------------------------------------- CHOICE / ANY

        private DecodedNode choice(ConstructedType ct, Cursor cur, String name, String path, String typeName, int depth) {
            TlvHeader h = header(cur, path);
            headerFindings.clear(); // re-read by the alternative
            Component match = null;
            for (Component c : ct.components()) {
                if (Types.possibleTags(c.type()).contains(h.tag()) || Types.matchesAnyTag(c.type())) {
                    match = c;
                    break;
                }
            }
            DecodedNode node = new DecodedNode(name, path, typeName, "CHOICE");
            if (match == null) {
                long end = reader.endOf(h, cur.end, path, 0);
                node.tag(h.tag(), h.constructed()).span(h.offset(), h.headerLength(), h.length(), end - h.offset());
                if (ct.isExtensible()) {
                    report(Diagnostic.builder(DiagnosticCode.DEC_UNKNOWN_EXTENSION).offset(h.offset()).path(path)
                            .message("Unknown alternative with " + h.tag().describe() + " in extensible CHOICE " + typeName + "; kept as raw data")
                            .build(), node);
                    node.value(new ChoiceValue("unknown-extension", new RawValue(Arrays.copyOfRange(in, (int) h.offset(), (int) end))));
                } else {
                    report(Diagnostic.builder(DiagnosticCode.DEC_UNKNOWN_CHOICE).offset(h.offset()).path(path)
                            .message("No alternative of CHOICE " + typeName + " has " + h.tag().describe())
                            .expected(ct.components().stream().map(c -> c.name() + " " + Types.possibleTags(c.type())).toList())
                            .actual(h.tag()).build(), node);
                }
                cur.pos = end;
                return node;
            }
            DecodedNode alt = decode(match.type(), cur, match.name(), path + "." + match.name(), null, null, depth + 1);
            node.tag(alt.tag(), alt.constructed()).span(alt.offset(), alt.headerLength(), alt.contentLength(), alt.totalLength());
            node.addChild(alt).value(new ChoiceValue(match.name(), alt.value()));
            if (alt.status() == NodeStatus.INVALID) node.status(NodeStatus.INVALID);
            return node;
        }

        private DecodedNode any(Cursor cur, String name, String path, String typeName) {
            TlvHeader h = header(cur, path);
            DecodedNode node = new DecodedNode(name, path, typeName, "ANY");
            attachHeaderFindings(node);
            long end = reader.endOf(h, cur.end, path, 0);
            node.tag(h.tag(), h.constructed()).span(h.offset(), h.headerLength(), h.length(), end - h.offset());
            node.value(new RawValue(Arrays.copyOfRange(in, (int) h.offset(), (int) end)));
            cur.pos = end;
            return node;
        }

        // ------------------------------------------------------------- constructed

        private void constructed(BuiltinType b, TlvHeader h, Cursor cur, DecodedNode node, String path, int depth) {
            long end;
            if (!h.constructed()) {
                end = h.contentEnd();
                node.span(h.offset(), h.headerLength(), h.length(), end - h.offset());
                report(Diagnostic.builder(DiagnosticCode.DEC_FORM_MISMATCH).offset(h.offset()).path(path)
                        .message(b.builtinKind().asn1Name() + " must use the constructed form, but the primitive bit is set")
                        .expected("constructed").actual("primitive").build(), node);
                cur.pos = end;
                return;
            }
            Cursor inner = new Cursor(h.contentStart(), h.indefinite() ? cur.end : h.contentEnd(), h.indefinite());
            try {
                switch (b.builtinKind()) {
                    case SEQUENCE -> sequence((ConstructedType) b, inner, node, path, depth);
                    case SET -> set((ConstructedType) b, inner, node, path, depth);
                    default -> collection((CollectionType) b, inner, node, path, depth);
                }
                closeIndefinite(inner, node, path);
            } catch (TlvReader.TlvException e) {
                // broken TLV inside: report, keep partial result, skip the rest of this structure
                report(e.diagnostic(), node);
                if (!h.indefinite()) inner.pos = inner.end;
            }
            end = h.indefinite() ? inner.pos : h.contentEnd();
            node.span(h.offset(), h.headerLength(), h.length(), end - h.offset());
            cur.pos = end;
            for (DecodedNode c : node.children()) {
                if (c.status() == NodeStatus.INVALID && node.status() == NodeStatus.VALID) node.status(NodeStatus.WARNING);
            }
        }

        private void sequence(ConstructedType ct, Cursor inner, DecodedNode node, String path, int depth) {
            Map<String, Object> value = new LinkedHashMap<>();
            for (Component c : ct.components()) {
                String cp = path + "." + c.name();
                boolean present = false;
                if (hasMore(inner)) {
                    TlvHeader peek = reader.readHeader(inner.pos, inner.end, cp);
                    present = Types.matchesAnyTag(c.type()) || Types.possibleTags(c.type()).contains(peek.tag());
                }
                if (present) {
                    DecodedNode child = decode(c.type(), inner, c.name(), cp, null, null, depth + 1);
                    node.addChild(child);
                    if (child.value() != null) value.put(c.name(), child.value());
                    if (c.hasDefault() && canonical && child.value() != null && Values.deepEquals(child.value(), c.defaultValue())) {
                        nonCanonical(child.offset(), cp, "Component '" + c.name() + "' is encoded although it equals its DEFAULT value "
                                + Values.toDisplay(c.defaultValue()), child);
                    }
                } else {
                    absent(c, cp, inner, node, value);
                }
            }
            trailing(ct, inner, node, path);
            node.value(value);
        }

        private void absent(Component c, String cp, Cursor inner, DecodedNode parent, Map<String, Object> value) {
            DecodedNode child = new DecodedNode(c.name(), cp, Types.displayName(c.type()), c.type().kind().asn1Name());
            if (c.hasDefault()) {
                child.value(c.defaultValue()).status(NodeStatus.DEFAULTED);
                value.put(c.name(), c.defaultValue());
            } else if (c.mayBeAbsent()) {
                child.status(NodeStatus.ABSENT);
            } else {
                String found = "end of " + parent.typeName();
                if (hasMore(inner)) {
                    try {
                        found = reader.readHeader(inner.pos, inner.end, cp).tag().describe();
                    } catch (TlvReader.TlvException ignored) {
                        found = "unreadable data";
                    }
                }
                report(Diagnostic.builder(DiagnosticCode.DEC_MISSING_MANDATORY).offset(inner.pos).path(cp)
                        .message("Missing mandatory field: " + cp + " (" + Types.displayName(c.type()) + ")")
                        .expected(Types.possibleTags(c.type()).toString()).actual(found).build(), child);
            }
            parent.addChild(child);
        }

        private void trailing(ConstructedType ct, Cursor inner, DecodedNode node, String path) {
            while (hasMore(inner)) {
                TlvHeader h = reader.readHeader(inner.pos, inner.end, path);
                long end = reader.endOf(h, inner.end, path, 0);
                DecodedNode extra = new DecodedNode(ct.isExtensible() ? "<unknown extension>" : "<unexpected>",
                        path + ".<" + (h.offset()) + ">", "?", "?");
                extra.tag(h.tag(), h.constructed()).span(h.offset(), h.headerLength(), h.length(), end - h.offset())
                        .value(new RawValue(Arrays.copyOfRange(in, (int) h.offset(), (int) end)));
                if (ct.isExtensible()) {
                    report(Diagnostic.builder(DiagnosticCode.DEC_UNKNOWN_EXTENSION).offset(h.offset()).path(path)
                            .message("Unknown extension element " + h.tag().describe() + " in " + node.typeName() + " skipped").build(), extra);
                    extra.status(NodeStatus.WARNING);
                } else {
                    report(Diagnostic.builder(DiagnosticCode.DEC_UNEXPECTED_ELEMENT).severity(soft()).offset(h.offset()).path(path)
                            .message("Unexpected field: element with " + h.tag().describe() + " is not defined in " + node.typeName()
                                    + ", which is not extensible")
                            .actual(h.tag()).suggestion("Check the root type and the specification version").build(), extra);
                }
                node.addChild(extra);
                inner.pos = end;
            }
        }

        private void set(ConstructedType ct, Cursor inner, DecodedNode node, String path, int depth) {
            Map<String, Object> value = new LinkedHashMap<>();
            Map<String, DecodedNode> seen = new HashMap<>();
            Tag previous = null;
            while (hasMore(inner)) {
                TlvHeader h = reader.readHeader(inner.pos, inner.end, path);
                Component match = null;
                for (Component c : ct.components()) {
                    if (Types.possibleTags(c.type()).contains(h.tag())) {
                        match = c;
                        break;
                    }
                }
                if (match == null) {
                    trailingOne(ct, h, inner, node, path);
                    continue;
                }
                if (previous != null && canonical && h.tag().compareTo(previous) < 0) {
                    nonCanonical(h.offset(), path + "." + match.name(), "SET components are not in canonical tag order ("
                            + h.tag() + " after " + previous + ")", node);
                }
                previous = h.tag();
                String cp = path + "." + match.name();
                DecodedNode child = decode(match.type(), inner, match.name(), cp, null, null, depth + 1);
                if (seen.containsKey(match.name())) {
                    report(Diagnostic.builder(DiagnosticCode.DEC_DUPLICATE_COMPONENT).offset(h.offset()).path(cp)
                            .message("SET component '" + match.name() + "' occurs more than once").build(), child);
                } else {
                    seen.put(match.name(), child);
                    if (child.value() != null) value.put(match.name(), child.value());
                }
                node.addChild(child);
                if (match.hasDefault() && canonical && Values.deepEquals(child.value(), match.defaultValue())) {
                    nonCanonical(child.offset(), cp, "Component '" + match.name() + "' is encoded although it equals its DEFAULT value", child);
                }
            }
            for (Component c : ct.components()) {
                if (!seen.containsKey(c.name())) absent(c, path + "." + c.name(), inner, node, value);
            }
            node.value(value);
        }

        private void trailingOne(ConstructedType ct, TlvHeader h, Cursor inner, DecodedNode node, String path) {
            long end = reader.endOf(h, inner.end, path, 0);
            DecodedNode extra = new DecodedNode("<unknown>", path + ".<" + h.offset() + ">", "?", "?");
            extra.tag(h.tag(), h.constructed()).span(h.offset(), h.headerLength(), h.length(), end - h.offset());
            if (ct.isExtensible()) {
                report(Diagnostic.builder(DiagnosticCode.DEC_UNKNOWN_EXTENSION).offset(h.offset()).path(path)
                        .message("Unknown extension element " + h.tag().describe() + " skipped").build(), extra);
            } else {
                report(Diagnostic.builder(DiagnosticCode.DEC_UNEXPECTED_ELEMENT).severity(soft()).offset(h.offset()).path(path)
                        .message("Unexpected field: no component of SET " + node.typeName() + " has " + h.tag().describe()).build(), extra);
            }
            node.addChild(extra);
            inner.pos = end;
        }

        private void collection(CollectionType ct, Cursor inner, DecodedNode node, String path, int depth) {
            List<Object> out = new ArrayList<>();
            byte[] previous = null;
            int i = 0;
            String elemName = ct.elementName() != null ? ct.elementName() : "item";
            while (hasMore(inner)) {
                long start = inner.pos;
                DecodedNode child = decode(ct.elementType(), inner, elemName + "[" + i + "]", path + "[" + i + "]", null, null, depth + 1);
                node.addChild(child);
                out.add(child.value());
                if (canonical && ct.builtinKind() == TypeKind.SET_OF) {
                    byte[] enc = Arrays.copyOfRange(in, (int) start, (int) inner.pos);
                    if (previous != null && compare(previous, enc) > 0) {
                        nonCanonical(start, path + "[" + i + "]", "SET OF elements are not sorted by their encodings", child);
                    }
                    previous = enc;
                }
                i++;
            }
            node.value(out);
        }

        private static int compare(byte[] a, byte[] b) {
            int n = Math.max(a.length, b.length);
            for (int i = 0; i < n; i++) {
                int x = i < a.length ? a[i] & 0xFF : 0, y = i < b.length ? b[i] & 0xFF : 0;
                if (x != y) return Integer.compare(x, y);
            }
            return 0;
        }

        // ------------------------------------------------------------- primitive

        private void primitive(BuiltinType b, TlvHeader h, Cursor cur, DecodedNode node, String path, int depth) {
            TypeKind k = b.builtinKind();
            long end = reader.endOf(h, cur.end, path, 0);
            node.span(h.offset(), h.headerLength(), h.length(), end - h.offset());
            cur.pos = end;
            byte[] content;
            int unusedBits = -1;
            if (h.constructed()) {
                if (!k.allowsSegmentedEncoding()) {
                    report(Diagnostic.builder(DiagnosticCode.DEC_FORM_MISMATCH).offset(h.offset()).path(path)
                            .message(k.asn1Name() + " must use the primitive form, but the constructed bit is set")
                            .expected("primitive").actual("constructed").build(), node);
                    return;
                }
                if (rule == EncodingRule.DER) {
                    nonCanonical(h.offset(), path, k.asn1Name() + " must use the primitive form", node);
                }
                ByteArrayOutputStream acc = new ByteArrayOutputStream();
                int[] unused = {0};
                try {
                    segments(h, cur.end, k == TypeKind.BIT_STRING, acc, unused, path, node, depth);
                } catch (TlvReader.TlvException e) {
                    report(e.diagnostic(), node);
                    return;
                }
                content = acc.toByteArray();
                if (k == TypeKind.BIT_STRING) unusedBits = unused[0];
            } else {
                content = Arrays.copyOfRange(in, (int) h.contentStart(), (int) h.contentEnd());
                if (rule == EncodingRule.CER && content.length > 1000 && k.allowsSegmentedEncoding()) {
                    nonCanonical(h.offset(), path, k.asn1Name() + " longer than 1000 octets must be segmented", node);
                }
            }
            try {
                node.value(value(b, content, unusedBits, h, node, path));
            } catch (IllegalArgumentException e) {
                report(Diagnostic.builder(DiagnosticCode.DEC_INVALID_VALUE).offset(h.offset()).path(path)
                        .message("Invalid " + k.asn1Name() + " content: " + e.getMessage())
                        .actual(Hex.spaced(content, 0, Math.min(content.length, 16)) + (content.length > 16 ? " ..." : "")).build(), node);
            }
        }

        /** Collects the content of a constructed (segmented) string. */
        private void segments(TlvHeader h, long limit, boolean bits, ByteArrayOutputStream acc, int[] unused, String path,
                              DecodedNode node, int depth) {
            if (depth > o.maxDepth()) throw new TlvReader.TlvException(Diagnostic.builder(DiagnosticCode.DEC_DEPTH_EXCEEDED)
                    .offset(h.offset()).path(path).message("Segment nesting too deep").build());
            Cursor c = new Cursor(h.contentStart(), h.indefinite() ? limit : h.contentEnd(), h.indefinite());
            Tag segTag = Tag.universal(bits ? 3 : 4);
            int count = 0;
            while (hasMore(c)) {
                TlvHeader s = reader.readHeader(c.pos, c.end, path);
                if (!s.tag().equals(segTag)) {
                    throw new TlvReader.TlvException(Diagnostic.builder(DiagnosticCode.DEC_TAG_MISMATCH).offset(s.offset()).path(path)
                            .message("Segment of a constructed string must have " + segTag.describe() + ", found " + s.tag().describe())
                            .expected(segTag).actual(s.tag()).build());
                }
                if (s.constructed()) {
                    segments(s, c.end, bits, acc, unused, path, node, depth + 1);
                    c.pos = reader.endOf(s, c.end, path, 0);
                } else {
                    int off = (int) s.contentStart();
                    int len = (int) s.length();
                    if (bits) {
                        if (len < 1) throw new TlvReader.TlvException(Diagnostic.builder(DiagnosticCode.DEC_INVALID_VALUE)
                                .offset(s.offset()).path(path).message("BIT STRING segment has no unused-bits octet").build());
                        if (unused[0] != 0) throw new TlvReader.TlvException(Diagnostic.builder(DiagnosticCode.DEC_INVALID_VALUE)
                                .offset(s.offset()).path(path).message("Only the last BIT STRING segment may have unused bits").build());
                        unused[0] = in[off] & 0xFF;
                        acc.write(in, off + 1, len - 1);
                    } else {
                        acc.write(in, off, len);
                    }
                    if (rule == EncodingRule.CER && len != 1000 && hasMoreAfter(s, c)) {
                        nonCanonical(s.offset(), path, "CER string segments other than the last must be exactly 1000 octets", node);
                    }
                    c.pos = s.contentEnd();
                }
                count++;
            }
            closeIndefinite(c, node, path);
            if (count == 0 && bits) unused[0] = 0;
        }

        private boolean hasMoreAfter(TlvHeader s, Cursor c) {
            Cursor probe = new Cursor(s.contentEnd(), c.end, c.indefinite);
            return hasMore(probe);
        }

        private Object value(BuiltinType b, byte[] c, int segmentedUnused, TlvHeader h, DecodedNode node, String path) {
            TypeKind k = b.builtinKind();
            switch (k) {
                case BOOLEAN: {
                    if (c.length != 1) throw new IllegalArgumentException("BOOLEAN must have exactly 1 content octet, found " + c.length);
                    if (canonical && c[0] != 0 && c[0] != (byte) 0xFF) {
                        nonCanonical(h.offset(), path, String.format("BOOLEAN TRUE must be encoded as 0xFF, found 0x%02X", c[0] & 0xFF), node);
                    }
                    return c[0] != 0;
                }
                case INTEGER:
                case ENUMERATED: {
                    if (c.length == 0) throw new IllegalArgumentException(k.asn1Name() + " has no content octets");
                    if (BerPrimitives.integerNotMinimal(c, 0, c.length)) {
                        report(Diagnostic.builder(DiagnosticCode.DEC_INVALID_VALUE).severity(soft()).offset(h.offset()).path(path)
                                .message(k.asn1Name() + " is not encoded in the minimum number of octets (X.690 8.3.2)")
                                .actual(Hex.spaced(c, 0, Math.min(c.length, 8))).build(), node);
                    }
                    BigInteger v = new BigInteger(c);
                    if (k == TypeKind.INTEGER) return v;
                    EnumeratedType et = (EnumeratedType) b;
                    Optional<String> name = et.nameOf(v);
                    if (name.isPresent()) return name.get();
                    if (et.isExtensible()) {
                        report(Diagnostic.builder(DiagnosticCode.DEC_UNKNOWN_EXTENSION).offset(h.offset()).path(path)
                                .message("ENUMERATED value " + v + " is not known; the type is extensible so it is kept as unknown(" + v + ")").build(), node);
                    } else {
                        report(Diagnostic.builder(DiagnosticCode.DEC_INVALID_VALUE).offset(h.offset()).path(path)
                                .message("ENUMERATED value " + v + " is not defined in " + node.typeName())
                                .expected(et.allItems().stream().map(NamedNumber::toString).toList()).actual(v).build(), node);
                    }
                    return "unknown(" + v + ")";
                }
                case REAL: {
                    BerPrimitives.RealDecoding r = BerPrimitives.decodeReal(c, 0, c.length);
                    if (canonical && !r.canonical()) {
                        nonCanonical(h.offset(), path, "REAL must use the binary base-2 form with an odd mantissa and scale factor 0 (found " + r.form() + ")", node);
                    }
                    return r.value();
                }
                case NULL:
                    if (c.length != 0) throw new IllegalArgumentException("NULL must have no content octets, found " + c.length);
                    return Asn1Null.INSTANCE;
                case OBJECT_IDENTIFIER:
                    return BerPrimitives.decodeOid(c, 0, c.length, false);
                case RELATIVE_OID:
                    return BerPrimitives.decodeOid(c, 0, c.length, true);
                case OCTET_STRING:
                    return c;
                case BIT_STRING: {
                    byte[] data;
                    int unused;
                    if (segmentedUnused >= 0) {
                        data = c;
                        unused = segmentedUnused;
                    } else {
                        if (c.length == 0) throw new IllegalArgumentException("BIT STRING has no unused-bits octet");
                        unused = c[0] & 0xFF;
                        data = Arrays.copyOfRange(c, 1, c.length);
                    }
                    if (unused > 7) throw new IllegalArgumentException("unused-bits octet is " + unused + " (must be 0..7)");
                    if (data.length == 0 && unused != 0) throw new IllegalArgumentException("empty BIT STRING must have 0 unused bits, found " + unused);
                    if (canonical && unused > 0 && (data[data.length - 1] & ((1 << unused) - 1)) != 0) {
                        nonCanonical(h.offset(), path, "Unused bits of BIT STRING must be zero", node);
                    }
                    BitString bs = new BitString(data, data.length * 8 - unused);
                    if (canonical && ((BitStringType) b).hasNamedBits() && bs.bitLength() > 0 && !bs.get(bs.bitLength() - 1)) {
                        nonCanonical(h.offset(), path, "BIT STRING with named bits must not have trailing 0 bits", node);
                    }
                    return bs;
                }
                default:
                    if (k.isCharacterString()) {
                        String s = decodeString(k, c);
                        if (canonical && k.isTime()) {
                            String p = k == TypeKind.UTC_TIME ? TimeFormats.checkUtcTime(s, true) : TimeFormats.checkGeneralizedTime(s, true);
                            if (p != null) nonCanonical(h.offset(), path, k.asn1Name() + " '" + s + "': " + p, node);
                        }
                        return s;
                    }
                    throw new IllegalArgumentException("type " + k.asn1Name() + " cannot be decoded");
            }
        }

        private static String decodeString(TypeKind k, byte[] c) {
            try {
                return CharacterSets.charset(k).newDecoder()
                        .onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT)
                        .decode(ByteBuffer.wrap(c)).toString();
            } catch (CharacterCodingException e) {
                throw new IllegalArgumentException("content octets are not valid " + CharacterSets.charset(k).name() + " for " + k.asn1Name());
            }
        }

        // ------------------------------------------------------------- validation

        void validate(Asn1Type type, DecodedNode root) {
            DiagnosticCollector v = new DiagnosticCollector();
            new ValueValidator(o.mode()).validate(type, root.value(), "$", v, 0);
            Set<String> missingFromDecoder = new HashSet<>();
            for (Diagnostic dg : d.withCode(DiagnosticCode.DEC_MISSING_MANDATORY)) missingFromDecoder.add(dg.path());
            for (Diagnostic dg : v.all()) {
                if (dg.code() == DiagnosticCode.VAL_MISSING_MANDATORY && missingFromDecoder.contains(dg.path())) continue;
                if (dg.code() == DiagnosticCode.VAL_INVALID_ENUMERATION && dg.actual() != null && dg.actual().startsWith("unknown(")) continue;
                DecodedNode n = root.find(dg.path());
                Diagnostic withOffset = n != null && n.offset() >= 0 && dg.byteOffset() < 0
                        ? Diagnostic.builder(dg.code()).severity(dg.severity()).message(dg.message()).path(dg.path())
                          .expected(dg.expected()).actual(dg.actual()).offset(n.offset()).suggestion(dg.suggestion()).build()
                        : dg;
                d.report(withOffset);
                if (n != null) n.addDiagnostic(withOffset);
            }
        }
    }
}
