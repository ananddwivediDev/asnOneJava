package com.asnone.toolkit;

import com.asnone.core.codec.EncodingRule;
import com.asnone.core.value.Hex;
import com.asnone.diagnostics.DiagnosticCollector;

/**
 * Result of an encode operation.
 *
 * @param rule        encoding rule used
 * @param bytes       the encoding, or null if encoding failed
 * @param diagnostics everything reported while validating and encoding
 */
public record EncodeResult(EncodingRule rule, byte[] bytes, DiagnosticCollector diagnostics) {

    public boolean success() {
        return bytes != null && !diagnostics.hasErrors();
    }

    public String hex() {
        return bytes == null ? "" : Hex.encode(bytes);
    }
}
