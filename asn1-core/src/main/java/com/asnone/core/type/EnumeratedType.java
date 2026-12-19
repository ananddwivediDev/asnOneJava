package com.asnone.core.type;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** ENUMERATED type with root items, optional extension marker and extension additions. */
public class EnumeratedType extends BuiltinType {

    private final List<NamedNumber> rootItems;
    private final List<NamedNumber> additionItems;
    private final boolean extensible;

    public EnumeratedType(List<NamedNumber> rootItems, boolean extensible, List<NamedNumber> additionItems) {
        super(TypeKind.ENUMERATED);
        this.rootItems = List.copyOf(rootItems);
        this.additionItems = List.copyOf(additionItems);
        this.extensible = extensible;
    }

    public List<NamedNumber> rootItems() { return rootItems; }
    public List<NamedNumber> additionItems() { return additionItems; }
    public boolean isExtensible() { return extensible; }

    public List<NamedNumber> allItems() {
        List<NamedNumber> all = new ArrayList<>(rootItems);
        all.addAll(additionItems);
        return all;
    }

    public Optional<BigInteger> valueOf(String name) {
        return allItems().stream().filter(n -> n.name().equals(name)).map(NamedNumber::value).findFirst();
    }

    public Optional<String> nameOf(BigInteger value) {
        return allItems().stream().filter(n -> n.value().equals(value)).map(NamedNumber::name).findFirst();
    }

    @Override
    public String notation() {
        StringBuilder sb = new StringBuilder("ENUMERATED { ");
        sb.append(String.join(", ", rootItems.stream().map(NamedNumber::toString).toList()));
        if (extensible) sb.append(", ...");
        for (NamedNumber n : additionItems) sb.append(", ").append(n);
        return sb.append(" }").toString();
    }
}
