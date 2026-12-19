package com.asnone.diagnostics;

import java.util.List;

/** Thrown when validation fails. See {@link Asn1Exception#diagnostics()} for details. */
public class Asn1ValidationException extends Asn1Exception {
    public Asn1ValidationException(String message, List<Diagnostic> diagnostics) {
        super(message, diagnostics);
    }
}
