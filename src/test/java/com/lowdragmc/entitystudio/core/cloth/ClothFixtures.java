package com.lowdragmc.entitystudio.core.cloth;

import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.mesh.SubMesh;
import com.lowdragmc.entitystudio.core.physics.PhysicsAsset;
import com.lowdragmc.entitystudio.core.physics.PhysicsBody;
import com.lowdragmc.entitystudio.core.physics.PhysicsShape;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/** Code-built cloth meshes and rigs for the cloth tests: sheets, a Blockbench box, one bone or a few. */
final class ClothFixtures {

    private ClothFixtures() {}

    /**
     * A {@code cols × rows} grid, every vertex wholly on joint 0 ("root"), front facing +Z when vertical (rows going
     * down from y = 0) or +Y when horizontal (rows going towards +Z from z = 0). Width along X, centred.
     */
    static SubMesh sheet(int cols, int rows, float width, float length, boolean horizontal, float offset) {
        int count = cols * rows;
        float[] positions = new float[3 * count];
        float[] normals = new float[3 * count];
        float[] uv = new float[2 * count];
        byte[] joints = new byte[4 * count];
        float[] weights = new float[4 * count];
        for (int r = 0; r < rows; r++) {
            for (int c = 0; c < cols; c++) {
                int i = r * cols + c;
                float x = -width / 2 + width * c / (cols - 1);
                float along = length * r / (rows - 1);
                if (horizontal) {
                    positions[3 * i] = x;
                    positions[3 * i + 1] = offset;
                    positions[3 * i + 2] = along;
                    normals[3 * i + 1] = 1;
                } else {
                    positions[3 * i] = x;
                    positions[3 * i + 1] = -along;
                    positions[3 * i + 2] = offset;
                    normals[3 * i + 2] = 1;
                }
                uv[2 * i] = c / (cols - 1f);
                uv[2 * i + 1] = r / (rows - 1f);
                weights[4 * i] = 1;
            }
        }
        int[] indices = new int[6 * (cols - 1) * (rows - 1)];
        int k = 0;
        for (int r = 0; r + 1 < rows; r++) {
            for (int c = 0; c + 1 < cols; c++) {
                int v00 = r * cols + c, v01 = v00 + 1, v10 = v00 + cols, v11 = v10 + 1;
                // counter-clockwise from the front in both orientations
                indices[k++] = v00;
                indices[k++] = v10;
                indices[k++] = v11;
                indices[k++] = v00;
                indices[k++] = v11;
                indices[k++] = v01;
            }
        }
        return new SubMesh(0, positions, normals, uv, null, joints, weights, indices);
    }

    /** Triangles laid out by hand: {@code indices} over {@code positions} (xyz each), every vertex wholly on joint 0. */
    static SubMesh triangles(float[] positions, int... indices) {
        int count = positions.length / 3;
        float[] normals = new float[3 * count];
        float[] weights = new float[4 * count];
        for (int i = 0; i < count; i++) {
            normals[3 * i + 1] = 1;
            weights[4 * i] = 1;
        }
        return new SubMesh(
                0,
                positions.clone(),
                normals,
                new float[2 * count],
                null,
                new byte[4 * count],
                weights,
                indices.clone());
    }

    /** {@code parts} as one submesh, each part's vertices after the one before's: one cloth, several pieces. */
    static SubMesh join(SubMesh... parts) {
        int vertices = 0, indexCount = 0;
        for (SubMesh part : parts) {
            vertices += part.vertexCount();
            indexCount += part.indices().length;
        }
        float[] positions = new float[3 * vertices], normals = new float[3 * vertices], uv = new float[2 * vertices];
        byte[] joints = new byte[4 * vertices];
        float[] weights = new float[4 * vertices];
        int[] indices = new int[indexCount];
        int v = 0, k = 0;
        for (SubMesh part : parts) {
            int count = part.vertexCount();
            System.arraycopy(part.positions(), 0, positions, 3 * v, 3 * count);
            System.arraycopy(part.normals(), 0, normals, 3 * v, 3 * count);
            System.arraycopy(part.uv0(), 0, uv, 2 * v, 2 * count);
            System.arraycopy(part.joints(), 0, joints, 4 * v, 4 * count);
            System.arraycopy(part.weights(), 0, weights, 4 * v, 4 * count);
            for (int index : part.indices()) {
                indices[k++] = index + v;
            }
            v += count;
        }
        return new SubMesh(0, positions, normals, uv, null, joints, weights, indices);
    }

    /** {@code part} moved by {@code (dx, dy, dz)}. */
    static SubMesh moved(SubMesh part, float dx, float dy, float dz) {
        float[] positions = part.positions().clone();
        for (int i = 0; i < positions.length; i += 3) {
            positions[i] += dx;
            positions[i + 1] += dy;
            positions[i + 2] += dz;
        }
        return new SubMesh(
                0, positions, part.normals(), part.uv0(), null, part.joints(), part.weights(), part.indices());
    }

    static Mesh mesh(SubMesh... submeshes) {
        return new Mesh("cloth", new String[] {"root"}, new Matrix4f[] {new Matrix4f()}, submeshes);
    }

    /**
     * A cloth on a one-submesh mesh with its first row pinned: Max Distance painted 0 there and 1 elsewhere (1 block
     * with the default range).
     */
    static ClothAsset pinnedFirstRow(Mesh mesh, int cols) {
        ClothAsset asset = ClothAsset.create("test:cloth", mesh, 0, -1);
        float[] values = asset.enabledMask(ClothTarget.MAX_DISTANCE).values;
        // the weld keeps the vertex order, so particle i is vertex i on a sheet
        for (int i = 0; i < values.length; i++) {
            values[i] = i < cols ? 0 : 1;
        }
        return asset;
    }

    /** Every particle free to move within {@code distance} of the animation, no mask. */
    static ClothAsset allFree(Mesh mesh, float distance) {
        ClothAsset asset = ClothAsset.create("test:cloth", mesh, 0, -1);
        asset.masks.clear();
        asset.config.maxDistance.set(distance, distance);
        return asset;
    }

    /** Edges, bending, area, tethers all off: particles move only by forces and the constraint under test. */
    static void noMaterial(ClothConfig config) {
        config.edgeStiffness.set(0, 0);
        config.bendingStiffness.set(0, 0);
        config.areaStiffness.set(0, 0);
        config.tetherStiffness.set(0, 0);
    }

    static void noAir(ClothConfig config) {
        config.drag.set(0, 0);
        config.lift.set(0, 0);
    }

    /** One body on "root" holding {@code shape}. */
    static PhysicsAsset bodyWith(PhysicsShape shape) {
        PhysicsAsset asset = new PhysicsAsset();
        PhysicsBody body = new PhysicsBody();
        body.bone = "root";
        body.shapes.add(shape);
        asset.bodies.add(body);
        return asset;
    }

    /** A unit cube's hull, half extent {@code h}, outward triangles. */
    static PhysicsShape cubeHull(float h) {
        float[] points = {-h, -h, -h, h, -h, -h, h, h, -h, -h, h, -h, -h, -h, h, h, -h, h, h, h, h, -h, h, h};
        int[] triangles = {
            0, 2, 1, 0, 3, 2, // -Z
            4, 5, 6, 4, 6, 7, // +Z
            0, 1, 5, 0, 5, 4, // -Y
            3, 7, 6, 3, 6, 2, // +Y
            0, 4, 7, 0, 7, 3, // -X
            1, 2, 6, 1, 6, 5 // +X
        };
        return PhysicsShape.convex(points, triangles);
    }

    /** A Blockbench cuboid: six faces of four vertices each, 24 vertices on 8 corners. */
    static SubMesh blockbenchBox(float hx, float hy, float hz) {
        float[][] corners = {
            {-hx, -hy, -hz}, {hx, -hy, -hz}, {hx, hy, -hz}, {-hx, hy, -hz},
            {-hx, -hy, hz}, {hx, -hy, hz}, {hx, hy, hz}, {-hx, hy, hz}
        };
        int[][] faces = {{0, 3, 2, 1}, {4, 5, 6, 7}, {0, 1, 5, 4}, {3, 7, 6, 2}, {0, 4, 7, 3}, {1, 2, 6, 5}};
        float[][] faceNormals = {{0, 0, -1}, {0, 0, 1}, {0, -1, 0}, {0, 1, 0}, {-1, 0, 0}, {1, 0, 0}};
        float[] positions = new float[72];
        float[] normals = new float[72];
        float[] uv = new float[48];
        byte[] joints = new byte[96];
        float[] weights = new float[96];
        int[] indices = new int[36];
        for (int f = 0; f < 6; f++) {
            for (int k = 0; k < 4; k++) {
                int v = 4 * f + k;
                System.arraycopy(corners[faces[f][k]], 0, positions, 3 * v, 3);
                System.arraycopy(faceNormals[f], 0, normals, 3 * v, 3);
                weights[4 * v] = 1;
            }
            int base = 4 * f;
            System.arraycopy(new int[] {base, base + 1, base + 2, base, base + 2, base + 3}, 0, indices, 6 * f, 6);
        }
        return new SubMesh(0, positions, normals, uv, null, joints, weights, indices);
    }

    /** A rig of one bone whose matrix the test moves. */
    static final class Rig {
        final Matrix4f root = new Matrix4f();
        final ClothBones bones = ClothBones.of(new String[] {"root"}, new Matrix4f[] {root});
        final Matrix4f modelToSim = new Matrix4f();
        final Vector3f gravity = new Vector3f(0, -9.80665f, 0);
        final Vector3f wind = new Vector3f();

        void step(ClothSimulation simulation, float dt) {
            simulation.prepare(dt, modelToSim, 0, 0, 0, gravity, wind);
            simulation.simulate(bones);
        }
    }

    static boolean finite(float[] values) {
        for (float value : values) {
            if (!Float.isFinite(value)) {
                return false;
            }
        }
        return true;
    }

    static float distance(float[] a, int i, float[] b, int j) {
        float x = a[3 * i] - b[3 * j], y = a[3 * i + 1] - b[3 * j + 1], z = a[3 * i + 2] - b[3 * j + 2];
        return (float) Math.sqrt(x * x + y * y + z * z);
    }
}
