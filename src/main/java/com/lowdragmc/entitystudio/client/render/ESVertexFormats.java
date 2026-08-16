package com.lowdragmc.entitystudio.client.render;

import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.VertexFormatElement;

/**
 * The vertex layout for GPU-skinned meshes (design doc 08 §2.1).
 *
 * <p><b>Much leaner than the vanilla entity format, on purpose.</b> Vanilla carries colour,
 * light and overlay <i>per vertex</i> because its meshes are rebuilt every frame anyway, so
 * per-entity values cost nothing to bake in. Ours is uploaded once and drawn for years, and those
 * three are constant across a whole entity — baking them into a static buffer would freeze an
 * entity's lighting at whatever it was when the mesh first loaded. They become uniforms instead,
 * which is both correct and 12 bytes a vertex cheaper.
 *
 * <p>What remains is genuinely per-vertex: geometry, its UV, and who moves it.
 *
 * <pre>
 *   Position   3 × float   12B
 *   Normal     3 × byte     3B  (+1 padding)
 *   UV0        2 × float    8B
 *   Joints     4 × ubyte    4B   ≤256 bones (doc 02 §1's limit exists for exactly this)
 *   Weights    4 × float   16B   ≤4 influences, already normalised at import
 *                          ----
 *                           44B
 * </pre>
 */
public final class ESVertexFormats {

    /**
     * Custom elements have to declare {@code Usage.UV} with a fresh index: vanilla rejects two
     * elements sharing a usage unless that usage is UV ({@code VertexFormatElement.supportsUsage}),
     * and UV is also the only usage whose setup binds integer attributes as integers — which is
     * exactly what joint indices need.
     */
    public static final VertexFormatElement JOINTS = VertexFormatElement.register(
            VertexFormatElement.findNextId(), 3, VertexFormatElement.Type.UBYTE,
            VertexFormatElement.Usage.UV, 4);

    public static final VertexFormatElement WEIGHTS = VertexFormatElement.register(
            VertexFormatElement.findNextId(), 4, VertexFormatElement.Type.FLOAT,
            VertexFormatElement.Usage.UV, 4);

    public static final VertexFormat SKINNED = VertexFormat.builder()
            .add("Position", VertexFormatElement.POSITION)
            .add("Normal", VertexFormatElement.NORMAL)
            .padding(1)
            .add("UV0", VertexFormatElement.UV0)
            .add("Joints", JOINTS)
            .add("Weights", WEIGHTS)
            .build();

    private ESVertexFormats() {
    }

    /** Forces class initialisation, so the elements register before any shader is compiled. */
    public static void init() {
    }
}
