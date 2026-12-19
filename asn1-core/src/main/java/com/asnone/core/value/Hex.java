package com.asnone.core.value;

/** Hexadecimal helpers. */
public final class Hex {

    private static final char[] DIGITS = "0123456789ABCDEF".toCharArray();

    private Hex() {
    }

    public static String encode(byte[] data) {
        return encode(data, 0, data.length);
    }

    public static String encode(byte[] data, int offset, int length) {
        char[] out = new char[length * 2];
        for (int i = 0; i < length; i++) {
            int b = data[offset + i] & 0xFF;
            out[2 * i] = DIGITS[b >>> 4];
            out[2 * i + 1] = DIGITS[b & 0x0F];
        }
        return new String(out);
    }

    /** Same as {@link #encode} with a space between bytes: {@code 30 03 02 01 05}. */
    public static String spaced(byte[] data, int offset, int length) {
        StringBuilder sb = new StringBuilder(length * 3);
        for (int i = 0; i < length; i++) {
            if (i > 0) sb.append(' ');
            int b = data[offset + i] & 0xFF;
            sb.append(DIGITS[b >>> 4]).append(DIGITS[b & 0x0F]);
        }
        return sb.toString();
    }

    /**
     * Decodes hex text. Whitespace, colons, commas, {@code 0x} prefixes and line breaks are ignored,
     * so pasted dumps like {@code "30 03 02:01 05"} work.
     *
     * @throws IllegalArgumentException with the position of the first invalid character
     */
    public static byte[] decode(String text) {
        StringBuilder clean = new StringBuilder(text.length());
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '0' && i + 1 < text.length() && (text.charAt(i + 1) == 'x' || text.charAt(i + 1) == 'X')) {
                i++;
                continue;
            }
            if (Character.isWhitespace(c) || c == ':' || c == ',' || c == '-') continue;
            if (Character.digit(c, 16) < 0) {
                throw new IllegalArgumentException("Invalid hex character '" + c + "' at position " + i);
            }
            clean.append(c);
        }
        if (clean.length() % 2 != 0) {
            throw new IllegalArgumentException("Hex input has an odd number of digits (" + clean.length() + ")");
        }
        byte[] out = new byte[clean.length() / 2];
        for (int i = 0; i < out.length; i++) {
            out[i] = (byte) Integer.parseInt(clean.substring(2 * i, 2 * i + 2), 16);
        }
        return out;
    }
}
