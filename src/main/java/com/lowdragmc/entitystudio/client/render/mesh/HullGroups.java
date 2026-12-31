package com.lowdragmc.entitystudio.client.render.mesh;

import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.mesh.SubMesh;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.ints.IntArrays;
import java.util.Arrays;

/**
 * Which vertices of a mesh stand in one place with different normals, for a shader to push all of them out the same way
 * ({@code es_hull.glsl}): along its own normal each face of a hard edge goes its own way, and a hull made so is open at
 * every edge.
 *
 * <p>As ints: for each vertex, in the streams' order, where its group starts, or 0 for one with no group; then the
 * groups, each a count and that many pairs of a vertex and its normal as the geometry stream packs it. The vertex for a
 * shader that finds normals by it, in the deformation pool; the normal for one that has only its own.
 *
 * <p>Only the normals of vertices on a triangle with an area count. Any other vertex, and one with no normal, has its
 * group's start negated: it goes where those that count go, or a triangle with no area would be given one. Such a group
 * can be of a single normal.
 *
 * <p>Vertices are in one place only when the same bones hold them as well: a figure of boxes has corners that meet in
 * its bind pose and in no other.
 */
public final class HullGroups {

    /** The most normals of a place that count: the tip of a finely cut cone has one for each side. */
    static final int MOST = 16;

    private static final int KEY_INTS = 5;

    /** The sine of a triangle's angle below which its corners are in a line. */
    private static final double LINE = 1e-6;

    /** Those of the meshes with shapes: what takes a sort of the whole mesh to find, for each deformed copy again. */
    private static final MeshKeyed<int[]> SHARED = new MeshKeyed<>(groups -> {});

    private HullGroups() {}

    /** {@link #of} the mesh, not to be written to: kept while the mesh is, if it has shapes. Render thread. */
    static int[] shared(Mesh mesh) {
        for (int s = 0; s < mesh.submeshCount(); s++) {
            if (mesh.submesh(s).morphTargetCount() > 0) {
                return SHARED.computeIfAbsent(mesh, HullGroups::of);
            }
        }
        return of(mesh);
    }

    public static void sweep() {
        SHARED.sweep();
    }

    public static void releaseAll() {
        SHARED.clear();
    }

    /** The groups of a mesh, with these packed normals of all its vertices in place of the mesh's. */
    static int[] withNormals(int[] groups, int[] normals) {
        int[] with = groups.clone();
        for (int group = normals.length; group < with.length; group += 1 + with[group] * 2) {
            for (int i = 0; i < with[group]; i++) {
                int member = group + 1 + i * 2;
                with[member + 1] = normals[with[member]];
            }
        }
        return with;
    }

    public static int[] of(Mesh mesh) {
        int vertices = 0;
        for (int s = 0; s < mesh.submeshCount(); s++) {
            vertices += mesh.submesh(s).vertexCount();
        }
        int[] places = new int[vertices * KEY_INTS];
        int[] normals = new int[vertices];
        int[] order = new int[vertices];
        read(mesh, places, normals);
        for (int v = 0; v < vertices; v++) {
            order[v] = v;
        }
        IntArrays.quickSort(order, (a, b) -> {
            int c = comparePlaces(places, a, b);
            if (c == 0) {
                c = Integer.compare(normals[a], normals[b]);
            }
            return c == 0 ? Integer.compare(a, b) : c;
        });

        IntArrayList out = new IntArrayList(vertices);
        out.size(vertices);
        IntArrayList distinct = new IntArrayList();
        for (int from = 0, to; from < vertices; from = to) {
            distinct.clear();
            boolean followed = false;
            for (to = from; to < vertices && comparePlaces(places, order[from], order[to]) == 0; to++) {
                int normal = normals[order[to]];
                boolean seen = to > from && normals[order[to - 1]] == normal;
                followed |= normal == 0;
                if (normal != 0 && !seen) {
                    distinct.add(order[to]);
                }
            }
            if (distinct.isEmpty() || distinct.size() == 1 && !followed) {
                continue;
            }
            if (distinct.size() > MOST) {
                keepFarApart(distinct, normals);
            }
            int group = out.size();
            out.add(distinct.size());
            for (int i = 0; i < distinct.size(); i++) {
                int vertex = distinct.getInt(i);
                out.add(vertex);
                out.add(normals[vertex]);
            }
            for (int i = from; i < to; i++) {
                if (normals[order[i]] == 0) {
                    out.set(order[i], -group);
                } else if (distinct.size() > 1) {
                    out.set(order[i], group);
                }
            }
        }
        return out.toIntArray();
    }

    /** What {@link #comparePlaces} compares, and the packed normals, 0 for one that does not count. */
    private static void read(Mesh mesh, int[] places, int[] normals) {
        byte[] weights = new byte[4];
        int[] holders = new int[4];
        int vertex = 0;
        for (int s = 0; s < mesh.submeshCount(); s++) {
            SubMesh submesh = mesh.submesh(s);
            int[] indices = submesh.indices();
            boolean[] onAFace = new boolean[submesh.vertexCount()];
            for (int i = 0; i + 2 < indices.length; i += 3) {
                if (hasArea(submesh.positions(), indices[i], indices[i + 1], indices[i + 2])) {
                    onAFace[indices[i]] = onAFace[indices[i + 1]] = onAFace[indices[i + 2]] = true;
                }
            }
            for (int v = 0; v < submesh.vertexCount(); v++, vertex++) {
                int key = vertex * KEY_INTS;
                for (int axis = 0; axis < 3; axis++) {
                    // + 0: -0 is where 0 is
                    places[key + axis] = Float.floatToIntBits(submesh.positions()[v * 3 + axis] + 0f);
                }
                byte[] joints = submesh.joints();
                if (joints != null) {
                    MeshStreams.quantiseWeights(submesh.weights(), v * 4, weights);
                    // the same bones however the vertex lists them, one that holds nothing left out
                    for (int i = 0; i < 4; i++) {
                        int weight = weights[i] & 0xFF;
                        holders[i] = weight == 0 ? 0 : (joints[v * 4 + i] & 0xFF) << 8 | weight;
                    }
                    Arrays.sort(holders);
                    places[key + 3] = holders[0] << 16 | holders[1];
                    places[key + 4] = holders[2] << 16 | holders[3];
                }
                normals[vertex] = onAFace[v] ? packNormal(submesh.normals(), v * 3) : 0;
            }
        }
    }

    private static boolean hasArea(float[] at, int a, int b, int c) {
        double abx = at[b * 3] - at[a * 3], aby = at[b * 3 + 1] - at[a * 3 + 1], abz = at[b * 3 + 2] - at[a * 3 + 2];
        double acx = at[c * 3] - at[a * 3], acy = at[c * 3 + 1] - at[a * 3 + 1], acz = at[c * 3 + 2] - at[a * 3 + 2];
        double x = aby * acz - abz * acy, y = abz * acx - abx * acz, z = abx * acy - aby * acx;
        return x * x + y * y + z * z
                > LINE * LINE * (abx * abx + aby * aby + abz * abz) * (acx * acx + acy * acy + acz * acz);
    }

    /** Leaves {@link #MOST}, each the one farthest from those before it: what is left points all the ways it did. */
    private static void keepFarApart(IntArrayList vertices, int[] normals) {
        int[] nearest = new int[vertices.size()];
        Arrays.fill(nearest, Integer.MIN_VALUE);
        for (int kept = 1; kept < MOST; kept++) {
            int last = normals[vertices.getInt(kept - 1)];
            int farthest = kept;
            for (int i = kept; i < nearest.length; i++) {
                nearest[i] = Math.max(nearest[i], dot(normals[vertices.getInt(i)], last));
                if (nearest[i] < nearest[farthest]) {
                    farthest = i;
                }
            }
            int vertex = vertices.getInt(farthest);
            vertices.set(farthest, vertices.getInt(kept));
            vertices.set(kept, vertex);
            nearest[farthest] = nearest[kept];
        }
        vertices.size(MOST);
    }

    private static int dot(int a, int b) {
        return (byte) a * (byte) b + (byte) (a >> 8) * (byte) (b >> 8) + (byte) (a >> 16) * (byte) (b >> 16);
    }

    private static int comparePlaces(int[] places, int a, int b) {
        for (int i = 0; i < KEY_INTS; i++) {
            int c = Integer.compare(places[a * KEY_INTS + i], places[b * KEY_INTS + i]);
            if (c != 0) {
                return c;
            }
        }
        return 0;
    }

    private static int packNormal(float[] normals, int at) {
        return (MeshStreams.packNormal(normals[at]) & 0xFF)
                | (MeshStreams.packNormal(normals[at + 1]) & 0xFF) << 8
                | (MeshStreams.packNormal(normals[at + 2]) & 0xFF) << 16;
    }
}
