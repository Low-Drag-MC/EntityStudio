package com.lowdragmc.entitystudio.gui.editor.cloth;

import com.lowdragmc.entitystudio.client.render.ESRenderTypes;
import com.lowdragmc.entitystudio.core.cloth.ClothAsset;
import com.lowdragmc.entitystudio.core.cloth.ClothMask;
import com.lowdragmc.entitystudio.core.cloth.ClothPaintMesh;
import com.lowdragmc.entitystudio.core.cloth.ClothPaintOps;
import com.lowdragmc.entitystudio.core.cloth.ClothStroke;
import com.lowdragmc.entitystudio.core.cloth.ClothValueEdit;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.mesh.SubMesh;
import com.lowdragmc.entitystudio.runtime.animation.CpuSkinner;
import com.lowdragmc.entitystudio.runtime.animation.SkinPalette;
import com.lowdragmc.entitystudio.runtime.prefab.SkinnedMeshRendererComponent;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.VertexConsumer;
import it.unimi.dsi.fastutil.ints.IntLinkedOpenHashSet;
import java.util.function.Consumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.lwjgl.opengl.GL11;

/**
 * The cloth editor's paint mode (doc 72 §5): the part painted posed as the preview has it now — skinned on the CPU every
 * frame, so the author paints the pose they see — drawn over everything in the values' colours, the brush under the
 * cursor, and what a press does with each tool. A stroke, however many dabs, is one undo step of what it changed
 * ({@link ClothValueEdit}).
 *
 * <p>What is painted is a layer, one value a point of the simulated part, or the skin blend, one value a vertex of the
 * cloth part (doc 72 §4.6): that is painted on the cloth part's own points — its vertices welded, which is the simulated
 * part's weld when the two are one part — and each point's value handed to every vertex welded into it, so a seam is
 * painted as one.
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
    /**
     * Between two frames on the cloth further apart than this many radii, the way is not painted: a jump across a gap
     * the cursor never dragged over
     */
    private static final float MAX_GAP = 2;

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
    /** The skin blend gathered onto the points of the cloth part, while it is what is painted */
    private float[] blendPoints = new float[0];
    /** A smoothing dab's values before it, kept from dab to dab */
    private float[] smoothScratch = new float[0];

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
    private final ClothStroke stroke = new ClothStroke();
    private final ClothStroke.Dab dab = this::dab;
    /** The eyedropper waits for the next click */
    private boolean picking;
    /** The tool and the mode it was armed in: another of either lets it go */
    private ClothEditorState.Tool pickingFor;

    private ClothEditorState.Mode pickingIn;

    // ---- drawing, kept from frame to frame ----
    private final float[] faceNormal = new float[3];
    private final Vector3f view = new Vector3f();
    private final float[] range = new float[2];

    ClothPainter(ClothEditorState state, Edits edits) {
        this.state = state;
        this.edits = edits;
        state.addListener(this::letGoOfPickOnSwitch);
    }

    /** Another tool or mode picked while the eyedropper waits: the click it waited for would mean something else now. */
    private void letGoOfPickOnSwitch() {
        if (picking && (state.tool() != pickingFor || state.mode() != pickingIn)) {
            picking = false;
        }
    }

    // ------------------------------------------------------------------ posing

    /** The part painted: the cloth part for the skin blend, the simulated part for a layer. */
    private int targetPart() {
        ClothAsset asset = state.asset();
        return state.paintingSkinBlend() ? asset.renderSubmesh : asset.simSubmeshIndex();
    }

    /** Whether {@code mesh} is the part painted as the cloth has it: one value a point, or a vertex, each. */
    private boolean fits(ClothPaintMesh mesh) {
        ClothAsset asset = state.asset();
        return state.paintingSkinBlend()
                ? mesh.vertexCount() == asset.renderVertexCount
                : mesh.pointCount() == asset.particleCount();
    }

    /**
     * The part posed as {@code renderer} draws it this frame. False when there is nothing to paint on: no renderer, its
     * mesh not resolved, or a cloth whose points no longer match the mesh (it changed since it was painted).
     */
    boolean pose(@Nullable SkinnedMeshRendererComponent renderer) {
        posed = false;
        Mesh drawn = renderer == null ? null : renderer.mesh();
        ClothAsset asset = state.asset();
        int part = targetPart();
        if (drawn == null || part < 0 || part >= drawn.submeshCount()) {
            return false;
        }
        if (drawn != meshFor || part != partFor || mesh == null) {
            use(drawn, part);
        }
        if (!fits(mesh) || asset.isStale(drawn)) {
            return false;
        }
        SubMesh posedPart = drawn.submesh(part);
        Matrix4f[] bones = palette == null ? null : renderer.boneMatrices();
        if (bones != null && posedPart.isSkinned()) {
            palette.update(bones);
            skinner.skin(posedPart, palette);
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

    /** The part {@code part} of {@code from} made the one painted on: its weld, its edges, its points at rest. */
    private void use(Mesh from, int part) {
        meshFor = from;
        partFor = part;
        mesh = ClothPaintMesh.of(from.submesh(part));
        points = mesh.restPositions().clone();
        edges = ClothPaintOps.edges(mesh.triangles());
        palette = from.isSkinned() ? new SkinPalette(from) : null;
        size = -1;
        // triangle and point numbers of the part it was — the cursor's hit, the gradient's ends — mean nothing on this
        // one; nothing is drawn of it until it is posed
        hover = null;
        posed = false;
        state.clearGradient();
    }

    /**
     * The part painted, made from the library's mesh when nothing was posed yet — a whole-layer change pressed while
     * simulating — or null when the cloth does not fit its mesh.
     */
    @Nullable
    private ClothPaintMesh targetMesh() {
        int part = targetPart();
        if (mesh == null || partFor != part) {
            Mesh library = ClothParts.mesh(state.asset().mesh);
            if (library == null || part < 0 || part >= library.submeshCount()) {
                return null;
            }
            use(library, part);
        }
        return fits(mesh) ? mesh : null;
    }

    /** Whether the cloth could be posed this frame — false while it does not fit its mesh. */
    public boolean posed() {
        return posed;
    }

    @Nullable
    public ClothPaintMesh mesh() {
        return mesh;
    }

    /** The painted part's points as posed this frame, the tree's space, xyz each. Do not write. */
    public float[] points() {
        return points;
    }

    /**
     * The values the tools paint, one a point of {@link #mesh}: the selected layer's own, or the skin blend gathered
     * onto the cloth part's points; null when there is nothing to paint. Write through {@link #begin} and
     * {@link #handBack}.
     */
    @Nullable
    float[] values() {
        ClothPaintMesh paint = targetMesh();
        if (paint == null) {
            return null;
        }
        if (state.paintingSkinBlend()) {
            if (blendPoints.length != paint.pointCount()) {
                blendPoints = new float[paint.pointCount()];
            }
            paint.gather(state.asset().skinBlend, blendPoints);
            return blendPoints;
        }
        ClothMask layer = state.layer();
        return layer == null || layer.values.length != paint.pointCount() ? null : layer.values;
    }

    /** What is painted, as the status bar names it. */
    String targetName() {
        ClothMask layer = state.layer();
        return state.paintingSkinBlend()
                ? Component.translatable("es.cloth.layers.skin_blend").getString()
                : layer == null ? "" : layer.name;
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

    /** The painted value under the cursor, or NaN off the cloth. */
    public float valueUnderCursor() {
        if (hover == null || !posed || mesh == null) {
            return Float.NaN;
        }
        float[] values = values();
        return values == null ? Float.NaN : hover.value(values, mesh.triangles());
    }

    boolean stroking() {
        return stroking;
    }

    /** Whether the eyedropper is armed: Pick pressed, the next click on the cloth takes the value there. */
    public boolean picking() {
        return picking;
    }

    /**
     * The eyedropper armed — the next click on the cloth takes the value there — or let go. Picking another tool or
     * switching to Simulate lets it go too.
     */
    void setPicking(boolean picking) {
        this.picking = picking;
        pickingFor = state.tool();
        pickingIn = state.mode();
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

    // ------------------------------------------------------------------ changing the values

    /**
     * A change to the values begins: what they were, to work out afterwards what it changed. A skin blend nothing was
     * painted on yet is all cloth, kept as none; it becomes zeros a vertex to be painted, and none again if the change
     * comes to nothing ({@link #commit}).
     */
    private float[] begin() {
        if (!state.paintingSkinBlend()) {
            ClothMask layer = state.layer();
            return layer == null ? new float[0] : layer.values.clone();
        }
        ClothAsset asset = state.asset();
        float[] was = asset.skinBlend;
        if (was.length != asset.renderVertexCount) {
            asset.skinBlend = new float[asset.renderVertexCount];
            return new float[0];
        }
        return was.clone();
    }

    /** Values written to {@link #values} go where they are kept: the skin blend's, to every vertex of each point. */
    private void handBack() {
        if (state.paintingSkinBlend() && mesh != null) {
            mesh.scatter(blendPoints, state.asset().skinBlend);
        }
    }

    /** The change since {@link #begin}, one undo step named {@code name}; nothing when nothing changed. */
    private void commit(float[] before, String name) {
        ClothValueEdit edit;
        if (state.paintingSkinBlend()) {
            ClothAsset asset = state.asset();
            edit = ClothValueEdit.diffSkinBlend(before, asset.skinBlend);
            if (edit == null && before.length == 0) {
                asset.skinBlend = before;
            }
        } else {
            ClothMask layer = state.layer();
            edit = layer == null ? null : ClothValueEdit.diff(state.layerIndex(), before, layer.values);
        }
        if (edit != null) {
            edits.values(edit, Component.translatable(name));
        }
    }

    /** One change to all the values at once — Fill All, Clear, Invert, Multiply, Smooth All — as one undo step. */
    boolean changeAll(String name, Consumer<float[]> change) {
        if (!state.writable || values() == null) {
            return false;
        }
        float[] before = begin();
        float[] values = values();
        if (values == null) {
            return false;
        }
        change.accept(values);
        handBack();
        commit(before, name);
        return true;
    }

    /** {@link #changeAll}'s Smooth All, over the part painted. */
    boolean smoothAll(float strength) {
        ClothPaintMesh paint = targetMesh();
        return paint != null
                && changeAll("es.cloth.edit.smooth_all", values -> ClothPaintOps.smoothAll(values, paint, strength));
    }

    // ------------------------------------------------------------------ pressing

    /**
     * A left press in the viewport, already aimed ({@link #hover}): what the tool does. True when it was the painter's —
     * on the cloth, with something that can be painted.
     */
    boolean press(boolean shift, boolean ctrl) {
        if (hover == null || mesh == null || !state.writable || !state.hasPaintTarget()) {
            return false;
        }
        if (picking) {
            return pickValue();
        }
        if (values() == null) {
            return false;
        }
        switch (state.tool()) {
            case PAINT, SMOOTH -> {
                stroking = true;
                strokeLayer = state.layerIndex();
                strokeBefore = begin();
                erasing = shift;
                stroke.begin(hoverPoint[0], hoverPoint[1], hoverPoint[2], dab);
            }
            case FILL -> {
                float[] before = begin();
                float[] values = values();
                ClothPaintOps.fill(
                        values,
                        mesh,
                        hover.nearestCorner(mesh.triangles()),
                        state.threshold(),
                        shift ? 0 : state.value());
                handBack();
                commit(before, "es.cloth.edit.fill");
            }
            case GRADIENT -> pickGradient(shift, ctrl);
        }
        return true;
    }

    /** The brush moved while held: dabs along the way it went over the cloth. Called every frame. */
    void drag(boolean down) {
        if (!stroking) {
            return;
        }
        if (!down || strokeLayer != state.layerIndex() || values() == null) {
            release();
            return;
        }
        if (hover == null) {
            stroke.off();
            return;
        }
        float radius = radius();
        stroke.moveTo(hoverPoint[0], hoverPoint[1], hoverPoint[2], radius * SPACING, radius * MAX_GAP, dab);
    }

    /** The stroke is over: one undo step for everything it changed. */
    void release() {
        if (!stroking) {
            return;
        }
        stroking = false;
        if (state.layerIndex() == strokeLayer) {
            if (hover != null && values() != null) {
                stroke.end(hoverPoint[0], hoverPoint[1], hoverPoint[2], radius() * MAX_GAP, dab);
            }
            commit(
                    strokeBefore,
                    state.tool() == ClothEditorState.Tool.SMOOTH
                            ? "es.cloth.edit.smooth"
                            : erasing ? "es.cloth.edit.erase" : "es.cloth.edit.paint");
        }
        strokeBefore = new float[0];
        strokeLayer = -1;
    }

    /** One dab centred at a point, across the facing under the cursor. */
    private void dab(float x, float y, float z) {
        float[] values = values();
        if (values == null || mesh == null) {
            return;
        }
        float radius = radius();
        float hardness = ClothViewOptions.hardness();
        float strength = ClothViewOptions.strength();
        if (state.tool() == ClothEditorState.Tool.SMOOTH) {
            if (smoothScratch.length < values.length) {
                smoothScratch = new float[values.length];
            }
            ClothPaintOps.smooth(
                    values,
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
                    strength,
                    smoothScratch);
        } else {
            ClothPaintOps.paint(
                    values,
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
        handBack();
    }

    /**
     * The gradient's points: a click adds the low ends under the brush, with Ctrl the high ends, with Shift takes them
     * away; once there are both it is applied, and again on every change, each an undo step.
     */
    private void pickGradient(boolean shift, boolean ctrl) {
        state.gradientOn(state.paintTarget(), mesh);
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
        applyGradient();
        state.notifyChanged();
    }

    /** The gradient over the points picked, if there are both ends and they were picked on what is painted now. */
    void applyGradient() {
        ClothPaintMesh paint = targetMesh();
        state.gradientOn(state.paintTarget(), paint);
        IntLinkedOpenHashSet lows = state.gradientLows(), highs = state.gradientHighs();
        if (paint == null || lows.isEmpty() || highs.isEmpty() || !state.writable || values() == null) {
            return;
        }
        float[] before = begin();
        ClothPaintOps.gradient(
                values(),
                paint,
                paint.restPositions(),
                lows.toIntArray(),
                highs.toIntArray(),
                state.gradientLow(),
                state.gradientHigh());
        handBack();
        commit(before, "es.cloth.edit.gradient");
    }

    // ------------------------------------------------------------------ drawing

    /**
     * The values on the cloth, in front of everything, its own far side hidden; its edges; the brush; the gradient's
     * points. Called from the viewport's overlay, the depth test off.
     */
    void draw(MultiBufferSource buffers, Vector3f eye) {
        if (!posed || mesh == null) {
            return;
        }
        int[] triangles = mesh.triangles();
        float[] values = values();
        float[] range = range(values);
        ClothViewOptions.ColourMap map = ClothViewOptions.colourMap();
        // the cloth's own depth, from nothing: it hides its own far side and nothing hides it
        RenderSystem.clear(GL11.GL_DEPTH_BUFFER_BIT, Minecraft.ON_OSX);
        RenderType fillType = ESRenderTypes.clothPaintFill();
        VertexConsumer fill = buffers.getBuffer(fillType);
        float[] n = faceNormal;
        for (int t = 0; t + 2 < triangles.length; t += 3) {
            int a = triangles[t], b = triangles[t + 1], c = triangles[t + 2];
            faceNormal(a, b, c, n);
            view.set(eye)
                    .sub(points[3 * a], points[3 * a + 1], points[3 * a + 2])
                    .normalize();
            float length = (float) Math.sqrt(n[0] * n[0] + n[1] * n[1] + n[2] * n[2]);
            float light = length > 0 ? Math.abs((n[0] * view.x + n[1] * view.y + n[2] * view.z) / length) : 1;
            corner(fill, values, a, range, map, light);
            corner(fill, values, b, range, map, light);
            corner(fill, values, c, range, map, light);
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
            state.gradientOn(state.paintTarget(), mesh);
            float mark = radius() * 0.08f + size * 0.005f;
            for (int p : state.gradientLows()) {
                cross(gizmo, p, mark, LOW_POINT);
            }
            for (int p : state.gradientHighs()) {
                cross(gizmo, p, mark, HIGH_POINT);
            }
        }
        if (hover != null && state.writable && state.hasPaintTarget()) {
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

    private void corner(
            VertexConsumer fill,
            @Nullable float[] values,
            int p,
            float[] range,
            ClothViewOptions.ColourMap map,
            float light) {
        int colour = values == null
                ? 0xFF808080
                : ClothColours.shade(ClothColours.of(values[p], range[0], range[1], map), light);
        fill.addVertex(points[3 * p], points[3 * p + 1], points[3 * p + 2]).setColor(colour);
    }

    /** The values' colour range: the one set, or with Automatic the values' own, widened to take in the paint value. */
    private float[] range(@Nullable float[] values) {
        if (!ClothViewOptions.autoRange() || values == null) {
            float min = state.viewMin(), max = state.viewMax();
            range[0] = max > min ? min : 0;
            range[1] = max > min ? max : 1;
            return range;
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
        range[0] = min;
        range[1] = max;
        return range;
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

    /** A mark on a point; none for a point the posed part does not have. */
    private void cross(VertexConsumer out, int p, float r, int colour) {
        if (p < 0 || 3 * p + 2 >= points.length) {
            return;
        }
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
