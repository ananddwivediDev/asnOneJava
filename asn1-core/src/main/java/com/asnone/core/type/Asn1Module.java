package com.asnone.core.type;

import com.asnone.core.tag.ModuleTagDefault;
import com.asnone.diagnostics.SourceLocation;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/** A compiled ASN.1 module. */
public final class Asn1Module {

    private final String name;
    private final String oid;
    private final ModuleTagDefault tagDefault;
    private final boolean extensibilityImplied;
    private final SourceLocation location;
    private final Map<String, TypeDefinition> types = new LinkedHashMap<>();
    private final Map<String, ValueDefinition> values = new LinkedHashMap<>();
    /** imported symbol name -> source module name */
    private final Map<String, String> imports = new LinkedHashMap<>();

    public Asn1Module(String name, String oid, ModuleTagDefault tagDefault, boolean extensibilityImplied, SourceLocation location) {
        this.name = name;
        this.oid = oid;
        this.tagDefault = tagDefault;
        this.extensibilityImplied = extensibilityImplied;
        this.location = location;
    }

    public String name() { return name; }
    /** Module OID in dotted or symbolic form, or null. */
    public String oid() { return oid; }
    public ModuleTagDefault tagDefault() { return tagDefault; }
    public boolean extensibilityImplied() { return extensibilityImplied; }
    public SourceLocation location() { return location; }

    public Map<String, TypeDefinition> types() { return Collections.unmodifiableMap(types); }
    public Map<String, ValueDefinition> values() { return Collections.unmodifiableMap(values); }
    public Map<String, String> imports() { return Collections.unmodifiableMap(imports); }

    public void addType(TypeDefinition t) { types.put(t.name(), t); }
    public void addValue(ValueDefinition v) { values.put(v.name(), v); }
    public void addImport(String symbol, String fromModule) { imports.put(symbol, fromModule); }

    public Optional<TypeDefinition> type(String n) { return Optional.ofNullable(types.get(n)); }
    public Optional<ValueDefinition> value(String n) { return Optional.ofNullable(values.get(n)); }
}
