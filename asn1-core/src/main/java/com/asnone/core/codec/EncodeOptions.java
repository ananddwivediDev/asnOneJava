package com.asnone.core.codec;

/**
 * Options for encoding.
 *
 * @param rule               encoding rule
 * @param validate           validate the value against the type (constraints, mandatory fields) before encoding
 * @param mode               strictness of that validation
 */
public record EncodeOptions(EncodingRule rule, boolean validate, ValidationMode mode) {

    public static EncodeOptions of(EncodingRule rule) {
        return new EncodeOptions(rule, true, ValidationMode.STRICT);
    }

    public EncodeOptions withValidate(boolean v) {
        return new EncodeOptions(rule, v, mode);
    }

    public EncodeOptions withMode(ValidationMode m) {
        return new EncodeOptions(rule, validate, m);
    }
}
