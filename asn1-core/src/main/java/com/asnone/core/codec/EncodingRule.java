package com.asnone.core.codec;

/** ASN.1 encoding rules known to the toolkit. Implementation status is reported by {@link CodecRegistry}. */
public enum EncodingRule {
    BER("Basic Encoding Rules (X.690)"),
    DER("Distinguished Encoding Rules (X.690)"),
    CER("Canonical Encoding Rules (X.690)"),
    PER_ALIGNED("Packed Encoding Rules, aligned (X.691)"),
    PER_UNALIGNED("Packed Encoding Rules, unaligned (X.691)"),
    OER("Octet Encoding Rules (X.696)"),
    JER("JSON Encoding Rules (X.697)");

    private final String description;

    EncodingRule(String description) {
        this.description = description;
    }

    public String description() {
        return description;
    }

    /** Parses names like {@code der}, {@code PER-ALIGNED}, {@code uper}, {@code aper}. */
    public static EncodingRule parse(String s) {
        String n = s.trim().toUpperCase().replace('-', '_');
        return switch (n) {
            case "APER", "PER" -> PER_ALIGNED;
            case "UPER" -> PER_UNALIGNED;
            default -> EncodingRule.valueOf(n);
        };
    }
}
