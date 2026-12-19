package com.asnone.encoding;

/** Classic hex dump (offset, hex bytes, ASCII) for CLI and logs. */
public final class HexDump {

    private HexDump() {
    }

    public static String dump(byte[] data) {
        StringBuilder sb = new StringBuilder();
        for (int off = 0; off < data.length; off += 16) {
            sb.append(String.format("%08X  ", off));
            StringBuilder ascii = new StringBuilder();
            for (int i = 0; i < 16; i++) {
                if (off + i < data.length) {
                    int b = data[off + i] & 0xFF;
                    sb.append(String.format("%02X ", b));
                    ascii.append(b >= 0x20 && b < 0x7F ? (char) b : '.');
                } else {
                    sb.append("   ");
                }
                if (i == 7) sb.append(' ');
            }
            sb.append(" |").append(ascii).append("|\n");
        }
        return sb.toString();
    }

    /** Bits as text, 8 per group: {@code 00110000 00000011}. */
    public static String binary(byte[] data) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < data.length; i++) {
            if (i > 0) sb.append(' ');
            String s = Integer.toBinaryString(data[i] & 0xFF);
            sb.append("0".repeat(8 - s.length())).append(s);
        }
        return sb.toString();
    }
}
