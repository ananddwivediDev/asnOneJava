# Architecture

## 1. Goals that shaped the design

1. **Compile first, encode later.** ASN.1 text is compiled once into an intermediate representation (IR). Every encoding rule works on the IR, never on ASN.1 text, so adding PER/OER/JER does not touch the parser.
2. **No vague errors.** Every stage reports structured diagnostics with a code, path, offset/source location, expected/actual and a suggestion.
3. **Keep going.** Parser, compiler and decoder recover from errors so one run shows all problems.
4. **Library first.** The engine is plain Java 21 with no runtime dependencies; CLI, REST API and UI are thin layers on top.

## 2. Modules

```mermaid
graph LR
  diagnostics --> core
  core --> parser --> compiler
  core --> validation --> encoding --> decoding
  compiler --> toolkit
  decoding --> toolkit
  toolkit --> cli
  toolkit -.-> api[asn1-api - next phase]
  api -.-> ui[asn1-ui - next phase]
```

| Module | Responsibility | Key classes |
|---|---|---|
| `asn1-diagnostics` | Codes, severities, collector, reports, exceptions | `DiagnosticCode`, `Diagnostic`, `DiagnosticCollector`, `DiagnosticReport`, `Asn1Exception` |
| `asn1-core` | IR types, tags, constraints, Java value model, decoded tree, JSON mapping, codec SPI, BER primitives | `Asn1Type` (+ subclasses), `CompiledSchema`, `Constraint`, `Values`, `DecodedNode`, `CodecProvider`, `BerPrimitives` |
| `asn1-parser` | Lexer (X.680 §12), recursive-descent parser, AST | `Lexer`, `Asn1Parser`, `Ast` |
| `asn1-compiler` | AST → IR, semantic checks | `Asn1Compiler`, `ValueCompiler`, `ConstraintCompiler`, `SemanticChecker` |
| `asn1-validation` | Validate values against the IR | `ValueValidator`, `ConstraintEvaluator` |
| `asn1-encoding` | BER/DER/CER encoder | `BerEncoder` |
| `asn1-decoding` | BER/DER/CER decoder, TLV reader, schema-less inspector, codec plugin | `BerDecoder`, `TlvReader`, `TlvInspector`, `BerCodecProvider` |
| `asn1-toolkit` | Facade + type introspection | `Asn1Toolkit`, `TypeDescriber` |
| `asn1-cli` | Command line | `Asn1Cli` |

## 3. Data flow

```
 spec.asn ─► Lexer ─► tokens ─► Asn1Parser ─► Ast.ModuleNode
                                                 │
                                         Asn1Compiler (9 passes)
                                                 ▼
                                          CompiledSchema
              JSON ─► JsonValueMapper ─► Java value ─► ValueValidator ─► BerEncoder ─► bytes
             bytes ─► BerDecoder ─► DecodeResult { value, DecodedNode tree, diagnostics, trace }
```

## 4. The intermediate representation

`Asn1Type` is a small class hierarchy that is independent of syntax and encoding:

| Class | Represents |
|---|---|
| `BuiltinType` | BOOLEAN, NULL, REAL, OCTET STRING, OID, strings, times, ANY |
| `IntegerType` / `EnumeratedType` / `BitStringType` | with named numbers / items / bits |
| `ConstructedType` | SEQUENCE, SET, CHOICE with `Component`s (name, type, OPTIONAL, DEFAULT value, extension flag, order) |
| `CollectionType` | SEQUENCE OF / SET OF |
| `TaggedType` | a tag (class + number) and a **resolved** mode (EXPLICIT / IMPLICIT) on a base type |
| `ReferenceType` | link to a named `TypeDefinition` — makes the IR a graph, so recursive types work |

Every type node carries its constraints (`Constraint` sealed interface) and source location. `Types` offers the helpers every rule needs: outermost tag, possible first tags (for OPTIONAL/CHOICE matching), display names.

Values use plain Java objects (`BigInteger`, `byte[]`, `Map`, `List`, `ChoiceValue`, `BitString`, `ObjectIdentifier`...) — see `Values` — so the IR stays free of generated classes and the same value model works for every encoding rule.

## 5. Compiler passes

1. Register modules and placeholders for every type assignment (detect duplicates).
2. Resolve IMPORTS against the source modules' EXPORTS.
3. Build type graphs; link references (undefined names get "did you mean").
4. Detect circular definitions with no structure in between (`A ::= B`, `B ::= [0] A`).
5. Expand `COMPONENTS OF` (root components only, X.680 §25.5).
6. AUTOMATIC TAGS (before: COMPONENTS OF; CHOICE/ANY components get EXPLICIT tags).
7. Finalize tag modes (IMPLICIT on untagged CHOICE/ANY → EXPLICIT, warning if written).
8. Compile DEFAULT values, constraints and value assignments (lazy, cycle-safe value resolution, OID arc names).
9. Semantic checks: distinct tags in CHOICE and SET, unambiguous OPTIONAL/DEFAULT tags in SEQUENCE.

## 6. Decoder algorithm (BER/DER/CER)

- A `Cursor` tracks the position and end of the enclosing TLV (or "until EOC" for indefinite lengths).
- `TlvReader.readHeader` validates identifier and length octets with full bounds checks and reports non-minimal forms when the rule is canonical.
- Types are unwrapped through references; IMPLICIT tags pass the replacement tag down, EXPLICIT tags read an extra constructed TLV.
- SEQUENCE: components are matched in order by their possible tags; absent OPTIONAL → `ABSENT`, absent DEFAULT → value applied and `DEFAULTED`, absent mandatory → `ASN-DEC-004`. Remaining elements are unknown extensions (INFO) or unexpected (ERROR/WARNING).
- SET: elements are matched by tag in any order; DER/CER order is checked.
- CHOICE: the alternative is chosen by tag; unknown tags in extensible CHOICEs are preserved as raw data.
- Recovery: a bad element is reported and skipped using its length; a broken header stops only the enclosing structure.
- After structural decoding, `ValueValidator` checks constraints; its diagnostics are attached to the tree node at the same path, with the node's byte offset.
- `maxDepth` protects against deeply nested hostile input.

## 7. Extension points

| Extension | How |
|---|---|
| New encoding rule (PER, OER, JER...) | Implement `CodecProvider` (`Asn1Encoder` + `Asn1Decoder` over the IR) and list it in `META-INF/services/com.asnone.core.codec.CodecProvider`, or call `Asn1Toolkit.withCodec(...)` |
| Project-specific validation | `new ValueValidator(mode).withRule((type, value, path, diagnostics) -> ...)` |
| Diagnostic handling (UI streaming, metrics) | `DiagnosticCollector.addListener(...)` |
| Logging | Engine logs via `System.Logger`; route to SLF4J with `slf4j-jdk-platform-logging` (done in the CLI) |

## 8. Thread safety and memory

- `CompiledSchema`, `Asn1Toolkit`, encoders and decoders are immutable/stateless after construction and safe to share between threads. Per-call state lives in a context object; use one `DiagnosticCollector` per operation.
- Decoding works on a `byte[]`; the decoded tree stores offsets, not copies, so the raw hex of any field is computed on demand (`DecodedNode.rawHex(input)`). Very large inputs (hundreds of MB) need streaming support — see the roadmap.
