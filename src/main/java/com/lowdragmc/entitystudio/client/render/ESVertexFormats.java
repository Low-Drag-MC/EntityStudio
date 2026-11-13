package com.lowdragmc.entitystudio.client.render;

import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.VertexFormatElement;

/**
 * The vertex attributes our shaders read: only their names, types and order.
 *
 * <p>These are not buffer layouts. A {@link VertexFormat} describes one interleaved buffer, and our vertices live in
 * three ({@code client/render/mesh/MeshStreams}) so a deformation pass can replace one without touching the others.
 * A format is still good for what {@code ShaderInstance} uses it for: it walks {@code getElementAttributeNames()} and
 * calls {@code glBindAttribLocation} in that order, so a format fixes which attribute index each name gets. The
 * pointers are set up by {@code MeshRenderData}, per stream, from {@link VertexFormatElement#setupBufferState}
 * (vanilla's own logic), so the declared type and the pointer cannot disagree.
 *
 * <p>Do not call {@code getVertexSize()} or {@code setupBufferState()} on these: both answer as if there were one
 * buffer.
 *
 * <p>Leaner than the vanilla entity format on purpose. Vanilla carries light and overlay per vertex because it
 * rebuilds its meshes every frame anyway; ours are uploaded once, so baking those in would freeze an entity's lighting
 * at whatever it was when the model loaded. They travel as uniforms or per-instance data.
 *
 * <p>Vertex colour is per vertex and is here. The format this replaced lacked it, so the CPU path applied
 * {@code SubMesh.colors()} and the GPU path dropped it, giving one model two appearances.
 */
public final class ESVertexFormats {

    /**
     * Joint indices, four per vertex, indexing the mesh's own skin table (doc 02 §1 caps it at 256, so one byte is
     * enough).
     *
     * <p>Declared with {@code Usage.UV} and a fresh usage index, and that is not cosmetic: vanilla refuses two elements
     * sharing a usage unless the usage is UV ({@code VertexFormatElement.supportsUsage}), and UV is the only usage
     * whose setup calls {@code glVertexAttribIPointer} for a non-float type. An index arriving as a normalised float
     * would be wrong for every joint above zero.
     */
    public static final VertexFormatElement JOINTS = VertexFormatElement.register(
            // register(id, index, type, usage, count) — UV index 3, four bytes a vertex
            VertexFormatElement.findNextId(), 3, VertexFormatElement.Type.UBYTE, VertexFormatElement.Usage.UV, 4);

    /**
     * Skin weights, four per vertex, quantised to bytes summing to 255: the precision Unreal ships by default
     * ({@code bUse16BitBoneWeight} is its opt-in).
     *
     * <p>An integer attribute, and the shader divides by 255. A normalised ubyte would read better, but the only usage
     * that normalises four components is {@code COLOR}, and {@code supportsUsage} allows one of those. Declaring it as
     * something else and setting up the pointer by hand to match would put a lie in the file that nothing checks.
     */
    public static final VertexFormatElement WEIGHTS = VertexFormatElement.register(
            VertexFormatElement.findNextId(), 4, VertexFormatElement.Type.UBYTE, VertexFormatElement.Usage.UV, 4);

    /**
     * Geometry and its surface: what a rigid mesh is drawn with, and a deformed mesh too once something has written
     * its geometry stream. That those are the same list is the point of the design.
     */
    public static final VertexFormat MESH = VertexFormat.builder()
            .add("Position", VertexFormatElement.POSITION)
            .add("Normal", VertexFormatElement.NORMAL)
            .add("UV0", VertexFormatElement.UV0)
            .add("Color", VertexFormatElement.COLOR)
            .build();

    /**
     * The above plus the skin stream: the vertex-shader path, the default ({@code DeformCacheUsage.AUTO}) and the only
     * one a client without compute shaders has.
     */
    public static final VertexFormat SKINNED = VertexFormat.builder()
            .add("Position", VertexFormatElement.POSITION)
            .add("Normal", VertexFormatElement.NORMAL)
            .add("UV0", VertexFormatElement.UV0)
            .add("Color", VertexFormatElement.COLOR)
            .add("Joints", JOINTS)
            .add("Weights", WEIGHTS)
            .build();

    /**
     * Only the surface: a draw whose geometry was already deformed into a buffer.
     *
     * <p>Position and normal are not vertex attributes on this path: the shader fetches them from the deformation pool
     * by {@code gl_VertexID}. That is how a crowd of separately deformed subjects still goes out in one call: each
     * subject's vertices live at its own offset in one buffer, and an attribute pointer cannot move per instance while
     * an index can. So a deformed draw binds twelve bytes a vertex against thirty-six.
     */
    public static final VertexFormat DEFORMED = VertexFormat.builder()
            .add("UV0", VertexFormatElement.UV0)
            .add("Color", VertexFormatElement.COLOR)
            .build();

    private ESVertexFormats() {}

    /**
     * The attribute index a shader built on {@code format} gave that name, or -1.
     *
     * <p>Derived rather than written down: {@code ShaderInstance} binds locations by walking the format's element
     * names in order, so this is the same walk and the two cannot drift.
     */
    public static int attributeIndex(VertexFormat format, String name) {
        return format.getElementAttributeNames().indexOf(name);
    }

    /** Forces class initialisation, so the elements register before any shader is compiled. */
    public static void init() {}
}
