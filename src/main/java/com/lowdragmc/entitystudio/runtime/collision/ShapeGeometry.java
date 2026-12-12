package com.lowdragmc.entitystudio.runtime.collision;

import com.lowdragmc.entitystudio.core.collision.CollisionMesh;
import com.lowdragmc.entitystudio.core.collision.EsShape;
import com.lowdragmc.entitystudio.core.util.Rotations;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.minebox3d.physics.Geometry;
import com.lowdragmc.minebox3d.physics.MeshData;
import java.util.Map;
import java.util.WeakHashMap;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * A collider's shape as MineBox3D's geometry — one place for what a query volume, a solid and a rigid body are made
 * of, so the three cannot come to disagree about a hull or a mesh.
 */
public final class ShapeGeometry {

    /** Box3D's smallest size worth making; a shape of no size is one nothing can meet, and MineBox3D refuses it. */
    static final float MIN_SIZE = 1.0E-3f;

    /**
     * Each mesh's Box3D data — its triangles with their BVH and shared edges worked out once, however many colliders
     * stand on it. Weak: a mesh no library holds any more takes its data with it, and Box3D's own count keeps the data
     * alive under any shape still made of it ({@link MeshData}).
     */
    private static final Map<CollisionMesh, MeshData> MESHES = new WeakHashMap<>();

    private ShapeGeometry() {}

    /**
     * {@code shape} at its own origin, or where {@code relative} puts it (a rigid body's frame); null where it cannot be
     * made: a mesh whose triangles are not here, or one asked to sit anywhere but the origin — Box3D places a mesh only
     * where its body is; a hull naming a mesh whose hull is not here.
     */
    @Nullable
    public static Geometry of(EsShape shape, @Nullable Matrix4f relative) {
        Vector3f centre = relative == null ? new Vector3f() : relative.getTranslation(new Vector3f());
        Quaternionf turn = relative == null ? new Quaternionf() : Rotations.of(relative, new Quaternionf());
        return switch (shape.kind) {
            case SPHERE -> new Geometry.Sphere(centre.x, centre.y, centre.z, size(shape.radius));
            // ours is "a radius swept along local Y, halfHeight either way"; MineBox3D wants the two ends
            case CAPSULE -> {
                float half = Float.isFinite(shape.halfHeight) ? shape.halfHeight : 0f;
                Vector3f a = turn.transform(new Vector3f(0, -half, 0)).add(centre);
                Vector3f b = turn.transform(new Vector3f(0, half, 0)).add(centre);
                yield new Geometry.Capsule(a.x, a.y, a.z, b.x, b.y, b.z, size(shape.radius));
            }
            case BOX ->
                new Geometry.Box(
                        size(shape.halfExtents.x),
                        size(shape.halfExtents.y),
                        size(shape.halfExtents.z),
                        centre.x,
                        centre.y,
                        centre.z,
                        turn.x,
                        turn.y,
                        turn.z,
                        turn.w);
            case CONVEX ->
                // not the small box around no corners a hull Box3D will not make gets: the collider warned once
                shape.hullOfMesh() && shape.meshHull == null
                        ? null
                        : hull(shape.hullPoints(), relative == null ? null : centre, turn);
            case MESH -> relative == null || isOrigin(relative) ? mesh(shape) : null;
        };
    }

    /**
     * The hull of {@code points}; when Box3D will not make one of them — fewer than four not in a plane, or more faces
     * or edges than it keeps — the box around them, said once.
     */
    private static Geometry hull(float[] points, @Nullable Vector3f centre, Quaternionf turn) {
        float[] placed = points;
        if (centre != null) {
            // moved and turned, never scaled: the corners already are (worldShape), and the place carries the scale too
            placed = new float[points.length];
            Vector3f p = new Vector3f();
            for (int i = 0; i + 2 < points.length; i += 3) {
                turn.transform(p.set(points[i], points[i + 1], points[i + 2])).add(centre);
                placed[i] = p.x;
                placed[i + 1] = p.y;
                placed[i + 2] = p.z;
            }
        }
        if (placed.length >= 12) {
            try {
                Geometry.Hull hull = Geometry.Hull.of(placed);
                if (hull.vertexCount() >= 4) {
                    return hull;
                }
            } catch (IllegalArgumentException e) {
                // a point that is not a number: the box below is made of the ones that are
            }
        }
        WarnOnce.warn(
                "convex-collider-not-a-hull:" + placed.length / 3,
                "A convex collider of {} points is no hull Box3D can make; it stands as the box around them",
                placed.length / 3);
        return boxAround(placed);
    }

    private static Geometry boxAround(float[] points) {
        float x0 = Float.POSITIVE_INFINITY, y0 = x0, z0 = x0;
        float x1 = Float.NEGATIVE_INFINITY, y1 = x1, z1 = x1;
        for (int i = 0; i + 2 < points.length; i += 3) {
            if (Float.isFinite(points[i]) && Float.isFinite(points[i + 1]) && Float.isFinite(points[i + 2])) {
                x0 = Math.min(x0, points[i]);
                y0 = Math.min(y0, points[i + 1]);
                z0 = Math.min(z0, points[i + 2]);
                x1 = Math.max(x1, points[i]);
                y1 = Math.max(y1, points[i + 1]);
                z1 = Math.max(z1, points[i + 2]);
            }
        }
        if (x0 > x1) {
            return Geometry.Box.of(MIN_SIZE, MIN_SIZE, MIN_SIZE);
        }
        return Geometry.Box.of(
                size((x1 - x0) / 2),
                size((y1 - y0) / 2),
                size((z1 - z0) / 2),
                (x0 + x1) / 2,
                (y0 + y1) / 2,
                (z0 + z1) / 2);
    }

    @Nullable
    private static Geometry mesh(EsShape shape) {
        CollisionMesh triangles = shape.collisionMesh;
        if (triangles == null) {
            return null;
        }
        if (shape.meshTwoSided) {
            triangles = triangles.twoSided();
        }
        return new Geometry.Mesh(
                meshData(triangles), size(shape.meshScale.x), size(shape.meshScale.y), size(shape.meshScale.z));
    }

    private static MeshData meshData(CollisionMesh triangles) {
        synchronized (MESHES) {
            MeshData data = MESHES.get(triangles);
            if (data == null) {
                // shared edges found, so what slides over a flat floor of many triangles does not catch on their seams
                data = MeshData.create(triangles.positions(), triangles.indices(), true);
                MESHES.put(triangles, data);
            }
            return data;
        }
    }

    private static boolean isOrigin(Matrix4f relative) {
        return relative.getTranslation(new Vector3f()).lengthSquared() < 1.0E-10f
                && Rotations.of(relative, new Quaternionf()).angle() < 1.0E-4f;
    }

    /** {@code value} as a size a shape is made at: at least Box3D's smallest, and finite. */
    public static float size(float value) {
        return value > MIN_SIZE && value < Float.POSITIVE_INFINITY ? value : MIN_SIZE;
    }
}
