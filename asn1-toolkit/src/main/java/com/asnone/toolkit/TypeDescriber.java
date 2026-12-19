package com.asnone.toolkit;

import com.asnone.core.constraint.Constraint;
import com.asnone.core.tag.Tag;
import com.asnone.core.type.*;
import com.asnone.core.value.Values;

import java.util.*;

/**
 * Introspection of the compiled object model as plain maps (ready for JSON / a UI tree):
 * name, category, tag class/number, tagging mode, components, optional/default, constraints,
 * extensibility, named items, references and source location.
 */
public final class TypeDescriber {

    private TypeDescriber() {
    }

    public static Map<String, Object> describe(TypeDefinition def) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("name", def.name());
        m.put("module", def.moduleName());
        if (def.location() != null) m.put("location", def.location().toString());
        m.put("type", describe(def.type(), new HashSet<>(Set.of(def.qualifiedName())), 0));
        return m;
    }

    public static Map<String, Object> describe(Asn1Type t, Set<String> visiting, int depth) {
        Map<String, Object> m = new LinkedHashMap<>();
        if (depth > 64) {
            m.put("truncated", true);
            return m;
        }
        m.put("notation", t.typeName());
        if (t instanceof TaggedType tt) {
            m.put("category", "TAGGED");
            m.put("tagClass", tt.tag().tagClass().display());
            m.put("tagNumber", tt.tag().number());
            m.put("taggingMode", tt.mode().name());
            m.put("base", describe(tt.base(), visiting, depth + 1));
            addConstraints(m, t);
            return m;
        }
        if (t instanceof ReferenceType r) {
            m.put("category", "REFERENCE");
            m.put("reference", r.moduleName() + "." + r.name());
            addConstraints(m, t);
            String key = r.moduleName() + "." + r.name();
            if (visiting.contains(key)) {
                m.put("recursive", true);
                return m;
            }
            visiting.add(key);
            m.put("resolved", describe(r.next(), visiting, depth + 1));
            visiting.remove(key);
            return m;
        }
        BuiltinType b = (BuiltinType) t;
        m.put("category", b.builtinKind().name());
        Tag ut = b.builtinKind().universalTag();
        if (ut != null) {
            m.put("tagClass", "UNIVERSAL");
            m.put("tagNumber", ut.number());
        }
        addConstraints(m, t);
        if (b instanceof IntegerType it && !it.namedNumbers().isEmpty()) m.put("namedNumbers", named(it.namedNumbers()));
        if (b instanceof BitStringType bt && bt.hasNamedBits()) m.put("namedBits", named(bt.namedBits()));
        if (b instanceof EnumeratedType et) {
            m.put("items", named(et.rootItems()));
            if (!et.additionItems().isEmpty()) m.put("extensionItems", named(et.additionItems()));
            m.put("extensible", et.isExtensible());
        }
        if (b instanceof CollectionType ct) {
            if (ct.elementName() != null) m.put("elementName", ct.elementName());
            m.put("element", describe(ct.elementType(), visiting, depth + 1));
        }
        if (b instanceof ConstructedType ct) {
            m.put("extensible", ct.isExtensible());
            List<Object> comps = new ArrayList<>();
            for (Component c : ct.components()) {
                Map<String, Object> cm = new LinkedHashMap<>();
                cm.put("name", c.name());
                cm.put("index", c.index());
                cm.put("presence", c.optional() ? "OPTIONAL" : c.hasDefault() ? "DEFAULT" : c.extensionAddition() ? "EXTENSION" : "MANDATORY");
                if (c.hasDefault()) cm.put("default", Values.toDisplay(c.defaultValue()));
                if (c.extensionAddition()) cm.put("extensionAddition", true);
                Tag tag = Types.outermostTag(c.type());
                if (tag != null) cm.put("tag", tag.toString());
                cm.put("type", describe(c.type(), visiting, depth + 1));
                comps.add(cm);
            }
            m.put("components", comps);
        }
        return m;
    }

    private static void addConstraints(Map<String, Object> m, Asn1Type t) {
        if (!t.constraints().isEmpty()) m.put("constraints", t.constraints().stream().map(Constraint::notation).toList());
    }

    private static List<String> named(List<NamedNumber> list) {
        return list.stream().map(NamedNumber::toString).toList();
    }
}
