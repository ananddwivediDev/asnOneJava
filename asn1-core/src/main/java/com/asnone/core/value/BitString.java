package com.asnone.core.value;

import java.util.Arrays;

/**
 * Immutable BIT STRING value. Bit 0 is the most significant bit of the first byte (X.690 numbering).
 */
public final class BitString {

    private final byte[] bytes;
    private final int bitLength;

    public BitString(byte[] bytes, int bitLength) {
        if (bitLength < 0) {
            throw new IllegalArgumentException("bitLength must be >= 0, was " + bitLength);
        }
        if ((bitLength + 7) / 8 != bytes.length) {
            throw new IllegalArgumentException("BIT STRING of " + bitLength + " bits needs " + ((bitLength + 7) / 8)
                    + " bytes but " + bytes.length + " were given");
        }
        this.bytes = bytes.clone();
        this.bitLength = bitLength;
        // clear unused trailing bits so equals() is well defined
        int unused = unusedBits();
        if (unused > 0) this.bytes[this.bytes.length - 1] &= (byte) (0xFF << unused);
    }

    public static final BitString EMPTY = new BitString(new byte[0], 0);

    /** From a string of '0'/'1' characters, e.g. {@code "1011"}. */
    public static BitString fromBinary(String bits) {
        byte[] b = new byte[(bits.length() + 7) / 8];
        for (int i = 0; i < bits.length(); i++) {
            char c = bits.charAt(i);
            if (c == '1') b[i / 8] |= (byte) (0x80 >>> (i % 8));
            else if (c != '0') throw new IllegalArgumentException("Invalid bit character '" + c + "' at position " + i);
        }
        return new BitString(b, bits.length());
    }

    /** From hex digits with explicit bit length. */
    public static BitString fromHex(String hex, int bitLength) {
        return new BitString(Hex.decode(hex), bitLength);
    }

    /** From set bit positions (named bits); length is highest bit + 1. */
    public static BitString fromBits(Iterable<Integer> setBits) {
        int max = -1;
        for (int i : setBits) max = Math.max(max, i);
        byte[] b = new byte[(max + 8) / 8];
        for (int i : setBits) b[i / 8] |= (byte) (0x80 >>> (i % 8));
        return new BitString(b, max + 1);
    }

    public byte[] bytes() { return bytes.clone(); }
    public int bitLength() { return bitLength; }
    public int unusedBits() { return bytes.length * 8 - bitLength; }

    public boolean get(int bit) {
        if (bit < 0 || bit >= bitLength) return false;
        return (bytes[bit / 8] & (0x80 >>> (bit % 8))) != 0;
    }

    /** Copy without trailing zero bits (DER rule for BIT STRINGs with named bits). */
    public BitString trimTrailingZeros() {
        int len = bitLength;
        while (len > 0 && !get(len - 1)) len--;
        if (len == bitLength) return this;
        return new BitString(Arrays.copyOf(bytes, (len + 7) / 8), len);
    }

    public String toBinaryString() {
        StringBuilder sb = new StringBuilder(bitLength);
        for (int i = 0; i < bitLength; i++) sb.append(get(i) ? '1' : '0');
        return sb.toString();
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof BitString b && b.bitLength == bitLength && Arrays.equals(b.bytes, bytes);
    }

    @Override
    public int hashCode() {
        return 31 * Arrays.hashCode(bytes) + bitLength;
    }

    /** ASN.1 value notation: {@code '1011'B} (short) or {@code 'A0F'H} (long, multiple of 4 bits). */
    @Override
    public String toString() {
        if (bitLength <= 64 || bitLength % 4 != 0) return "'" + toBinaryString() + "'B";
        String hex = Hex.encode(bytes);
        return "'" + hex.substring(0, bitLength / 4) + "'H";
    }
}
