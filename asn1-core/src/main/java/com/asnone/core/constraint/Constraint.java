package com.asnone.core.constraint;

/**
 * Compiled subtype constraint (X.680 clause 49-51). All referenced values have been resolved
 * by the compiler, so a constraint can be evaluated without the original module.
 * <p>
 * Evaluation lives in the validation module ({@code ConstraintEvaluator}); this model only
 * describes the constraint.
 */
public sealed interface Constraint
        permits Constraint.ValueRange, Constraint.SingleValue, Constraint.Size, Constraint.PermittedAlphabet,
        Constraint.Union, Constraint.Intersection, Constraint.Except, Constraint.Extensible, Constraint.Unsupported {

    /** ASN.1 notation, e.g. {@code (0..255)}. */
    default String notation() {
        return "(" + body() + ")";
    }

    /** Notation without surrounding parentheses. */
    String body();

    /** Range bound; {@code value == null} means MIN (for lower) or MAX (for upper). */
    record Bound(Object value, boolean exclusive) {
        public static final Bound UNBOUNDED = new Bound(null, false);

        public boolean unbounded() {
            return value == null;
        }
    }

    /** {@code lower..upper} on numbers (INTEGER, REAL) or characters (inside FROM). */
    record ValueRange(Bound lower, Bound upper) implements Constraint {
        @Override
        public String body() {
            String lo = lower.unbounded() ? "MIN" : fmt(lower.value());
            String hi = upper.unbounded() ? "MAX" : fmt(upper.value());
            return lo + (lower.exclusive() ? "<" : "") + ".." + (upper.exclusive() ? "<" : "") + hi;
        }
    }

    /** A single permitted value; in FROM, a string means "any of these characters". */
    record SingleValue(Object value) implements Constraint {
        @Override
        public String body() {
            return fmt(value);
        }
    }

    /** {@code SIZE(inner)} - inner is evaluated on the length. */
    record Size(Constraint inner) implements Constraint {
        @Override
        public String body() {
            return "SIZE" + inner.notation();
        }
    }

    /** {@code FROM(inner)} - inner is evaluated on every character. */
    record PermittedAlphabet(Constraint inner) implements Constraint {
        @Override
        public String body() {
            return "FROM" + inner.notation();
        }
    }

    record Union(java.util.List<Constraint> elements) implements Constraint {
        @Override
        public String body() {
            return String.join(" | ", elements.stream().map(Constraint::body).toList());
        }
    }

    record Intersection(java.util.List<Constraint> elements) implements Constraint {
        @Override
        public String body() {
            return String.join(" ^ ", elements.stream().map(Constraint::body).toList());
        }
    }

    record Except(Constraint include, Constraint exclude) implements Constraint {
        @Override
        public String body() {
            return include.body() + " EXCEPT " + exclude.body();
        }
    }

    /** {@code (root, ..., additions)}; values outside root but inside additions (or any value if additions is null) are permitted. */
    record Extensible(Constraint root, Constraint additions) implements Constraint {
        @Override
        public String body() {
            return root.body() + ", ..." + (additions == null ? "" : ", " + additions.body());
        }
    }

    /** Constraint the toolkit cannot evaluate yet (table constraints, CONSTRAINED BY, contents...). */
    record Unsupported(String text) implements Constraint {
        @Override
        public String body() {
            return text;
        }
    }

    private static String fmt(Object v) {
        if (v instanceof String s) return "\"" + s + "\"";
        return String.valueOf(v);
    }
}
