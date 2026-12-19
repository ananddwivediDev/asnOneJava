package com.asnone.diagnostics;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Aggregates diagnostics produced by one operation (parse, compile, encode, decode, validate).
 * <p>
 * Every report is logged through {@link System.Logger} (routable to SLF4J/Logback with
 * {@code slf4j-jdk-platform-logging}) and forwarded to registered {@link DiagnosticListener}s.
 * <p>
 * Not thread-safe for concurrent reporting; use one collector per operation.
 */
public final class DiagnosticCollector {

    private static final System.Logger LOG = System.getLogger("com.asnone.diagnostics");

    private final List<Diagnostic> diagnostics = new ArrayList<>();
    private final List<DiagnosticListener> listeners = new CopyOnWriteArrayList<>();
    private final int maxErrors;
    private int errorCount;

    /** Collector with no error limit. */
    public DiagnosticCollector() {
        this(Integer.MAX_VALUE);
    }

    /**
     * @param maxErrors after this many ERROR/FATAL diagnostics, {@link #limitReached()} returns true
     *                  so long-running operations can stop early.
     */
    public DiagnosticCollector(int maxErrors) {
        this.maxErrors = maxErrors;
    }

    public DiagnosticCollector addListener(DiagnosticListener listener) {
        listeners.add(listener);
        return this;
    }

    public Diagnostic report(Diagnostic d) {
        diagnostics.add(d);
        if (d.severity().isError()) errorCount++;
        // Diagnostics are returned to the caller, so logging them is only useful for tracing:
        // enable logger "com.asnone.diagnostics" at DEBUG/TRACE to see them as they happen.
        System.Logger.Level level = d.severity() == Severity.INFO ? System.Logger.Level.TRACE : System.Logger.Level.DEBUG;
        if (LOG.isLoggable(level)) LOG.log(level, d.format());
        for (DiagnosticListener l : listeners) l.onDiagnostic(d);
        return d;
    }

    /** Shortcut: report with default severity. */
    public Diagnostic report(DiagnosticCode code, String message) {
        return report(Diagnostic.builder(code).message(message).build());
    }

    public void addAll(DiagnosticCollector other) {
        for (Diagnostic d : other.diagnostics) report(d);
    }

    public void addAll(List<Diagnostic> list) {
        for (Diagnostic d : list) report(d);
    }

    public List<Diagnostic> all() {
        return Collections.unmodifiableList(diagnostics);
    }

    public List<Diagnostic> errors() {
        return diagnostics.stream().filter(d -> d.severity().isError()).toList();
    }

    public List<Diagnostic> warnings() {
        return diagnostics.stream().filter(d -> d.severity() == Severity.WARNING).toList();
    }

    public List<Diagnostic> withCode(DiagnosticCode code) {
        return diagnostics.stream().filter(d -> d.code() == code).toList();
    }

    public boolean hasErrors() {
        return errorCount > 0;
    }

    public boolean hasFatal() {
        return diagnostics.stream().anyMatch(d -> d.severity() == Severity.FATAL);
    }

    public boolean limitReached() {
        return errorCount >= maxErrors;
    }

    public int size() {
        return diagnostics.size();
    }

    public boolean isEmpty() {
        return diagnostics.isEmpty();
    }

    public DiagnosticReport toReport(String title) {
        return new DiagnosticReport(title, List.copyOf(diagnostics));
    }

    /** Throws {@link Asn1Exception} of the given kind if any error was collected. */
    public void throwIfErrors(String operation) {
        if (hasErrors()) throw Asn1Exception.of(operation, errors());
    }

    @Override
    public String toString() {
        StringBuilder sb = new StringBuilder();
        for (Diagnostic d : diagnostics) sb.append(d.format()).append(System.lineSeparator());
        return sb.toString();
    }
}
