package com.asnone.compiler;

import com.asnone.core.tag.ModuleTagDefault;
import com.asnone.core.tag.Tag;
import com.asnone.core.tag.TagClass;
import com.asnone.core.tag.TaggingMode;
import com.asnone.core.type.*;
import com.asnone.diagnostics.Diagnostic;
import com.asnone.diagnostics.DiagnosticCode;
import com.asnone.diagnostics.DiagnosticCollector;
import com.asnone.diagnostics.Severity;
import com.asnone.diagnostics.SourceLocation;
import com.asnone.parser.Asn1Parser;
import com.asnone.parser.ast.Ast;

import java.math.BigInteger;
import java.nio.file.Path;
import java.util.*;

/**
 * Semantic compiler: turns parsed modules ({@link Ast}) into the {@link CompiledSchema} IR.
 *
 * <h2>Passes</h2>
 * <ol>
 *   <li>Register modules and create placeholders for every type assignment (duplicates detected)</li>
 *   <li>Resolve IMPORTS against EXPORTS of the source modules</li>
 *   <li>Build type graphs; resolve type references (recursive definitions allowed)</li>
 *   <li>Detect circular definitions that have no finite encoding ({@code A ::= B, B ::= A})</li>
 *   <li>Expand {@code COMPONENTS OF}</li>
 *   <li>Apply AUTOMATIC TAGS</li>
 *   <li>Finalize tag modes (IMPLICIT on CHOICE/ANY becomes EXPLICIT)</li>
 *   <li>Compile DEFAULT values, constraints and value assignments</li>
 *   <li>Semantic checks: distinct tags in CHOICE/SET, unambiguous OPTIONAL tags in SEQUENCE...</li>
 * </ol>
 * Every problem is reported to the collector; compilation continues so all errors appear in one run.
 * Use {@link DiagnosticCollector#hasErrors()} to decide whether the schema is usable.
 */
public final class Asn1Compiler {

    /** One entry of a SEQUENCE/SET/CHOICE while it is being compiled. */
    static final class Item {
        String name;
        Asn1Type type;
        boolean optional;
        Ast.ValueNode defaultNode;
        boolean extension;
        SourceLocation location;
        ModuleScope scope;
        /** For COMPONENTS OF markers: the referenced type (name is null). */
        boolean componentsOf;
        boolean textuallyTagged;

        Item copy() {
            Item i = new Item();
            i.name = name;
            i.type = type;
            i.optional = optional;
            i.defaultNode = defaultNode;
            i.extension = extension;
            i.location = location;
            i.scope = scope;
            i.componentsOf = componentsOf;
            i.textuallyTagged = textuallyTagged;
            return i;
        }
    }

    static final class Pending {
        final ConstructedType type;
        final ModuleScope scope;
        List<Item> items;
        boolean expanded;
        boolean expanding;

        Pending(ConstructedType type, ModuleScope scope, List<Item> items) {
            this.type = type;
            this.scope = scope;
            this.items = items;
        }
    }

    private record PendingTag(TaggedType type, boolean modeWritten, ModuleScope scope, SourceLocation location) {
    }

    final DiagnosticCollector diagnostics;
    final Map<String, ModuleScope> scopes = new LinkedHashMap<>();
    private final CompiledSchema schema = new CompiledSchema();
    private final Map<ConstructedType, Pending> pending = new IdentityHashMap<>();
    private final List<Pending> pendingOrder = new ArrayList<>();
    private final List<PendingTag> pendingTags = new ArrayList<>();
    private final List<Runnable> constraintTasks = new ArrayList<>();
    final Map<Ast.ValueAssignment, Asn1Type> valueTypes = new IdentityHashMap<>();
    private final ValueCompiler valueCompiler;
    private final ConstraintCompiler constraintCompiler;

    private Asn1Compiler(DiagnosticCollector diagnostics) {
        this.diagnostics = diagnostics;
        this.valueCompiler = new ValueCompiler(this);
        this.constraintCompiler = new ConstraintCompiler(this, valueCompiler);
    }

    // ===================================================================== public API

    /** Compiles already parsed modules. */
    public static CompiledSchema compile(List<Ast.ModuleNode> modules, DiagnosticCollector diagnostics) {
        return new Asn1Compiler(diagnostics).run(modules);
    }

    /** Parses and compiles ASN.1 text (one or more modules). */
    public static CompiledSchema compileText(String text, String sourceName, DiagnosticCollector diagnostics) {
        return compile(Asn1Parser.parse(text, sourceName, diagnostics), diagnostics);
    }

    /** Parses and compiles several files together (so modules can import from each other). */
    public static CompiledSchema compileFiles(List<Path> files, DiagnosticCollector diagnostics) {
        List<Ast.ModuleNode> all = new ArrayList<>();
        for (Path p : files) all.addAll(Asn1Parser.parseFile(p, diagnostics));
        return compile(all, diagnostics);
    }

    /** Parses and compiles named sources ({@code name -> text}) together. */
    public static CompiledSchema compileSources(Map<String, String> sources, DiagnosticCollector diagnostics) {
        List<Ast.ModuleNode> all = new ArrayList<>();
        for (Map.Entry<String, String> e : sources.entrySet()) all.addAll(Asn1Parser.parse(e.getValue(), e.getKey(), diagnostics));
        return compile(all, diagnostics);
    }

    // ===================================================================== driver

    private CompiledSchema run(List<Ast.ModuleNode> modules) {
        registerModules(modules);
        resolveImports();
        buildAllTypes();
        checkCircularDefinitions();
        for (Pending p : pendingOrder) expand(p);
        for (Pending p : pendingOrder) automaticTagging(p);
        fixTagModes();
        for (Pending p : pendingOrder) finalizeComponents(p, false);
        for (Pending p : pendingOrder) finalizeComponents(p, true);
        for (Runnable r : constraintTasks) r.run();
        compileValueAssignments();
        new SemanticChecker(diagnostics).check(pendingOrder.stream().map(p -> p.type).toList());
        return schema;
    }

    // ===================================================================== pass 1: modules

    private void registerModules(List<Ast.ModuleNode> modules) {
        for (Ast.ModuleNode m : modules) {
            if (scopes.containsKey(m.name())) {
                report(DiagnosticCode.SEM_DUPLICATE_MODULE, m.location(),
                        "Module '" + m.name() + "' is defined more than once (first at " + scopes.get(m.name()).ast.location() + ")",
                        "Rename one of the modules or load only one copy");
                continue;
            }
            Asn1Module mod = new Asn1Module(m.name(), m.oid(), m.tagDefault(), m.extensibilityImplied(), m.location());
            ModuleScope scope = new ModuleScope(m, mod);
            scopes.put(m.name(), scope);
            schema.addModule(mod);
            for (Ast.Assignment a : m.assignments()) {
                if (scope.types.containsKey(a.name()) || scope.values.containsKey(a.name())) {
                    SourceLocation first = scope.types.containsKey(a.name()) ? scope.types.get(a.name()).location()
                            : scope.values.get(a.name()).location();
                    report(DiagnosticCode.SEM_DUPLICATE_DEFINITION, a.location(),
                            "'" + a.name() + "' is already defined in module " + m.name() + " at " + first,
                            "Each name may be assigned only once per module");
                    continue;
                }
                if (a instanceof Ast.TypeAssignment ta) {
                    TypeDefinition def = new TypeDefinition(m.name(), ta.name(), ta.location());
                    scope.types.put(ta.name(), def);
                    mod.addType(def);
                } else if (a instanceof Ast.ValueAssignment va) {
                    scope.values.put(va.name(), va);
                }
            }
            if (m.exports() != null) {
                for (String e : m.exports()) {
                    if (!scope.types.containsKey(e) && !scope.values.containsKey(e) && !isImportedName(m, e)) {
                        report(DiagnosticCode.SEM_UNDEFINED_TYPE, m.location(),
                                "Module " + m.name() + " exports '" + e + "' but does not define or import it", null);
                    }
                }
            }
        }
    }

    private static boolean isImportedName(Ast.ModuleNode m, String name) {
        return m.imports().stream().anyMatch(i -> i.symbols().contains(name));
    }

    // ===================================================================== pass 2: imports

    private void resolveImports() {
        for (ModuleScope s : scopes.values()) {
            for (Ast.ImportNode imp : s.ast.imports()) {
                ModuleScope src = scopes.get(imp.moduleName());
                if (src == null) {
                    report(DiagnosticCode.SEM_UNKNOWN_MODULE, imp.location(),
                            "Module " + s.name() + " imports from '" + imp.moduleName() + "', which was not loaded",
                            "Load the file that defines module " + imp.moduleName() + " together with this one"
                                    + Optional.ofNullable(Names.didYouMean(imp.moduleName(), scopes.keySet())).map(x -> ". " + x).orElse(""));
                }
                for (String sym : imp.symbols()) {
                    if (s.types.containsKey(sym) || s.values.containsKey(sym)) {
                        report(DiagnosticCode.SEM_DUPLICATE_DEFINITION, imp.location(),
                                "'" + sym + "' is both imported from " + imp.moduleName() + " and defined locally in " + s.name(), null);
                    }
                    String prev = s.imports.put(sym, imp.moduleName());
                    if (prev != null && !prev.equals(imp.moduleName())) {
                        report(DiagnosticCode.SEM_DUPLICATE_DEFINITION, imp.location(),
                                "'" + sym + "' is imported from both " + prev + " and " + imp.moduleName(), null);
                    }
                    s.module.addImport(sym, imp.moduleName());
                    if (src == null) continue;
                    boolean defined = src.types.containsKey(sym) || src.values.containsKey(sym) || src.imports.containsKey(sym)
                            || isImportedName(src.ast, sym);
                    if (!defined) {
                        Set<String> names = new TreeSet<>(src.types.keySet());
                        names.addAll(src.values.keySet());
                        report(DiagnosticCode.SEM_IMPORT_NOT_FOUND, imp.location(),
                                "'" + sym + "' is imported from " + imp.moduleName() + " but that module does not define it",
                                Names.didYouMean(sym, names));
                    } else if (!src.exports(sym)) {
                        report(DiagnosticCode.SEM_NOT_EXPORTED, imp.location(),
                                "'" + sym + "' is defined in " + imp.moduleName() + " but not listed in its EXPORTS",
                                "Add '" + sym + "' to the EXPORTS clause of " + imp.moduleName());
                    }
                }
            }
        }
    }

    // ===================================================================== pass 3: build types

    private void buildAllTypes() {
        for (ModuleScope s : scopes.values()) {
            for (Ast.Assignment a : s.ast.assignments()) {
                if (a instanceof Ast.TypeAssignment ta) {
                    TypeDefinition def = s.types.get(ta.name());
                    if (def != null && def.type() == null && def.location() == ta.location()) {
                        def.type(buildType(ta.type(), s));
                    }
                } else if (a instanceof Ast.ValueAssignment va && s.values.get(va.name()) == va) {
                    valueTypes.put(va, buildType(va.type(), s));
                }
            }
        }
    }

    Asn1Type buildType(Ast.TypeNode n, ModuleScope s) {
        Asn1Type t = switch (n.form) {
            case BUILTIN -> new BuiltinType(n.builtinKind);
            case INTEGER -> new IntegerType(namedNumbers(n.namedNumbers, s, "INTEGER named number"));
            case BIT_STRING -> buildBitString(n, s);
            case ENUMERATED -> buildEnumerated(n, s);
            case SEQUENCE -> buildConstructed(n, s, TypeKind.SEQUENCE);
            case SET -> buildConstructed(n, s, TypeKind.SET);
            case CHOICE -> buildConstructed(n, s, TypeKind.CHOICE);
            case SEQUENCE_OF, SET_OF -> new CollectionType(n.form == Ast.Form.SEQUENCE_OF ? TypeKind.SEQUENCE_OF : TypeKind.SET_OF,
                    buildType(n.element, s), n.elementName);
            case TAGGED -> buildTagged(n, s);
            case REFERENCE -> buildReference(n, s);
        };
        t.location(n.location);
        for (Ast.ConstraintNode c : n.constraints) {
            final Asn1Type target = t;
            constraintTasks.add(() -> {
                var compiled = constraintCompiler.compile(c, target, s);
                if (compiled != null) target.addConstraint(compiled);
            });
        }
        return t;
    }

    private Asn1Type buildBitString(Ast.TypeNode n, ModuleScope s) {
        List<NamedNumber> bits = namedNumbers(n.namedNumbers, s, "named bit");
        for (NamedNumber b : bits) {
            if (b.value().signum() < 0) {
                report(DiagnosticCode.SEM_INVALID_VALUE, n.location, "Named bit '" + b.name() + "' has negative position " + b.value(),
                        "Bit positions start at 0");
            }
        }
        return new BitStringType(bits);
    }

    private List<NamedNumber> namedNumbers(List<Ast.NamedNumberNode> nodes, ModuleScope s, String what) {
        List<NamedNumber> out = new ArrayList<>();
        Set<String> names = new HashSet<>();
        Set<BigInteger> values = new HashSet<>();
        for (Ast.NamedNumberNode nn : nodes) {
            BigInteger v = simpleInteger(nn.value(), s);
            if (v == null) continue;
            if (!names.add(nn.name())) {
                report(DiagnosticCode.SEM_DUPLICATE_NAMED_ITEM, nn.location(), "Duplicate " + what + " name '" + nn.name() + "'", null);
            }
            if (!values.add(v)) {
                report(DiagnosticCode.SEM_DUPLICATE_NAMED_ITEM, nn.location(), "Duplicate " + what + " value " + v + " ('" + nn.name() + "')", null);
            }
            out.add(new NamedNumber(nn.name(), v));
        }
        return out;
    }

    private Asn1Type buildEnumerated(Ast.TypeNode n, ModuleScope s) {
        Set<BigInteger> used = new HashSet<>();
        Set<String> names = new HashSet<>();
        // explicit root numbers first (X.680 20.3)
        Map<Ast.NamedNumberNode, BigInteger> explicit = new IdentityHashMap<>();
        for (Ast.NamedNumberNode nn : n.namedNumbers) {
            if (nn.value() != null) {
                BigInteger v = simpleInteger(nn.value(), s);
                if (v != null) {
                    if (!used.add(v)) {
                        report(DiagnosticCode.SEM_DUPLICATE_NAMED_ITEM, nn.location(), "Enumeration value " + v + " is used twice ('" + nn.name() + "')", null);
                    }
                    explicit.put(nn, v);
                }
            }
        }
        List<NamedNumber> root = new ArrayList<>();
        BigInteger nextAuto = BigInteger.ZERO;
        for (Ast.NamedNumberNode nn : n.namedNumbers) {
            if (!names.add(nn.name())) {
                report(DiagnosticCode.SEM_DUPLICATE_NAMED_ITEM, nn.location(), "Enumeration item '" + nn.name() + "' is defined twice", null);
            }
            BigInteger v = explicit.get(nn);
            if (v == null) {
                while (used.contains(nextAuto)) nextAuto = nextAuto.add(BigInteger.ONE);
                v = nextAuto;
                used.add(v);
            }
            root.add(new NamedNumber(nn.name(), v));
        }
        List<NamedNumber> additions = new ArrayList<>();
        BigInteger max = root.stream().map(NamedNumber::value).max(BigInteger::compareTo).orElse(BigInteger.valueOf(-1));
        for (Ast.NamedNumberNode nn : n.enumAdditions) {
            if (!names.add(nn.name())) {
                report(DiagnosticCode.SEM_DUPLICATE_NAMED_ITEM, nn.location(), "Enumeration item '" + nn.name() + "' is defined twice", null);
            }
            BigInteger v = nn.value() == null ? max.add(BigInteger.ONE) : simpleInteger(nn.value(), s);
            if (v == null) continue;
            if (nn.value() != null && v.compareTo(max) <= 0) {
                report(DiagnosticCode.SEM_INVALID_VALUE, nn.location(), "Extension addition '" + nn.name() + "(" + v
                        + ")' must have a value greater than all previous items (" + max + ")", null);
            }
            if (!used.add(v)) {
                report(DiagnosticCode.SEM_DUPLICATE_NAMED_ITEM, nn.location(), "Enumeration value " + v + " is used twice ('" + nn.name() + "')", null);
            }
            max = max.max(v);
            additions.add(new NamedNumber(nn.name(), v));
        }
        boolean ext = n.extensible || s.module.extensibilityImplied();
        return new EnumeratedType(root, ext, additions);
    }

    private Asn1Type buildConstructed(Ast.TypeNode n, ModuleScope s, TypeKind kind) {
        ConstructedType ct = new ConstructedType(kind);
        ct.extensible(n.extensible || s.module.extensibilityImplied());
        List<Item> items = new ArrayList<>();
        for (Ast.ComponentNode cn : n.components) {
            Item it = new Item();
            it.name = cn.name();
            it.type = buildType(cn.type(), s);
            it.optional = cn.optional();
            it.defaultNode = cn.defaultValue();
            it.extension = cn.extensionAddition();
            it.location = cn.location();
            it.scope = s;
            it.componentsOf = cn.componentsOf();
            it.textuallyTagged = cn.type().form == Ast.Form.TAGGED;
            items.add(it);
        }
        Pending p = new Pending(ct, s, items);
        pending.put(ct, p);
        pendingOrder.add(p);
        return ct;
    }

    private Asn1Type buildTagged(Ast.TypeNode n, ModuleScope s) {
        Ast.TagNode tn = n.tag;
        BigInteger num = simpleInteger(tn.number(), s);
        if (num == null) num = BigInteger.ZERO;
        if (num.signum() < 0) {
            report(DiagnosticCode.SEM_INVALID_TAG, tn.location(), "Tag number must not be negative: " + num, null);
            num = BigInteger.ZERO;
        }
        if (tn.tagClass() == TagClass.UNIVERSAL) {
            diagnostics.report(Diagnostic.builder(DiagnosticCode.SEM_INVALID_TAG).severity(Severity.WARNING).location(tn.location())
                    .message("UNIVERSAL class tags are reserved for ASN.1 standards").build());
        }
        Asn1Type base = buildType(n.base, s);
        TaggingMode mode = tn.mode();
        boolean written = mode != null;
        if (mode == null) mode = s.module.tagDefault() == ModuleTagDefault.EXPLICIT ? TaggingMode.EXPLICIT : TaggingMode.IMPLICIT;
        TaggedType tt = new TaggedType(new Tag(tn.tagClass(), num.longValueExact()), mode, base);
        pendingTags.add(new PendingTag(tt, written, s, tn.location()));
        return tt;
    }

    private Asn1Type buildReference(Ast.TypeNode n, ModuleScope s) {
        TypeDefinition def = resolveTypeDef(n.refModule, n.refName, s, n.location);
        if (def == null) return new BuiltinType(TypeKind.ANY);
        ReferenceType r = new ReferenceType(def.moduleName(), def.name());
        r.target(def);
        return r;
    }

    /** Resolves a type name in module scope (local, imported, or qualified). Reports and returns null if not found. */
    TypeDefinition resolveTypeDef(String module, String name, ModuleScope s, SourceLocation loc) {
        if (module != null) {
            ModuleScope m = scopes.get(module);
            if (m == null) {
                report(DiagnosticCode.SEM_UNKNOWN_MODULE, loc, "Type reference '" + module + "." + name + "' names module '" + module
                        + "', which was not loaded", Names.didYouMean(module, scopes.keySet()));
                return null;
            }
            TypeDefinition d = m.types.get(name);
            if (d == null) {
                report(DiagnosticCode.SEM_UNDEFINED_TYPE, loc, "Type '" + name + "' is not defined in module " + module,
                        Names.didYouMean(name, m.types.keySet()));
            }
            return d;
        }
        TypeDefinition d = s.types.get(name);
        if (d != null) return d;
        String src = s.imports.get(name);
        if (src != null) {
            ModuleScope from = scopes.get(src);
            if (from == null) return null; // unknown module already reported
            return findExportedType(from, name, 0);
        }
        Set<String> candidates = new TreeSet<>(s.types.keySet());
        candidates.addAll(s.imports.keySet());
        report(DiagnosticCode.SEM_UNDEFINED_TYPE, loc, "Type '" + name + "' is not defined in module " + s.name() + " and not imported",
                Optional.ofNullable(Names.didYouMean(name, candidates)).orElse("Define it, or add it to IMPORTS ... FROM <module>"));
        return null;
    }

    private TypeDefinition findExportedType(ModuleScope from, String name, int depth) {
        if (depth > 32) return null;
        TypeDefinition d = from.types.get(name);
        if (d != null) return d;
        String next = from.imports.get(name);
        if (next != null && scopes.containsKey(next)) return findExportedType(scopes.get(next), name, depth + 1);
        return null; // already reported as SEM_IMPORT_NOT_FOUND
    }

    /** Resolves a value reference to its assignment and owning scope, or null (not reported). */
    Map.Entry<Ast.ValueAssignment, ModuleScope> resolveValueRef(String module, String name, ModuleScope s) {
        ModuleScope scope = module != null ? scopes.get(module) : s;
        for (int depth = 0; scope != null && depth < 32; depth++) {
            Ast.ValueAssignment va = scope.values.get(name);
            if (va != null) return Map.entry(va, scope);
            String src = scope.imports.get(name);
            if (src == null) return null;
            scope = scopes.get(src);
        }
        return null;
    }

    /** Integer from a number literal or a reference to a value assignment whose value is a number literal. */
    BigInteger simpleInteger(Ast.ValueNode v, ModuleScope s) {
        return simpleInteger(v, s, 0);
    }

    private BigInteger simpleInteger(Ast.ValueNode v, ModuleScope s, int depth) {
        if (v instanceof Ast.VNumber n) return n.value();
        if (v instanceof Ast.VIdent id && depth < 32) {
            var ref = resolveValueRef(id.module(), id.name(), s);
            if (ref != null) return simpleInteger(ref.getKey().value(), ref.getValue(), depth + 1);
            report(DiagnosticCode.SEM_UNDEFINED_VALUE, v.location(), "Value '" + id.name() + "' is not defined",
                    Names.didYouMean(id.name(), s.values.keySet()));
            return null;
        }
        report(DiagnosticCode.SEM_INVALID_VALUE, v == null ? null : v.location(), "Expected an integer but found " + v, null);
        return null;
    }

    // ===================================================================== pass 4: circularity

    private void checkCircularDefinitions() {
        for (ModuleScope s : scopes.values()) {
            for (TypeDefinition def : s.types.values()) {
                Set<TypeDefinition> seen = new HashSet<>();
                seen.add(def);
                Asn1Type t = def.type();
                List<String> chain = new ArrayList<>(List.of(def.name()));
                while (t != null) {
                    if (t instanceof TaggedType tt) {
                        t = tt.base();
                    } else if (t instanceof ReferenceType r) {
                        TypeDefinition target = r.target();
                        chain.add(target.name());
                        if (target == def) {
                            report(DiagnosticCode.SEM_CIRCULAR_DEFINITION, def.location(),
                                    "Type '" + def.name() + "' is defined in terms of itself without any SEQUENCE/SET/CHOICE in between: "
                                            + String.join(" -> ", chain),
                                    "A type can only refer to itself through a component of a SEQUENCE, SET, CHOICE or a SEQUENCE OF / SET OF");
                            def.type(new BuiltinType(TypeKind.ANY));
                            break;
                        }
                        if (!seen.add(target)) break; // cycle not involving def; reported for its own members
                        t = target.type();
                    } else {
                        break;
                    }
                }
            }
        }
    }

    // ===================================================================== pass 5: COMPONENTS OF

    private void expand(Pending p) {
        if (p.expanded) return;
        if (p.expanding) {
            report(DiagnosticCode.SEM_INVALID_COMPONENTS_OF, p.type.location(), "COMPONENTS OF forms a cycle", null);
            return;
        }
        p.expanding = true;
        List<Item> out = new ArrayList<>();
        for (Item it : p.items) {
            if (!it.componentsOf) {
                out.add(it);
                continue;
            }
            BuiltinType b;
            try {
                b = it.type.builtin();
            } catch (RuntimeException e) {
                b = null;
            }
            TypeKind want = p.type.builtinKind();
            if (!(b instanceof ConstructedType src) || src.builtinKind() != want || want == TypeKind.CHOICE) {
                report(DiagnosticCode.SEM_INVALID_COMPONENTS_OF, it.location,
                        "COMPONENTS OF in a " + want.asn1Name() + " must reference a " + want.asn1Name() + " type, but '"
                                + it.type.typeName() + "' is " + (b == null ? "unresolved" : b.builtinKind().asn1Name()), null);
                continue;
            }
            Pending sp = pending.get(src);
            if (sp == null) continue;
            expand(sp);
            for (Item si : sp.items) {
                if (si.extension) continue; // only root components are copied (X.680 25.5)
                Item c = si.copy();
                c.extension = it.extension;
                out.add(c);
            }
        }
        p.items = out;
        p.expanding = false;
        p.expanded = true;
    }

    // ===================================================================== pass 6: AUTOMATIC TAGS

    private void automaticTagging(Pending p) {
        if (p.scope.module.tagDefault() != ModuleTagDefault.AUTOMATIC) return;
        boolean anyTagged = p.items.stream().anyMatch(i -> i.textuallyTagged && i.scope == p.scope && !i.componentsOf);
        // X.680 25.3: decided on the components written in this type; copied components count as written untagged
        if (anyTagged) return;
        long n = 0;
        List<Item> out = new ArrayList<>();
        for (Item it : p.items) {
            Item c = it.copy();
            boolean untaggedChoiceOrAny = Types.outermostTag(it.type) == null;
            TaggedType tt = new TaggedType(Tag.context(n++), untaggedChoiceOrAny ? TaggingMode.EXPLICIT : TaggingMode.IMPLICIT, it.type);
            tt.location(it.location);
            c.type = tt;
            out.add(c);
        }
        p.items = out;
    }

    // ===================================================================== pass 7: tag modes

    private void fixTagModes() {
        for (PendingTag pt : pendingTags) {
            TaggedType tt = pt.type();
            if (tt.mode() != TaggingMode.IMPLICIT) continue;
            if (Types.outermostTag(tt.base()) == null) {
                tt.mode(TaggingMode.EXPLICIT);
                if (pt.modeWritten()) {
                    report(DiagnosticCode.SEM_IMPLICIT_ON_CHOICE, pt.location(),
                            "IMPLICIT tag " + tt.tag() + " cannot be applied to an untagged " + tt.base().kind().asn1Name()
                                    + " (" + tt.base().typeName() + "); it is treated as EXPLICIT",
                            "Remove IMPLICIT or write EXPLICIT");
                }
            }
        }
    }

    // ===================================================================== pass 8: defaults

    private void finalizeComponents(Pending p, boolean withDefaults) {
        List<Component> comps = new ArrayList<>();
        Set<String> names = new HashSet<>();
        int index = 0;
        for (Item it : p.items) {
            if (!withDefaults && !names.add(it.name)) {
                report(DiagnosticCode.SEM_DUPLICATE_COMPONENT, it.location,
                        "Component name '" + it.name + "' is used twice in " + p.type.builtinKind().asn1Name(),
                        "Component names must be unique within a SEQUENCE, SET or CHOICE (including COMPONENTS OF)");
            }
            Object def = null;
            if (withDefaults && it.defaultNode != null) {
                def = valueCompiler.compile(it.defaultNode, it.type, it.scope, "DEFAULT of '" + it.name + "'");
                if (def == null) {
                    report(DiagnosticCode.SEM_INVALID_DEFAULT, it.location, "DEFAULT value of component '" + it.name
                            + "' is not a valid " + it.type.typeName() + " value; the component is treated as OPTIONAL", null);
                }
            }
            boolean optional = it.optional || (it.defaultNode != null && withDefaults && def == null) || (!withDefaults && it.defaultNode != null);
            comps.add(new Component(it.name, it.type, optional && def == null, def, it.extension, index++, it.location));
        }
        p.type.replaceComponents(comps);
    }

    private void compileValueAssignments() {
        for (ModuleScope s : scopes.values()) {
            for (Ast.ValueAssignment va : s.values.values()) {
                Object v = valueCompiler.compileAssignment(va, s);
                Asn1Type t = valueTypes.get(va);
                if (v != null && t != null) s.module.addValue(new ValueDefinition(s.name(), va.name(), t, v, va.location()));
            }
        }
    }

    // ===================================================================== helpers

    void report(DiagnosticCode code, SourceLocation loc, String message, String suggestion) {
        diagnostics.report(Diagnostic.builder(code).location(loc).message(message).suggestion(suggestion).build());
    }
}
