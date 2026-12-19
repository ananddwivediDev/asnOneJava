package com.asnone.core.codec;

/**
 * Options for decoding.
 *
 * @param rule              encoding rule of the input
 * @param mode              STRICT or LENIENT handling of deviations
 * @param validate          run constraint validation on decoded values
 * @param trace             record a step-by-step decoding trace
 * @param maxDepth          maximum nesting depth (protects against hostile input / stack overflow)
 * @param allowTrailingData do not report bytes after the top-level value
 */
public record DecodeOptions(EncodingRule rule, ValidationMode mode, boolean validate, boolean trace, int maxDepth, boolean allowTrailingData) {

    public static DecodeOptions of(EncodingRule rule) {
        return new DecodeOptions(rule, ValidationMode.STRICT, true, false, 128, false);
    }

    public DecodeOptions withMode(ValidationMode m) { return new DecodeOptions(rule, m, validate, trace, maxDepth, allowTrailingData); }
    public DecodeOptions withValidate(boolean v) { return new DecodeOptions(rule, mode, v, trace, maxDepth, allowTrailingData); }
    public DecodeOptions withTrace(boolean t) { return new DecodeOptions(rule, mode, validate, t, maxDepth, allowTrailingData); }
    public DecodeOptions withMaxDepth(int d) { return new DecodeOptions(rule, mode, validate, trace, d, allowTrailingData); }
    public DecodeOptions withAllowTrailingData(boolean a) { return new DecodeOptions(rule, mode, validate, trace, maxDepth, a); }

    public boolean strict() {
        return mode == ValidationMode.STRICT;
    }
}
