package com.asnone.decoding;

import com.asnone.core.tag.Tag;
import com.asnone.core.tag.TagClass;
import com.asnone.diagnostics.Diagnostic;
import com.asnone.diagnostics.DiagnosticCode;

import java.util.function.Consumer;

/**
 * Reads TLV headers from a byte array with full bounds checking. Used by the schema-driven
 * decoder and by the schema-less {@link TlvInspector}.
 */
public final class TlvReader {

    /** Unrecoverable problem in the current TLV; carries the diagnostic already built. */
    public static final class TlvException extends RuntimeException {
        private final transient Diagnostic diagnostic;

        public TlvException(Diagnostic d) {
            super(d.message(), null, false, false);
            this.diagnostic = d;
        }

        public Diagnostic diagnostic() {
            return diagnostic;
        }
    }

    private final byte[] data;
    /** Receives non-fatal findings, e.g. non-minimal length octets (checked only when canonical). */
    private final Consumer<Diagnostic> nonCanonical;
    private final boolean canonical;

    public TlvReader(byte[] data, boolean canonical, Consumer<Diagnostic> nonCanonical) {
        this.data = data;
        this.canonical = canonical;
        this.nonCanonical = nonCanonical;
    }

    public byte[] data() {
        return data;
    }

    public int byteAt(long pos) {
        return data[(int) pos] & 0xFF;
    }

    /** True if the two octets at {@code pos} are the end-of-contents marker 00 00. */
    public boolean isEoc(long pos, long limit) {
        return pos + 2 <= limit && data[(int) pos] == 0 && data[(int) pos + 1] == 0;
    }

    /**
     * Reads the header at {@code pos}; content must fit before {@code limit}.
     *
     * @param path field path for diagnostics
     */
    public TlvHeader readHeader(long pos, long limit, String path) {
        if (pos >= limit) {
            throw fail(DiagnosticCode.DEC_TRUNCATED, pos, path, "Data ended where a TLV (tag-length-value) was expected",
                    "at least 2 bytes", "0 bytes");
        }
        int first = byteAt(pos);
        TagClass cls = TagClass.fromBits(first);
        boolean constructed = (first & 0x20) != 0;
        long number = first & 0x1F;
        long p = pos + 1;
        if (number == 0x1F) {
            number = 0;
            int count = 0;
            while (true) {
                if (p >= limit) throw fail(DiagnosticCode.DEC_TRUNCATED, pos, path, "Data ended inside a multi-byte tag number", null, null);
                int b = byteAt(p++);
                if (count == 0 && b == 0x80) {
                    report(DiagnosticCode.DEC_NON_CANONICAL, pos, path, "High tag number starts with 0x80 (leading zero bits)");
                }
                number = (number << 7) | (b & 0x7F);
                if (++count > 8 || number > Integer.MAX_VALUE) {
                    throw fail(DiagnosticCode.DEC_INVALID_VALUE, pos, path, "Tag number is too large (more than 31 bits)", null, null);
                }
                if ((b & 0x80) == 0) break;
            }
            if (number < 31) report(DiagnosticCode.DEC_NON_CANONICAL, pos, path,
                    "Tag number " + number + " uses the multi-byte form but fits in one octet");
        }
        if (p >= limit) throw fail(DiagnosticCode.DEC_TRUNCATED, pos, path, "Data ended before the length octets", "length octet", "end of data");
        int lb = byteAt(p++);
        long length;
        if (lb < 0x80) {
            length = lb;
        } else if (lb == 0x80) {
            if (!constructed) {
                throw fail(DiagnosticCode.DEC_INVALID_LENGTH, pos, path, "Indefinite length (0x80) is only allowed for constructed encodings",
                        "definite length", "0x80");
            }
            length = -1;
        } else if (lb == 0xFF) {
            throw fail(DiagnosticCode.DEC_INVALID_LENGTH, pos, path, "Length octet 0xFF is reserved (X.690 8.1.3.5)", null, "0xFF");
        } else {
            int n = lb & 0x7F;
            if (n > 8) throw fail(DiagnosticCode.DEC_INVALID_LENGTH, pos, path, "Length uses " + n + " octets; at most 8 are supported", null, n);
            if (p + n > limit) throw fail(DiagnosticCode.DEC_TRUNCATED, pos, path, "Data ended inside the length octets",
                    n + " length octets", (limit - p) + " bytes");
            length = 0;
            for (int i = 0; i < n; i++) length = (length << 8) | byteAt(p++);
            if (length < 0) throw fail(DiagnosticCode.DEC_INVALID_LENGTH, pos, path, "Length does not fit in 63 bits", null, null);
            if (canonical && (length < 0x80 || (byteAt(p - n) == 0))) {
                report(DiagnosticCode.DEC_NON_CANONICAL, pos, path, "Length " + length + " is not encoded in the shortest form ("
                        + n + " length octets)");
            }
        }
        TlvHeader h = new TlvHeader(pos, new Tag(cls, number), constructed, (int) (p - pos), length);
        if (length >= 0 && h.contentEnd() > limit) {
            throw fail(DiagnosticCode.DEC_INVALID_LENGTH, pos, path,
                    "Invalid length: " + h.tag().describe() + " declares " + length + " content bytes but only "
                            + (limit - h.contentStart()) + " are available",
                    "at least " + length + " bytes", (limit - h.contentStart()) + " bytes");
        }
        return h;
    }

    /** Finds the end (exclusive, including EOC) of a TLV, walking nested indefinite lengths. */
    public long endOf(TlvHeader h, long limit, String path, int depth) {
        if (!h.indefinite()) return h.contentEnd();
        if (depth > 256) throw fail(DiagnosticCode.DEC_DEPTH_EXCEEDED, h.offset(), path, "Indefinite-length nesting is too deep", null, null);
        long p = h.contentStart();
        while (true) {
            if (p + 2 > limit) {
                throw fail(DiagnosticCode.DEC_TRUNCATED, h.offset(), path, "Indefinite-length " + h.tag().describe()
                        + " is missing its end-of-contents octets (00 00)", "00 00", "end of data");
            }
            if (isEoc(p, limit)) return p + 2;
            TlvHeader child = readHeader(p, limit, path);
            p = endOf(child, limit, path, depth + 1);
        }
    }

    private void report(DiagnosticCode code, long pos, String path, String msg) {
        if (canonical) nonCanonical.accept(Diagnostic.builder(code).offset(pos).path(path).message(msg).build());
    }

    private static TlvException fail(DiagnosticCode code, long pos, String path, String msg, Object expected, Object actual) {
        return new TlvException(Diagnostic.builder(code).offset(pos).path(path).message(msg).expected(expected).actual(actual).build());
    }
}
