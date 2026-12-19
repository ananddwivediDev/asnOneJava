package com.asnone.core.value;

import com.asnone.core.type.TypeKind;

import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;

/**
 * Character repertoires and octet encodings of the restricted character string types (X.680 clause 41).
 * <p>
 * TeletexString, VideotexString, GraphicString, GeneralString and ObjectDescriptor use
 * ISO 2022 escape sequences in theory; this toolkit treats them as ISO-8859-1 (one octet per
 * character, any value 0..255), which is what most real-world encoders emit.
 */
public final class CharacterSets {

    private static final String PRINTABLE_EXTRA = " '()+,-./:=?";

    private CharacterSets() {
    }

    /** Java charset used to convert between the string value and its content octets. */
    public static Charset charset(TypeKind kind) {
        return switch (kind) {
            case UTF8_STRING -> StandardCharsets.UTF_8;
            case BMP_STRING -> StandardCharsets.UTF_16BE;
            case UNIVERSAL_STRING -> Charset.forName("UTF-32BE");
            case NUMERIC_STRING, PRINTABLE_STRING, IA5_STRING, VISIBLE_STRING, UTC_TIME, GENERALIZED_TIME -> StandardCharsets.US_ASCII;
            default -> StandardCharsets.ISO_8859_1;
        };
    }

    /** True if code point {@code cp} belongs to the repertoire of {@code kind}. */
    public static boolean permits(TypeKind kind, int cp) {
        return switch (kind) {
            case NUMERIC_STRING -> (cp >= '0' && cp <= '9') || cp == ' ';
            case PRINTABLE_STRING -> (cp >= 'A' && cp <= 'Z') || (cp >= 'a' && cp <= 'z') || (cp >= '0' && cp <= '9')
                    || PRINTABLE_EXTRA.indexOf(cp) >= 0;
            case IA5_STRING -> cp >= 0 && cp <= 0x7F;
            case VISIBLE_STRING, UTC_TIME, GENERALIZED_TIME -> cp >= 0x20 && cp <= 0x7E;
            case BMP_STRING -> cp >= 0 && cp <= 0xFFFF && (cp < 0xD800 || cp > 0xDFFF);
            case UTF8_STRING, UNIVERSAL_STRING -> cp >= 0 && cp <= 0x10FFFF && (cp < 0xD800 || cp > 0xDFFF);
            default -> cp >= 0 && cp <= 0xFF;
        };
    }

    /** Index (in code points) of the first character not permitted by the type, or -1. */
    public static int firstInvalid(TypeKind kind, String s) {
        int i = 0;
        for (int off = 0; off < s.length(); ) {
            int cp = s.codePointAt(off);
            if (!permits(kind, cp)) return i;
            off += Character.charCount(cp);
            i++;
        }
        return -1;
    }

    /** Human readable description of a type's repertoire, for diagnostics. */
    public static String describe(TypeKind kind) {
        return switch (kind) {
            case NUMERIC_STRING -> "digits 0-9 and space";
            case PRINTABLE_STRING -> "A-Z a-z 0-9 space ' ( ) + , - . / : = ?";
            case IA5_STRING -> "ASCII 0x00-0x7F";
            case VISIBLE_STRING -> "printable ASCII 0x20-0x7E";
            case BMP_STRING -> "Basic Multilingual Plane U+0000-U+FFFF";
            case UTF8_STRING, UNIVERSAL_STRING -> "any Unicode character";
            default -> "ISO-8859-1 characters 0x00-0xFF";
        };
    }

    public static String formatCodePoint(int cp) {
        return cp >= 0x20 && cp < 0x7F ? "'" + (char) cp + "' (U+" + String.format("%04X", cp) + ")" : "U+" + String.format("%04X", cp);
    }
}
