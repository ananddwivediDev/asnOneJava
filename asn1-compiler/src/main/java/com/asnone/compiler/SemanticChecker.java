package com.asnone.compiler;

import com.asnone.core.tag.Tag;
import com.asnone.core.type.Component;
import com.asnone.core.type.ConstructedType;
import com.asnone.core.type.TypeKind;
import com.asnone.core.type.Types;
import com.asnone.diagnostics.Diagnostic;
import com.asnone.diagnostics.DiagnosticCode;
import com.asnone.diagnostics.DiagnosticCollector;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Tag-distinctness rules that make BER/DER decoding unambiguous (X.680 clauses 25-29):
 * <ul>
 *   <li>CHOICE: the tags of all alternatives must be distinct</li>
 *   <li>SET: the tags of all components must be distinct</li>
 *   <li>SEQUENCE: every OPTIONAL/DEFAULT component must have a tag different from all following
 *       components up to and including the next mandatory one</li>
 * </ul>
 */
final class SemanticChecker {

    private final DiagnosticCollector diagnostics;

    SemanticChecker(DiagnosticCollector diagnostics) {
        this.diagnostics = diagnostics;
    }

    void check(List<ConstructedType> types) {
        for (ConstructedType ct : types) {
            try {
                switch (ct.builtinKind()) {
                    case CHOICE, SET -> distinct(ct);
                    case SEQUENCE -> sequence(ct);
                    default -> { }
                }
            } catch (RuntimeException e) {
                // unresolved parts were already reported
            }
        }
    }

    private void distinct(ConstructedType ct) {
        Map<Tag, Component> seen = new HashMap<>();
        for (Component c : ct.components()) {
            if (Types.matchesAnyTag(c.type())) continue;
            for (Tag t : Types.possibleTags(c.type())) {
                Component prev = seen.put(t, c);
                if (prev != null && prev != c) {
                    diagnostics.report(Diagnostic.builder(DiagnosticCode.SEM_DUPLICATE_TAG).location(c.location())
                            .message((ct.builtinKind() == TypeKind.CHOICE ? "CHOICE alternatives '" : "SET components '")
                                    + prev.name() + "' and '" + c.name() + "' have the same tag " + t
                                    + "; a decoder cannot tell them apart")
                            .suggestion("Give one of them a distinct tag, e.g. [" + seen.size() + "], or use AUTOMATIC TAGS")
                            .build());
                }
            }
        }
    }

    private void sequence(ConstructedType ct) {
        List<Component> comps = ct.components();
        for (int i = 0; i < comps.size(); i++) {
            Component a = comps.get(i);
            if (!a.mayBeAbsent() || Types.matchesAnyTag(a.type())) continue;
            Set<Tag> ta = Types.possibleTags(a.type());
            for (int j = i + 1; j < comps.size(); j++) {
                Component b = comps.get(j);
                if (!Types.matchesAnyTag(b.type())) {
                    for (Tag t : Types.possibleTags(b.type())) {
                        if (ta.contains(t)) {
                            diagnostics.report(Diagnostic.builder(DiagnosticCode.SEM_AMBIGUOUS_TAGS).location(a.location())
                                    .message("Optional component '" + a.name() + "' and following component '" + b.name()
                                            + "' share tag " + t + "; when '" + a.name() + "' is absent a decoder cannot tell which one is present")
                                    .suggestion("Tag one of them, e.g. '" + a.name() + " [" + i + "] ...', or use AUTOMATIC TAGS")
                                    .build());
                        }
                    }
                }
                if (b.mandatory()) break;
            }
        }
    }
}
