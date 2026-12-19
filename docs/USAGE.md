# Usage

## CLI reference

```
asn1 <command> [spec.asn ...] [options]
```

| Command | What it does |
|---|---|
| `compile <spec...>` | Parse + compile; prints modules, types, values and all diagnostics. Exit 1 on errors. |
| `types <spec...> [--type T]` | Prints the compiled object model as JSON (category, tags, tagging mode, components, presence, defaults, constraints). |
| `encode <spec...> --type T --value FILE\|JSON [--rule DER] [--out FILE] [--json]` | JSON → binary. Validates first (disable with `--no-validate`). |
| `decode <spec...> --type T (--in FILE \| --hex HEX) [--rule DER] [--json] [--trace]` | Binary → tree + JSON value + diagnostics. `.hex`/`.txt` input files are read as hex text. |
| `validate <spec...> --type T (--value JSON \| --in FILE \| --hex HEX)` | Validate a JSON value or binary data. |
| `inspect (--in FILE \| --hex HEX)` | TLV structure without a specification. |
| `compare <spec...> --type T --value JSON [--rules BER,DER,CER]` | Encode the same value with several rules. |
| `rules` | List encoding rules and whether they are supported. |

Common options: `--lenient`, `--no-validate`, `--json`, `--trace`, `--allow-trailing`, `--report file.json|.md|.txt`.

Exit codes: `0` success, `1` invalid input/spec, `2` usage error.

Logging: `java -Dasn1.log.level=DEBUG -jar asn1-cli/target/asn1-cli.jar ...` shows every diagnostic as it is reported.

## Java API cookbook

```java
// Load several specs that import from each other
Asn1Toolkit tk = Asn1Toolkit.fromFiles(List.of(Path.of("a.asn"), Path.of("b.asn")));

// Inspect the model (e.g. to build a form in a UI)
Map<String, Object> model = tk.describeType("UserMessage");

// Build values in Java
Map<String, Object> msg = new LinkedHashMap<>();
msg.put("userId", 42);
msg.put("userName", "Ana".getBytes(StandardCharsets.UTF_8));
msg.put("userAddress", Map.of("city", "Pune"));
msg.put("contact", new ChoiceValue("email", "ana@example.com"));
msg.put("flags", BitString.fromBits(List.of(0, 1)));

EncodeResult der = tk.encode("UserMessage", msg, EncodingRule.DER);

// Lenient decoding of data from a less strict producer
DecodeResult r = tk.decode("UserMessage", bytes,
        DecodeOptions.of(EncodingRule.DER).withMode(ValidationMode.LENIENT).withTrace(true));
for (Diagnostic d : r.diagnostics().all()) {
    System.out.printf("%s %s at %s offset %d: %s%n", d.severity(), d.code().id(), d.path(), d.byteOffset(), d.message());
}
DecodedNode city = r.root().find("$.userAddress.city");
System.out.println(city.offset() + " " + city.rawHex(bytes));

// Reverse engineering without a spec
DecodeResult tlv = tk.inspect(bytes);
System.out.println(tlv.root().render());

// Strict API style: throw on errors
try {
    byte[] out = new BerEncoder(EncodingRule.DER).encodeOrThrow(tk.type("UserMessage"), msg);
} catch (Asn1Exception e) {
    e.diagnostics().forEach(System.err::println);
}

// Custom validation rule
ValueValidator v = new ValueValidator(ValidationMode.STRICT)
        .withRule((type, value, path, diags) -> { /* ... */ });

// Plug in another encoding rule
Asn1Toolkit withPer = tk.withCodec(new MyPerCodecProvider());
```

## Writing specs: what is supported

- Module header with `EXPLICIT | IMPLICIT | AUTOMATIC TAGS` and `EXTENSIBILITY IMPLIED`
- `EXPORTS`, `IMPORTS ... FROM`, qualified references `Module.Type`
- Value assignments (`maxLen INTEGER ::= 64`) usable in constraints, tags and DEFAULTs
- OID values with arc names: `{ iso(1) member-body(2) us(840) }`, `{ base 1 2 }`
- Extension markers, version brackets `[[ ]]`, `COMPONENTS OF`
- Constraints: `(0..255)`, `(1 | 3 | 5..7)`, `(MIN..MAX EXCEPT 0)`, `(SIZE (1..10))`, `(FROM ("a".."z"))`, `(0..10, ...)`
