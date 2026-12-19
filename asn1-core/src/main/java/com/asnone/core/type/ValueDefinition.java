package com.asnone.core.type;

import com.asnone.diagnostics.SourceLocation;

/** A value assignment {@code name Type ::= value}, e.g. {@code maxUsers INTEGER ::= 100}. */
public record ValueDefinition(String moduleName, String name, Asn1Type type, Object value, SourceLocation location) {
}
