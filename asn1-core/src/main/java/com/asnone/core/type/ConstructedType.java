package com.asnone.core.type;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;

/** SEQUENCE, SET or CHOICE with named components. */
public class ConstructedType extends BuiltinType {

    private final List<Component> components = new ArrayList<>();
    private boolean extensible;

    public ConstructedType(TypeKind kind) {
        super(kind);
        if (kind != TypeKind.SEQUENCE && kind != TypeKind.SET && kind != TypeKind.CHOICE) {
            throw new IllegalArgumentException("ConstructedType requires SEQUENCE, SET or CHOICE, got " + kind);
        }
    }

    public List<Component> components() {
        return Collections.unmodifiableList(components);
    }

    public ConstructedType addComponent(Component c) {
        components.add(c);
        return this;
    }

    public void replaceComponents(List<Component> newComponents) {
        components.clear();
        components.addAll(newComponents);
    }

    public Optional<Component> component(String name) {
        return components.stream().filter(c -> c.name().equals(name)).findFirst();
    }

    public boolean isExtensible() {
        return extensible;
    }

    public ConstructedType extensible(boolean e) {
        this.extensible = e;
        return this;
    }

    @Override
    public String notation() {
        StringBuilder sb = new StringBuilder(builtinKind().asn1Name()).append(" { ");
        boolean first = true;
        boolean markerShown = false;
        for (Component c : components) {
            if (c.extensionAddition() && !markerShown) {
                sb.append(first ? "" : ", ").append("...");
                markerShown = true;
                first = false;
            }
            if (!first) sb.append(", ");
            first = false;
            sb.append(c.name()).append(' ').append(c.type().typeName());
            if (c.optional()) sb.append(" OPTIONAL");
            if (c.hasDefault()) sb.append(" DEFAULT ").append(com.asnone.core.value.Values.toDisplay(c.defaultValue()));
        }
        if (extensible && !markerShown) sb.append(first ? "" : ", ").append("...");
        return sb.append(" }").toString();
    }
}
