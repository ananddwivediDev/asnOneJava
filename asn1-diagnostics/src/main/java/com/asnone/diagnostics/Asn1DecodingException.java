package com.asnone.diagnostics;

import java.util.List;

/** Thrown when decoding fails. See {@link Asn1Exception#diagnostics()} for details. */
public class Asn1DecodingException extends Asn1Exception {
    public Asn1DecodingException(String message, List<Diagnostic> diagnostics) {
        super(message, diagnostics);
    }
}
