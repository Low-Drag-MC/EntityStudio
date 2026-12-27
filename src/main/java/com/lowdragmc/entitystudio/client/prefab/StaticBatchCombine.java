package com.lowdragmc.entitystudio.client.prefab;

import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.mesh.MeshLod;
import com.lowdragmc.entitystudio.core.mesh.MeshReduction;
import com.lowdragmc.entitystudio.core.mesh.SubMesh;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Vector3f;

/**
 * Merges the parts of a static batch into blocks (doc 86): parts drawn alike (one key) whose middles fall in one cell of
 * the tree's root space, each part's vertices carried into that space. No GL and no game state: run off the render
 * thread.
 */
final class StaticBatchCombine {

    /**
     * The side of the cells of the root's space parts are grouped by, by their middles, in blocks: small enough to be
     * culled and re-indexed cheaply. A block's box reaches past its cell by its parts' size.
     */
    static final float CELL = 16f;

    /** The most vertices one block holds; a cell with more is cut in several. */
    static final int MAX_VERTICES = 65536;

    private StaticBatchCombine() {}

    /**
     * One part: a section of a mesh, where it stands in the root space, and the key of how it is drawn.
     *
     * @param toRoot its object's matrix relative to the tree's root
     */
    record Part(Mesh mesh, int section, Matrix4fc toRoot, int key) {

        SubMesh submesh() {
            return mesh.submesh(section);
        }

        /** Its triangles at a block's level: at its own coarsest past that. */
        private int[] indices(int level) {
            return mesh.indices(Math.min(level, mesh.lodCount()), section);
        }

        /** How far it is off at a block's level, in the root's space. */
        private float error(int level) {
            int own = Math.min(level, mesh.lodCount());
            if (own == 0) {
                return 0f;
            }
            Vector3f scale = toRoot.getScale(new Vector3f());
            return mesh.lod(own).error() * Math.max(scale.x, Math.max(scale.y, scale.z));
        }
    }

    /**
     * One merged mesh of one key, with the parts' levels merged into its own. {@code parts} are indices into the parts
     * merged, in the order their triangles are in the mesh; {@code firstIndex} and {@code indexCount} say where each
     * one's are, for each level. {@code box} is min xyz, max xyz in the root space.
     */
    record Block(int key, Mesh mesh, int[] parts, int[][] firstIndex, int[][] indexCount, float[] box) {}

    private record Cell(int key, int x, int y, int z) {}

    /** The blocks of {@code parts}; a part left in no block (alone in its cell) is not merged. */
    static List<Block> combine(List<Part> parts) {
        Map<Cell, List<Integer>> cells = new LinkedHashMap<>();
        Vector3f middle = new Vector3f();
        for (int i = 0; i < parts.size(); i++) {
            Part part = parts.get(i);
            if (part.submesh().vertexCount() == 0 || part.submesh().indices().length == 0) {
                continue;
            }
            middleOf(part, middle);
            Cell cell = new Cell(part.key(), (int) Math.floor(middle.x / CELL), (int) Math.floor(middle.y / CELL), (int)
                    Math.floor(middle.z / CELL));
            cells.computeIfAbsent(cell, c -> new ArrayList<>()).add(i);
        }
        List<Block> blocks = new ArrayList<>();
        List<List<Integer>> runs = new ArrayList<>();
        List<Integer> sizes = new ArrayList<>();
        for (Map.Entry<Cell, List<Integer>> cell : cells.entrySet()) {
            runs.clear();
            sizes.clear();
            // each part into the first run it fits in: one too big for the run before it does not leave that alone
            for (int i : cell.getValue()) {
                int count = parts.get(i).submesh().vertexCount();
                int r = 0;
                while (r < runs.size() && sizes.get(r) + count > MAX_VERTICES) {
                    r++;
                }
                if (r == runs.size()) {
                    runs.add(new ArrayList<>());
                    sizes.add(0);
                }
                runs.get(r).add(i);
                sizes.set(r, sizes.get(r) + count);
            }
            for (List<Integer> run : runs) {
                addBlock(blocks, cell.getKey().key(), parts, run);
            }
        }
        return blocks;
    }

    /**
     * The block's mesh drawing only the parts {@code drawn} says (by position in {@link Block#parts}), sharing its
     * vertices: the block itself when all are, null when none is.
     */
    @Nullable
    static Mesh only(Block block, boolean[] drawn) {
        int kept = 0;
        for (boolean one : drawn) {
            kept += one ? 1 : 0;
        }
        if (kept == block.parts().length) {
            return block.mesh();
        }
        if (kept == 0) {
            return null;
        }
        Mesh all = block.mesh();
        MeshLod[] lods = new MeshLod[all.lodCount()];
        for (int level = 1; level <= lods.length; level++) {
            lods[level - 1] = new MeshLod(
                    new int[][] {chosen(block, level, drawn)}, all.lod(level).error());
        }
        SubMesh some = all.submesh(0).withIndices(chosen(block, 0, drawn));
        return new Mesh(all.name(), new String[0], new Matrix4f[0], new SubMesh[] {some}, lods);
    }

    private static int[] chosen(Block block, int level, boolean[] drawn) {
        int[] first = block.firstIndex()[level], count = block.indexCount()[level];
        int indices = 0;
        for (int i = 0; i < drawn.length; i++) {
            indices += drawn[i] ? count[i] : 0;
        }
        int[] chosen = new int[indices];
        int at = 0;
        for (int i = 0; i < drawn.length; i++) {
            if (drawn[i]) {
                System.arraycopy(block.mesh().indices(level, 0), first[i], chosen, at, count[i]);
                at += count[i];
            }
        }
        return chosen;
    }

    private static void addBlock(List<Block> blocks, int key, List<Part> parts, List<Integer> run) {
        // one part alone draws as itself: merging it would only copy it
        if (run.size() >= 2) {
            blocks.add(merge(key, parts, run));
        }
    }

    private static Block merge(int key, List<Part> parts, List<Integer> run) {
        int vertices = 0, levels = 0;
        boolean colored = false;
        for (int i : run) {
            SubMesh submesh = parts.get(i).submesh();
            vertices += submesh.vertexCount();
            levels = Math.max(levels, parts.get(i).mesh().lodCount());
            colored |= submesh.colors() != null;
        }
        float[] positions = new float[vertices * 3];
        float[] normals = new float[vertices * 3];
        float[] uv0 = new float[vertices * 2];
        byte[] colors = colored ? new byte[vertices * 4] : null;
        int[] order = new int[run.size()];
        int[] firstVertex = new int[run.size()];
        float[] box = {
            Float.POSITIVE_INFINITY,
            Float.POSITIVE_INFINITY,
            Float.POSITIVE_INFINITY,
            Float.NEGATIVE_INFINITY,
            Float.NEGATIVE_INFINITY,
            Float.NEGATIVE_INFINITY
        };
        Vector3f v = new Vector3f();
        Matrix3f normalMatrix = new Matrix3f();
        int vertex = 0;
        for (int k = 0; k < run.size(); k++) {
            Part part = parts.get(run.get(k));
            SubMesh submesh = part.submesh();
            Matrix4fc toRoot = part.toRoot();
            toRoot.normal(normalMatrix);
            int count = submesh.vertexCount();
            float[] p = submesh.positions(), n = submesh.normals();
            for (int i = 0; i < count; i++) {
                toRoot.transformPosition(p[i * 3], p[i * 3 + 1], p[i * 3 + 2], v);
                int at = (vertex + i) * 3;
                positions[at] = v.x;
                positions[at + 1] = v.y;
                positions[at + 2] = v.z;
                box[0] = Math.min(box[0], v.x);
                box[1] = Math.min(box[1], v.y);
                box[2] = Math.min(box[2], v.z);
                box[3] = Math.max(box[3], v.x);
                box[4] = Math.max(box[4], v.y);
                box[5] = Math.max(box[5], v.z);
                normalMatrix.transform(n[i * 3], n[i * 3 + 1], n[i * 3 + 2], v);
                float length = v.length();
                if (length > 1e-12f) {
                    v.div(length);
                }
                normals[at] = v.x;
                normals[at + 1] = v.y;
                normals[at + 2] = v.z;
            }
            System.arraycopy(submesh.uv0(), 0, uv0, vertex * 2, count * 2);
            if (colors != null) {
                if (submesh.colors() != null) {
                    System.arraycopy(submesh.colors(), 0, colors, vertex * 4, count * 4);
                } else {
                    // a part without vertex colours draws as if they were white
                    Arrays.fill(colors, vertex * 4, (vertex + count) * 4, (byte) 0xFF);
                }
            }
            order[k] = run.get(k);
            firstVertex[k] = vertex;
            vertex += count;
        }
        List<int[]> firstIndex = new ArrayList<>(), indexCount = new ArrayList<>();
        int[] merged = indices(parts, run, firstVertex, 0, firstIndex, indexCount);
        List<MeshLod> lods = new ArrayList<>();
        int last = merged.length;
        for (int level = 1; level <= levels; level++) {
            int total = 0;
            float error = 0f;
            for (int i : run) {
                total += parts.get(i).indices(level).length;
                error = Math.max(error, parts.get(i).error(level));
            }
            // few of its parts have levels: another list of them all would save nothing
            if (total <= last * MeshReduction.WORTH) {
                int[] coarser = indices(parts, run, firstVertex, level, firstIndex, indexCount);
                lods.add(new MeshLod(new int[][] {coarser}, error));
                last = total;
            }
        }
        SubMesh submesh = new SubMesh(0, positions, normals, uv0, colors, null, null, merged);
        Mesh mesh = new Mesh(
                "static_batch", new String[0], new Matrix4f[0], new SubMesh[] {submesh}, lods.toArray(new MeshLod[0]));
        return new Block(key, mesh, order, firstIndex.toArray(new int[0][]), indexCount.toArray(new int[0][]), box);
    }

    /** The run's triangles at one level, one part's after another's; where each one's are goes on to the two lists. */
    private static int[] indices(
            List<Part> parts,
            List<Integer> run,
            int[] firstVertex,
            int level,
            List<int[]> firstIndex,
            List<int[]> indexCount) {
        int[] first = new int[run.size()], count = new int[run.size()];
        int total = 0;
        for (int k = 0; k < first.length; k++) {
            first[k] = total;
            count[k] = parts.get(run.get(k)).indices(level).length;
            total += count[k];
        }
        firstIndex.add(first);
        indexCount.add(count);
        int[] merged = new int[total];
        for (int k = 0, index = 0; k < first.length; k++) {
            Part part = parts.get(run.get(k));
            int[] own = part.indices(level);
            // a mirrored part's triangles turn the other way once in the root space: flipped back so its front is still
            // the side drawn
            boolean mirrored = part.toRoot().determinant3x3() < 0f;
            for (int t = 0; t + 2 < own.length; t += 3) {
                merged[index++] = own[t] + firstVertex[k];
                merged[index++] = own[mirrored ? t + 2 : t + 1] + firstVertex[k];
                merged[index++] = own[mirrored ? t + 1 : t + 2] + firstVertex[k];
            }
        }
        return merged;
    }

    /** The middle of the part's box once in the root space. */
    private static void middleOf(Part part, Vector3f into) {
        float[] p = part.submesh().positions();
        float minX = Float.POSITIVE_INFINITY, minY = Float.POSITIVE_INFINITY, minZ = Float.POSITIVE_INFINITY;
        float maxX = Float.NEGATIVE_INFINITY, maxY = Float.NEGATIVE_INFINITY, maxZ = Float.NEGATIVE_INFINITY;
        for (int i = 0; i < p.length; i += 3) {
            minX = Math.min(minX, p[i]);
            minY = Math.min(minY, p[i + 1]);
            minZ = Math.min(minZ, p[i + 2]);
            maxX = Math.max(maxX, p[i]);
            maxY = Math.max(maxY, p[i + 1]);
            maxZ = Math.max(maxZ, p[i + 2]);
        }
        part.toRoot().transformPosition((minX + maxX) / 2, (minY + maxY) / 2, (minZ + maxZ) / 2, into);
    }
}
