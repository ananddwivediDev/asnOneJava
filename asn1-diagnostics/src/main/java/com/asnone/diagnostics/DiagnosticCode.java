package com.asnone.diagnostics;

/**
 * Catalog of every diagnostic the toolkit can emit.
 * <p>
 * Each code has a stable identifier (e.g. {@code ASN-DEC-004}) that can be
 * searched in documentation, a category, a default severity and a short title.
 * The full catalog is documented in {@code docs/DIAGNOSTICS.md}.
 */
public enum DiagnosticCode {

    // ---------------------------------------------------------------- syntax
    SYN_UNEXPECTED_TOKEN("ASN-SYN-001", DiagnosticCategory.SYNTAX, Severity.ERROR, "Unexpected token"),
    SYN_UNTERMINATED_STRING("ASN-SYN-002", DiagnosticCategory.SYNTAX, Severity.ERROR, "Unterminated string literal"),
    SYN_UNTERMINATED_COMMENT("ASN-SYN-003", DiagnosticCategory.SYNTAX, Severity.ERROR, "Unterminated block comment"),
    SYN_INVALID_CHARACTER("ASN-SYN-004", DiagnosticCategory.SYNTAX, Severity.ERROR, "Invalid character"),
    SYN_INVALID_LITERAL("ASN-SYN-005", DiagnosticCategory.SYNTAX, Severity.ERROR, "Invalid literal"),
    SYN_UNSUPPORTED_CONSTRUCT("ASN-SYN-006", DiagnosticCategory.SYNTAX, Severity.WARNING, "Unsupported construct skipped"),
    SYN_INVALID_IDENTIFIER("ASN-SYN-007", DiagnosticCategory.SYNTAX, Severity.ERROR, "Invalid identifier"),

    // -------------------------------------------------------------- semantic
    SEM_UNDEFINED_TYPE("ASN-SEM-001", DiagnosticCategory.SEMANTIC, Severity.ERROR, "Undefined type reference"),
    SEM_UNDEFINED_VALUE("ASN-SEM-002", DiagnosticCategory.SEMANTIC, Severity.ERROR, "Undefined value reference"),
    SEM_DUPLICATE_DEFINITION("ASN-SEM-003", DiagnosticCategory.SEMANTIC, Severity.ERROR, "Duplicate definition"),
    SEM_DUPLICATE_MODULE("ASN-SEM-004", DiagnosticCategory.SEMANTIC, Severity.ERROR, "Duplicate module"),
    SEM_UNKNOWN_MODULE("ASN-SEM-005", DiagnosticCategory.SEMANTIC, Severity.ERROR, "Unknown module"),
    SEM_IMPORT_NOT_FOUND("ASN-SEM-006", DiagnosticCategory.SEMANTIC, Severity.ERROR, "Imported symbol not found"),
    SEM_NOT_EXPORTED("ASN-SEM-007", DiagnosticCategory.SEMANTIC, Severity.ERROR, "Symbol not exported"),
    SEM_DUPLICATE_COMPONENT("ASN-SEM-008", DiagnosticCategory.SEMANTIC, Severity.ERROR, "Duplicate component name"),
    SEM_DUPLICATE_TAG("ASN-SEM-009", DiagnosticCategory.SEMANTIC, Severity.ERROR, "Tags are not distinct"),
    SEM_AMBIGUOUS_TAGS("ASN-SEM-010", DiagnosticCategory.SEMANTIC, Severity.ERROR, "Ambiguous tags in SEQUENCE"),
    SEM_INVALID_DEFAULT("ASN-SEM-011", DiagnosticCategory.SEMANTIC, Severity.ERROR, "Invalid DEFAULT value"),
    SEM_INVALID_VALUE("ASN-SEM-012", DiagnosticCategory.SEMANTIC, Severity.ERROR, "Invalid value"),
    SEM_INVALID_CONSTRAINT("ASN-SEM-013", DiagnosticCategory.SEMANTIC, Severity.ERROR, "Invalid constraint"),
    SEM_CIRCULAR_DEFINITION("ASN-SEM-014", DiagnosticCategory.SEMANTIC, Severity.ERROR, "Circular type definition"),
    SEM_DUPLICATE_NAMED_ITEM("ASN-SEM-015", DiagnosticCategory.SEMANTIC, Severity.ERROR, "Duplicate named number/bit/enumeration"),
    SEM_INVALID_TAG("ASN-SEM-016", DiagnosticCategory.SEMANTIC, Severity.ERROR, "Invalid tag"),
    SEM_IMPLICIT_ON_CHOICE("ASN-SEM-017", DiagnosticCategory.SEMANTIC, Severity.WARNING, "IMPLICIT tag on CHOICE treated as EXPLICIT"),
    SEM_UNSUPPORTED("ASN-SEM-018", DiagnosticCategory.SEMANTIC, Severity.WARNING, "Unsupported feature"),
    SEM_INVALID_COMPONENTS_OF("ASN-SEM-019", DiagnosticCategory.SEMANTIC, Severity.ERROR, "Invalid COMPONENTS OF"),

    // -------------------------------------------------------------- encoding
    ENC_TYPE_MISMATCH("ASN-ENC-001", DiagnosticCategory.ENCODING, Severity.ERROR, "Value does not match type"),
    ENC_MISSING_MANDATORY("ASN-ENC-002", DiagnosticCategory.ENCODING, Severity.ERROR, "Missing mandatory field"),
    ENC_UNKNOWN_FIELD("ASN-ENC-003", DiagnosticCategory.ENCODING, Severity.ERROR, "Unknown field"),
    ENC_INVALID_CHOICE("ASN-ENC-004", DiagnosticCategory.ENCODING, Severity.ERROR, "Invalid CHOICE selection"),
    ENC_INVALID_VALUE("ASN-ENC-005", DiagnosticCategory.ENCODING, Severity.ERROR, "Value cannot be encoded"),
    ENC_UNSUPPORTED_RULE("ASN-ENC-006", DiagnosticCategory.ENCODING, Severity.FATAL, "Encoding rule not supported"),
    ENC_CONSTRAINT_VIOLATION("ASN-ENC-007", DiagnosticCategory.ENCODING, Severity.ERROR, "Value violates constraint"),

    // -------------------------------------------------------------- decoding
    DEC_TRUNCATED("ASN-DEC-001", DiagnosticCategory.DECODING, Severity.ERROR, "Truncated data"),
    DEC_INVALID_LENGTH("ASN-DEC-002", DiagnosticCategory.DECODING, Severity.ERROR, "Invalid length"),
    DEC_TAG_MISMATCH("ASN-DEC-003", DiagnosticCategory.DECODING, Severity.ERROR, "Unexpected tag"),
    DEC_MISSING_MANDATORY("ASN-DEC-004", DiagnosticCategory.DECODING, Severity.ERROR, "Missing mandatory field"),
    DEC_UNEXPECTED_ELEMENT("ASN-DEC-005", DiagnosticCategory.DECODING, Severity.ERROR, "Unexpected element"),
    DEC_INVALID_VALUE("ASN-DEC-006", DiagnosticCategory.DECODING, Severity.ERROR, "Invalid encoded value"),
    DEC_NON_CANONICAL("ASN-DEC-007", DiagnosticCategory.DECODING, Severity.ERROR, "Non-canonical encoding"),
    DEC_TRAILING_DATA("ASN-DEC-008", DiagnosticCategory.DECODING, Severity.ERROR, "Trailing data"),
    DEC_UNKNOWN_EXTENSION("ASN-DEC-009", DiagnosticCategory.DECODING, Severity.INFO, "Unknown extension skipped"),
    DEC_DUPLICATE_COMPONENT("ASN-DEC-010", DiagnosticCategory.DECODING, Severity.ERROR, "Duplicate SET component"),
    DEC_UNKNOWN_CHOICE("ASN-DEC-011", DiagnosticCategory.DECODING, Severity.ERROR, "No CHOICE alternative matches tag"),
    DEC_FORM_MISMATCH("ASN-DEC-012", DiagnosticCategory.DECODING, Severity.ERROR, "Primitive/constructed form mismatch"),
    DEC_DEPTH_EXCEEDED("ASN-DEC-013", DiagnosticCategory.DECODING, Severity.FATAL, "Maximum nesting depth exceeded"),
    DEC_UNSUPPORTED_RULE("ASN-DEC-014", DiagnosticCategory.DECODING, Severity.FATAL, "Encoding rule not supported"),

    // ------------------------------------------------------------ validation
    VAL_MISSING_MANDATORY("ASN-VAL-001", DiagnosticCategory.VALIDATION, Severity.ERROR, "Missing mandatory field"),
    VAL_UNEXPECTED_FIELD("ASN-VAL-002", DiagnosticCategory.VALIDATION, Severity.ERROR, "Unexpected field"),
    VAL_TYPE_MISMATCH("ASN-VAL-003", DiagnosticCategory.VALIDATION, Severity.ERROR, "Value has wrong type"),
    VAL_VALUE_OUT_OF_RANGE("ASN-VAL-004", DiagnosticCategory.VALIDATION, Severity.ERROR, "Value out of permitted range"),
    VAL_SIZE_VIOLATION("ASN-VAL-005", DiagnosticCategory.VALIDATION, Severity.ERROR, "SIZE constraint violated"),
    VAL_INVALID_ENUMERATION("ASN-VAL-006", DiagnosticCategory.VALIDATION, Severity.ERROR, "Invalid ENUMERATED value"),
    VAL_ALPHABET_VIOLATION("ASN-VAL-007", DiagnosticCategory.VALIDATION, Severity.ERROR, "Character not permitted"),
    VAL_INVALID_CHOICE("ASN-VAL-008", DiagnosticCategory.VALIDATION, Severity.ERROR, "Invalid CHOICE alternative"),
    VAL_CONSTRAINT_VIOLATION("ASN-VAL-009", DiagnosticCategory.VALIDATION, Severity.ERROR, "Constraint violated"),
    VAL_EXTENSION_VALUE("ASN-VAL-010", DiagnosticCategory.VALIDATION, Severity.INFO, "Value is outside the root but within extensible constraint"),
    VAL_INVALID_FORMAT("ASN-VAL-011", DiagnosticCategory.VALIDATION, Severity.ERROR, "Invalid value format"),

    // -------------------------------------------------------------------- io
    IO_READ_FAILED("ASN-IO-001", DiagnosticCategory.IO, Severity.FATAL, "Cannot read input"),
    IO_INVALID_INPUT("ASN-IO-002", DiagnosticCategory.IO, Severity.ERROR, "Invalid input format"),

    INTERNAL_ERROR("ASN-INT-001", DiagnosticCategory.INTERNAL, Severity.FATAL, "Internal error");

    private final String id;
    private final DiagnosticCategory category;
    private final Severity defaultSeverity;
    private final String title;

    DiagnosticCode(String id, DiagnosticCategory category, Severity defaultSeverity, String title) {
        this.id = id;
        this.category = category;
        this.defaultSeverity = defaultSeverity;
        this.title = title;
    }

    /** Stable public identifier, e.g. {@code ASN-DEC-004}. */
    public String id() { return id; }

    public DiagnosticCategory category() { return category; }

    public Severity defaultSeverity() { return defaultSeverity; }

    public String title() { return title; }
}
