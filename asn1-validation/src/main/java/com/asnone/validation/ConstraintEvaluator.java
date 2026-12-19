package com.asnone.validation;

import com.asnone.core.constraint.Constraint;
import com.asnone.core.value.BitString;
import com.asnone.core.value.Values;

import java.math.BigInteger;
import java.util.List;

/**
 * Evaluates compiled {@link Constraint}s against values.
 * <p>
 * The result distinguishes values inside the root of an extensible constraint from values that
 * are only permitted because the constraint is extensible ({@code (0..10, ...)}).
 */
public final class ConstraintEvaluator {

    /** Outcome of evaluating one constraint. */
    public enum Outcome {
        /** Satisfies the root (or the constraint could not be evaluated). */
        IN_ROOT,
        /** Outside the root but allowed by the extension marker / additions. */
        IN_EXTENSION,
        /** Not permitted. */
        VIOLATION;

        boolean permitted() {
            return this != VIOLATION;
        }
    }

    private enum Ctx { VALUE, SIZE, CHAR }

    private ConstraintEvaluator() {
    }

    public static Outcome evaluate(Constraint c, Object value) {
        return eval(c, value, Ctx.VALUE);
    }

    /** Size used by SIZE constraints: characters, octets, bits or elements. */
    public static BigInteger sizeOf(Object value) {
        if (value instanceof String s) return BigInteger.valueOf(s.codePointCount(0, s.length()));
        if (value instanceof byte[] b) return BigInteger.valueOf(b.length);
        if (value instanceof BitString bs) return BigInteger.valueOf(bs.bitLength());
        if (value instanceof List<?> l) return BigInteger.valueOf(l.size());
        return null;
    }

    private static Outcome eval(Constraint c, Object v, Ctx ctx) {
        if (c instanceof Constraint.Unsupported) return Outcome.IN_ROOT;
        if (c instanceof Constraint.Extensible e) {
            Outcome r = eval(e.root(), v, ctx);
            if (r == Outcome.IN_ROOT) return Outcome.IN_ROOT;
            // X.680 49.8: an extensible constraint permits any value; values outside the root are
            // reported as "in extension" so callers can surface them as INFO.
            return Outcome.IN_EXTENSION;
        }
        if (c instanceof Constraint.Union u) {
            Outcome best = Outcome.VIOLATION;
            for (Constraint p : u.elements()) {
                Outcome o = eval(p, v, ctx);
                if (o == Outcome.IN_ROOT) return o;
                if (o == Outcome.IN_EXTENSION) best = o;
            }
            return best;
        }
        if (c instanceof Constraint.Intersection in) {
            Outcome worst = Outcome.IN_ROOT;
            for (Constraint p : in.elements()) {
                Outcome o = eval(p, v, ctx);
                if (o == Outcome.VIOLATION) return o;
                if (o == Outcome.IN_EXTENSION) worst = o;
            }
            return worst;
        }
        if (c instanceof Constraint.Except ex) {
            Outcome a = eval(ex.include(), v, ctx);
            if (!a.permitted()) return a;
            return eval(ex.exclude(), v, ctx) == Outcome.IN_ROOT ? Outcome.VIOLATION : a;
        }
        if (c instanceof Constraint.Size s) {
            if (ctx != Ctx.VALUE) return Outcome.IN_ROOT;
            BigInteger size = sizeOf(v);
            if (size == null) return Outcome.IN_ROOT;
            return eval(s.inner(), size, Ctx.SIZE);
        }
        if (c instanceof Constraint.PermittedAlphabet pa) {
            if (!(v instanceof String str)) return Outcome.IN_ROOT;
            Outcome worst = Outcome.IN_ROOT;
            for (int off = 0; off < str.length(); ) {
                int cp = str.codePointAt(off);
                Outcome o = eval(pa.inner(), cp, Ctx.CHAR);
                if (o == Outcome.VIOLATION) return o;
                if (o == Outcome.IN_EXTENSION) worst = o;
                off += Character.charCount(cp);
            }
            return worst;
        }
        if (c instanceof Constraint.SingleValue sv) {
            if (ctx == Ctx.CHAR && sv.value() instanceof String chars) {
                return chars.codePoints().anyMatch(cp -> cp == (Integer) v) ? Outcome.IN_ROOT : Outcome.VIOLATION;
            }
            return Values.deepEquals(sv.value(), v) ? Outcome.IN_ROOT : Outcome.VIOLATION;
        }
        if (c instanceof Constraint.ValueRange r) {
            return inRange(r, v, ctx) ? Outcome.IN_ROOT : Outcome.VIOLATION;
        }
        return Outcome.IN_ROOT;
    }

    private static boolean inRange(Constraint.ValueRange r, Object v, Ctx ctx) {
        if (ctx == Ctx.CHAR) {
            int cp = (Integer) v;
            Integer lo = r.lower().unbounded() ? null : firstCodePoint(r.lower().value());
            Integer hi = r.upper().unbounded() ? null : firstCodePoint(r.upper().value());
            if (lo != null && (r.lower().exclusive() ? cp <= lo : cp < lo)) return false;
            return hi == null || (r.upper().exclusive() ? cp < hi : cp <= hi);
        }
        if (v instanceof Double d) {
            if (d.isNaN()) return false;
            if (!r.lower().unbounded()) {
                double lo = ((Number) r.lower().value()).doubleValue();
                if (r.lower().exclusive() ? d <= lo : d < lo) return false;
            }
            if (!r.upper().unbounded()) {
                double hi = ((Number) r.upper().value()).doubleValue();
                return r.upper().exclusive() ? d < hi : d <= hi;
            }
            return true;
        }
        BigInteger x = Values.toBigInteger(v);
        if (x == null) return true;
        if (!r.lower().unbounded()) {
            BigInteger lo = toBig(r.lower().value());
            int cmp = x.compareTo(lo);
            if (r.lower().exclusive() ? cmp <= 0 : cmp < 0) return false;
        }
        if (!r.upper().unbounded()) {
            BigInteger hi = toBig(r.upper().value());
            int cmp = x.compareTo(hi);
            return r.upper().exclusive() ? cmp < 0 : cmp <= 0;
        }
        return true;
    }

    private static BigInteger toBig(Object o) {
        BigInteger b = Values.toBigInteger(o);
        if (b != null) return b;
        if (o instanceof Number n) return BigInteger.valueOf((long) Math.floor(n.doubleValue()));
        return BigInteger.ZERO;
    }

    private static Integer firstCodePoint(Object o) {
        return o instanceof String s && !s.isEmpty() ? s.codePointAt(0) : null;
    }
}
