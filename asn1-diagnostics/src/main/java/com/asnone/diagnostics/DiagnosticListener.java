package com.asnone.diagnostics;

/**
 * Custom diagnostic handler. Register on a {@link DiagnosticCollector}
 * to receive every diagnostic as it is reported (e.g. to stream them to a UI or log).
 */
@FunctionalInterface
public interface DiagnosticListener {
    void onDiagnostic(Diagnostic diagnostic);
}
