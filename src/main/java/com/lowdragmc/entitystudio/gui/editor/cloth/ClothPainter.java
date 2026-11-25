package com.lowdragmc.entitystudio.gui.editor.cloth;

import com.lowdragmc.entitystudio.client.render.ESRenderTypes;
import com.lowdragmc.entitystudio.core.cloth.ClothAsset;
import com.lowdragmc.entitystudio.core.cloth.ClothMask;
import com.lowdragmc.entitystudio.core.cloth.ClothPaintMesh;
import com.lowdragmc.entitystudio.core.cloth.ClothPaintOps;
import com.lowdragmc.entitystudio.core.cloth.ClothValueEdit;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.mesh.SubMesh;
import com.lowdragmc.entitystudio.runtime.animation.CpuSkinner;
import com.lowdragmc.entitystudio.runtime.animation.SkinPalette;
import com.lowdragmc.entitystudio.runtime.prefab.SkinnedMeshRendererComponent;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.VertexConsumer;
import it.unimi.dsi.fastutil.ints.IntLinkedOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.lwjgl.opengl.GL11;

/**
 * The cloth editor's paint mode (doc 72 §5): the simulated part posed as the preview has it now — skinned on the CPU
 * every frame, so the author paints the pose they see — drawn over everything in the layer's colours, the brush under
 * the cursor, and what a press does with each tool. A stroke, however many dabs, is one undo step of the points it
 * changed ({@link ClothValueEdit}).
 */
public final class ClothPainter {

    /** What a change is handed to: the view, which records it for undo. */
    public interface Edits {
        void values(ClothValueEdit edit, Component name);
    }

    private static final int WIRE = 0x66101010;
    private static final int RING = 0xFF50FF50;
    private static final int RING_ACTIVE = 0xFFFFFF50;
    private static final int LOW_POINT = 0xFF30E030;
    private static final int HIGH_POINT = 0xFFFF3030;
    private static final int SEED = 0xFF30E0FF;
    /** A new dab once the brush has moved this share of its radius since the last */
    private static final float SPACING = 0.25f;

    private final ClothEditorState state;
    private final Edits edits;

    @Nullable
    private ClothPaintMesh mesh;

    @Nullable
    private Mesh meshFor;

    private int partFor = -1;
    private float[] points = new float[0];
    private long[] edges = new long[0];
    private final CpuSkinner skinner = new CpuSkinner();

    @Nullable
    private SkinPalette palette;
    /** The cloth's size: the diagonal of its box when it was first posed, the unit the brush's radius is a share of */
    private float size = 1;

    private boolean posed;

    // ---- under the cursor this frame ----
    @Nullable
    private ClothPaintOps.Hit hover;

    private final float[] hoverPoint = new float[3];
    private final float[] hoverNormal = new float[3];

    // ---- the stroke ----
    private boolean stroking;
    private int strokeLayer = -1;
    private float[] strokeBefore = new float[0];
    private boolean erasing;
    private final float[] lastDab = new float[3];
    /** The eyedropper waits for the next click */
    private boolean picking;

    ClothPainter(ClothEditorState state, Edits edits) {
        this.state = state;
        this.edits = edits;
    }

    // ------------------------------------------------------------------ posing

    /**
     * The part posed as {@code renderer} draws it this frame. False when there is nothing to paint on: no renderer, its
     * mesh not resolved, or a cloth whose points no longer match the mesh (it changed since it was painted).
     */
    boolean pose(@Nullable SkinnedMeshRendererComponent renderer) {
        posed = false;
        Mesh drawn = renderer == null ? null : renderer.mesh();
        ClothAsset asset = state.asset();
        int part = asset.simSubmeshIndex();
        if (drawn == null || part < 0 || part >= drawn.submeshCount()) {
            mesh = null;
            return false;
        }
        if (drawn != meshFor || part != partFor || mesh == null) {
            meshFor = drawn;
            partFor = part;
            mesh = ClothPaintMesh.of(drawn.submesh(part));
            points = new float[3 * mesh.pointCount()];
            edges = edges(mesh.triangles());
            palette = drawn.isSkinned() ? new SkinPalette(drawn) : null;
            size = -1;
        }
        if (mesh.pointCount() != asset.particleCount() || asset.isStale(drawn)) {
            return false;
        }
        SubMesh sim = drawn.submesh(part);
        Matrix4f[] bones = palette == null ? null : renderer.boneMatrices();
        if (bones != null && sim.isSkinned()) {
            palette.update(bones);
            skinner.skin(sim, palette);
            mesh.pointsFrom(skinner.positions(), points);
        } else {
            Matrix4f at = renderer.owner() == null
                    ? new Matrix4f()
                    : renderer.owner().transform().localToWorld();
            float[] rest = mesh.restPositions();
            Vector3f p = new Vector3f();
            for (int i = 0; i < mesh.pointCount(); i++) {
                at.transformPosition(rest[3 * i], rest[3 * i + 1], rest[3 * i + 2], p);
                points[3 * i] = p.x;
                points[3 * i + 1] = p.y;
                points[3 * i + 2] = p.z;
            }
        }
        if (size < 0) {
            size = diagonal(points);
        }
        posed = true;
        return true;
    }

    /** Whether the cloth could be posed this frame — false while it does not fit its mesh. */
    public boolean posed() {
        return posed;
    }

    @Nullable
    public ClothPaintMesh mesh() {
        return mesh;
    }

    /** The simulated part's vertices as posed this frame, the tree's space, xyz each. Do not write. */
    public float[] points() {
        return points;
    }

    /** The brush's radius in blocks: its share times the cloth's size. */
    public float radius() {
        return ClothViewOptions.radius() * size;
    }

    float size() {
        return size;
    }

    private static float diagonal(float[] p) {
        float minX = Float.MAX_VALUE, minY = Float.MAX_VALUE, minZ = Float.MAX_VALUE;
        float maxX = -Float.MAX_VALUE, maxY = -Float.MAX_VALUE, maxZ = -Float.MAX_VALUE;
        for (int i = 0; i + 2 < p.length; i += 3) {
            minX = Math.min(minX, p[i]);
            minY = Math.min(minY, p[i + 1]);
            minZ = Math.min(minZ, p[i + 2]);
            maxX = Math.max(maxX, p[i]);
            maxY = Math.max(maxY, p[i + 1]);
            maxZ = Math.max(maxZ, p[i + 2]);
        }
        float d = (float) Math.sqrt(
                (maxX - minX) * (maxX - minX) + (maxY - minY) * (maxY - minY) + (maxZ - minZ) * (maxZ - minZ));
        return d > 1.0e-4f ? d : 1;
    }

    private static long[] edges(int[] triangles) {
        LongOpenHashSet set = new LongOpenHashSet();
        for (int t = 0; t + 2 < triangles.length; t += 3) {
            for (int k = 0; k < 3; k++) {
                int a = triangles[t + k], b = triangles[t + (k + 1) % 3];
                set.add(a < b ? (long) a << 32 | b : (long) b << 32 | a);
            }
        }
        return set.toLongArray();
    }

    // ------------------------------------------------------------------ the cursor

    /** What is under the ray this frame, if it is on the cloth; null clears it. */
    void hover(@Nullable Vector3f origin, @Nullable Vector3f direction) {
        hover = null;
        if (!posed || mesh == null || origin == null || direction == null) {
            return;
        }
        hover = ClothPaintOps.raycast(
                points, mesh.triangles(), origin.x, origin.y, origin.z, direction.x, direction.y, direction.z);
        if (hover == null) {
            // just off the edge, within the brush: still on the cloth, so its edge rows can be painted along
            hover = ClothPaintOps.graze(
                    points,
                    mesh.triangles(),
                    origin.x,
                    origin.y,
                    origin.z,
                    direction.x,
                    direction.y,
                    direction.z,
                    Math.min(radius(), size * 0.05f));
        }
        if (hover != null) {
            hover.point(points, mesh.triangles(), hoverPoint);
            hover.normal(points, mesh.triangles(), hoverNormal);
        }
    }

    @Nullable
    ClothPaintOps.Hit hovered() {
        return hover;
    }

    /** The painted layer's value under the cursor, or NaN off the cloth. */
    public float valueUnderCursor() {
        ClothMask layer = state.layer();
        return hover == null || layer == null || mesh == null || layer.values.length != mesh.pointCount()
                ? Float.NaN
                : hover.value(layer.values, mesh.triangles());
    }

    boolean stroking() {
        return stroking;
    }

    boolean picking() {
        return picking;
    }

    void armPicking() {
        picking = true;
    }

    /** The eyedropper: the value under the cursor becomes the one painted. False off the cloth. */
    boolean pickValue() {
        float value = valueUnderCursor();
        picking = false;
        if (Float.isNaN(value)) {
            return false;
        }
        state.setValue(value);
        state.tell(Component.translatable("es.cloth.status.picked", String.format("%.3f", value)), false);
        state.notifyChanged();
        return true;
    }

    // ------------------------------------------------------------------ pressing

    /**
     * A left press in the viewport, already aimed ({@link #hover}): what the tool does. True when it was the painter's —
     * on the cloth, in a layer that can be painted.
     */
    boolean press(boolean shift, boolean ctrl) {
        ClothMask layer = state.layer();
        if (hover == null || mesh == null || layer == null || !state.writable) {
            return false;
        }
        if (picking) {
            return pickValue();
        }
        if (layer.values.length != mesh.pointCount()) {
            return false;
        }
        switch (state.tool()) {
            case PAINT, SMOOTH -> {
                stroking = true;
                strokeLayer = state.layerIndex();
                strokeBefore = layer.values.clone();
                erasing = shift;
                dab(layer);
            }
            case FILL -> {
                float[] before = layer.values.clone();
                ClothPaintOps.fill(
                        layer.values,
                        mesh,
                        hover.nearestCorner(mesh.triangles()),
                        state.threshold(),
                        shift ? 0 : state.value());
                commit(before, "es.cloth.edit.fill");
            }
            case GRADIENT -> pickGradient(layer, shift, ctrl);
        }
        return true;
    }

    /** The brush moved while held: another dab once it has gone far enough. Called every frame. */
    void drag(boolean down) {
        if (!stroking) {
            return;
        }
        ClothMask layer = strokeLayer == state.layerIndex() ? state.layer() : null;
        if (!down || layer == null || layer.values.length != strokeBefore.length) {
            release();
            return;
        }
        if (hover == null) {
            return;
        }
        float dx = hoverPoint[0] - lastDab[0], dy = hoverPoint[1] - lastDab[1], dz = hoverPoint[2] - lastDab[2];
        float spacing = radius() * SPACING;
        float distance = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
        // a fast drag moves the cursor further than a dab's spacing in a frame: the dabs in between too, so the stroke
        // is a line and not a row of dots
        float fromX = lastDab[0], fromY = lastDab[1], fromZ = lastDab[2];
        for (int k = 1; spacing > 0 && k * spacing <= distance; k++) {
            float t = k * spacing / distance;
            dab(layer, fromX + dx * t, fromY + dy * t, fromZ + dz * t);
        }
    }

    /** The stroke is over: one undo step for everything it changed. */
    void release() {
        if (!stroking) {
            return;
        }
        stroking = false;
        ClothMask layer = state.layer();
        if (layer != null && state.layerIndex() == strokeLayer && layer.values.length == strokeBefore.length) {
            commit(
                    strokeBefore,
                    state.tool() == ClothEditorState.Tool.SMOOTH
                            ? "es.cloth.edit.smooth"
                            : erasing ? "es.cloth.edit.erase" : "es.cloth.edit.paint");
        }
        strokeBefore = new float[0];
        strokeLayer = -1;
    }

    private void dab(ClothMask layer) {
        dab(layer, hoverPoint[0], hoverPoint[1], hoverPoint[2]);
    }

    /** One dab centred at a point, across the facing under the cursor. */
    private void dab(ClothMask layer, float x, float y, float z) {
        lastDab[0] = x;
        lastDab[1] = y;
        lastDab[2] = z;
        float radius = radius();
        float hardness = ClothViewOptions.hardness();
        float strength = ClothViewOptions.strength();
        if (state.tool() == ClothEditorState.Tool.SMOOTH) {
            ClothPaintOps.smooth(
                    layer.values,
                    points,
                    mesh,
                    x,
                    y,
                    z,
                    hoverNormal[0],
                    hoverNormal[1],
                    hoverNormal[2],
                    radius,
                    hardness,
                    strength);
        } else {
            ClothPaintOps.paint(
                    layer.values,
                    points,
                    x,
                    y,
                    z,
                    hoverNormal[0],
                    hoverNormal[1],
                    hoverNormal[2],
                    radius,
                    hardness,
                    strength,
                    erasing ? 0 : state.value());
        }
    }

    /**
     * The gradient's points: a click adds the low ends under the brush, with Ctrl the high ends, with Shift takes them
     * away; once there are both it is applied, and again on every change, each an undo step.
     */
    private void pickGradient(ClothMask layer, boolean shift, boolean ctrl) {
        int[] under = ClothPaintOps.near(points, hoverPoint[0], hoverPoint[1], hoverPoint[2], radius());
        IntLinkedOpenHashSet lows = state.gradientLows(), highs = state.gradientHighs();
        for (int p : under) {
            if (shift) {
                lows.remove(p);
                highs.remove(p);
            } else if (ctrl) {
                lows.remove(p);
                highs.add(p);
            } else {
                highs.remove(p);
                lows.add(p);
            }
        }
        applyGradient(layer);
        state.notifyChanged();
    }

    /** The gradient over the points picked, if there are both ends. */
    void applyGradient(ClothMask layer) {
        IntLinkedOpenHashSet lows = state.gradientLows(), highs = state.gradientHighs();
        if (lows.isEmpty() || highs.isEmpty() || mesh == null || layer.values.length != mesh.pointCount()) {
            return;
        }
        float[] before = layer.values.clone();
        ClothPaintOps.gradient(
                layer.values,
                mesh,
                mesh.restPositions(),
                lows.toIntArray(),
                highs.toIntArray(),
                state.gradientLow(),
                state.gradientHigh());
        commit(before, "es.cloth.edit.gradient");
    }

    private void commit(float[] before, String name) {
        ClothMask layer = state.layer();
        if (layer == null) {
            return;
        }
        ClothValueEdit edit = ClothValueEdit.diff(state.layerIndex(), before, layer.values);
        if (edit != null) {
            edits.values(edit, Component.translatable(name));
        }
    }

    // ------------------------------------------------------------------ drawing

    /**
     * The layer on the cloth, in front of everything, its own far side hidden; its edges; the brush; the gradient's
     * points. Called from the viewport's overlay, the depth test off.
     */
    void draw(MultiBufferSource buffers, Vector3f eye) {
        ClothMask layer = state.layer();
        if (!posed || mesh == null) {
            return;
        }
        int[] triangles = mesh.triangles();
        float[] values = layer != null && layer.values.length == mesh.pointCount() ? layer.values : null;
        float[] range = range(values);
        ClothViewOptions.ColourMap map = ClothViewOptions.colourMap();
        // the cloth's own depth, from nothing: it hides its own far side and nothing hides it
        RenderSystem.clear(GL11.GL_DEPTH_BUFFER_BIT, Minecraft.ON_OSX);
        RenderType fillType = ESRenderTypes.clothPaintFill();
        VertexConsumer fill = buffers.getBuffer(fillType);
        float[] n = new float[3];
        Vector3f view = new Vector3f();
        for (int t = 0; t + 2 < triangles.length; t += 3) {
            int a = triangles[t], b = triangles[t + 1], c = triangles[t + 2];
            faceNormal(a, b, c, n);
            view.set(eye)
                    .sub(points[3 * a], points[3 * a + 1], points[3 * a + 2])
                    .normalize();
            float length = (float) Math.sqrt(n[0] * n[0] + n[1] * n[1] + n[2] * n[2]);
            float light = length > 0 ? Math.abs((n[0] * view.x + n[1] * view.y + n[2] * view.z) / length) : 1;
            for (int corner : new int[] {a, b, c}) {
                int colour = values == null
                        ? 0xFF808080
                        : ClothColours.shade(ClothColours.of(values[corner], range[0], range[1], map), light);
                fill.addVertex(points[3 * corner], points[3 * corner + 1], points[3 * corner + 2])
                        .setColor(colour);
            }
        }
        if (buffers instanceof MultiBufferSource.BufferSource source) {
            source.endBatch(fillType);
        }
        VertexConsumer wire = buffers.getBuffer(ESRenderTypes.thinLines(true));
        for (long edge : edges) {
            int a = (int) (edge >>> 32), b = (int) edge;
            line(wire, a, b, WIRE);
        }
        VertexConsumer gizmo = buffers.getBuffer(ESRenderTypes.gizmoLines());
        if (state.tool() == ClothEditorState.Tool.GRADIENT) {
            float mark = radius() * 0.08f + size * 0.005f;
            for (int p : state.gradientLows()) {
                cross(gizmo, p, mark, LOW_POINT);
            }
            for (int p : state.gradientHighs()) {
                cross(gizmo, p, mark, HIGH_POINT);
            }
        }
        if (hover != null && state.writable && layer != null) {
            if (state.tool() == ClothEditorState.Tool.FILL && !picking) {
                cross(gizmo, hover.nearestCorner(triangles), radius() * 0.1f + size * 0.01f, SEED);
            } else {
                ring(gizmo, radius(), stroking ? RING_ACTIVE : RING);
                if (!picking && state.tool() != ClothEditorState.Tool.GRADIENT) {
                    ring(gizmo, radius() * ClothViewOptions.hardness(), stroking ? RING_ACTIVE : RING);
                }
            }
        }
    }

    /** The values' colour range: the one set, or with Automatic the layer's own, widened to take in the paint value. */
    private float[] range(@Nullable float[] values) {
        if (!ClothViewOptions.autoRange() || values == null) {
            float min = state.viewMin(), max = state.viewMax();
            return max > min ? new float[] {min, max} : new float[] {0, 1};
        }
        float min = state.value(), max = state.value();
        for (float v : values) {
            if (v != 0) {
                min = Math.min(min, v);
                max = Math.max(max, v);
            }
        }
        if (max - min < 1.0e-4f) {
            min = Math.max(0, min - 0.05f);
            max = Math.min(1, max + 0.05f);
        }
        return new float[] {min, max};
    }

    private void faceNormal(int a, int b, int c, float[] out) {
        float ux = points[3 * b] - points[3 * a],
                uy = points[3 * b + 1] - points[3 * a + 1],
                uz = points[3 * b + 2] - points[3 * a + 2];
        float vx = points[3 * c] - points[3 * a],
                vy = points[3 * c + 1] - points[3 * a + 1],
                vz = points[3 * c + 2] - points[3 * a + 2];
        out[0] = uy * vz - uz * vy;
        out[1] = uz * vx - ux * vz;
        out[2] = ux * vy - uy * vx;
    }

    private void line(VertexConsumer out, int a, int b, int colour) {
        float dx = points[3 * b] - points[3 * a],
                dy = points[3 * b + 1] - points[3 * a + 1],
                dz = points[3 * b + 2] - points[3 * a + 2];
        float length = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (length < 1.0e-6f) {
            return;
        }
        out.addVertex(points[3 * a], points[3 * a + 1], points[3 * a + 2])
                .setColor(colour)
                .setNormal(dx / length, dy / length, dz / length);
        out.addVertex(points[3 * b], points[3 * b + 1], points[3 * b + 2])
                .setColor(colour)
                .setNormal(dx / length, dy / length, dz / length);
    }

    private void cross(VertexConsumer out, int p, float r, int colour) {
        float x = points[3 * p], y = points[3 * p + 1], z = points[3 * p + 2];
        ClothDraw.line(out, x - r, y, z, x + r, y, z, colour);
        ClothDraw.line(out, x, y - r, z, x, y + r, z, colour);
        ClothDraw.line(out, x, y, z - r, x, y, z + r, colour);
    }

    /** A circle on the surface under the cursor, across its facing. */
    private void ring(VertexConsumer out, float r, int colour) {
        if (!(r > 0)) {
            return;
        }
        ClothDraw.circle(
                out,
                new Vector3f(hoverPoint[0], hoverPoint[1], hoverPoint[2]),
                new Vector3f(hoverNormal[0], hoverNormal[1], hoverNormal[2]),
                r,
                colour);
    }
}
