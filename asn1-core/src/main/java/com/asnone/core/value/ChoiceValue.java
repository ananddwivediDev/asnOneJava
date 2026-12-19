package com.asnone.core.value;

/** Value of a CHOICE: the selected alternative and its value. ASN.1 notation {@code alternative : value}. */
public record ChoiceValue(String alternative, Object value) {

    public ChoiceValue {
        if (alternative == null || alternative.isEmpty()) {
            throw new IllegalArgumentException("CHOICE alternative name must not be empty");
        }
    }

    @Override
    public String toString() {
        return alternative + " : " + Values.toDisplay(value);
    }
}
