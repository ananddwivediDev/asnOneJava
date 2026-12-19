package com.asnone.core.type;

import com.asnone.core.tag.Tag;
import com.asnone.core.tag.TaggingMode;

import java.util.LinkedHashSet;
import java.util.Set;

/** Helper functions over the type IR that every encoding rule needs. */
public final class Types {

    private Types() {
    }

    /**
     * Outermost tag of a type as it appears in BER/DER/CER, or null for an untagged CHOICE / ANY
     * (whose tag depends on the chosen alternative / content).
     */
    public static Tag outermostTag(Asn1Type type) {
        Asn1Type t = type;
        int guard = 0;
        while (t != null) {
            if (++guard > 10_000) throw new IllegalStateException("Circular type chain at " + type.typeName());
            if (t instanceof TaggedType tt) return tt.tag();
            if (t instanceof BuiltinType bt) return bt.builtinKind().universalTag();
            t = t.next();
        }
        return null;
    }

    /**
     * All tags that may start the encoding of this type (used to match OPTIONAL components and CHOICE alternatives).
     * Returns an empty set for ANY (which matches every tag).
     */
    public static Set<Tag> possibleTags(Asn1Type type) {
        Set<Tag> out = new LinkedHashSet<>();
        collect(type, out, 0);
        return out;
    }

    private static void collect(Asn1Type type, Set<Tag> out, int depth) {
        if (depth > 200) return; // recursive CHOICE without tags - already reported by compiler
        Tag t = outermostTag(type);
        if (t != null) {
            out.add(t);
            return;
        }
        BuiltinType b = type.builtin();
        if (b instanceof ConstructedType ct && ct.builtinKind() == TypeKind.CHOICE) {
            for (Component c : ct.components()) collect(c.type(), out, depth + 1);
        }
    }

    /** True if the type is (after tags/references) an untagged ANY / open type that matches any tag. */
    public static boolean matchesAnyTag(Asn1Type type) {
        return outermostTag(type) == null && type.kind() == TypeKind.ANY;
    }

    /** True if the first tag in the chain is EXPLICIT. */
    public static boolean isExplicitlyTagged(Asn1Type type) {
        Asn1Type t = type;
        while (t != null) {
            if (t instanceof TaggedType tt) return tt.mode() == TaggingMode.EXPLICIT;
            if (t instanceof BuiltinType) return false;
            t = t.next();
        }
        return false;
    }

    /** Name of the first named type definition in the chain, otherwise the built-in name. */
    public static String displayName(Asn1Type type) {
        Asn1Type t = type;
        while (t != null) {
            if (t instanceof ReferenceType r) return r.name();
            if (t instanceof BuiltinType b) return b.builtinKind().asn1Name();
            t = t.next();
        }
        return "?";
    }
}
