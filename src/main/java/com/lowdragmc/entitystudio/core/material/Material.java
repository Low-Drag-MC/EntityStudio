package com.lowdragmc.entitystudio.core.material;

/**
 * What a renderer's material slot references: <b>some kind of material</b> — Unreal's
 * {@code UMaterialInterface}, of which a material and a material instance are two subclasses
 * (design doc 48 §4.1, §5.2).
 *
 * <p>The kind every import writes is {@link MaterialData}, a shader with the parameters and render
 * state it overrides. Other kinds are registered ({@link MaterialTypes}) and decide on the client,
 * draw by draw, what to draw — the built-in {@code es:equipped_armor} draws whatever armor the wearer
 * has on in one slot, as many passes as that armor has, or nothing. A slot holds a reference either
 * way, so a kind is dragged onto a slot like any material.
 */
public interface Material {

    /** The asset's own name — also the key the drawer's texture recording uses. */
    String name();

    MaterialType<?> materialType();

    /** The same material under another name. */
    Material withName(String name);
}
