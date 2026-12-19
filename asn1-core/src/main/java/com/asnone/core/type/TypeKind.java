package com.asnone.core.type;

import com.asnone.core.tag.Tag;

/**
 * Built-in ASN.1 types with their UNIVERSAL tag number (X.680 clause 8).
 */
public enum TypeKind {
    BOOLEAN("BOOLEAN", 1, false),
    INTEGER("INTEGER", 2, false),
    BIT_STRING("BIT STRING", 3, false),
    OCTET_STRING("OCTET STRING", 4, false),
    NULL("NULL", 5, false),
    OBJECT_IDENTIFIER("OBJECT IDENTIFIER", 6, false),
    OBJECT_DESCRIPTOR("ObjectDescriptor", 7, false),
    REAL("REAL", 9, false),
    ENUMERATED("ENUMERATED", 10, false),
    UTF8_STRING("UTF8String", 12, false),
    RELATIVE_OID("RELATIVE-OID", 13, false),
    SEQUENCE("SEQUENCE", 16, true),
    SEQUENCE_OF("SEQUENCE OF", 16, true),
    SET("SET", 17, true),
    SET_OF("SET OF", 17, true),
    NUMERIC_STRING("NumericString", 18, false),
    PRINTABLE_STRING("PrintableString", 19, false),
    TELETEX_STRING("TeletexString", 20, false),
    VIDEOTEX_STRING("VideotexString", 21, false),
    IA5_STRING("IA5String", 22, false),
    UTC_TIME("UTCTime", 23, false),
    GENERALIZED_TIME("GeneralizedTime", 24, false),
    GRAPHIC_STRING("GraphicString", 25, false),
    VISIBLE_STRING("VisibleString", 26, false),
    GENERAL_STRING("GeneralString", 27, false),
    UNIVERSAL_STRING("UniversalString", 28, false),
    BMP_STRING("BMPString", 30, false),
    /** CHOICE has no tag of its own. */
    CHOICE("CHOICE", -1, false),
    /** ANY / open type: any single TLV. */
    ANY("ANY", -1, false);

    private final String asn1Name;
    private final int universalTag;
    private final boolean constructed;

    TypeKind(String asn1Name, int universalTag, boolean constructed) {
        this.asn1Name = asn1Name;
        this.universalTag = universalTag;
        this.constructed = constructed;
    }

    /** Name as written in ASN.1 notation. */
    public String asn1Name() { return asn1Name; }

    /** UNIVERSAL tag, or null for CHOICE / ANY. */
    public Tag universalTag() {
        return universalTag < 0 ? null : Tag.universal(universalTag);
    }

    /** True if the encoding is always constructed (SEQUENCE, SET and their OF forms). */
    public boolean alwaysConstructed() { return constructed; }

    /** Restricted character string types (and the two time types, which are encoded as strings). */
    public boolean isCharacterString() {
        return switch (this) {
            case UTF8_STRING, NUMERIC_STRING, PRINTABLE_STRING, TELETEX_STRING, VIDEOTEX_STRING,
                 IA5_STRING, GRAPHIC_STRING, VISIBLE_STRING, GENERAL_STRING, UNIVERSAL_STRING,
                 BMP_STRING, OBJECT_DESCRIPTOR, UTC_TIME, GENERALIZED_TIME -> true;
            default -> false;
        };
    }

    /** Types whose BER encoding may use the constructed (segmented) form. */
    public boolean allowsSegmentedEncoding() {
        return this == OCTET_STRING || this == BIT_STRING || isCharacterString();
    }

    public boolean isTime() {
        return this == UTC_TIME || this == GENERALIZED_TIME;
    }

    /** Types whose values have a measurable size for SIZE constraints. */
    public boolean hasSize() {
        return this == OCTET_STRING || this == BIT_STRING || this == SEQUENCE_OF || this == SET_OF || isCharacterString();
    }

    public static TypeKind fromUniversalTag(long number) {
        for (TypeKind k : values()) {
            if (k.universalTag == number && k != SEQUENCE_OF && k != SET_OF) return k;
        }
        return null;
    }
}
