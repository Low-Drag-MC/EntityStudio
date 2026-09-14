package com.lowdragmc.entitystudio.client.render;

import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.VertexFormatElement;

/**
 * The vertex attributes our shaders read, and <b>only</b> their names, types and order.
 *
 * <p>⚠️ <b>These are not buffer layouts.</b> A {@link VertexFormat} describes one interleaved
 * buffer, and our vertices live in three ({@code client/render/mesh/MeshStreams}) so that a
 * deformation pass can replace one of them without touching the others. What a format is still
 * good for is the one thing {@code ShaderInstance} uses it for: it walks
 * {@code getElementAttributeNames()} and calls {@code glBindAttribLocation} in that order, so a
 * format fixes <i>which attribute index each name gets</i>. The pointers are set up by
 * {@code MeshRenderData}, per stream, from {@link VertexFormatElement#setupBufferState} — vanilla's
 * own logic, so the declared type and the pointer that gets created cannot disagree.
 *
 * <p>Do not call {@code getVertexSize()} or {@code setupBufferState()} on these. Both answer as if
 * there were one buffer, and there is not.
 *
 * <h2>What is per vertex and what is not</h2>
 *
 * <p>Much leaner than the vanilla entity format, on purpose. Vanilla carries light and overlay
 * <i>per vertex</i> because its meshes are rebuilt every frame anyway. Ours are uploaded once and
 * drawn for years, so baking those in would freeze an entity's lighting at whatever it was when the
 * model loaded. They are per-draw values and they travel as uniforms or as per-instance data.
 *
 * <p>Vertex <b>colour</b> is per vertex and is here — it was missing from the format this replaced,
 * with the result that the CPU submission path applied {@code SubMesh.colors()} and the GPU path
 * dropped it, so one model had two appearances depending on which path drew it.
 */
public final class ESVertexFormats {

    /**
     * Joint indices, four per vertex, indexing the mesh's own skin table (doc 02 §1 caps it at 256,
     * which is why one byte is enough).
     *
     * <p>⚠️ Declared with {@code Usage.UV} and a fresh usage index, and that is not cosmetic:
     * vanilla refuses two elements sharing a usage unless the usage is UV
     * ({@code VertexFormatElement.supportsUsage}), and UV is <b>the only usage whose setup calls
     * {@code glVertexAttribIPointer}</b> for a non-float type. An index that arrived as a
     * normalised float would be wrong for every joint above zero.
     */
    public static final VertexFormatElement JOINTS = VertexFormatElement.register(
            VertexFormatElement.findNextId(), 3, VertexFormatElement.Type.UBYTE,
            VertexFormatElement.Usage.UV, 4);

    /**
     * Skin weights, four per vertex, quantised to bytes summing to 255 — the precision Unreal ships
     * by default ({@code bUse16BitBoneWeight} is its opt-in).
     *
     * <p>⚠️ <b>An integer attribute, and the shader divides by 255.</b> It would read better as a
     * normalised ubyte, but the only usage that normalises four components is {@code COLOR}, and
     * {@code supportsUsage} allows exactly one of those. Declaring it as UV and normalising in one
     * line of GLSL keeps the declaration honest; declaring it as something it is not, and setting up
     * the pointer by hand to match, would have put a lie in the file that nothing checks.
     */
    public static final VertexFormatElement WEIGHTS = VertexFormatElement.register(
            VertexFormatElement.findNextId(), 4, VertexFormatElement.Type.UBYTE,
            VertexFormatElement.Usage.UV, 4);

    /**
     * Geometry and its surface: what a rigid mesh is drawn with — and what a deformed mesh is drawn
     * with too, once something has written its geometry stream.
     *
     * <p>That those are the same list is the point of the refactor. Unreal says it structurally: its
     * GPU-skinning passthrough vertex factory inherits from the <i>static</i> mesh factory.
     */
    public static final VertexFormat MESH = VertexFormat.builder()
            .add("Position", VertexFormatElement.POSITION)
            .add("Normal", VertexFormatElement.NORMAL)
            .add("UV0", VertexFormatElement.UV0)
            .add("Color", VertexFormatElement.COLOR)
            .build();

    /**
     * The above plus the skin stream — the vertex-shader deformation path, which is what a client
     * without compute shaders gets, and what an entity too small on screen to be worth a deformed
     * copy of its geometry gets on any client.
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
     * <b>Only the surface</b> — a draw whose geometry was already deformed into a buffer.
     *
     * <p>Position and normal are missing because they are not vertex attributes on this path at all:
     * the shader fetches them from the deformation pool by {@code gl_VertexID}, which is the one way
     * a crowd of separately-deformed subjects can still go out in one call. Every instance's
     * vertices live at its own offset in one buffer, and an attribute pointer cannot be moved per
     * instance; an index can.
     *
     * <p>So a deformed draw binds <b>twelve bytes a vertex</b> — the UVs and the colour — against the
     * thirty-six a vertex-shader-skinned draw binds. That is the second saving of the split, after
     * not skinning the same vertex once per pass.
     */
    public static final VertexFormat DEFORMED = VertexFormat.builder()
            .add("UV0", VertexFormatElement.UV0)
            .add("Color", VertexFormatElement.COLOR)
            .build();

    private ESVertexFormats() {
    }

    /**
     * The attribute index a shader built on {@code format} gave that name, or -1.
     *
     * <p>Derived rather than written down: {@code ShaderInstance} binds locations by walking the
     * format's element names in order, so this is the same walk and the two cannot drift. A
     * hand-kept table of indices would be correct until somebody inserted an attribute.
     */
    public static int attributeIndex(VertexFormat format, String name) {
        return format.getElementAttributeNames().indexOf(name);
    }

    /** Forces class initialisation, so the elements register before any shader is compiled. */
    public static void init() {
    }
}
