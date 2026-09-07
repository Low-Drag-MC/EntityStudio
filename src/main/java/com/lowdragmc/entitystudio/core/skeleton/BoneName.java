package com.lowdragmc.entitystudio.core.skeleton;

import com.mojang.serialization.Codec;

/**
 * <b>The name of a bone on a skeleton</b>, as a field type — so that a field declared as one is
 * drawn as a bone field: a text box that takes a bone dragged off a skeleton tree and says when the
 * previewed rig has no such bone. LDLib2 picks inspector widgets by field <i>type</i>, and a plain
 * {@code String} can only ever be a plain text box; this is the same move {@code AssetRef} and
 * {@code ESObjectRef} make.
 *
 * <p>Persists as the bare string, so a file written when the field was a {@code String} reads
 * unchanged. Empty means the body itself — Unreal's {@code NAME_None} socket, which
 * {@code GetSocketTransform} answers with the component's own transform.
 *
 * @param name the joint name; empty for the body
 */
public record BoneName(String name) {

    public static final BoneName EMPTY = new BoneName("");

    public static final Codec<BoneName> CODEC = Codec.STRING.xmap(BoneName::of, BoneName::name);

    public BoneName {
        name = name == null ? "" : name;
    }

    public static BoneName of(String name) {
        return name == null || name.isEmpty() ? EMPTY : new BoneName(name);
    }

    /** Whether this names no bone — the body. */
    public boolean isBody() {
        return name.isEmpty();
    }

    @Override
    public String toString() {
        return name;
    }
}
