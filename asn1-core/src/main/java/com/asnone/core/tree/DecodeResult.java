package com.asnone.core.tree;

import com.asnone.diagnostics.DiagnosticCollector;

import java.util.List;

/**
 * Output of a decode operation.
 *
 * @param value         reconstructed value (see {@link com.asnone.core.value.Values} for the Java mapping);
 *                      may be partial if errors occurred in lenient mode
 * @param root          tree of decoded fields with offsets and per-field status
 * @param diagnostics   all diagnostics of the operation
 * @param trace         step-by-step decoding trace (empty unless tracing was enabled)
 * @param bytesConsumed number of input bytes used by the top-level value
 */
public record DecodeResult(Object value, DecodedNode root, DiagnosticCollector diagnostics, List<String> trace, long bytesConsumed) {

    /** True when no ERROR or FATAL diagnostic was produced. */
    public boolean success() {
        return !diagnostics.hasErrors();
    }
}
