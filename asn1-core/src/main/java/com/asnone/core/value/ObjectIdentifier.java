package com.asnone.core.value;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.List;

/**
 * OBJECT IDENTIFIER or RELATIVE-OID value as a list of arcs (arbitrary precision, e.g. 2.25.UUID).
 */
public record ObjectIdentifier(List<BigInteger> arcs) {

    public ObjectIdentifier {
        arcs = List.copyOf(arcs);
        for (BigInteger a : arcs) {
            if (a.signum() < 0) throw new IllegalArgumentException("OID arcs must be non-negative: " + a);
        }
    }

    /** Parses dotted notation {@code 1.2.840.113549}. */
    public static ObjectIdentifier parse(String dotted) {
        String s = dotted.trim();
        if (s.isEmpty()) throw new IllegalArgumentException("Empty OBJECT IDENTIFIER");
        List<BigInteger> arcs = new ArrayList<>();
        for (String part : s.split("\\.", -1)) {
            if (part.isEmpty() || !part.chars().allMatch(Character::isDigit)) {
                throw new IllegalArgumentException("Invalid OBJECT IDENTIFIER '" + dotted + "': arc '" + part + "' is not a number");
            }
            arcs.add(new BigInteger(part));
        }
        return new ObjectIdentifier(arcs);
    }

    public static ObjectIdentifier of(long... arcs) {
        List<BigInteger> l = new ArrayList<>();
        for (long a : arcs) l.add(BigInteger.valueOf(a));
        return new ObjectIdentifier(l);
    }

    /** Checks X.660 rules for an absolute OID: at least 2 arcs, first arc 0..2, second arc 0..39 when first is 0 or 1. */
    public String absoluteOidProblem() {
        if (arcs.size() < 2) return "an OBJECT IDENTIFIER needs at least 2 arcs";
        int first = arcs.get(0).intValue();
        if (arcs.get(0).compareTo(BigInteger.TWO) > 0) return "first arc must be 0, 1 or 2 but was " + arcs.get(0);
        if (first < 2 && arcs.get(1).compareTo(BigInteger.valueOf(39)) > 0) {
            return "second arc must be 0..39 when the first arc is " + first + " but was " + arcs.get(1);
        }
        return null;
    }

    @Override
    public String toString() {
        return String.join(".", arcs.stream().map(BigInteger::toString).toList());
    }
}
