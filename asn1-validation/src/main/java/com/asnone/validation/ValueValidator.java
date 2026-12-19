package com.asnone.validation;

import com.asnone.core.codec.ValidationMode;
import com.asnone.core.constraint.Constraint;
import com.asnone.core.type.*;
import com.asnone.core.value.*;
import com.asnone.diagnostics.Diagnostic;
import com.asnone.diagnostics.DiagnosticCode;
import com.asnone.diagnostics.DiagnosticCollector;
import com.asnone.diagnostics.Severity;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Validates a value (Java model of {@link Values}) against a compiled type:
 * mandatory fields, unexpected fields, value types, ENUMERATED items, CHOICE alternatives,
 * character repertoires, time formats and all subtype constraints (range, SIZE, FROM, unions...).
 * <p>
 * In {@link ValidationMode#LENIENT} constraint violations and unexpected fields are reported as
 * WARNING instead of ERROR. Missing mandatory fields and wrong value types are always errors.
 * <p>
 * Stateless and thread-safe; additional rules can be plugged in with {@link #withRule(ValidationRule)}.
 */
public final class ValueValidator {

    /** Extension point for project-specific validation rules. */
    @FunctionalInterface
    public interface ValidationRule {
        /** Called for every (type, value) pair visited; report problems to {@code diagnostics}. */
        void check(Asn1Type type, Object value, String path, DiagnosticCollector diagnostics);
    }

    private final ValidationMode mode;
    private final List<ValidationRule> rules;

    public ValueValidator(ValidationMode mode) {
        this(mode, List.of());
    }

    private ValueValidator(ValidationMode mode, List<ValidationRule> rules) {
        this.mode = mode;
        this.rules = rules;
    }

    public ValueValidator withRule(ValidationRule rule) {
        List<ValidationRule> r = new ArrayList<>(rules);
        r.add(rule);
        return new ValueValidator(mode, List.copyOf(r));
    }

    /** Validates {@code value}; returns true when no ERROR was reported. */
    public boolean validate(Asn1Type type, Object value, DiagnosticCollector diagnostics) {
        int before = diagnostics.errors().size();
        validate(type, value, "$", diagnostics, 0);
        return diagnostics.errors().size() == before;
    }

    /** Validates a value found at {@code path} (used by decoders to validate sub-trees). */
    public void validate(Asn1Type type, Object value, String path, DiagnosticCollector d, int depth) {
        if (depth > 512) return;
        if (value == null) {
            d.report(Diagnostic.builder(DiagnosticCode.VAL_MISSING_MANDATORY).path(path)
                    .message("Value of " + type.typeName() + " is missing").build());
            return;
        }
        BuiltinType b;
        try {
            b = type.builtin();
        } catch (RuntimeException e) {
            return;
        }
        TypeKind k = b.builtinKind();
        if (!checkJavaType(k, value, path, type, d)) return;

        switch (k) {
            case ENUMERATED -> {
                EnumeratedType et = (EnumeratedType) b;
                String name = (String) value;
                if (et.valueOf(name).isEmpty() && !(et.isExtensible() && name.startsWith("unknown("))) {
                    d.report(Diagnostic.builder(DiagnosticCode.VAL_INVALID_ENUMERATION).path(path)
                            .message("'" + name + "' is not a valid value of ENUMERATED " + type.typeName())
                            .expected(et.allItems().stream().map(NamedNumber::name).toList()).actual(name).build());
                }
            }
            case OBJECT_IDENTIFIER -> {
                String problem = ((ObjectIdentifier) value).absoluteOidProblem();
                if (problem != null) {
                    d.report(Diagnostic.builder(DiagnosticCode.VAL_INVALID_FORMAT).path(path)
                            .message("Invalid OBJECT IDENTIFIER " + value + ": " + problem).build());
                }
            }
            case UTC_TIME, GENERALIZED_TIME -> {
                String s = (String) value;
                String problem = k == TypeKind.UTC_TIME ? TimeFormats.checkUtcTime(s, false) : TimeFormats.checkGeneralizedTime(s, false);
                if (problem != null) {
                    d.report(Diagnostic.builder(DiagnosticCode.VAL_INVALID_FORMAT).path(path)
                            .message("Invalid " + k.asn1Name() + " '" + s + "': " + problem).actual(s).build());
                }
            }
            case SEQUENCE, SET -> sequence((ConstructedType) b, type, value, path, d, depth);
            case CHOICE -> {
                ConstructedType ct = (ConstructedType) b;
                ChoiceValue cv = (ChoiceValue) value;
                var comp = ct.component(cv.alternative());
                if (comp.isEmpty()) {
                    d.report(Diagnostic.builder(DiagnosticCode.VAL_INVALID_CHOICE).path(path)
                            .message("'" + cv.alternative() + "' is not an alternative of CHOICE " + type.typeName())
                            .expected(ct.components().stream().map(Component::name).toList()).actual(cv.alternative()).build());
                } else {
                    validate(comp.get().type(), cv.value(), path + "." + cv.alternative(), d, depth + 1);
                }
            }
            case SEQUENCE_OF, SET_OF -> {
                CollectionType ct = (CollectionType) b;
                List<?> l = (List<?>) value;
                for (int i = 0; i < l.size(); i++) validate(ct.elementType(), l.get(i), path + "[" + i + "]", d, depth + 1);
            }
            default -> {
                if (k.isCharacterString() && !k.isTime()) {
                    String s = (String) value;
                    int bad = CharacterSets.firstInvalid(k, s);
                    if (bad >= 0) {
                        int cp = s.codePointAt(s.offsetByCodePoints(0, bad));
                        d.report(Diagnostic.builder(DiagnosticCode.VAL_ALPHABET_VIOLATION).path(path)
                                .message("Character " + CharacterSets.formatCodePoint(cp) + " at index " + bad
                                        + " is not allowed in " + k.asn1Name())
                                .expected(CharacterSets.describe(k)).actual(CharacterSets.formatCodePoint(cp))
                                .suggestion(k == TypeKind.PRINTABLE_STRING || k == TypeKind.IA5_STRING ? "Use UTF8String for arbitrary text" : null)
                                .build());
                    }
                }
            }
        }
        checkConstraints(type, value, path, d);
        for (ValidationRule r : rules) r.check(type, value, path, d);
    }

    private void sequence(ConstructedType ct, Asn1Type type, Object value, String path, DiagnosticCollector d, int depth) {
        @SuppressWarnings("unchecked") Map<String, Object> m = (Map<String, Object>) value;
        for (String key : m.keySet()) {
            if (ct.component(key).isEmpty()) {
                d.report(Diagnostic.builder(DiagnosticCode.VAL_UNEXPECTED_FIELD).path(path + "." + key)
                        .severity(lenient() ? Severity.WARNING : Severity.ERROR)
                        .message("Field '" + key + "' is not defined in the ASN.1 specification of " + type.typeName())
                        .expected(ct.components().stream().map(Component::name).toList()).actual(key)
                        .suggestion("Remove it or check the spelling").build());
            }
        }
        for (Component c : ct.components()) {
            Object v = m.get(c.name());
            if (v == null) {
                if (c.mandatory()) {
                    d.report(Diagnostic.builder(DiagnosticCode.VAL_MISSING_MANDATORY).path(path + "." + c.name())
                            .message("Missing mandatory field: " + path + "." + c.name() + " (" + c.type().typeName() + ")")
                            .expected(c.type().typeName()).actual("absent")
                            .suggestion("Provide a value for '" + c.name() + "' or mark it OPTIONAL in the specification").build());
                }
                continue;
            }
            validate(c.type(), v, path + "." + c.name(), d, depth + 1);
        }
    }

    private boolean checkJavaType(TypeKind k, Object v, String path, Asn1Type type, DiagnosticCollector d) {
        boolean ok = switch (k) {
            case BOOLEAN -> v instanceof Boolean;
            case INTEGER -> Values.toBigInteger(v) != null;
            case ENUMERATED -> v instanceof String;
            case REAL -> v instanceof Double || v instanceof Float;
            case BIT_STRING -> v instanceof BitString;
            case OCTET_STRING -> v instanceof byte[];
            case NULL -> v instanceof Asn1Null;
            case OBJECT_IDENTIFIER, RELATIVE_OID -> v instanceof ObjectIdentifier;
            case SEQUENCE, SET -> v instanceof Map<?, ?>;
            case SEQUENCE_OF, SET_OF -> v instanceof List<?>;
            case CHOICE -> v instanceof ChoiceValue;
            case ANY -> v instanceof RawValue;
            default -> v instanceof String;
        };
        if (!ok) {
            d.report(Diagnostic.builder(DiagnosticCode.VAL_TYPE_MISMATCH).path(path)
                    .message("Value for " + type.typeName() + " (" + k.asn1Name() + ") has the wrong Java type")
                    .expected(expectedJava(k)).actual(Values.describeJavaType(v)).build());
        }
        return ok;
    }

    private static String expectedJava(TypeKind k) {
        return switch (k) {
            case BOOLEAN -> "Boolean";
            case INTEGER -> "BigInteger/Long/Integer";
            case ENUMERATED -> "String (item name)";
            case REAL -> "Double";
            case BIT_STRING -> "BitString";
            case OCTET_STRING -> "byte[]";
            case NULL -> "Asn1Null.INSTANCE";
            case OBJECT_IDENTIFIER, RELATIVE_OID -> "ObjectIdentifier";
            case SEQUENCE, SET -> "Map<String,Object>";
            case SEQUENCE_OF, SET_OF -> "List<Object>";
            case CHOICE -> "ChoiceValue";
            case ANY -> "RawValue";
            default -> "String";
        };
    }

    private void checkConstraints(Asn1Type type, Object value, String path, DiagnosticCollector d) {
        for (Constraint c : type.effectiveConstraints()) {
            ConstraintEvaluator.Outcome o = ConstraintEvaluator.evaluate(c, value);
            if (o == ConstraintEvaluator.Outcome.IN_ROOT) continue;
            if (o == ConstraintEvaluator.Outcome.IN_EXTENSION) {
                d.report(Diagnostic.builder(DiagnosticCode.VAL_EXTENSION_VALUE).path(path)
                        .message("Value " + Values.toDisplay(value) + " is outside the root of " + c.notation()
                                + " but allowed because the constraint is extensible")
                        .expected(c.notation()).actual(Values.toDisplay(value)).build());
                continue;
            }
            d.report(violation(c, value, path));
        }
    }

    private Diagnostic violation(Constraint c, Object value, String path) {
        Constraint core = c instanceof Constraint.Extensible e ? e.root() : c;
        Severity sev = lenient() ? Severity.WARNING : Severity.ERROR;
        if (core instanceof Constraint.Size) {
            BigInteger size = ConstraintEvaluator.sizeOf(value);
            return Diagnostic.builder(DiagnosticCode.VAL_SIZE_VIOLATION).path(path).severity(sev)
                    .message("Size " + size + " " + unit(value) + " is not permitted by " + c.notation())
                    .expected(c.notation()).actual(size).build();
        }
        if (core instanceof Constraint.PermittedAlphabet && value instanceof String s) {
            int idx = 0;
            for (int off = 0; off < s.length(); idx++) {
                int cp = s.codePointAt(off);
                if (ConstraintEvaluator.evaluate(core, new String(Character.toChars(cp))) == ConstraintEvaluator.Outcome.VIOLATION) {
                    return Diagnostic.builder(DiagnosticCode.VAL_ALPHABET_VIOLATION).path(path).severity(sev)
                            .message("Character " + CharacterSets.formatCodePoint(cp) + " at index " + idx + " is not permitted by " + c.notation())
                            .expected(c.notation()).actual(CharacterSets.formatCodePoint(cp)).build();
                }
                off += Character.charCount(cp);
            }
        }
        if (core instanceof Constraint.ValueRange r && (Values.toBigInteger(value) != null || value instanceof Double)) {
            String rel = !r.upper().unbounded() && compareGreater(value, r.upper().value()) ? "exceeds" : "is below";
            return Diagnostic.builder(DiagnosticCode.VAL_VALUE_OUT_OF_RANGE).path(path).severity(sev)
                    .message("Value " + Values.toDisplay(value) + " " + rel + " the permitted range " + c.notation())
                    .expected(c.notation()).actual(Values.toDisplay(value)).build();
        }
        return Diagnostic.builder(DiagnosticCode.VAL_CONSTRAINT_VIOLATION).path(path).severity(sev)
                .message("Value " + Values.toDisplay(value) + " does not satisfy constraint " + c.notation())
                .expected(c.notation()).actual(Values.toDisplay(value)).build();
    }

    private static boolean compareGreater(Object value, Object bound) {
        if (value instanceof Double dv) return dv > ((Number) bound).doubleValue();
        BigInteger v = Values.toBigInteger(value), b = Values.toBigInteger(bound);
        return v != null && b != null && v.compareTo(b) > 0;
    }

    private static String unit(Object v) {
        if (v instanceof String) return "characters";
        if (v instanceof byte[]) return "octets";
        if (v instanceof BitString) return "bits";
        return "elements";
    }

    private boolean lenient() {
        return mode == ValidationMode.LENIENT;
    }
}
