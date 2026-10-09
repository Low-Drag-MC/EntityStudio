package com.lowdragmc.entitystudio.core.attributes;


/**
 * Which attribute a field means — Unreal's {@code FGameplayAttribute}, as a field type so it is drawn as an attribute
 * picker (LDLib2 chooses inspector widgets by field type, as with
 * {@link com.lowdragmc.entitystudio.core.skeleton.BoneName} and {@code ChannelName}).
 *
 * <p>Differs: a string id, where Unreal holds an {@code FProperty*} to a C++ member, so a set can come from an asset
 * (doc 33 §4.2).
 *
 * <p>Persists as the bare string. Empty means "no attribute chosen" — a modifier that does nothing, not an error.
 *
 * @param id the attribute's registered id, {@code es:health} style; empty for none
 */
public record AttributeRef(String id) {

    public static final AttributeRef EMPTY = new AttributeRef("");

    public AttributeRef {
        id = id == null ? "" : id;
    }

    public static AttributeRef of(String id) {
        return id == null || id.isEmpty() ? EMPTY : new AttributeRef(id);
    }

    public boolean isEmpty() {
        return id.isEmpty();
    }

    @Override
    public String toString() {
        return id;
    }
}
