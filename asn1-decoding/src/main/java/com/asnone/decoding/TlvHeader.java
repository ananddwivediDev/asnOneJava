package com.asnone.decoding;

import com.asnone.core.tag.Tag;

/**
 * Parsed identifier and length octets of one TLV.
 *
 * @param offset        position of the first identifier octet
 * @param tag           tag class and number
 * @param constructed   constructed bit (bit 6 of the first identifier octet)
 * @param headerLength  number of identifier + length octets
 * @param length        content length, or -1 for the indefinite form
 */
public record TlvHeader(long offset, Tag tag, boolean constructed, int headerLength, long length) {

    public boolean indefinite() {
        return length < 0;
    }

    public long contentStart() {
        return offset + headerLength;
    }

    /** End of content (exclusive) for definite lengths, -1 for indefinite. */
    public long contentEnd() {
        return length < 0 ? -1 : contentStart() + length;
    }
}
