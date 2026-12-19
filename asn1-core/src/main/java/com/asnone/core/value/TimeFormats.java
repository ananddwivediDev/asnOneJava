package com.asnone.core.value;

import java.util.regex.Pattern;

/**
 * Syntax checks for UTCTime and GeneralizedTime (X.680 clauses 46-47) and the stricter
 * DER/CER forms (X.690 11.7-11.8: UTC "Z", seconds present, no trailing zeros in fractions).
 */
public final class TimeFormats {

    private static final Pattern UTC = Pattern.compile("\\d{10}(\\d{2})?(Z|[+-]\\d{4})");
    private static final Pattern UTC_DER = Pattern.compile("\\d{12}Z");
    private static final Pattern GEN = Pattern.compile("\\d{10}(\\d{2}(\\d{2})?)?([.,]\\d+)?(Z|[+-]\\d{4})?");
    private static final Pattern GEN_DER = Pattern.compile("\\d{14}(\\.\\d*[1-9])?Z");

    private TimeFormats() {
    }

    /** @return null if valid, otherwise an explanation */
    public static String checkUtcTime(String s, boolean canonical) {
        if (canonical ? !UTC_DER.matcher(s).matches() : !UTC.matcher(s).matches()) {
            return canonical ? "DER/CER UTCTime must be YYMMDDhhmmssZ" : "UTCTime must be YYMMDDhhmm[ss](Z|+hhmm|-hhmm)";
        }
        return checkFields(s.substring(2, 4), s.substring(4, 6), s.substring(6, 8), s.substring(8, 10));
    }

    /** @return null if valid, otherwise an explanation */
    public static String checkGeneralizedTime(String s, boolean canonical) {
        if (canonical ? !GEN_DER.matcher(s).matches() : !GEN.matcher(s).matches()) {
            return canonical ? "DER/CER GeneralizedTime must be YYYYMMDDhhmmss[.fff]Z without trailing zeros in the fraction"
                    : "GeneralizedTime must be YYYYMMDDhh[mm[ss]][.fff][Z|+hhmm|-hhmm]";
        }
        return checkFields(s.substring(4, 6), s.substring(6, 8), s.substring(8, 10), "00");
    }

    private static String checkFields(String month, String day, String hour, String minute) {
        int mo = Integer.parseInt(month), d = Integer.parseInt(day), h = Integer.parseInt(hour), mi = Integer.parseInt(minute);
        if (mo < 1 || mo > 12) return "month " + month + " is not 01-12";
        if (d < 1 || d > 31) return "day " + day + " is not 01-31";
        if (h > 23) return "hour " + hour + " is not 00-23";
        if (mi > 59) return "minute " + minute + " is not 00-59";
        return null;
    }
}
