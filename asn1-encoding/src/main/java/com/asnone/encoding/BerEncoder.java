package com.asnone.encoding;

import com.asnone.core.ber.BerPrimitives;
import com.asnone.core.codec.Asn1Encoder;
import com.asnone.core.codec.EncodeOptions;
import com.asnone.core.codec.EncodingRule;
import com.asnone.core.codec.ValidationMode;
import com.asnone.core.tag.Tag;
import com.asnone.core.tag.TaggingMode;
import com.asnone.core.type.*;
import com.asnone.core.value.*;
import com.asnone.diagnostics.Diagnostic;
import com.asnone.diagnostics.DiagnosticCode;
import com.asnone.diagnostics.DiagnosticCollector;
import com.asnone.diagnostics.Severity;
import com.asnone.validation.ValueValidator;

import java.io.ByteArrayOutputStream;
import java.math.BigInteger;
import java.util.*;

/**
 * Encoder for the X.690 family: BER, DER and CER.
 * <table>
 *   <caption>Differences between the three rules as implemented</caption>
 *   <tr><th>Aspect</th><th>BER</th><th>DER</th><th>CER</th></tr>
 *   <tr><td>Length form</td><td>definite</td><td>definite, minimal</td><td>indefinite for constructed, definite for primitive</td></tr>
 *   <tr><td>DEFAULT values</td><td>encoded if present</td><td>omitted when equal to default</td><td>omitted when equal to default</td></tr>
 *   <tr><td>SET components</td><td>declaration order</td><td>canonical tag order</td><td>canonical tag order</td></tr>
 *   <tr><td>SET OF elements</td><td>given order</td><td>sorted by encoding</td><td>sorted by encoding</td></tr>
 *   <tr><td>Strings &gt; 1000 octets</td><td>primitive</td><td>primitive</td><td>constructed, 1000-octet segments</td></tr>
 *   <tr><td>BIT STRING with named bits</td><td>as given</td><td>trailing 0 bits removed</td><td>trailing 0 bits removed</td></tr>
 * </table>
 * BOOLEAN TRUE is always 0xFF and REAL uses the canonical base-2 form in all three rules.
 * Stateless and thread-safe.
 */
public final class BerEncoder implements Asn1Encoder {

    private static final int CER_SEGMENT = 1000;

    private final EncodingRule rule;

    public BerEncoder(EncodingRule rule) {
        if (rule != EncodingRule.BER && rule != EncodingRule.DER && rule != EncodingRule.CER) {
            throw new IllegalArgumentException("BerEncoder supports BER, DER and CER, not " + rule);
        }
        this.rule = rule;
    }

    public EncodingRule rule() {
        return rule;
    }

    /** Thrown internally with a ready diagnostic; caught in {@link #encode}. */
    private static final class EncodeError extends RuntimeException {
        final transient Diagnostic diagnostic;

        EncodeError(Diagnostic d) {
            super(d.message(), null, false, false);
            this.diagnostic = d;
        }
    }

    @Override
    public byte[] encode(Asn1Type type, Object value, EncodeOptions options, DiagnosticCollector diagnostics) {
        if (options.validate()) {
            DiagnosticCollector v = new DiagnosticCollector();
            new ValueValidator(options.mode()).validate(type, value, v);
            diagnostics.addAll(v);
            if (v.hasErrors()) return null;
        }
        try {
            return encodeType(type, value, null, "$", options, diagnostics);
        } catch (EncodeError e) {
            diagnostics.report(e.diagnostic);
            return null;
        }
    }

    /** Convenience: encode or throw {@link com.asnone.diagnostics.Asn1EncodingException}. */
    public byte[] encodeOrThrow(Asn1Type type, Object value) {
        DiagnosticCollector d = new DiagnosticCollector();
        byte[] out = encode(type, value, EncodeOptions.of(rule), d);
        d.throwIfErrors("Encoding " + type.typeName() + " with " + rule);
        return out;
    }

    private boolean canonical() {
        return rule != EncodingRule.BER;
    }

    // ===================================================================== dispatch

    private byte[] encodeType(Asn1Type t, Object v, Tag implicitTag, String path, EncodeOptions o, DiagnosticCollector d) {
        if (t instanceof TaggedType tt) {
            Tag outer = implicitTag != null ? implicitTag : tt.tag();
            if (tt.mode() == TaggingMode.EXPLICIT) {
                byte[] inner = encodeType(tt.base(), v, null, path, o, d);
                return tlv(outer, true, inner);
            }
            return encodeType(tt.base(), v, outer, path, o, d);
        }
        if (t instanceof ReferenceType) return encodeType(t.next(), v, implicitTag, path, o, d);

        BuiltinType b = (BuiltinType) t;
        TypeKind k = b.builtinKind();
        if (v == null) throw error(DiagnosticCode.ENC_MISSING_MANDATORY, path, "No value given for " + t.typeName(), null, null);
        Tag tag = implicitTag != null ? implicitTag : k.universalTag();

        switch (k) {
            case BOOLEAN:
                return tlv(tag, false, new byte[]{(byte) (as(Boolean.class, v, path, t) ? 0xFF : 0x00)});
            case INTEGER:
                return tlv(tag, false, BerPrimitives.integerContent(integer(v, path, t)));
            case ENUMERATED:
                return tlv(tag, false, BerPrimitives.integerContent(enumValue((EnumeratedType) b, v, path)));
            case REAL:
                return tlv(tag, false, BerPrimitives.realContent(as(Double.class, v, path, t)));
            case NULL:
                return tlv(tag, false, new byte[0]);
            case OBJECT_IDENTIFIER:
            case RELATIVE_OID: {
                ObjectIdentifier oid = as(ObjectIdentifier.class, v, path, t);
                if (k == TypeKind.OBJECT_IDENTIFIER && oid.absoluteOidProblem() != null) {
                    throw error(DiagnosticCode.ENC_INVALID_VALUE, path, "Cannot encode OBJECT IDENTIFIER " + oid + ": " + oid.absoluteOidProblem(), null, oid);
                }
                return tlv(tag, false, BerPrimitives.oidContent(oid, k == TypeKind.RELATIVE_OID));
            }
            case BIT_STRING: {
                BitString bs = as(BitString.class, v, path, t);
                if (canonical() && ((BitStringType) b).hasNamedBits()) bs = bs.trimTrailingZeros();
                byte[] bytes = bs.bytes();
                byte[] content = new byte[bytes.length + 1];
                content[0] = (byte) bs.unusedBits();
                System.arraycopy(bytes, 0, content, 1, bytes.length);
                if (rule == EncodingRule.CER && content.length > CER_SEGMENT) return cerBitString(tag, bs);
                return tlv(tag, false, content);
            }
            case OCTET_STRING:
                return string(tag, as(byte[].class, v, path, t));
            case ANY: {
                RawValue raw = as(RawValue.class, v, path, t);
                return raw.encoded();
            }
            case SEQUENCE:
                return tlv(tag, true, sequence((ConstructedType) b, v, path, o, d, false));
            case SET:
                return tlv(tag, true, sequence((ConstructedType) b, v, path, o, d, true));
            case SEQUENCE_OF:
            case SET_OF:
                return tlv(tag, true, collection((CollectionType) b, v, path, o, d, k == TypeKind.SET_OF));
            case CHOICE: {
                ChoiceValue cv = as(ChoiceValue.class, v, path, t);
                ConstructedType ct = (ConstructedType) b;
                Component alt = ct.component(cv.alternative()).orElseThrow(() -> error(DiagnosticCode.ENC_INVALID_CHOICE, path,
                        "'" + cv.alternative() + "' is not an alternative of " + t.typeName(),
                        ct.components().stream().map(Component::name).toList(), cv.alternative()));
                return encodeType(alt.type(), cv.value(), null, path + "." + cv.alternative(), o, d);
            }
            default:
                if (k.isCharacterString()) {
                    String s = as(String.class, v, path, t);
                    if (canonical() && k.isTime()) checkCanonicalTime(k, s, path, o, d);
                    return string(tag, s.getBytes(CharacterSets.charset(k)));
                }
                throw error(DiagnosticCode.ENC_INVALID_VALUE, path, "Type " + k.asn1Name() + " cannot be encoded", null, null);
        }
    }

    // ===================================================================== constructed

    private byte[] sequence(ConstructedType ct, Object v, String path, EncodeOptions o, DiagnosticCollector d, boolean set) {
        if (!(v instanceof Map<?, ?> m)) throw typeError(path, ct, "Map<String,Object>", v);
        for (Object key : m.keySet()) {
            if (ct.component(String.valueOf(key)).isEmpty()) {
                throw error(DiagnosticCode.ENC_UNKNOWN_FIELD, path + "." + key, "Unexpected field: '" + key
                        + "' is not defined in the ASN.1 specification", ct.components().stream().map(Component::name).toList(), key);
            }
        }
        List<byte[]> parts = new ArrayList<>();
        List<Tag> sortKeys = new ArrayList<>();
        for (Component c : ct.components()) {
            Object cv = m.get(c.name());
            if (cv == null) {
                if (c.mandatory()) {
                    throw error(DiagnosticCode.ENC_MISSING_MANDATORY, path + "." + c.name(),
                            "Missing mandatory field: " + path + "." + c.name(), c.type().typeName(), "absent");
                }
                continue;
            }
            if (c.hasDefault() && canonical() && Values.deepEquals(cv, c.defaultValue())) continue; // X.690 11.5
            parts.add(encodeType(c.type(), cv, null, path + "." + c.name(), o, d));
            sortKeys.add(sortTag(c.type(), cv));
        }
        if (set && canonical()) {
            Integer[] idx = new Integer[parts.size()];
            for (int i = 0; i < idx.length; i++) idx[i] = i;
            Arrays.sort(idx, Comparator.comparing(sortKeys::get));
            List<byte[]> sorted = new ArrayList<>();
            for (Integer i : idx) sorted.add(parts.get(i));
            parts = sorted;
        }
        return concat(parts);
    }

    /** X.680 8.6: canonical order uses the outermost tag; an untagged CHOICE sorts by the chosen alternative's tag (DER 10.3). */
    private static Tag sortTag(Asn1Type t, Object value) {
        Tag tag = Types.outermostTag(t);
        if (tag != null) return tag;
        if (t.builtin() instanceof ConstructedType ct && ct.builtinKind() == TypeKind.CHOICE && value instanceof ChoiceValue cv) {
            return ct.component(cv.alternative()).map(c -> sortTag(c.type(), cv.value())).orElse(Tag.universal(0));
        }
        return Tag.universal(0);
    }

    private byte[] collection(CollectionType ct, Object v, String path, EncodeOptions o, DiagnosticCollector d, boolean setOf) {
        if (!(v instanceof List<?> l)) throw typeError(path, ct, "List<Object>", v);
        List<byte[]> parts = new ArrayList<>();
        for (int i = 0; i < l.size(); i++) parts.add(encodeType(ct.elementType(), l.get(i), null, path + "[" + i + "]", o, d));
        if (setOf && canonical()) parts.sort(BerEncoder::compareEncodings); // X.690 11.6
        return concat(parts);
    }

    /** Octet-wise comparison, the shorter one padded with zero octets (X.690 11.6). */
    static int compareEncodings(byte[] a, byte[] b) {
        int n = Math.max(a.length, b.length);
        for (int i = 0; i < n; i++) {
            int x = i < a.length ? a[i] & 0xFF : 0;
            int y = i < b.length ? b[i] & 0xFF : 0;
            if (x != y) return Integer.compare(x, y);
        }
        return 0;
    }

    // ===================================================================== strings

    private byte[] string(Tag tag, byte[] content) {
        if (rule == EncodingRule.CER && content.length > CER_SEGMENT) {
            List<byte[]> segs = new ArrayList<>();
            for (int off = 0; off < content.length; off += CER_SEGMENT) {
                int n = Math.min(CER_SEGMENT, content.length - off);
                segs.add(tlv(Tag.universal(4), false, Arrays.copyOfRange(content, off, off + n)));
            }
            return tlv(tag, true, concat(segs));
        }
        return tlv(tag, false, content);
    }

    private byte[] cerBitString(Tag tag, BitString bs) {
        byte[] bytes = bs.bytes();
        List<byte[]> segs = new ArrayList<>();
        int per = CER_SEGMENT - 1;
        for (int off = 0; off < bytes.length; off += per) {
            int n = Math.min(per, bytes.length - off);
            boolean last = off + n >= bytes.length;
            byte[] c = new byte[n + 1];
            c[0] = (byte) (last ? bs.unusedBits() : 0);
            System.arraycopy(bytes, off, c, 1, n);
            segs.add(tlv(Tag.universal(3), false, c));
        }
        return tlv(tag, true, concat(segs));
    }

    private void checkCanonicalTime(TypeKind k, String s, String path, EncodeOptions o, DiagnosticCollector d) {
        String problem = k == TypeKind.UTC_TIME ? TimeFormats.checkUtcTime(s, true) : TimeFormats.checkGeneralizedTime(s, true);
        if (problem == null) return;
        Diagnostic diag = Diagnostic.builder(DiagnosticCode.ENC_INVALID_VALUE).path(path)
                .severity(o.mode() == ValidationMode.LENIENT ? Severity.WARNING : Severity.ERROR)
                .message(k.asn1Name() + " '" + s + "' is not in the form required by " + rule + ": " + problem)
                .actual(s).build();
        if (diag.severity().isError()) throw new EncodeError(diag);
        d.report(diag);
    }

    // ===================================================================== TLV

    private byte[] tlv(Tag tag, boolean constructed, byte[] content) {
        byte[] id = BerPrimitives.identifier(tag, constructed);
        if (rule == EncodingRule.CER && constructed) {
            byte[] out = new byte[id.length + 1 + content.length + 2];
            System.arraycopy(id, 0, out, 0, id.length);
            out[id.length] = (byte) 0x80;
            System.arraycopy(content, 0, out, id.length + 1, content.length);
            return out; // last two bytes are 00 00 (end-of-contents)
        }
        byte[] len = BerPrimitives.definiteLength(content.length);
        byte[] out = new byte[id.length + len.length + content.length];
        System.arraycopy(id, 0, out, 0, id.length);
        System.arraycopy(len, 0, out, id.length, len.length);
        System.arraycopy(content, 0, out, id.length + len.length, content.length);
        return out;
    }

    private static byte[] concat(List<byte[]> parts) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (byte[] p : parts) out.writeBytes(p);
        return out.toByteArray();
    }

    // ===================================================================== value helpers

    private static <T> T as(Class<T> cls, Object v, String path, Asn1Type t) {
        if (cls == Double.class && v instanceof Number n) return cls.cast(n.doubleValue());
        if (!cls.isInstance(v)) throw typeError(path, t, cls.getSimpleName(), v);
        return cls.cast(v);
    }

    private static BigInteger integer(Object v, String path, Asn1Type t) {
        BigInteger b = Values.toBigInteger(v);
        if (b == null) throw typeError(path, t, "BigInteger/Long/Integer", v);
        return b;
    }

    private static BigInteger enumValue(EnumeratedType et, Object v, String path) {
        if (!(v instanceof String name)) throw typeError(path, et, "String (enumeration item)", v);
        return et.valueOf(name).orElseThrow(() -> error(DiagnosticCode.ENC_INVALID_VALUE, path,
                "'" + name + "' is not an item of ENUMERATED", et.allItems().stream().map(NamedNumber::name).toList(), name));
    }

    private static EncodeError typeError(String path, Asn1Type t, String expected, Object actual) {
        return error(DiagnosticCode.ENC_TYPE_MISMATCH, path, "Value for " + t.typeName() + " has the wrong Java type",
                expected, Values.describeJavaType(actual));
    }

    private static EncodeError error(DiagnosticCode code, String path, String msg, Object expected, Object actual) {
        return new EncodeError(Diagnostic.builder(code).path(path).message(msg).expected(expected).actual(actual).build());
    }
}
