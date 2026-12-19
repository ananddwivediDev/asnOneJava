package com.asnone.core.type;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Result of compiling one or more ASN.1 modules. Immutable once returned by the compiler
 * and safe to share between threads.
 */
public final class CompiledSchema {

    private final Map<String, Asn1Module> modules = new LinkedHashMap<>();

    public void addModule(Asn1Module m) {
        modules.put(m.name(), m);
    }

    public Map<String, Asn1Module> modules() {
        return Collections.unmodifiableMap(modules);
    }

    public Optional<Asn1Module> module(String name) {
        return Optional.ofNullable(modules.get(name));
    }

    /**
     * Finds a type by {@code Module.Type} or by simple name. A simple name that is defined in
     * several modules returns the first module's definition; use the qualified name to be exact.
     */
    public Optional<TypeDefinition> findType(String name) {
        int dot = name.indexOf('.');
        if (dot > 0) {
            Asn1Module m = modules.get(name.substring(0, dot));
            return m == null ? Optional.empty() : m.type(name.substring(dot + 1));
        }
        for (Asn1Module m : modules.values()) {
            Optional<TypeDefinition> t = m.type(name);
            if (t.isPresent()) return t;
        }
        return Optional.empty();
    }

    /** Like {@link #findType} but throws with the list of available types when not found. */
    public TypeDefinition requireType(String name) {
        return findType(name).orElseThrow(() -> new IllegalArgumentException(
                "Type '" + name + "' is not defined. Available types: " + typeNames()));
    }

    public Optional<ValueDefinition> findValue(String name) {
        for (Asn1Module m : modules.values()) {
            Optional<ValueDefinition> v = m.value(name);
            if (v.isPresent()) return v;
        }
        return Optional.empty();
    }

    public List<TypeDefinition> allTypes() {
        List<TypeDefinition> out = new ArrayList<>();
        for (Asn1Module m : modules.values()) out.addAll(m.types().values());
        return out;
    }

    public List<String> typeNames() {
        return allTypes().stream().map(TypeDefinition::qualifiedName).toList();
    }
}
