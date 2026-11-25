package com.lowdragmc.entitystudio.gui.editor.physics;

import com.lowdragmc.entitystudio.client.render.ESRenderTypes;
import com.lowdragmc.entitystudio.client.render.ModelPass;
import com.lowdragmc.entitystudio.core.physics.PhysicsConstraint;
import com.lowdragmc.entitystudio.core.physics.PhysicsShape;
import com.lowdragmc.entitystudio.runtime.physics.PhysicsAssetInstance;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.VertexBuffer;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Vector3f;

/**
 * A made physics asset's bodies and joints as lines, where the simulation has them — one builder for the two places that
 * draw them: the blueprint editor's Rigid Body gizmo and the world's F3+B (doc 56 §20.13), so the two pictures are of the
 * same thing. The caller says where each body's frame is in its own space (the bone's place, no scale); this turns the
 * body's shapes ({@link ShapeTessellation}) and the joints' arms into segments.
 *
 * <p>A big asset is tens of thousands of segments a frame: a body's shapes are kept on the GPU, one outline a shape, and
 * drawn under the body's matrix ({@link #body(PhysicsAssetInstance, int, Matrix4fc, int, ModelPass.Queue)}); only the
 * joints' arms are written each frame.
 */
public final class BodyLines {

    /** A segment out, in the caller's space. */
    public interface Sink {
        void segment(float ax, float ay, float az, float bx, float by, float bz);

        /** One of a shape's faint edges ({@link ShapeTessellation#faintFrom}); as any other where faint is not drawn. */
        default void faintSegment(float ax, float ay, float az, float bx, float by, float bz) {
            segment(ax, ay, az, bx, by, bz);
        }
    }

    /** Half the cross a joint's anchor is marked with, blocks */
    private static final float ANCHOR = 0.03f;
    /** Enough for a few big assets; past it everything is dropped and built again as drawn */
    private static final int KEPT_AT_MOST = 1024;

    /** By shape object; a re-saved asset is new shapes, and the cache is dropped when it outgrows a few assets' worth */
    private final Map<PhysicsShape, ShapeTessellation> meshes = new IdentityHashMap<>();
    /** By shape object, its outline on the GPU and a copy of what it was made from — an edit changes a shape in place */
    private static final Map<PhysicsShape, Kept> KEPT = new IdentityHashMap<>();

    private final Matrix4f place = new Matrix4f();
    private final Vector3f a = new Vector3f();
    private final Vector3f b = new Vector3f();

    private record Kept(PhysicsShape builtFrom, @Nullable VertexBuffer outline) {}

    /** Body {@code index}'s shapes, its frame at {@code frame}. */
    public void body(PhysicsAssetInstance bodies, int index, Matrix4fc frame, Sink sink) {
        if (meshes.size() > 512) {
            meshes.clear();
        }
        place.set(frame).scale(bodies.bodyScale(index));
        for (PhysicsShape shape : bodies.bodySource(index).shapes) {
            ShapeTessellation mesh = meshes.computeIfAbsent(shape, ShapeTessellation::of);
            float[] edges = mesh.edges;
            for (int e = 0; e + 5 < edges.length; e += 6) {
                place.transformPosition(edges[e], edges[e + 1], edges[e + 2], a);
                place.transformPosition(edges[e + 3], edges[e + 4], edges[e + 5], b);
                if (e >= mesh.faintFrom) {
                    sink.faintSegment(a.x, a.y, a.z, b.x, b.y, b.z);
                } else {
                    sink.segment(a.x, a.y, a.z, b.x, b.y, b.z);
                }
            }
        }
    }

    /** Body {@code index}'s shapes from the GPU, its frame at {@code frame}, in {@code argb}: into {@code queue}. */
    public void body(PhysicsAssetInstance bodies, int index, Matrix4fc frame, int argb, ModelPass.Queue queue) {
        place.set(frame).scale(bodies.bodyScale(index));
        for (PhysicsShape shape : bodies.bodySource(index).shapes) {
            VertexBuffer outline = outline(shape);
            if (outline != null) {
                queue.add(outline, place, argb);
            }
        }
    }

    @Nullable
    private static VertexBuffer outline(PhysicsShape shape) {
        Kept kept = KEPT.get(shape);
        if (kept == null || !kept.builtFrom.equals(shape)) {
            // closed after this frame: a draw of it may be queued already
            if (kept != null && kept.outline != null) {
                RenderSystem.recordRenderCall(kept.outline::close);
            }
            if (KEPT.size() >= KEPT_AT_MOST) {
                List<Kept> dropped = List.copyOf(KEPT.values());
                KEPT.clear();
                RenderSystem.recordRenderCall(() -> dropped.forEach(BodyLines::close));
            }
            ShapeTessellation mesh = ShapeTessellation.of(shape);
            float[] edges = mesh.edges;
            kept = new Kept(shape.copy(), ModelPass.upload(ESRenderTypes.gizmoLines(), out -> {
                for (int e = 0; e + 5 < edges.length; e += 6) {
                    float dx = edges[e + 3] - edges[e],
                            dy = edges[e + 4] - edges[e + 1],
                            dz = edges[e + 5] - edges[e + 2];
                    float length = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
                    if (length > 1e-6f) {
                        int color = mesh.edgeColor(e, -1);
                        out.addVertex(edges[e], edges[e + 1], edges[e + 2])
                                .setColor(color)
                                .setNormal(dx / length, dy / length, dz / length);
                        out.addVertex(edges[e + 3], edges[e + 4], edges[e + 5])
                                .setColor(color)
                                .setNormal(dx / length, dy / length, dz / length);
                    }
                }
            }));
            KEPT.put(shape, kept);
        }
        return kept.outline;
    }

    /** Every outline kept on the GPU, given back (render thread, between frames). */
    public static void releaseAll() {
        KEPT.values().forEach(BodyLines::close);
        KEPT.clear();
    }

    private static void close(Kept kept) {
        if (kept.outline != null) {
            kept.outline.close();
        }
    }

    /**
     * Each joint still holding: an arm from each of its bodies to where it holds that body, and a cross there — two crosses
     * apart is a joint pulled open. {@code frames} by body, null for one not drawn. The frames from the asset, as the joints
     * were made from them: reading a joint's own goes into the world, which only the thread stepping it may hold.
     */
    public void joints(PhysicsAssetInstance bodies, Matrix4fc[] frames, Sink sink) {
        for (int j = 0; j < bodies.jointCount(); j++) {
            if (bodies.joint(j) == null) {
                continue; // broken
            }
            PhysicsConstraint constraint = bodies.jointSource(j);
            int parent = bodies.jointParent(j), child = bodies.jointChild(j);
            if (frames[parent] != null && frames[child] != null) {
                arm(frames[parent], constraint.parentPosition, bodies.bodyScale(parent), sink);
                arm(frames[child], constraint.childPosition, bodies.bodyScale(child), sink);
            }
        }
    }

    private void arm(Matrix4fc frame, Vector3f local, float scale, Sink sink) {
        frame.transformPosition(0, 0, 0, a);
        frame.transformPosition(local.x * scale, local.y * scale, local.z * scale, b);
        sink.segment(a.x, a.y, a.z, b.x, b.y, b.z);
        sink.segment(b.x - ANCHOR, b.y, b.z, b.x + ANCHOR, b.y, b.z);
        sink.segment(b.x, b.y - ANCHOR, b.z, b.x, b.y + ANCHOR, b.z);
        sink.segment(b.x, b.y, b.z - ANCHOR, b.x, b.y, b.z + ANCHOR);
    }
}
