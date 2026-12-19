package com.asnone.core.value;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.Arrays;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

/**
 * Java representation of ASN.1 values and helpers over it.
 *
 * <table>
 *   <caption>Value mapping</caption>
 *   <tr><th>ASN.1</th><th>Java</th></tr>
 *   <tr><td>BOOLEAN</td><td>{@link Boolean}</td></tr>
 *   <tr><td>INTEGER</td><td>{@link BigInteger}</td></tr>
 *   <tr><td>ENUMERATED</td><td>{@link String} (identifier)</td></tr>
 *   <tr><td>REAL</td><td>{@link Double}</td></tr>
 *   <tr><td>BIT STRING</td><td>{@link BitString}</td></tr>
 *   <tr><td>OCTET STRING</td><td>{@code byte[]}</td></tr>
 *   <tr><td>NULL</td><td>{@link Asn1Null#INSTANCE}</td></tr>
 *   <tr><td>OBJECT IDENTIFIER / RELATIVE-OID</td><td>{@link ObjectIdentifier}</td></tr>
 *   <tr><td>character strings, UTCTime, GeneralizedTime</td><td>{@link String}</td></tr>
 *   <tr><td>SEQUENCE / SET</td><td>{@code Map<String,Object>} (absent = key missing)</td></tr>
 *   <tr><td>SEQUENCE OF / SET OF</td><td>{@code List<Object>}</td></tr>
 *   <tr><td>CHOICE</td><td>{@link ChoiceValue}</td></tr>
 *   <tr><td>ANY / open type</td><td>{@link RawValue}</td></tr>
 * </table>
 */
public final class Values {

    private Values() {
    }

    /** Converts common Java numbers to BigInteger, or returns null. */
    public static BigInteger toBigInteger(Object v) {
        if (v instanceof BigInteger b) return b;
        if (v instanceof Integer || v instanceof Long || v instanceof Short || v instanceof Byte) {
            return BigInteger.valueOf(((Number) v).longValue());
        }
        if (v instanceof BigDecimal d) {
            try {
                return d.toBigIntegerExact();
            } catch (ArithmeticException e) {
                return null;
            }
        }
        return null;
    }

    /** Structural equality that understands byte[] and nested collections. */
    public static boolean deepEquals(Object a, Object b) {
        if (a == b) return true;
        if (a == null || b == null) return false;
        if (a instanceof byte[] x && b instanceof byte[] y) return Arrays.equals(x, y);
        BigInteger ia = toBigInteger(a), ib = toBigInteger(b);
        if (ia != null && ib != null) return ia.equals(ib);
        if (a instanceof Double da && b instanceof Double db) return Double.compare(da, db) == 0;
        if (a instanceof Map<?, ?> ma && b instanceof Map<?, ?> mb) {
            if (ma.size() != mb.size()) return false;
            for (Map.Entry<?, ?> e : ma.entrySet()) {
                if (!mb.containsKey(e.getKey()) || !deepEquals(e.getValue(), mb.get(e.getKey()))) return false;
            }
            return true;
        }
        if (a instanceof List<?> la && b instanceof List<?> lb) {
            if (la.size() != lb.size()) return false;
            Iterator<?> ia2 = la.iterator(), ib2 = lb.iterator();
            while (ia2.hasNext()) if (!deepEquals(ia2.next(), ib2.next())) return false;
            return true;
        }
        if (a instanceof ChoiceValue ca && b instanceof ChoiceValue cb) {
            return ca.alternative().equals(cb.alternative()) && deepEquals(ca.value(), cb.value());
        }
        return a.equals(b);
    }

    /** Short human readable rendering in ASN.1 value-notation style. */
    public static String toDisplay(Object v) {
        if (v == null) return "<absent>";
        if (v instanceof byte[] b) {
            String h = Hex.encode(b);
            return "'" + (h.length() > 128 ? h.substring(0, 128) + "..." : h) + "'H";
        }
        if (v instanceof String s) return "\"" + s + "\"";
        if (v instanceof Double d) {
            if (d.isInfinite()) return d > 0 ? "PLUS-INFINITY" : "MINUS-INFINITY";
            if (d.isNaN()) return "NOT-A-NUMBER";
            return d.toString();
        }
        if (v instanceof Map<?, ?> m) {
            StringBuilder sb = new StringBuilder("{ ");
            boolean first = true;
            for (Map.Entry<?, ?> e : m.entrySet()) {
                if (!first) sb.append(", ");
                first = false;
                sb.append(e.getKey()).append(' ').append(toDisplay(e.getValue()));
            }
            return sb.append(" }").toString();
        }
        if (v instanceof List<?> l) {
            StringBuilder sb = new StringBuilder("{ ");
            for (int i = 0; i < l.size(); i++) {
                if (i > 0) sb.append(", ");
                sb.append(toDisplay(l.get(i)));
            }
            return sb.append(" }").toString();
        }
        if (v instanceof ObjectIdentifier oid) return "{ " + oid.toString().replace('.', ' ') + " }";
        return String.valueOf(v);
    }

    /** Short Java type description used in "wrong value type" diagnostics. */
    public static String describeJavaType(Object v) {
        if (v == null) return "null";
        if (v instanceof byte[]) return "byte[]";
        if (v instanceof Map<?, ?>) return "object/map";
        if (v instanceof List<?>) return "array/list";
        return v.getClass().getSimpleName();
    }
}
