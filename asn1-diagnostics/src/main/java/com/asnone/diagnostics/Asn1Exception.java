package com.asnone.diagnostics;

import java.util.List;

/**
 * Root of the toolkit's exception hierarchy. Always carries the diagnostics that caused it,
 * so callers never get a vague "invalid ASN.1 data" error.
 *
 * <pre>
 * Asn1Exception
 *  ├── Asn1SyntaxException       (lexer / parser)
 *  ├── Asn1CompilationException  (semantic analysis)
 *  ├── Asn1EncodingException
 *  ├── Asn1DecodingException
 *  └── Asn1ValidationException
 * </pre>
 */
public class Asn1Exception extends RuntimeException {

    private final transient List<Diagnostic> diagnostics;

    public Asn1Exception(String message, List<Diagnostic> diagnostics) {
        super(buildMessage(message, diagnostics));
        this.diagnostics = List.copyOf(diagnostics);
    }

    public Asn1Exception(Diagnostic diagnostic) {
        this(diagnostic.message(), List.of(diagnostic));
    }

    public List<Diagnostic> diagnostics() {
        return diagnostics;
    }

    /** First diagnostic (most relevant). */
    public Diagnostic primary() {
        return diagnostics.isEmpty() ? null : diagnostics.get(0);
    }

    /** Creates the most specific exception subtype for the category of the first diagnostic. */
    public static Asn1Exception of(String operation, List<Diagnostic> diagnostics) {
        if (diagnostics.isEmpty()) return new Asn1Exception(operation + " failed", diagnostics);
        String msg = operation + " failed with " + diagnostics.size() + " error(s)";
        return switch (diagnostics.get(0).category()) {
            case SYNTAX -> new Asn1SyntaxException(msg, diagnostics);
            case SEMANTIC -> new Asn1CompilationException(msg, diagnostics);
            case ENCODING -> new Asn1EncodingException(msg, diagnostics);
            case DECODING -> new Asn1DecodingException(msg, diagnostics);
            case VALIDATION -> new Asn1ValidationException(msg, diagnostics);
            default -> new Asn1Exception(msg, diagnostics);
        };
    }

    private static String buildMessage(String message, List<Diagnostic> diagnostics) {
        if (diagnostics == null || diagnostics.isEmpty()) return message;
        StringBuilder sb = new StringBuilder(message);
        int shown = 0;
        for (Diagnostic d : diagnostics) {
            sb.append(System.lineSeparator()).append("  ").append(d.format());
            if (++shown == 10 && diagnostics.size() > 10) {
                sb.append(System.lineSeparator()).append("  ... ").append(diagnostics.size() - 10).append(" more");
                break;
            }
        }
        return sb.toString();
    }
}
