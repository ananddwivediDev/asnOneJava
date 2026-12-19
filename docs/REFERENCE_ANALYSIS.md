# Reference analysis and feature gaps

The requirements name two references. This is what their public pages say (checked December 2026) and how asnOneJava compares. Items marked *(not stated publicly)* could not be verified from the public pages and should be checked against the products' full documentation.

## OSS Nokalva ASN.1 Tools (commercial)

Public download page lists: ASN.1 compilers + runtimes for C, C++, Java and C# (each with ASN.1 Studio, a GUI), ASN-1Step (command-line + GUI message tool), NAS tools for 3GPP 5G/LTE, a PER Encoding Analyzer, a Compile-And-Go library, and web tools (ASN.1 Playground, schema analyzer, ASN1Doc, JSON2ASN, PKI inspector). Partial decoding is a paid feature; a 30-day trial is offered. The exact list of encoding rules and validation features is *(not stated publicly on that page)*; the products are generally known for supporting the full X.680-X.697 family.

## asn-one (github.com/hierynomus/asn-one)

A lightweight, pure-Java BER and DER encoder/decoder with SLF4J as its only dependency, published on Maven Central, with stream serialization (since 0.3.0) and Java module support (0.7.0). Schema parsing from `.asn` files *(not stated publicly)* — it is used by building types in Java code.

## Comparison

| Capability | OSS Nokalva | asn-one | **asnOneJava (now)** |
|---|---|---|---|
| Parse `.asn` specifications | Yes | *(not stated)* | **Yes** — grammar-based, multi-module, error recovery |
| Compiled object model / introspection | Yes (generated code) | Java types written by hand | **Yes** — IR + `TypeDescriber` JSON |
| BER / DER | Yes | Yes | **Yes** (+ canonical checks) |
| CER | *(not stated on page)* | No *(not stated)* | **Yes** |
| PER / OER / JER | PER at least | No | Planned (SPI ready) |
| Constraint validation | *(not stated on page)* | *(not stated)* | **Yes** — range, SIZE, FROM, unions, EXCEPT, extensible |
| Detailed diagnostics (code, path, offset, suggestion) | *(not stated)* | *(not stated)* | **Yes** |
| Schema-less TLV inspection | PKI Inspector (web) | — | **Yes** (CLI + API) |
| GUI | ASN.1 Studio, web playground | — | Planned (React UI) |
| Information object classes / table constraints | Yes | — | Planned (currently skipped with warning) |
| Code generation (Java classes per type) | Yes | — | Not planned (value model is generic) |
| Dependencies | Commercial runtime | SLF4J | None (JDK only) |

## Gaps to close (priority order)

1. **REST API + React UI** — upload specs/binaries, tree view, hex viewer with byte highlighting, diagnostics panel, encode form.
2. **PER (aligned/unaligned)** — the most requested rule after BER/DER (telecom: 3GPP RRC/S1AP/NGAP).
3. **Information object classes, parameterized types, table constraints** — needed for real 3GPP and PKIX modules that use `CLASS` and `{...}{@...}`.
4. **OER, JER**.
5. **Streaming decoder** for very large files.
6. **More interoperability vectors** (e.g. against asn1tools / pyasn1 / OSS playground outputs).
