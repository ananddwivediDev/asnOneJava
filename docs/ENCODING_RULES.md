# Encoding rules

## Implemented: BER, DER, CER (ITU-T X.690)

All three share the tag-length-value (TLV) format:

```
 identifier octets   length octets          contents octets
 [class|P/C|number]  [short | long | 0x80]   [value or nested TLVs]
```

| Rule | Encoder behaviour | Decoder checks (STRICT = error, LENIENT = warning) |
|---|---|---|
| **BER** | Definite lengths; DEFAULT values encoded when present; SET in declaration order; SET OF as given | Accepts indefinite lengths, segmented (constructed) strings, any non-zero BOOLEAN TRUE, DEFAULT values present |
| **DER** | Minimal definite lengths; DEFAULT values omitted; SET components in canonical tag order; SET OF sorted by encoding; trailing 0 bits removed from named BIT STRINGs; canonical REAL; UTCTime/GeneralizedTime must be in canonical form | Rejects: non-minimal length or tag octets, indefinite length, constructed strings, BOOLEAN other than 00/FF, DEFAULT value encoded, unsorted SET/SET OF, non-zero unused bits, trailing named bits, non-canonical REAL and times |
| **CER** | Indefinite length for every constructed encoding; strings longer than 1000 octets split into 1000-octet segments; otherwise as DER | As DER, but requires indefinite lengths for constructed encodings and checks segment sizes |

Rules applied for **all** three: INTEGER/ENUMERATED in minimal two's complement, BOOLEAN TRUE encoded as `FF`, OID first two arcs combined (`40·a + b`), REAL encoded in base 2.

### Evidence
| Property | Test |
|---|---|
| X.690 vectors (tags, lengths, INTEGER, OID `2.999.3`, REAL, BIT STRING example) | `CoreModelTest`, `BerEncoderTest.primitives` |
| DER ordering / DEFAULT / named bits | `BerEncoderTest.derSorts...`, `defaultValuesOmittedInDer...`, `namedBitString...` |
| CER segmentation and indefinite length | `BerEncoderTest.cerUses...`, `BerDecoderTest.cerRoundTripOfLargeString` |
| Canonical-form detection | `BerDecoderTest.derCanonicalChecksStrictAndLenient` |
| Round trip of every supported type with every rule | `BerDecoderTest.roundTripAllTypesWithAllRules` |
| Interoperability with OpenSSL (X.509 certificate, byte-identical DER re-encoding) | `IntegrationTest.decodesOpenSslCertificateAndReEncodesIdentically` |

### Not handled yet
- ISO 2022 escape sequences in TeletexString/VideotexString/GraphicString/GeneralString (treated as ISO-8859-1).
- REAL decimal forms are decoded but never produced.
- Streaming (InputStream) decoding of inputs larger than memory.

## Planned: PER, OER, JER

The `EncodingRule` enum already lists `PER_ALIGNED`, `PER_UNALIGNED`, `OER` and `JER`; asking for them returns `ASN-ENC-006` / `ASN-DEC-014` ("not implemented yet"). PER needs the effective constraints computed by the compiler (ranges, SIZE, extensibility, permitted alphabets), which the IR already holds.

## JSON value format (used by CLI and toolkit)

Close to X.697 JER, but **not claimed to be JER-conformant**:

| ASN.1 | JSON |
|---|---|
| BOOLEAN | `true` / `false` |
| INTEGER | number (input may also use a named-number identifier) |
| ENUMERATED | `"identifier"` |
| REAL | number, or `"PLUS-INFINITY"`, `"MINUS-INFINITY"`, `"NOT-A-NUMBER"` |
| OCTET STRING | hex string `"CAFE"` |
| BIT STRING | `"0101"`, or array of named bits `["read","write"]`, or `{"hex":"A0","length":3}` |
| NULL | `null` |
| OBJECT IDENTIFIER | `"1.2.840.113549"` |
| Character strings / times | string |
| SEQUENCE / SET | object (absent OPTIONAL = key missing) |
| SEQUENCE OF / SET OF | array |
| CHOICE | object with exactly one key: `{"phone": "123"}` |
| ANY | hex string of the complete TLV |
