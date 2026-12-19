package com.asnone.core.value;

import java.util.Arrays;

/**
 * Raw, already encoded TLV bytes. Used for ANY / open types and for unknown extensions
 * that a decoder preserved.
 */
public final class RawValue {

    private final byte[] encoded;

    public RawValue(byte[] encoded) {
        this.encoded = encoded.clone();
    }

    public byte[] encoded() {
        return encoded.clone();
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof RawValue r && Arrays.equals(r.encoded, encoded);
    }

    @Override
    public int hashCode() {
        return Arrays.hashCode(encoded);
    }

    @Override
    public String toString() {
        return "raw:" + Hex.encode(encoded);
    }
}
