package com.asnone.core.tag;

/** The four ASN.1 tag classes with their BER/DER bit pattern (bits 8-7 of the identifier octet). */
public enum TagClass {
    UNIVERSAL(0x00),
    APPLICATION(0x40),
    CONTEXT_SPECIFIC(0x80),
    PRIVATE(0xC0);

    private final int bits;

    TagClass(int bits) {
        this.bits = bits;
    }

    /** Bits 8-7 of the BER identifier octet. */
    public int bits() {
        return bits;
    }

    public static TagClass fromBits(int identifierOctet) {
        return switch (identifierOctet & 0xC0) {
            case 0x00 -> UNIVERSAL;
            case 0x40 -> APPLICATION;
            case 0x80 -> CONTEXT_SPECIFIC;
            default -> PRIVATE;
        };
    }

    /** Name as used in diagnostics, e.g. {@code CONTEXT-SPECIFIC}. */
    public String display() {
        return name().replace('_', '-');
    }

    /** Canonical ordering used by DER/CER for SET components: UNIVERSAL, APPLICATION, CONTEXT, PRIVATE. */
    public int canonicalOrder() {
        return ordinal();
    }
}
