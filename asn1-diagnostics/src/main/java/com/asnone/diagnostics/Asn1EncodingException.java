package com.asnone.diagnostics;

import java.util.List;

/** Thrown when encoding fails. See {@link Asn1Exception#diagnostics()} for details. */
public class Asn1EncodingException extends Asn1Exception {
    public Asn1EncodingException(String message, List<Diagnostic> diagnostics) {
        super(message, diagnostics);
    }
}
