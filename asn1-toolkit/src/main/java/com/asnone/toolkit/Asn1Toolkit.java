package com.asnone.toolkit;

import com.asnone.compiler.Asn1Compiler;
import com.asnone.core.codec.*;
import com.asnone.core.json.Json;
import com.asnone.core.json.JsonValueMapper;
import com.asnone.core.tree.DecodeResult;
import com.asnone.core.type.Asn1Type;
import com.asnone.core.type.CompiledSchema;
import com.asnone.core.type.TypeDefinition;
import com.asnone.decoding.BerCodecProvider;
import com.asnone.decoding.TlvInspector;
import com.asnone.diagnostics.Diagnostic;
import com.asnone.diagnostics.DiagnosticCode;
import com.asnone.diagnostics.DiagnosticCollector;
import com.asnone.validation.ValueValidator;

import java.nio.file.Path;
import java.util.*;

/**
 * Facade over parser, compiler, codecs and validator - the main entry point of the library.
 *
 * <pre>{@code
 * Asn1Toolkit tk = Asn1Toolkit.fromFiles(List.of(Path.of("user-message.asn")));
 * EncodeResult enc = tk.encodeJson("UserMessage", "{\"userId\":1, ...}", EncodingRule.DER);
 * DecodeResult dec = tk.decode("UserMessage", enc.bytes(), DecodeOptions.of(EncodingRule.DER));
 * System.out.println(dec.root().render());
 * }</pre>
 *
 * Instances are immutable and thread-safe.
 */
public final class Asn1Toolkit {

    private final CompiledSchema schema;
    private final DiagnosticCollector compileDiagnostics;
    private final CodecRegistry codecs;

    private Asn1Toolkit(CompiledSchema schema, DiagnosticCollector compileDiagnostics, CodecRegistry codecs) {
        this.schema = schema;
        this.compileDiagnostics = compileDiagnostics;
        this.codecs = codecs;
    }

    // ===================================================================== construction

    public static Asn1Toolkit fromFiles(List<Path> specs) {
        DiagnosticCollector d = new DiagnosticCollector();
        return new Asn1Toolkit(Asn1Compiler.compileFiles(specs, d), d, defaultCodecs());
    }

    public static Asn1Toolkit fromText(String asn1, String sourceName) {
        DiagnosticCollector d = new DiagnosticCollector();
        return new Asn1Toolkit(Asn1Compiler.compileText(asn1, sourceName, d), d, defaultCodecs());
    }

    public static Asn1Toolkit fromSources(Map<String, String> sources) {
        DiagnosticCollector d = new DiagnosticCollector();
        return new Asn1Toolkit(Asn1Compiler.compileSources(sources, d), d, defaultCodecs());
    }

    /** Toolkit without a specification (only {@link #inspect} is useful). */
    public static Asn1Toolkit empty() {
        return new Asn1Toolkit(new CompiledSchema(), new DiagnosticCollector(), defaultCodecs());
    }

    private static CodecRegistry defaultCodecs() {
        CodecRegistry r = CodecRegistry.discover();
        if (!r.supports(EncodingRule.BER)) r.register(new BerCodecProvider());
        return r;
    }

    /** Registers an additional encoding-rule plugin (returns a new toolkit). */
    public Asn1Toolkit withCodec(CodecProvider provider) {
        CodecRegistry r = defaultCodecs();
        r.register(provider);
        return new Asn1Toolkit(schema, compileDiagnostics, r);
    }

    // ===================================================================== accessors

    public CompiledSchema schema() { return schema; }

    /** Syntax and semantic diagnostics of the specification. */
    public DiagnosticCollector compileDiagnostics() { return compileDiagnostics; }

    public boolean specificationValid() { return !compileDiagnostics.hasErrors(); }

    public Set<EncodingRule> supportedRules() { return codecs.supportedRules(); }

    public Asn1Type type(String name) { return schema.requireType(name).type(); }

    public List<Map<String, Object>> describeTypes() {
        return schema.allTypes().stream().map(TypeDescriber::describe).toList();
    }

    public Map<String, Object> describeType(String name) {
        return TypeDescriber.describe(schema.requireType(name));
    }

    // ===================================================================== operations

    public EncodeResult encode(String typeName, Object value, EncodeOptions options) {
        DiagnosticCollector d = new DiagnosticCollector();
        Optional<TypeDefinition> def = lookup(typeName, d);
        if (def.isEmpty()) return new EncodeResult(options.rule(), null, d);
        if (!codecs.supports(options.rule())) {
            d.report(Diagnostic.builder(DiagnosticCode.ENC_UNSUPPORTED_RULE).message("Encoding rule " + options.rule()
                    + " is not implemented yet").expected(codecs.supportedRules()).actual(options.rule()).build());
            return new EncodeResult(options.rule(), null, d);
        }
        byte[] out = codecs.encoder(options.rule()).encode(def.get().type(), value, options, d);
        return new EncodeResult(options.rule(), out, d);
    }

    public EncodeResult encode(String typeName, Object value, EncodingRule rule) {
        return encode(typeName, value, EncodeOptions.of(rule));
    }

    /** Converts JSON (see {@link JsonValueMapper}) to a value and encodes it. */
    public EncodeResult encodeJson(String typeName, String json, EncodeOptions options) {
        DiagnosticCollector d = new DiagnosticCollector();
        Object value = jsonToValue(typeName, json, d);
        if (d.hasErrors()) return new EncodeResult(options.rule(), null, d);
        EncodeResult r = encode(typeName, value, options);
        d.addAll(r.diagnostics());
        return new EncodeResult(options.rule(), r.bytes(), d);
    }

    public EncodeResult encodeJson(String typeName, String json, EncodingRule rule) {
        return encodeJson(typeName, json, EncodeOptions.of(rule));
    }

    public DecodeResult decode(String typeName, byte[] data, DecodeOptions options) {
        DiagnosticCollector d = new DiagnosticCollector();
        Optional<TypeDefinition> def = lookup(typeName, d);
        if (def.isEmpty()) return new DecodeResult(null, null, d, List.of(), 0);
        if (!codecs.supports(options.rule())) {
            d.report(Diagnostic.builder(DiagnosticCode.DEC_UNSUPPORTED_RULE).message("Encoding rule " + options.rule()
                    + " is not implemented yet").expected(codecs.supportedRules()).actual(options.rule()).build());
            return new DecodeResult(null, null, d, List.of(), 0);
        }
        return codecs.decoder(options.rule()).decode(named(def.get()), data, options);
    }

    /** Validates a Java value against a type. */
    public DiagnosticCollector validate(String typeName, Object value, ValidationMode mode) {
        DiagnosticCollector d = new DiagnosticCollector();
        lookup(typeName, d).ifPresent(def -> new ValueValidator(mode).validate(def.type(), value, d));
        return d;
    }

    /** Validates a JSON value against a type. */
    public DiagnosticCollector validateJson(String typeName, String json, ValidationMode mode) {
        DiagnosticCollector d = new DiagnosticCollector();
        Object v = jsonToValue(typeName, json, d);
        if (!d.hasErrors()) d.addAll(validate(typeName, v, mode));
        return d;
    }

    /** Schema-less TLV structure of BER/DER/CER data. */
    public DecodeResult inspect(byte[] data) {
        return TlvInspector.inspect(data);
    }

    /** Encodes the same value with several rules so the outputs can be compared. */
    public Map<EncodingRule, EncodeResult> compare(String typeName, Object value, Collection<EncodingRule> rules) {
        Map<EncodingRule, EncodeResult> out = new LinkedHashMap<>();
        for (EncodingRule r : rules) out.put(r, encode(typeName, value, r));
        return out;
    }

    /** Converts a decoded value to JSON text. */
    public String valueToJson(String typeName, Object value) {
        return Json.pretty(JsonValueMapper.toJson(type(typeName), value));
    }

    public Object jsonToValue(String typeName, String json, DiagnosticCollector d) {
        Optional<TypeDefinition> def = lookup(typeName, d);
        if (def.isEmpty()) return null;
        Object parsed;
        try {
            parsed = Json.parse(json);
        } catch (Json.JsonException e) {
            d.report(Diagnostic.builder(DiagnosticCode.IO_INVALID_INPUT).message("Invalid JSON: " + e.getMessage()).build());
            return null;
        }
        return JsonValueMapper.fromJson(def.get().type(), parsed, d);
    }

    /** Wraps a definition in a reference so decoded trees show the type name (e.g. UserMessage). */
    private static Asn1Type named(TypeDefinition def) {
        com.asnone.core.type.ReferenceType r = new com.asnone.core.type.ReferenceType(def.moduleName(), def.name());
        r.target(def);
        return r;
    }

    private Optional<TypeDefinition> lookup(String typeName, DiagnosticCollector d) {
        Optional<TypeDefinition> def = schema.findType(typeName);
        if (def.isEmpty()) {
            d.report(Diagnostic.builder(DiagnosticCode.SEM_UNDEFINED_TYPE).message("Type '" + typeName + "' is not defined in the loaded specification")
                    .expected(schema.typeNames()).actual(typeName).build());
        }
        return def;
    }
}
