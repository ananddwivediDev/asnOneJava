package com.asnone.diagnostics;

/** Processing stage that produced a diagnostic. */
public enum DiagnosticCategory {
    /** Lexing / parsing of ASN.1 source text. */
    SYNTAX,
    /** Semantic analysis / compilation of parsed modules. */
    SEMANTIC,
    /** Converting values into an encoding. */
    ENCODING,
    /** Reading an encoding back into values. */
    DECODING,
    /** Checking values against a specification (constraints, mandatory fields...). */
    VALIDATION,
    /** File or stream access. */
    IO,
    /** Bug or unexpected internal state. */
    INTERNAL
}
