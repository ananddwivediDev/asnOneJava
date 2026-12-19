package com.asnone.diagnostics;

import java.util.List;

/** Thrown when compilation fails. See {@link Asn1Exception#diagnostics()} for details. */
public class Asn1CompilationException extends Asn1Exception {
    public Asn1CompilationException(String message, List<Diagnostic> diagnostics) {
        super(message, diagnostics);
    }
}
