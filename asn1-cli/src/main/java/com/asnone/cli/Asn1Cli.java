package com.asnone.cli;

import com.asnone.core.codec.DecodeOptions;
import com.asnone.core.codec.EncodeOptions;
import com.asnone.core.codec.EncodingRule;
import com.asnone.core.codec.ValidationMode;
import com.asnone.core.json.Json;
import com.asnone.core.tree.DecodeResult;
import com.asnone.core.value.Hex;
import com.asnone.diagnostics.DiagnosticCollector;
import com.asnone.diagnostics.DiagnosticReport;
import com.asnone.encoding.HexDump;
import com.asnone.toolkit.Asn1Toolkit;
import com.asnone.toolkit.EncodeResult;

import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

/**
 * Command line interface. Run without arguments for help.
 * <p>
 * Exit codes: 0 = success, 1 = errors in input/specification, 2 = usage error.
 */
public final class Asn1Cli {

    private static final String HELP = """
            asn1 - ASN.1 compiler, encoder, decoder and validator

            Usage: asn1 <command> [spec.asn ...] [options]

            Commands:
              compile   <spec...>                         Parse + compile, list types and diagnostics
              types     <spec...> [--type T]              Show the compiled object model (JSON)
              encode    <spec...> --type T --value FILE|JSON [--rule DER] [--out FILE]
              decode    <spec...> --type T (--in FILE | --hex HEX) [--rule DER] [--json] [--trace]
              validate  <spec...> --type T (--value FILE|JSON | --in FILE | --hex HEX) [--rule DER]
              inspect   (--in FILE | --hex HEX)            TLV dump without a specification
              compare   <spec...> --type T --value FILE|JSON [--rules BER,DER,CER]
              rules                                       List encoding rules and their status

            Options:
              --rule R        BER | DER | CER   (default DER)
              --lenient       Report recoverable problems as warnings instead of errors
              --no-validate   Skip constraint validation
              --json          Machine-readable output
              --trace         Print the step-by-step decoding trace
              --report FILE   Write diagnostics to FILE (.json, .md or .txt)
              --allow-trailing  Do not report bytes after the top-level value

            Examples:
              asn1 compile samples/user-message.asn
              asn1 encode samples/user-message.asn --type UserMessage --value samples/user-message.json --out msg.der
              asn1 decode samples/user-message.asn --type UserMessage --in msg.der
              asn1 inspect --hex "30 06 02 01 05 01 01 FF"
            """;

    private final PrintStream out;
    private final PrintStream err;

    public Asn1Cli(PrintStream out, PrintStream err) {
        this.out = out;
        this.err = err;
    }

    public static void main(String[] args) {
        System.exit(new Asn1Cli(System.out, System.err).run(args));
    }

    // ===================================================================== argument parsing

    private static final class Args {
        String command;
        final List<String> specs = new ArrayList<>();
        final Map<String, String> opts = new HashMap<>();
        final Set<String> flags = new HashSet<>();

        String opt(String name) { return opts.get(name); }
        boolean flag(String name) { return flags.contains(name); }
    }

    private static final Set<String> FLAGS = Set.of("--lenient", "--no-validate", "--json", "--trace", "--allow-trailing", "--help", "-h");

    private static Args parse(String[] argv) {
        Args a = new Args();
        for (int i = 0; i < argv.length; i++) {
            String s = argv[i];
            if (FLAGS.contains(s)) {
                a.flags.add(s);
            } else if (s.startsWith("--")) {
                if (i + 1 >= argv.length) throw new IllegalArgumentException("Option " + s + " needs a value");
                a.opts.put(s, argv[++i]);
            } else if (a.command == null) {
                a.command = s;
            } else {
                a.specs.add(s);
            }
        }
        return a;
    }

    // ===================================================================== commands

    public int run(String[] argv) {
        Args a;
        try {
            a = parse(argv);
        } catch (IllegalArgumentException e) {
            err.println("Error: " + e.getMessage());
            return 2;
        }
        if (a.command == null || a.flag("--help") || a.flag("-h") || a.command.equals("help")) {
            out.print(HELP);
            return a.command == null ? 2 : 0;
        }
        try {
            return switch (a.command) {
                case "compile" -> compile(a);
                case "types" -> types(a);
                case "encode" -> encode(a);
                case "decode" -> decode(a);
                case "validate" -> validate(a);
                case "inspect" -> inspect(a);
                case "compare" -> compare(a);
                case "rules" -> rules();
                default -> {
                    err.println("Unknown command '" + a.command + "'. Run 'asn1 help'.");
                    yield 2;
                }
            };
        } catch (UsageException e) {
            err.println("Error: " + e.getMessage());
            return 2;
        } catch (IOException e) {
            err.println("Error: cannot read/write file: " + e.getMessage());
            return 1;
        }
    }

    private static final class UsageException extends RuntimeException {
        UsageException(String m) {
            super(m);
        }
    }

    private Asn1Toolkit load(Args a) {
        if (a.specs.isEmpty()) throw new UsageException("At least one ASN.1 specification file is required");
        List<Path> paths = a.specs.stream().map(Path::of).toList();
        for (Path p : paths) if (!Files.exists(p)) throw new UsageException("Specification file not found: " + p);
        Asn1Toolkit tk = Asn1Toolkit.fromFiles(paths);
        if (!tk.compileDiagnostics().isEmpty()) {
            err.print(tk.compileDiagnostics());
        }
        return tk;
    }

    private int compile(Args a) throws IOException {
        Asn1Toolkit tk = load(a);
        writeReport(a, tk.compileDiagnostics(), "Compilation of " + a.specs);
        if (a.flag("--json")) {
            out.println(Json.pretty(Map.of("valid", tk.specificationValid(), "types", tk.schema().typeNames(),
                    "diagnostics", tk.compileDiagnostics().all().stream().map(d -> d.toMap()).toList())));
        } else {
            tk.schema().modules().values().forEach(m -> {
                out.println("Module " + m.name() + " (" + m.tagDefault() + " TAGS" + (m.extensibilityImplied() ? ", EXTENSIBILITY IMPLIED" : "") + ")");
                m.types().values().forEach(t -> out.println("  " + t));
                m.values().values().forEach(v -> out.println("  " + v.name() + " " + v.type().typeName() + " ::= "
                        + com.asnone.core.value.Values.toDisplay(v.value())));
            });
            out.println(tk.specificationValid() ? "OK: specification compiled without errors"
                    : "FAILED: " + tk.compileDiagnostics().errors().size() + " error(s)");
        }
        return tk.specificationValid() ? 0 : 1;
    }

    private int types(Args a) {
        Asn1Toolkit tk = load(a);
        String t = a.opt("--type");
        out.println(Json.pretty(t == null ? tk.describeTypes() : tk.describeType(t)));
        return tk.specificationValid() ? 0 : 1;
    }

    private int encode(Args a) throws IOException {
        Asn1Toolkit tk = load(a);
        String type = required(a, "--type");
        EncodingRule rule = rule(a);
        EncodeOptions opts = EncodeOptions.of(rule).withValidate(!a.flag("--no-validate")).withMode(mode(a));
        EncodeResult r = tk.encodeJson(type, jsonValue(required(a, "--value")), opts);
        printDiagnostics(r.diagnostics());
        writeReport(a, r.diagnostics(), "Encoding " + type);
        if (!r.success()) {
            err.println("FAILED: value could not be encoded");
            return 1;
        }
        if (a.opt("--out") != null) {
            Files.write(Path.of(a.opt("--out")), r.bytes());
            out.println("Wrote " + r.bytes().length + " bytes (" + rule + ") to " + a.opt("--out"));
        }
        if (a.flag("--json")) {
            out.println(Json.pretty(Map.of("rule", rule.name(), "length", r.bytes().length, "hex", r.hex(),
                    "binary", HexDump.binary(r.bytes()))));
        } else {
            out.println(rule + " encoding (" + r.bytes().length + " bytes):");
            out.print(HexDump.dump(r.bytes()));
        }
        return 0;
    }

    private int decode(Args a) throws IOException {
        Asn1Toolkit tk = load(a);
        String type = required(a, "--type");
        byte[] data = binaryInput(a);
        DecodeOptions opts = DecodeOptions.of(rule(a)).withMode(mode(a)).withTrace(a.flag("--trace"))
                .withValidate(!a.flag("--no-validate")).withAllowTrailingData(a.flag("--allow-trailing"));
        DecodeResult r = tk.decode(type, data, opts);
        writeReport(a, r.diagnostics(), "Decoding " + type);
        if (r.root() == null) {
            printDiagnostics(r.diagnostics());
            return 1;
        }
        if (a.flag("--json")) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("success", r.success());
            m.put("value", r.value() == null ? null : com.asnone.core.json.JsonValueMapper.toJson(tk.type(type), r.value()));
            m.put("tree", r.root().toMap(data, 64));
            m.put("diagnostics", r.diagnostics().all().stream().map(d -> d.toMap()).toList());
            out.println(Json.pretty(m));
        } else {
            for (String line : r.trace()) out.println("trace: " + line);
            out.print(r.root().render());
            if (r.value() != null) {
                out.println();
                out.println("Value (JSON):");
                out.println(tk.valueToJson(type, r.value()));
            }
            printDiagnostics(r.diagnostics());
            out.println(r.success() ? "OK: decoded " + r.bytesConsumed() + " bytes" : "FAILED: " + r.diagnostics().errors().size() + " error(s)");
        }
        return r.success() ? 0 : 1;
    }

    private int validate(Args a) throws IOException {
        Asn1Toolkit tk = load(a);
        String type = required(a, "--type");
        DiagnosticCollector d;
        if (a.opt("--value") != null) {
            d = tk.validateJson(type, jsonValue(a.opt("--value")), mode(a));
        } else {
            d = tk.decode(type, binaryInput(a), DecodeOptions.of(rule(a)).withMode(mode(a))).diagnostics();
        }
        printDiagnostics(d);
        writeReport(a, d, "Validation of " + type);
        out.println(d.hasErrors() ? "INVALID: " + d.errors().size() + " error(s)" : "VALID" + (d.warnings().isEmpty() ? "" : " with " + d.warnings().size() + " warning(s)"));
        return d.hasErrors() ? 1 : 0;
    }

    private int inspect(Args a) throws IOException {
        byte[] data = binaryInput(a);
        DecodeResult r = Asn1Toolkit.empty().inspect(data);
        if (a.flag("--json")) out.println(Json.pretty(r.root().toMap(data, 64)));
        else out.print(r.root().render());
        printDiagnostics(r.diagnostics());
        return r.success() ? 0 : 1;
    }

    private int compare(Args a) throws IOException {
        Asn1Toolkit tk = load(a);
        String type = required(a, "--type");
        List<EncodingRule> rules = new ArrayList<>();
        for (String s : a.opts.getOrDefault("--rules", "BER,DER,CER").split(",")) rules.add(EncodingRule.parse(s));
        DiagnosticCollector d = new DiagnosticCollector();
        Object value = tk.jsonToValue(type, jsonValue(required(a, "--value")), d);
        if (d.hasErrors()) {
            printDiagnostics(d);
            return 1;
        }
        int rc = 0;
        for (var e : tk.compare(type, value, rules).entrySet()) {
            EncodeResult r = e.getValue();
            out.printf("%-4s %4s bytes  %s%n", e.getKey(), r.success() ? r.bytes().length : "-",
                    r.success() ? Hex.spaced(r.bytes(), 0, r.bytes().length) : "FAILED: " + r.diagnostics().errors());
            if (!r.success()) rc = 1;
        }
        return rc;
    }

    private int rules() {
        Set<EncodingRule> supported = Asn1Toolkit.empty().supportedRules();
        for (EncodingRule r : EncodingRule.values()) {
            out.printf("%-14s %-11s %s%n", r, supported.contains(r) ? "supported" : "planned", r.description());
        }
        return 0;
    }

    // ===================================================================== helpers

    private static String required(Args a, String name) {
        String v = a.opt(name);
        if (v == null) throw new UsageException("Missing required option " + name);
        return v;
    }

    private static EncodingRule rule(Args a) {
        try {
            return EncodingRule.parse(a.opts.getOrDefault("--rule", "DER"));
        } catch (IllegalArgumentException e) {
            throw new UsageException("Unknown encoding rule '" + a.opt("--rule") + "'. Use BER, DER or CER");
        }
    }

    private static ValidationMode mode(Args a) {
        return a.flag("--lenient") ? ValidationMode.LENIENT : ValidationMode.STRICT;
    }

    /** --value is a file path if it exists, otherwise inline JSON. */
    private static String jsonValue(String v) throws IOException {
        Path p = Path.of(v.length() < 260 ? v : "\0invalid");
        if (v.length() < 260 && !v.trim().startsWith("{") && !v.trim().startsWith("[") && Files.exists(p)) {
            return Files.readString(p, StandardCharsets.UTF_8);
        }
        return v;
    }

    private static byte[] binaryInput(Args a) throws IOException {
        if (a.opt("--hex") != null) {
            try {
                return Hex.decode(a.opt("--hex"));
            } catch (IllegalArgumentException e) {
                throw new UsageException("Invalid --hex input: " + e.getMessage());
            }
        }
        String in = a.opt("--in");
        if (in == null) throw new UsageException("Provide the data with --in FILE or --hex HEX");
        Path p = Path.of(in);
        if (!Files.exists(p)) throw new UsageException("Input file not found: " + p);
        byte[] data = Files.readAllBytes(p);
        if (in.endsWith(".hex") || in.endsWith(".txt")) {
            return Hex.decode(new String(data, StandardCharsets.US_ASCII));
        }
        return data;
    }

    private void printDiagnostics(DiagnosticCollector d) {
        for (var x : d.all()) err.println(x.format());
    }

    private void writeReport(Args a, DiagnosticCollector d, String title) throws IOException {
        String file = a.opt("--report");
        if (file == null) return;
        DiagnosticReport rep = d.toReport(title);
        String text = file.endsWith(".json") ? rep.toJson() : file.endsWith(".md") ? rep.toMarkdown() : rep.toText();
        Files.writeString(Path.of(file), text, StandardCharsets.UTF_8);
        err.println("Diagnostics report written to " + file);
    }
}
