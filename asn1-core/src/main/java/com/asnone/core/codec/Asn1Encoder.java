package com.asnone.core.codec;

import com.asnone.core.type.Asn1Type;
import com.asnone.diagnostics.DiagnosticCollector;

/** Encodes values of a compiled type with one encoding rule. Implementations must be stateless and thread-safe. */
public interface Asn1Encoder {

    /**
     * @return the encoding, or null if errors were reported to {@code diagnostics}
     */
    byte[] encode(Asn1Type type, Object value, EncodeOptions options, DiagnosticCollector diagnostics);
}
