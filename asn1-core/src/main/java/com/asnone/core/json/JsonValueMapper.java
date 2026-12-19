package com.asnone.core.json;

import com.asnone.core.type.Asn1Type;
import com.asnone.core.type.BitStringType;
import com.asnone.core.type.BuiltinType;
import com.asnone.core.type.CollectionType;
import com.asnone.core.type.Component;
import com.asnone.core.type.ConstructedType;
import com.asnone.core.type.EnumeratedType;
import com.asnone.core.type.IntegerType;
import com.asnone.core.type.TypeKind;
import com.asnone.core.value.Asn1Null;
import com.asnone.core.value.BitString;
import com.asnone.core.value.ChoiceValue;
import com.asnone.core.value.Hex;
import com.asnone.core.value.ObjectIdentifier;
import com.asnone.core.value.RawValue;
import com.asnone.core.value.Values;
import com.asnone.diagnostics.Diagnostic;
import com.asnone.diagnostics.DiagnosticCode;
import com.asnone.diagnostics.DiagnosticCollector;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Type-directed conversion between JSON and the toolkit's Java value model.
 * <p>
 * The JSON shape is close to X.697 JER but this class does <b>not</b> claim JER conformance:
 * <ul>
 *   <li>BOOLEAN: true/false; INTEGER: number (or a named-number identifier string on input)</li>
 *   <li>ENUMERATED: identifier string; REAL: number or "PLUS-INFINITY" / "MINUS-INFINITY" / "NOT-A-NUMBER"</li>
 *   <li>OCTET STRING: hex string; BIT STRING: "0101" string, array of named bits, or {"hex":"A0","length":3}</li>
 *   <li>NULL: null; OBJECT IDENTIFIER: "1.2.840.113549"</li>
 *   <li>SEQUENCE/SET: object; SEQUENCE OF/SET OF: array; CHOICE: object with exactly one key</li>
 *   <li>ANY: hex string of the complete TLV</li>
 * </ul>
 */
public final class JsonValueMapper {

    private JsonValueMapper() {
    }

    // =============================================================== JSON -> value
    /** Converts parsed JSON into a value of {@code type}. Problems are reported; returns null on failure. */
    public static Object fromJson(Asn1Type type, Object json, DiagnosticCollector diagnostics) {
        return fromJson(type, json, "$", diagnostics, 0);
    }

    private static Object fromJson(Asn1Type type, Object json, String path, DiagnosticCollector d, int depth) {
        if (depth > 256) {
            err(d, path, "Value nesting is deeper than 256 levels", null, null);
            return null;
        }
        BuiltinType b = type.builtin();
        TypeKind k = b.builtinKind();
        try {
            switch (k) {
                case BOOLEAN:
                    if (json instanceof Boolean) return json;
                    return mismatch(d, path, type, "true or false", json);
                case INTEGER: {
                    if (json instanceof String s && b instanceof IntegerType it) {
                        var v = it.valueOf(s);
                        if (v.isPresent()) return v.get();
                        try {
                            return new BigInteger(s.trim());
                        } catch (NumberFormatException e) {
                            return mismatch(d, path, type, "integer or one of " + it.namedNumbers(), json);
                        }
                    }
                    BigInteger bi = Values.toBigInteger(json);
                    if (bi != null) return bi;
                    return mismatch(d, path, type, "integer number", json);
                }
                case ENUMERATED: {
                    EnumeratedType et = (EnumeratedType) b;
                    if (json instanceof String s) {
                        if (et.valueOf(s).isPresent()) return s;
                        err(d, path, "'" + s + "' is not an item of the ENUMERATED type " + type.typeName(),
                                et.allItems().stream().map(n -> n.name()).toList(), s);
                        return null;
                    }
                    return mismatch(d, path, type, "enumeration identifier string", json);
                }
                case REAL: {
                    if (json instanceof BigDecimal bd) return bd.doubleValue();
                    if (json instanceof Number n) return n.doubleValue();
                    if (json instanceof String s) {
                        return switch (s) {
                            case "PLUS-INFINITY", "INF", "Infinity" -> Double.POSITIVE_INFINITY;
                            case "MINUS-INFINITY", "-INF", "-Infinity" -> Double.NEGATIVE_INFINITY;
                            case "NOT-A-NUMBER", "NaN" -> Double.NaN;
                            default -> Double.parseDouble(s);
                        };
                    }
                    return mismatch(d, path, type, "number", json);
                }
                case NULL:
                    if (json == null) return Asn1Null.INSTANCE;
                    return mismatch(d, path, type, "null", json);
                case OCTET_STRING:
                    if (json instanceof String s) return Hex.decode(s);
                    return mismatch(d, path, type, "hex string", json);
                case BIT_STRING:
                    return bitString((BitStringType) b, json, path, d, type);
                case OBJECT_IDENTIFIER:
                case RELATIVE_OID:
                    if (json instanceof String s) return ObjectIdentifier.parse(s);
                    return mismatch(d, path, type, "dotted OID string like \"1.2.840\"", json);
                case ANY:
                    if (json instanceof String s) return new RawValue(Hex.decode(s));
                    return mismatch(d, path, type, "hex string of a complete TLV", json);
                case SEQUENCE:
                case SET:
                    return sequence((ConstructedType) b, json, path, d, depth, type);
                case CHOICE:
                    return choice((ConstructedType) b, json, path, d, depth, type);
                case SEQUENCE_OF:
                case SET_OF: {
                    if (!(json instanceof List<?> l)) return mismatch(d, path, type, "array", json);
                    CollectionType ct = (CollectionType) b;
                    List<Object> out = new ArrayList<>();
                    for (int i = 0; i < l.size(); i++) {
                        out.add(fromJson(ct.elementType(), l.get(i), path + "[" + i + "]", d, depth + 1));
                    }
                    return out;
                }
                default:
                    if (k.isCharacterString()) {
                        if (json instanceof String) return json;
                        return mismatch(d, path, type, "string", json);
                    }
                    err(d, path, "No JSON mapping for type " + k.asn1Name(), null, null);
                    return null;
            }
        } catch (IllegalArgumentException | ArithmeticException e) {
            err(d, path, "Cannot convert JSON to " + type.typeName() + ": " + e.getMessage(), null, json);
            return null;
        }
    }

    private static Object bitString(BitStringType bt, Object json, String path, DiagnosticCollector d, Asn1Type type) {
        if (json instanceof String s) return BitString.fromBinary(s);
        if (json instanceof List<?> l) {
            List<Integer> bits = new ArrayList<>();
            for (Object o : l) {
                if (o instanceof String name) {
                    var bit = bt.bitOf(name);
                    if (bit.isEmpty()) {
                        err(d, path, "'" + name + "' is not a named bit of " + type.typeName(),
                                bt.namedBits().stream().map(n -> n.name()).toList(), name);
                        return null;
                    }
                    bits.add(bit.get());
                } else if (Values.toBigInteger(o) != null) {
                    bits.add(Values.toBigInteger(o).intValueExact());
                } else {
                    return mismatch(d, path, type, "named bit identifiers", o);
                }
            }
            return bits.isEmpty() ? BitString.EMPTY : BitString.fromBits(bits);
        }
        if (json instanceof Map<?, ?> m && m.get("hex") instanceof String hex) {
            Object len = m.get("length");
            BigInteger bl = Values.toBigInteger(len);
            int bitLen = bl != null ? bl.intValueExact() : hex.replaceAll("\\s", "").length() * 4;
            return BitString.fromHex(hex, bitLen);
        }
        return mismatch(d, path, type, "\"0101\" string, array of named bits or {\"hex\":..,\"length\":..}", json);
    }

    private static Object sequence(ConstructedType ct, Object json, String path, DiagnosticCollector d, int depth, Asn1Type type) {
        if (!(json instanceof Map<?, ?> m)) return mismatch(d, path, type, "object", json);
        Map<String, Object> out = new LinkedHashMap<>();
        for (Map.Entry<?, ?> e : m.entrySet()) {
            String key = String.valueOf(e.getKey());
            var comp = ct.component(key);
            if (comp.isEmpty()) {
                d.report(Diagnostic.builder(DiagnosticCode.ENC_UNKNOWN_FIELD).path(path + "." + key)
                        .message("Field '" + key + "' is not defined in " + type.typeName())
                        .expected(ct.components().stream().map(Component::name).toList())
                        .actual(key)
                        .suggestion("Remove the field or check its spelling").build());
                continue;
            }
            out.put(key, fromJson(comp.get().type(), e.getValue(), path + "." + key, d, depth + 1));
        }
        return out;
    }

    private static Object choice(ConstructedType ct, Object json, String path, DiagnosticCollector d, int depth, Asn1Type type) {
        if (!(json instanceof Map<?, ?> m) || m.size() != 1) {
            d.report(Diagnostic.builder(DiagnosticCode.ENC_INVALID_CHOICE).path(path)
                    .message("A CHOICE value must be an object with exactly one key naming the selected alternative")
                    .expected(ct.components().stream().map(Component::name).toList())
                    .actual(json == null ? "null" : json instanceof Map<?, ?> mm ? mm.keySet() : Values.describeJavaType(json))
                    .suggestion("Write e.g. {\"" + (ct.components().isEmpty() ? "alt" : ct.components().get(0).name()) + "\": ...}")
                    .build());
            return null;
        }
        Map.Entry<?, ?> e = m.entrySet().iterator().next();
        String alt = String.valueOf(e.getKey());
        var comp = ct.component(alt);
        if (comp.isEmpty()) {
            d.report(Diagnostic.builder(DiagnosticCode.ENC_INVALID_CHOICE).path(path)
                    .message("'" + alt + "' is not an alternative of CHOICE " + type.typeName())
                    .expected(ct.components().stream().map(Component::name).toList()).actual(alt).build());
            return null;
        }
        return new ChoiceValue(alt, fromJson(comp.get().type(), e.getValue(), path + "." + alt, d, depth + 1));
    }

    private static Object mismatch(DiagnosticCollector d, String path, Asn1Type type, String expected, Object actual) {
        d.report(Diagnostic.builder(DiagnosticCode.ENC_TYPE_MISMATCH).path(path)
                .message("JSON value for " + type.typeName() + " has the wrong shape")
                .expected(expected)
                .actual(actual == null ? "null" : Values.describeJavaType(actual) + " " + abbreviate(actual))
                .build());
        return null;
    }

    private static void err(DiagnosticCollector d, String path, String msg, Object expected, Object actual) {
        d.report(Diagnostic.builder(DiagnosticCode.ENC_INVALID_VALUE).path(path).message(msg)
                .expected(expected).actual(actual).build());
    }

    private static String abbreviate(Object o) {
        String s = String.valueOf(o);
        return s.length() > 60 ? s.substring(0, 60) + "..." : s;
    }

    // =============================================================== value -> JSON
    /** Converts a toolkit value to a JSON-compatible tree (Map/List/String/Number/Boolean/null). */
    public static Object toJson(Asn1Type type, Object value) {
        if (value == null) return null;
        BuiltinType b = type.builtin();
        TypeKind k = b.builtinKind();
        switch (k) {
            case BOOLEAN, INTEGER:
                return value;
            case ENUMERATED:
                return value.toString();
            case REAL: {
                double dv = (Double) value;
                if (Double.isInfinite(dv)) return dv > 0 ? "PLUS-INFINITY" : "MINUS-INFINITY";
                if (Double.isNaN(dv)) return "NOT-A-NUMBER";
                return dv;
            }
            case NULL:
                return null;
            case OCTET_STRING:
                return Hex.encode((byte[]) value);
            case BIT_STRING: {
                BitString bs = (BitString) value;
                if (bs.bitLength() <= 256) return bs.toBinaryString();
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("hex", Hex.encode(bs.bytes()));
                m.put("length", bs.bitLength());
                return m;
            }
            case OBJECT_IDENTIFIER, RELATIVE_OID:
                return value.toString();
            case ANY:
                return value instanceof RawValue r ? Hex.encode(r.encoded()) : String.valueOf(value);
            case SEQUENCE, SET: {
                ConstructedType ct = (ConstructedType) b;
                Map<String, Object> out = new LinkedHashMap<>();
                @SuppressWarnings("unchecked") Map<String, Object> mv = (Map<String, Object>) value;
                for (Component c : ct.components()) {
                    if (mv.containsKey(c.name())) out.put(c.name(), toJson(c.type(), mv.get(c.name())));
                }
                return out;
            }
            case CHOICE: {
                ChoiceValue cv = (ChoiceValue) value;
                ConstructedType ct = (ConstructedType) b;
                Map<String, Object> out = new LinkedHashMap<>();
                Asn1Type altType = ct.component(cv.alternative()).map(Component::type).orElse(null);
                out.put(cv.alternative(), altType == null ? String.valueOf(cv.value()) : toJson(altType, cv.value()));
                return out;
            }
            case SEQUENCE_OF, SET_OF: {
                CollectionType ct = (CollectionType) b;
                List<Object> out = new ArrayList<>();
                for (Object o : (List<?>) value) out.add(toJson(ct.elementType(), o));
                return out;
            }
            default:
                return value.toString();
        }
    }
}
