package com.lowdragmc.entitystudio.client.prefab;

import com.lowdragmc.entitystudio.core.material.BuiltinShaders;
import com.lowdragmc.entitystudio.core.material.MaterialData;
import com.lowdragmc.entitystudio.core.material.MaterialParam;
import com.lowdragmc.entitystudio.core.material.MaterialParamType;
import com.lowdragmc.entitystudio.core.material.MaterialValue;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.mesh.SubMesh;
import com.lowdragmc.entitystudio.runtime.prefab.WorldUIComponent;
import com.lowdragmc.entitystudio.runtime.prefab.WorldUIGeometry;
import it.unimi.dsi.fastutil.floats.FloatArrayList;
import java.util.Map;
import java.util.WeakHashMap;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector4f;

/**
 * A World UI's panel as a mesh, for drawing it with the component's material: its geometry's quads in canvas space,
 * UVs as they come (the material samples the picture the right way up, through the World UI texture source), a normal
 * towards the viewer. Made again only when the quads move — another canvas, pivot or scale, another geometry or one of
 * its settings — and the buffers of the last one go with it ({@code MeshRenderCache} holds a mesh while it is held).
 */
@OnlyIn(Dist.CLIENT)
final class WorldUIPanel implements WorldUIGeometry.Sink {

    /** By the component, which compares by identity: one let go of takes its panel with it. */
    private static final Map<WorldUIComponent, WorldUIPanel> PANELS = new WeakHashMap<>();

    /** Four corners a quad, five floats a corner: x, y, z, u, v. */
    private static final int CORNER = 5;

    private static final int QUAD = 4 * CORNER;

    private final FloatArrayList emitting = new FloatArrayList();
    private final FloatArrayList emitted = new FloatArrayList();

    @Nullable
    private Mesh mesh;

    // ---- the last pass tinted, and how
    @Nullable
    private MaterialData tintedFrom;

    private final Vector4f tintedBy = new Vector4f();

    @Nullable
    private MaterialData tinted;

    private WorldUIPanel() {}

    /** The panel of a component, for the canvas it got; null when its geometry has no surface. */
    @Nullable
    static Mesh mesh(WorldUIComponent component, WorldUIGeometry.Canvas canvas) {
        return of(component).meshFor(component.geometry(), canvas);
    }

    /**
     * A pass's material with the component's tint multiplied into its Tint, where its shader has a colour of that name
     * — the tint as the material path's vertex colour. Clamped as the built-in drawing clamps it.
     */
    static MaterialData tinted(WorldUIComponent component, MaterialData pass) {
        Vector4f tint = component.tintColorAndOpacity().toVector4f();
        tint.set(clamp(tint.x), clamp(tint.y), clamp(tint.z), clamp(tint.w));
        if (tint.equals(1f, 1f, 1f, 1f)) {
            return pass;
        }
        MaterialParam declared = pass.shader().param(BuiltinShaders.TINT);
        if (declared == null || declared.type() != MaterialParamType.COLOR) {
            return pass;
        }
        return of(component).tint(pass, tint);
    }

    private static WorldUIPanel of(WorldUIComponent component) {
        return PANELS.computeIfAbsent(component, ignored -> new WorldUIPanel());
    }

    private static float clamp(float value) {
        return Math.max(0f, Math.min(1f, value));
    }

    private MaterialData tint(MaterialData pass, Vector4f tint) {
        if (pass != tintedFrom || !tint.equals(tintedBy) || tinted == null) {
            float[] own = pass.color(BuiltinShaders.TINT);
            tinted = pass.withParam(
                    BuiltinShaders.TINT,
                    MaterialValue.color(own[0] * tint.x, own[1] * tint.y, own[2] * tint.z, own[3] * tint.w));
            tintedFrom = pass;
            tintedBy.set(tint);
        }
        return tinted;
    }

    @Nullable
    private Mesh meshFor(WorldUIGeometry geometry, WorldUIGeometry.Canvas canvas) {
        emitting.clear();
        geometry.emit(canvas, this);
        int quads = emitting.size() / QUAD;
        if (quads == 0) {
            mesh = null;
            emitted.clear();
            return null;
        }
        if (mesh != null && emitting.equals(emitted)) {
            return mesh;
        }
        emitted.clear();
        emitted.addAll(emitting);
        mesh = build(emitting.elements(), quads);
        return mesh;
    }

    @Override
    public void vertex(float x, float y, float z, float u, float v) {
        emitting.add(x);
        emitting.add(y);
        emitting.add(z);
        emitting.add(u);
        emitting.add(v);
    }

    /**
     * One section of {@code quads} quads, two triangles each in the order the geometry wound them, so the front is the
     * front the built-in drawing has.
     */
    private static Mesh build(float[] corners, int quads) {
        float[] positions = new float[quads * 12];
        float[] normals = new float[quads * 12];
        float[] uvs = new float[quads * 8];
        int[] indices = new int[quads * 6];
        Vector3f edge = new Vector3f();
        Vector3f normal = new Vector3f();
        for (int q = 0; q < quads; q++) {
            int at = q * QUAD;
            // the front faces the viewer, at +z: opposite the cross of the first two edges, which the canvas's
            // downward y turns round
            edge.set(
                    corners[at + CORNER] - corners[at],
                    corners[at + CORNER + 1] - corners[at + 1],
                    corners[at + CORNER + 2] - corners[at + 2]);
            normal.set(
                            corners[at + 2 * CORNER] - corners[at],
                            corners[at + 2 * CORNER + 1] - corners[at + 1],
                            corners[at + 2 * CORNER + 2] - corners[at + 2])
                    .cross(edge);
            if (normal.lengthSquared() < 1e-12f) {
                normal.set(0f, 0f, 1f);
            } else {
                normal.normalize();
            }
            for (int c = 0; c < 4; c++) {
                int corner = at + c * CORNER;
                int vertex = q * 4 + c;
                positions[vertex * 3] = corners[corner];
                positions[vertex * 3 + 1] = corners[corner + 1];
                positions[vertex * 3 + 2] = corners[corner + 2];
                normals[vertex * 3] = normal.x;
                normals[vertex * 3 + 1] = normal.y;
                normals[vertex * 3 + 2] = normal.z;
                uvs[vertex * 2] = corners[corner + 3];
                uvs[vertex * 2 + 1] = corners[corner + 4];
            }
            int base = q * 4;
            indices[q * 6] = base;
            indices[q * 6 + 1] = base + 1;
            indices[q * 6 + 2] = base + 2;
            indices[q * 6 + 3] = base;
            indices[q * 6 + 4] = base + 2;
            indices[q * 6 + 5] = base + 3;
        }
        SubMesh section = new SubMesh(0, positions, normals, uvs, null, null, null, indices);
        return new Mesh("world_ui_panel", new String[0], new Matrix4f[0], new SubMesh[] {section});
    }
}
