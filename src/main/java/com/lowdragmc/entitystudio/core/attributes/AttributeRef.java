package com.lowdragmc.entitystudio.core.attributes;

import com.mojang.serialization.Codec;

/**
 * <b>Which attribute a field means</b> — Unreal's {@code FGameplayAttribute}, as a field type so
 * that a field declared as one is drawn as an attribute picker rather than a text box. Same move as
 * {@link com.lowdragmc.entitystudio.core.skeleton.BoneName} and {@code ChannelName}: LDLib2 chooses
 * inspector widgets by field <i>type</i>.
 *
 * <p>⚠️ <b>A string id, not a reflected field.</b> Unreal addresses an attribute by {@code FProperty*}
 * — a pointer to the C++ member inside a {@code UAttributeSet} subclass — which is why its editor
 * <i>must</i> ship a picker (an author typing a name has nothing to type into) and why an attribute
 * cannot be declared by data at all. Ours is a name, so a set can come from an asset as easily as
 * from Java, which is the whole point of {@code doc 33 §4.2}'s answer to the commonest complaint
 * about GAS.
 *
 * <p>Persists as the bare string. Empty means "no attribute chosen", which is a modifier that does
 * nothing rather than an error — an effect asset half-filled in is a normal state in an editor.
 *
 * @param id the attribute's registered id, {@code es:health} style; empty for none
 */
public record AttributeRef(String id) {

    public static final AttributeRef EMPTY = new AttributeRef("");

    public static final Codec<AttributeRef> CODEC = Codec.STRING.xmap(AttributeRef::of, AttributeRef::id);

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
