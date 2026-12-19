package com.asnone.core.type;

import java.math.BigInteger;

/**
 * A named number (INTEGER {a(1)}), named bit (BIT STRING {flag(3)}) or enumeration item.
 */
public record NamedNumber(String name, BigInteger value) {

    public static NamedNumber of(String name, long value) {
        return new NamedNumber(name, BigInteger.valueOf(value));
    }

    @Override
    public String toString() {
        return name + "(" + value + ")";
    }
}
