package com.lowdragmc.entitystudio.gui.editor.physics;

import com.lowdragmc.entitystudio.core.physics.PhysicsConstraint;
import com.lowdragmc.entitystudio.core.physics.PhysicsShape;
import com.lowdragmc.entitystudio.runtime.physics.PhysicsAssetInstance;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Vector3f;

import java.util.IdentityHashMap;
import java.util.Map;

/**
 * <b>A made physics asset's bodies and joints as lines</b>, where the simulation has them — one builder for the two places
 * that draw them: the blueprint editor's Rigid Body gizmo and the world's F3+B (doc 56 §20.13), so the two pictures are of
 * the same thing. The caller says where each body's frame is in its own space (the bone's place, no scale); this turns the
 * body's shapes ({@link ShapeTessellation}) and the joints' arms into segments.
 */
public final class BodyLines {

    /** A segment out, in the caller's space. */
    public interface Sink {
        void segment(float ax, float ay, float az, float bx, float by, float bz);
    }

    /** Half the cross a joint's anchor is marked with, blocks */
    private static final float ANCHOR = 0.03f;

    /** By shape object; a re-saved asset is new shapes, and the cache is dropped when it outgrows a few assets' worth */
    private final Map<PhysicsShape, ShapeTessellation> meshes = new IdentityHashMap<>();
    private final Matrix4f place = new Matrix4f();
    private final Vector3f a = new Vector3f();
    private final Vector3f b = new Vector3f();

    /** Body {@code index}'s shapes, its frame at {@code frame}. */
    public void body(PhysicsAssetInstance bodies, int index, Matrix4fc frame, Sink sink) {
        if (meshes.size() > 512) {
            meshes.clear();
        }
        place.set(frame).scale(bodies.bodyScale(index));
        for (PhysicsShape shape : bodies.bodySource(index).shapes) {
            float[] edges = meshes.computeIfAbsent(shape, ShapeTessellation::of).edges;
            for (int e = 0; e + 5 < edges.length; e += 6) {
                place.transformPosition(edges[e], edges[e + 1], edges[e + 2], a);
                place.transformPosition(edges[e + 3], edges[e + 4], edges[e + 5], b);
                sink.segment(a.x, a.y, a.z, b.x, b.y, b.z);
            }
        }
    }

    /**
     * Each joint still holding: an arm from each of its bodies to where it holds that body, and a cross there — two crosses
     * apart is a joint pulled open. {@code frames} by body, null for one not drawn. ⚠️ The frames from the asset, as the
     * joints were made from them: reading a joint's own goes into the world, which only the thread stepping it may hold.
     */
    public void joints(PhysicsAssetInstance bodies, Matrix4fc[] frames, Sink sink) {
        for (int j = 0; j < bodies.jointCount(); j++) {
            if (bodies.joint(j) == null) {
                continue;   // broken
            }
            PhysicsConstraint constraint = bodies.jointSource(j);
            int parent = bodies.indexOf(constraint.parentBone), child = bodies.indexOf(constraint.childBone);
            if (parent >= 0 && child >= 0 && frames[parent] != null && frames[child] != null) {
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
