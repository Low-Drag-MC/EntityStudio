package com.lowdragmc.entitystudio.core.collision;

import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.mesh.SubMesh;
import com.lowdragmc.entitystudio.core.physics.gen.QuickHull;
import java.util.Arrays;
import java.util.concurrent.CompletableFuture;
import org.jetbrains.annotations.Nullable;

/**
 * The triangles of a mesh and nothing else, in the mesh's own space, blocks: what a {@link EsShape.Kind#MESH} collider
 * is made of. Every submesh's in one list, as a collider does not care which material a triangle wears.
 *
 * <p>What a side that never draws a mesh reads of one: a dedicated server loads a mesh's positions and triangles and
 * leaves its normals, UVs, colours and skin behind, as Unreal's keeps a static mesh's collision and drops its render
 * data ({@code UStaticMesh::Serialize}, which keeps the render data only {@code if (FApp::CanEverRender())}).
 *
 * <p>Immutable and compared by identity: a mesh read again is a new one, which is how a collider on it learns the
 * mesh was imported again.
 */
public final class CollisionMesh {

    private final float[] positions;
    private final int[] indices;
    private final float radius;
    private final float minX, minY, minZ, maxX, maxY, maxZ;

    /**
     * @param positions x, y, z per vertex; kept, not copied
     * @param indices   three per triangle, counter-clockwise seen from outside; kept, not copied
     */
    private CollisionMesh(float[] positions, int[] indices) {
        this.positions = positions;
        this.indices = indices;
        float r = 0f;
        float x0 = Float.POSITIVE_INFINITY, y0 = x0, z0 = x0;
        float x1 = Float.NEGATIVE_INFINITY, y1 = x1, z1 = x1;
        for (int i = 0; i + 2 < positions.length; i += 3) {
            float x = positions[i], y = positions[i + 1], z = positions[i + 2];
            r = Math.max(r, x * x + y * y + z * z);
            x0 = Math.min(x0, x);
            y0 = Math.min(y0, y);
            z0 = Math.min(z0, z);
            x1 = Math.max(x1, x);
            y1 = Math.max(y1, y);
            z1 = Math.max(z1, z);
        }
        this.radius = (float) Math.sqrt(r);
        this.minX = x0;
        this.minY = y0;
        this.minZ = z0;
        this.maxX = x1;
        this.maxY = y1;
        this.maxZ = z1;
    }

    /**
     * The triangles {@code indices} makes of {@code positions}; null when there is not one whole triangle, or an index
     * points past the vertices, or a position is not a finite number — what no physics can be built of.
     */
    @Nullable
    public static CollisionMesh of(float[] positions, int[] indices) {
        if (positions.length % 3 != 0 || indices.length < 3) {
            return null;
        }
        for (float value : positions) {
            if (!Float.isFinite(value)) {
                return null;
            }
        }
        int vertices = positions.length / 3;
        int whole = indices.length - indices.length % 3;
        for (int i = 0; i < whole; i++) {
            if (indices[i] < 0 || indices[i] >= vertices) {
                return null;
            }
        }
        return new CollisionMesh(positions, whole == indices.length ? indices : Arrays.copyOf(indices, whole));
    }

    /** Every submesh of {@code mesh} as one list of triangles, at its finest; null for a mesh with none. */
    @Nullable
    public static CollisionMesh of(Mesh mesh) {
        mesh = mesh.finest();
        int vertexFloats = 0;
        int indexCount = 0;
        for (int s = 0; s < mesh.submeshCount(); s++) {
            SubMesh submesh = mesh.submesh(s);
            vertexFloats += submesh.positions().length;
            indexCount += submesh.indices().length - submesh.indices().length % 3;
        }
        float[] positions = new float[vertexFloats];
        int[] indices = new int[indexCount];
        int p = 0;
        int i = 0;
        for (int s = 0; s < mesh.submeshCount(); s++) {
            SubMesh submesh = mesh.submesh(s);
            int base = p / 3;
            System.arraycopy(submesh.positions(), 0, positions, p, submesh.positions().length);
            p += submesh.positions().length;
            int[] own = submesh.indices();
            int whole = own.length - own.length % 3;
            for (int k = 0; k < whole; k++) {
                indices[i++] = base + own[k];
            }
        }
        return of(positions, indices);
    }

    /**
     * These triangles met from both sides: each once more, turned the other way. A mesh's triangles stop what comes
     * at their front only (Box3D's are one sided), so a lone plane — a wall with no back, a floor seen from below — is
     * passed through from behind without them. Made once, on first asking.
     */
    public CollisionMesh twoSided() {
        CollisionMesh made = twoSided;
        if (made == null) {
            int[] both = Arrays.copyOf(indices, indices.length * 2);
            for (int t = 0; t < indices.length; t += 3) {
                both[indices.length + t] = indices[t];
                both[indices.length + t + 1] = indices[t + 2];
                both[indices.length + t + 2] = indices[t + 1];
            }
            made = new CollisionMesh(positions, both);
            made.twoSided = made;
            twoSided = made;
        }
        return made;
    }

    @Nullable
    private volatile CollisionMesh twoSided;

    /**
     * The hull around all of it, at most {@link EsShape#MAX_CONVEX_POINTS} corners: what a {@link EsShape.Kind#CONVEX}
     * naming this mesh is. Null for a mesh that spans no volume, a lone plane. Made once, on first asking.
     */
    @Nullable
    public QuickHull.Hull hull() {
        Object made = hull;
        if (made == null) {
            QuickHull.Hull built = QuickHull.build(positions, vertexCount(), EsShape.MAX_CONVEX_POINTS);
            made = built == null ? NO_HULL : built;
            hull = made;
        }
        return made == NO_HULL ? null : (QuickHull.Hull) made;
    }

    /** What {@link #hull} holds for a mesh found to have none, so it is not looked for again. */
    private static final Object NO_HULL = new Object();

    @Nullable
    private volatile Object hull;

    /** {@link TriangleTree#ready}'s, here so it goes with the mesh. */
    @Nullable
    volatile CompletableFuture<TriangleTree> tree;

    /** x, y, z per vertex. Not to be written. */
    public float[] positions() {
        return positions;
    }

    /** Three per triangle, counter-clockwise seen from outside. Not to be written. */
    public int[] indices() {
        return indices;
    }

    public int vertexCount() {
        return positions.length / 3;
    }

    public int triangleCount() {
        return indices.length / 3;
    }

    /** The farthest any vertex is from the mesh's origin. */
    public float boundingRadius() {
        return radius;
    }

    public float minX() {
        return minX;
    }

    public float minY() {
        return minY;
    }

    public float minZ() {
        return minZ;
    }

    public float maxX() {
        return maxX;
    }

    public float maxY() {
        return maxY;
    }

    public float maxZ() {
        return maxZ;
    }

    @Override
    public String toString() {
        return "CollisionMesh(" + triangleCount() + " triangles)";
    }
}
