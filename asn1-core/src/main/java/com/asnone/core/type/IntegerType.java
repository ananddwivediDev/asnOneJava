package com.asnone.core.type;

import java.math.BigInteger;
import java.util.List;
import java.util.Optional;

/** INTEGER with optional named numbers: {@code INTEGER { low(0), high(10) }}. */
public class IntegerType extends BuiltinType {

    private final List<NamedNumber> namedNumbers;

    public IntegerType(List<NamedNumber> namedNumbers) {
        super(TypeKind.INTEGER);
        this.namedNumbers = List.copyOf(namedNumbers);
    }

    public List<NamedNumber> namedNumbers() {
        return namedNumbers;
    }

    public Optional<BigInteger> valueOf(String name) {
        return namedNumbers.stream().filter(n -> n.name().equals(name)).map(NamedNumber::value).findFirst();
    }

    public Optional<String> nameOf(BigInteger value) {
        return namedNumbers.stream().filter(n -> n.value().equals(value)).map(NamedNumber::name).findFirst();
    }
}
