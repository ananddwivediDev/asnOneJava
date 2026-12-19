# Diagnostic codes

Every diagnostic carries a stable code. This table is generated from `DiagnosticCode.java`.

Each diagnostic also has: severity (`INFO`, `WARNING`, `ERROR`, `FATAL`), message, field name, field path (`$.a.b[2]`), expected, actual, source location (`file:line:column`) or byte offset, and a suggested fix where one exists.

In **LENIENT** mode, recoverable problems (non-canonical DER/CER, unexpected fields, constraint violations) are downgraded from `ERROR` to `WARNING`.


## SYNTAX

| Code | Name | Default severity | Meaning |
|---|---|---|---|
| `ASN-SYN-001` | SYN_UNEXPECTED_TOKEN | ERROR | Unexpected token |
| `ASN-SYN-002` | SYN_UNTERMINATED_STRING | ERROR | Unterminated string literal |
| `ASN-SYN-003` | SYN_UNTERMINATED_COMMENT | ERROR | Unterminated block comment |
| `ASN-SYN-004` | SYN_INVALID_CHARACTER | ERROR | Invalid character |
| `ASN-SYN-005` | SYN_INVALID_LITERAL | ERROR | Invalid literal |
| `ASN-SYN-006` | SYN_UNSUPPORTED_CONSTRUCT | WARNING | Unsupported construct skipped |
| `ASN-SYN-007` | SYN_INVALID_IDENTIFIER | ERROR | Invalid identifier |

## SEMANTIC

| Code | Name | Default severity | Meaning |
|---|---|---|---|
| `ASN-SEM-001` | SEM_UNDEFINED_TYPE | ERROR | Undefined type reference |
| `ASN-SEM-002` | SEM_UNDEFINED_VALUE | ERROR | Undefined value reference |
| `ASN-SEM-003` | SEM_DUPLICATE_DEFINITION | ERROR | Duplicate definition |
| `ASN-SEM-004` | SEM_DUPLICATE_MODULE | ERROR | Duplicate module |
| `ASN-SEM-005` | SEM_UNKNOWN_MODULE | ERROR | Unknown module |
| `ASN-SEM-006` | SEM_IMPORT_NOT_FOUND | ERROR | Imported symbol not found |
| `ASN-SEM-007` | SEM_NOT_EXPORTED | ERROR | Symbol not exported |
| `ASN-SEM-008` | SEM_DUPLICATE_COMPONENT | ERROR | Duplicate component name |
| `ASN-SEM-009` | SEM_DUPLICATE_TAG | ERROR | Tags are not distinct |
| `ASN-SEM-010` | SEM_AMBIGUOUS_TAGS | ERROR | Ambiguous tags in SEQUENCE |
| `ASN-SEM-011` | SEM_INVALID_DEFAULT | ERROR | Invalid DEFAULT value |
| `ASN-SEM-012` | SEM_INVALID_VALUE | ERROR | Invalid value |
| `ASN-SEM-013` | SEM_INVALID_CONSTRAINT | ERROR | Invalid constraint |
| `ASN-SEM-014` | SEM_CIRCULAR_DEFINITION | ERROR | Circular type definition |
| `ASN-SEM-015` | SEM_DUPLICATE_NAMED_ITEM | ERROR | Duplicate named number/bit/enumeration |
| `ASN-SEM-016` | SEM_INVALID_TAG | ERROR | Invalid tag |
| `ASN-SEM-017` | SEM_IMPLICIT_ON_CHOICE | WARNING | IMPLICIT tag on CHOICE treated as EXPLICIT |
| `ASN-SEM-018` | SEM_UNSUPPORTED | WARNING | Unsupported feature |
| `ASN-SEM-019` | SEM_INVALID_COMPONENTS_OF | ERROR | Invalid COMPONENTS OF |

## ENCODING

| Code | Name | Default severity | Meaning |
|---|---|---|---|
| `ASN-ENC-001` | ENC_TYPE_MISMATCH | ERROR | Value does not match type |
| `ASN-ENC-002` | ENC_MISSING_MANDATORY | ERROR | Missing mandatory field |
| `ASN-ENC-003` | ENC_UNKNOWN_FIELD | ERROR | Unknown field |
| `ASN-ENC-004` | ENC_INVALID_CHOICE | ERROR | Invalid CHOICE selection |
| `ASN-ENC-005` | ENC_INVALID_VALUE | ERROR | Value cannot be encoded |
| `ASN-ENC-006` | ENC_UNSUPPORTED_RULE | FATAL | Encoding rule not supported |
| `ASN-ENC-007` | ENC_CONSTRAINT_VIOLATION | ERROR | Value violates constraint |

## DECODING

| Code | Name | Default severity | Meaning |
|---|---|---|---|
| `ASN-DEC-001` | DEC_TRUNCATED | ERROR | Truncated data |
| `ASN-DEC-002` | DEC_INVALID_LENGTH | ERROR | Invalid length |
| `ASN-DEC-003` | DEC_TAG_MISMATCH | ERROR | Unexpected tag |
| `ASN-DEC-004` | DEC_MISSING_MANDATORY | ERROR | Missing mandatory field |
| `ASN-DEC-005` | DEC_UNEXPECTED_ELEMENT | ERROR | Unexpected element |
| `ASN-DEC-006` | DEC_INVALID_VALUE | ERROR | Invalid encoded value |
| `ASN-DEC-007` | DEC_NON_CANONICAL | ERROR | Non-canonical encoding |
| `ASN-DEC-008` | DEC_TRAILING_DATA | ERROR | Trailing data |
| `ASN-DEC-009` | DEC_UNKNOWN_EXTENSION | INFO | Unknown extension skipped |
| `ASN-DEC-010` | DEC_DUPLICATE_COMPONENT | ERROR | Duplicate SET component |
| `ASN-DEC-011` | DEC_UNKNOWN_CHOICE | ERROR | No CHOICE alternative matches tag |
| `ASN-DEC-012` | DEC_FORM_MISMATCH | ERROR | Primitive/constructed form mismatch |
| `ASN-DEC-013` | DEC_DEPTH_EXCEEDED | FATAL | Maximum nesting depth exceeded |
| `ASN-DEC-014` | DEC_UNSUPPORTED_RULE | FATAL | Encoding rule not supported |

## VALIDATION

| Code | Name | Default severity | Meaning |
|---|---|---|---|
| `ASN-VAL-001` | VAL_MISSING_MANDATORY | ERROR | Missing mandatory field |
| `ASN-VAL-002` | VAL_UNEXPECTED_FIELD | ERROR | Unexpected field |
| `ASN-VAL-003` | VAL_TYPE_MISMATCH | ERROR | Value has wrong type |
| `ASN-VAL-004` | VAL_VALUE_OUT_OF_RANGE | ERROR | Value out of permitted range |
| `ASN-VAL-005` | VAL_SIZE_VIOLATION | ERROR | SIZE constraint violated |
| `ASN-VAL-006` | VAL_INVALID_ENUMERATION | ERROR | Invalid ENUMERATED value |
| `ASN-VAL-007` | VAL_ALPHABET_VIOLATION | ERROR | Character not permitted |
| `ASN-VAL-008` | VAL_INVALID_CHOICE | ERROR | Invalid CHOICE alternative |
| `ASN-VAL-009` | VAL_CONSTRAINT_VIOLATION | ERROR | Constraint violated |
| `ASN-VAL-010` | VAL_EXTENSION_VALUE | INFO | Value is outside the root but within extensible constraint |
| `ASN-VAL-011` | VAL_INVALID_FORMAT | ERROR | Invalid value format |

## IO

| Code | Name | Default severity | Meaning |
|---|---|---|---|
| `ASN-IO-001` | IO_READ_FAILED | FATAL | Cannot read input |
| `ASN-IO-002` | IO_INVALID_INPUT | ERROR | Invalid input format |

## INTERNAL

| Code | Name | Default severity | Meaning |
|---|---|---|---|
| `ASN-INT-001` | INTERNAL_ERROR | FATAL | Internal error |

## Examples (real output, verified by tests)

| Situation | Code | Message |
|---|---|---|
| Missing field while validating JSON/value | `ASN-VAL-001` | `Missing mandatory field: $.userDetails.userId (INTEGER)` |
| Missing field in binary data | `ASN-DEC-004` | `Missing mandatory field: $.userName (OCTET STRING)` with byte offset |
| Wrong tag | `ASN-DEC-003` | `Invalid tag: expected CONTEXT-SPECIFIC tag [5] (EXPLICIT) for INTEGER, received CONTEXT-SPECIFIC tag [1]` |
| Integer range | `ASN-VAL-004` | `Value 500 exceeds the permitted range (0..255)` |
| Unknown field | `ASN-VAL-002` | `Field 'unknownField' is not defined in the ASN.1 specification of ...` |
| Length larger than data | `ASN-DEC-002` | `Invalid length: UNIVERSAL tag [4] declares 4 content bytes but only 2 are available` |
| Syntax error | `ASN-SYN-001` | `Expected '}' but found 'b'` at `file.asn:3:30` |
| Typo in a type name | `ASN-SEM-001` | `Type 'Adress' is not defined ...` -> `Did you mean 'Address'?` |
| Non-canonical DER | `ASN-DEC-007` | `BOOLEAN TRUE must be encoded as 0xFF, found 0x01 (not allowed in DER)` |

## Exporting

```java
DiagnosticReport report = result.diagnostics().toReport("Decoding UserMessage");
report.toJson();      // for tools / the UI
report.toMarkdown();  // for tickets
report.toText();
```
CLI: add `--report diagnostics.json` (or `.md` / `.txt`) to any command.

## Custom handlers

```java
DiagnosticCollector c = new DiagnosticCollector()
        .addListener(d -> myUi.show(d));   // receives every diagnostic as it is reported
```
Diagnostics are also logged through `System.Logger` (logger `com.asnone.diagnostics`, DEBUG/TRACE), which the CLI routes to SLF4J + Logback.
