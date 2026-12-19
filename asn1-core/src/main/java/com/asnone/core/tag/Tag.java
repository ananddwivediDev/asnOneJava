package com.asnone.core.tag;

/**
 * An ASN.1 tag: class + number. Ordering follows X.690 canonical order (class, then number).
 */
public record Tag(TagClass tagClass, long number) implements Comparable<Tag> {

    public Tag {
        if (tagClass == null) throw new IllegalArgumentException("tagClass must not be null");
        if (number < 0) throw new IllegalArgumentException("tag number must be >= 0, was " + number);
    }

    public static Tag universal(long n) { return new Tag(TagClass.UNIVERSAL, n); }
    public static Tag context(long n) { return new Tag(TagClass.CONTEXT_SPECIFIC, n); }
    public static Tag application(long n) { return new Tag(TagClass.APPLICATION, n); }
    public static Tag privateTag(long n) { return new Tag(TagClass.PRIVATE, n); }

    @Override
    public int compareTo(Tag o) {
        int c = Integer.compare(tagClass.canonicalOrder(), o.tagClass.canonicalOrder());
        return c != 0 ? c : Long.compare(number, o.number);
    }

    /** ASN.1 notation: {@code [1]}, {@code [APPLICATION 3]}, {@code [UNIVERSAL 2]}. */
    @Override
    public String toString() {
        return switch (tagClass) {
            case CONTEXT_SPECIFIC -> "[" + number + "]";
            default -> "[" + tagClass.name() + " " + number + "]";
        };
    }

    /** Verbose form for messages: {@code CONTEXT-SPECIFIC tag [1]}. */
    public String describe() {
        return tagClass.display() + " tag [" + number + "]";
    }
}
