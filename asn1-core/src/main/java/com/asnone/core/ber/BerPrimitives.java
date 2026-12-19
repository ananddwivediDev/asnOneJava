package com.asnone.core.ber;

import com.asnone.core.tag.Tag;
import com.asnone.core.value.ObjectIdentifier;

import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.List;

/**
 * Low-level X.690 building blocks shared by the BER/DER/CER encoder and decoder:
 * identifier and length octets, INTEGER, OBJECT IDENTIFIER and REAL content octets.
 */
public final class BerPrimitives {

    private BerPrimitives() {
    }

    // ------------------------------------------------------------ identifier / length

    /** Identifier octets (X.690 8.1.2): low tag numbers in one octet, high numbers in base-128. */
    public static byte[] identifier(Tag tag, boolean constructed) {
        int first = tag.tagClass().bits() | (constructed ? 0x20 : 0);
        if (tag.number() < 31) return new byte[]{(byte) (first | (int) tag.number())};
        byte[] num = base128(BigInteger.valueOf(tag.number()));
        byte[] out = new byte[num.length + 1];
        out[0] = (byte) (first | 0x1F);
        System.arraycopy(num, 0, out, 1, num.length);
        return out;
    }

    /** Definite length octets in the shortest form (X.690 8.1.3, DER 10.1). */
    public static byte[] definiteLength(long length) {
        if (length < 0x80) return new byte[]{(byte) length};
        int n = 0;
        for (long l = length; l > 0; l >>>= 8) n++;
        byte[] out = new byte[n + 1];
        out[0] = (byte) (0x80 | n);
        for (int i = n; i >= 1; i--) {
            out[i] = (byte) length;
            length >>>= 8;
        }
        return out;
    }

    /** Base-128 big-endian with continuation bits (used for tag numbers and OID arcs). */
    public static byte[] base128(BigInteger v) {
        if (v.signum() == 0) return new byte[]{0};
        List<Byte> rev = new ArrayList<>();
        BigInteger x = v;
        BigInteger mask = BigInteger.valueOf(0x7F);
        boolean first = true;
        while (x.signum() > 0) {
            int b = x.and(mask).intValue();
            rev.add((byte) (first ? b : (b | 0x80)));
            first = false;
            x = x.shiftRight(7);
        }
        byte[] out = new byte[rev.size()];
        for (int i = 0; i < out.length; i++) out[i] = rev.get(rev.size() - 1 - i);
        return out;
    }

    // ------------------------------------------------------------ INTEGER

    /** Minimal two's complement content octets (X.690 8.3). */
    public static byte[] integerContent(BigInteger v) {
        return v.toByteArray();
    }

    /** True if the first 9 bits are all 0 or all 1 (forbidden by X.690 8.3.2). */
    public static boolean integerNotMinimal(byte[] content, int off, int len) {
        if (len < 2) return false;
        int a = content[off] & 0xFF, b = content[off + 1] & 0x80;
        return (a == 0x00 && b == 0) || (a == 0xFF && b != 0);
    }

    // ------------------------------------------------------------ OBJECT IDENTIFIER

    public static byte[] oidContent(ObjectIdentifier oid, boolean relative) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        List<BigInteger> arcs = oid.arcs();
        int start = 0;
        if (!relative) {
            BigInteger first = arcs.get(0).multiply(BigInteger.valueOf(40)).add(arcs.get(1));
            out.writeBytes(base128(first));
            start = 2;
        }
        for (int i = start; i < arcs.size(); i++) out.writeBytes(base128(arcs.get(i)));
        return out.toByteArray();
    }

    /**
     * Decodes OID content octets.
     *
     * @return the OID, or throws IllegalArgumentException describing the problem
     */
    public static ObjectIdentifier decodeOid(byte[] data, int off, int len, boolean relative) {
        if (len == 0) throw new IllegalArgumentException("OBJECT IDENTIFIER content is empty");
        List<BigInteger> subs = new ArrayList<>();
        BigInteger cur = BigInteger.ZERO;
        boolean startOfSub = true;
        for (int i = 0; i < len; i++) {
            int b = data[off + i] & 0xFF;
            if (startOfSub && b == 0x80) {
                throw new IllegalArgumentException("sub-identifier at content octet " + i + " starts with 0x80 (non-minimal)");
            }
            cur = cur.shiftLeft(7).or(BigInteger.valueOf(b & 0x7F));
            startOfSub = (b & 0x80) == 0;
            if (startOfSub) {
                subs.add(cur);
                cur = BigInteger.ZERO;
            }
        }
        if (!startOfSub) throw new IllegalArgumentException("last sub-identifier is not terminated (bit 8 of the last octet is set)");
        List<BigInteger> arcs = new ArrayList<>();
        if (relative) {
            arcs.addAll(subs);
        } else {
            BigInteger first = subs.get(0);
            BigInteger forty = BigInteger.valueOf(40);
            if (first.compareTo(BigInteger.valueOf(80)) < 0) {
                arcs.add(first.divide(forty));
                arcs.add(first.mod(forty));
            } else {
                arcs.add(BigInteger.TWO);
                arcs.add(first.subtract(BigInteger.valueOf(80)));
            }
            arcs.addAll(subs.subList(1, subs.size()));
        }
        return new ObjectIdentifier(arcs);
    }

    // ------------------------------------------------------------ REAL (X.690 8.5, DER 11.3)

    /** Canonical (DER/CER) binary encoding: base 2, scale factor 0, odd mantissa. */
    public static byte[] realContent(double d) {
        if (d == 0.0) {
            return (1 / d < 0) ? new byte[]{0x43} : new byte[0]; // -0 / +0
        }
        if (Double.isNaN(d)) return new byte[]{0x42};
        if (Double.isInfinite(d)) return new byte[]{(byte) (d > 0 ? 0x40 : 0x41)};
        long bits = Double.doubleToLongBits(d);
        boolean negative = bits < 0;
        int exp = (int) ((bits >>> 52) & 0x7FF);
        long mantissa = bits & 0xFFFFFFFFFFFFFL;
        if (exp == 0) {
            exp = 1;
        } else {
            mantissa |= 1L << 52;
        }
        int e = exp - 1075;
        while ((mantissa & 1) == 0) {
            mantissa >>>= 1;
            e++;
        }
        byte[] expBytes = BigInteger.valueOf(e).toByteArray();
        byte[] manBytes = BigInteger.valueOf(mantissa).toByteArray();
        if (manBytes.length > 1 && manBytes[0] == 0) manBytes = java.util.Arrays.copyOfRange(manBytes, 1, manBytes.length);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        int first = 0x80 | (negative ? 0x40 : 0);
        if (expBytes.length <= 3) {
            out.write(first | (expBytes.length - 1));
        } else {
            out.write(first | 0x03);
            out.write(expBytes.length);
        }
        out.writeBytes(expBytes);
        out.writeBytes(manBytes);
        return out.toByteArray();
    }

    /** Result of decoding REAL content: value and whether the form is canonical for DER/CER. */
    public record RealDecoding(double value, boolean canonical, String form) {
    }

    /** Decodes REAL content octets (binary, decimal and special forms). */
    public static RealDecoding decodeReal(byte[] data, int off, int len) {
        if (len == 0) return new RealDecoding(0.0, true, "zero");
        int first = data[off] & 0xFF;
        if ((first & 0x80) != 0) {
            boolean negative = (first & 0x40) != 0;
            int baseBits = (first >> 4) & 0x03;
            if (baseBits == 3) throw new IllegalArgumentException("REAL base bits 11 are reserved");
            int base = baseBits == 0 ? 2 : baseBits == 1 ? 8 : 16;
            int scale = (first >> 2) & 0x03;
            int expFormat = first & 0x03;
            int p = 1;
            int expLen;
            if (expFormat < 3) {
                expLen = expFormat + 1;
            } else {
                if (len < 2) throw new IllegalArgumentException("REAL exponent length octet missing");
                expLen = data[off + 1] & 0xFF;
                p = 2;
            }
            if (p + expLen > len) throw new IllegalArgumentException("REAL exponent (" + expLen + " octets) runs past the content");
            BigInteger e = new BigInteger(java.util.Arrays.copyOfRange(data, off + p, off + p + expLen));
            BigInteger n = new BigInteger(1, java.util.Arrays.copyOfRange(data, off + p + expLen, off + len));
            int bitsPerDigit = base == 2 ? 1 : base == 8 ? 3 : 4;
            BigDecimal v = new BigDecimal(n).multiply(BigDecimal.valueOf(2).pow(scale));
            int e2 = e.intValue() * bitsPerDigit;
            double value = (e2 >= 0 ? v.multiply(BigDecimal.valueOf(2).pow(Math.min(e2, 4000))) :
                    v.divide(BigDecimal.valueOf(2).pow(Math.min(-e2, 4000)))).doubleValue();
            boolean canonical = base == 2 && scale == 0 && n.testBit(0) && (expFormat < 3 || expLen > 3)
                    && java.util.Arrays.equals(e.toByteArray(), java.util.Arrays.copyOfRange(data, off + p, off + p + expLen));
            return new RealDecoding(negative ? -value : value, canonical, "binary base " + base);
        }
        if ((first & 0x40) != 0) {
            if (len != 1) throw new IllegalArgumentException("REAL special value must be one octet");
            return switch (first) {
                case 0x40 -> new RealDecoding(Double.POSITIVE_INFINITY, true, "PLUS-INFINITY");
                case 0x41 -> new RealDecoding(Double.NEGATIVE_INFINITY, true, "MINUS-INFINITY");
                case 0x42 -> new RealDecoding(Double.NaN, true, "NOT-A-NUMBER");
                case 0x43 -> new RealDecoding(-0.0, true, "minus zero");
                default -> throw new IllegalArgumentException(String.format("unknown REAL special value 0x%02X", first));
            };
        }
        int nr = first & 0x3F;
        if (nr < 1 || nr > 3) throw new IllegalArgumentException("REAL decimal form NR" + nr + " is not defined");
        String text = new String(data, off + 1, len - 1, java.nio.charset.StandardCharsets.US_ASCII).trim().replace(',', '.');
        try {
            return new RealDecoding(Double.parseDouble(text), false, "decimal NR" + nr);
        } catch (NumberFormatException ex) {
            throw new IllegalArgumentException("REAL decimal content '" + text + "' is not a number");
        }
    }
}
