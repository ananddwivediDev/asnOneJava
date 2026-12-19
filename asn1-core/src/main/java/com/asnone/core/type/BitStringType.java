package com.asnone.core.type;

import java.util.List;
import java.util.Optional;

/** BIT STRING with optional named bits: {@code BIT STRING { read(0), write(1) }}. */
public class BitStringType extends BuiltinType {

    private final List<NamedNumber> namedBits;

    public BitStringType(List<NamedNumber> namedBits) {
        super(TypeKind.BIT_STRING);
        this.namedBits = List.copyOf(namedBits);
    }

    public List<NamedNumber> namedBits() {
        return namedBits;
    }

    public boolean hasNamedBits() {
        return !namedBits.isEmpty();
    }

    public Optional<Integer> bitOf(String name) {
        return namedBits.stream().filter(n -> n.name().equals(name)).map(n -> n.value().intValueExact()).findFirst();
    }

    public Optional<String> nameOf(int bit) {
        return namedBits.stream().filter(n -> n.value().intValue() == bit).map(NamedNumber::name).findFirst();
    }
}
