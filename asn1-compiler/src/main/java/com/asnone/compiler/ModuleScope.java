package com.asnone.compiler;

import com.asnone.core.type.Asn1Module;
import com.asnone.core.type.TypeDefinition;
import com.asnone.parser.ast.Ast;

import java.util.HashMap;
import java.util.Map;

/** Compilation state of one module: its AST, its IR and its symbol tables. */
final class ModuleScope {

    final Ast.ModuleNode ast;
    final Asn1Module module;
    /** Local type definitions (placeholders created before bodies are compiled). */
    final Map<String, TypeDefinition> types = new HashMap<>();
    /** Local value assignments (AST, compiled lazily). */
    final Map<String, Ast.ValueAssignment> values = new HashMap<>();
    /** Imported symbol -> source module name. */
    final Map<String, String> imports = new HashMap<>();

    ModuleScope(Ast.ModuleNode ast, Asn1Module module) {
        this.ast = ast;
        this.module = module;
    }

    String name() {
        return module.name();
    }

    boolean exports(String symbol) {
        return ast.exports() == null || ast.exports().contains(symbol);
    }
}
