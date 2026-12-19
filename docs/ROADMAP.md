# Roadmap

| Phase | Scope | Status |
|---|---|---|
| 1. Foundation | Multi-module build, type system, lexer, parser, AST, IR, parser diagnostics | ✅ done |
| 2. Compiler | Semantic analysis, type resolution, IMPORTS/EXPORTS, tags, constraints, defaults, value assignments | ✅ done |
| 3. BER/DER engine | BER + DER (and CER) encoding/decoding, TLV inspection, mandatory-field and constraint validation, tests | ✅ done |
| 4. Advanced rules | PER aligned/unaligned, OER, JER | ⏳ next after UI |
| 5. UI | `asn1-api` (Spring Boot REST) + `asn1-ui` (React + TypeScript, Monaco editor, tree view, hex viewer, diagnostics panel, encode form, encoding comparison) | ⏳ next |
| 6. Production readiness | Streaming decoder, performance tuning, more interoperability vectors, packaging (Docker image), publishing to Maven Central | ⏳ |

## Phase 5 plan (next)

**`asn1-api`** (Spring Boot 3, uses `asn1-toolkit`):

| Endpoint | Purpose |
|---|---|
| `POST /api/specs` (multipart .asn files) | compile; returns session id, modules, types, diagnostics |
| `GET /api/specs/{id}/types/{name}` | object model of one type (`TypeDescriber`) |
| `POST /api/specs/{id}/decode` (file or hex, rule, root type, mode) | value + `DecodedNode` tree with offsets/hex + diagnostics |
| `POST /api/specs/{id}/encode` (JSON value, rule) | hex, binary, download |
| `POST /api/specs/{id}/validate` | diagnostics |
| `POST /api/inspect` | schema-less TLV tree |
| `POST /api/specs/{id}/compare` | same value in several rules |

**`asn1-ui`** (React + TypeScript): spec editor with error markers (line/column from diagnostics), module/type browser, decoded tree (expand/collapse, status colours), hex viewer that highlights tag/length/value bytes of the selected node, diagnostics panel that jumps to the field or spec line, encode form generated from the type description.

## Known limitations today
- Information object classes, object sets, parameterized types and table constraints are skipped with a warning (`ASN-SYN-006`); types that use them are decoded as open types (ANY).
- Macros are skipped.
- ISO 2022 for Teletex/Videotex/Graphic/General strings is not interpreted.
- Inputs are decoded from memory (`byte[]`).
