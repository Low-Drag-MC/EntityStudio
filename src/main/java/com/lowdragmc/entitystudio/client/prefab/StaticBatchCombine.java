package com.lowdragmc.entitystudio.client.prefab;

import com.lowdragmc.entitystudio.core.mesh.Mesh;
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
    record Part(SubMesh submesh, Matrix4fc toRoot, int key) {}

    /**
     * One merged mesh of one key. {@code parts} are indices into the parts merged, in the order their triangles are in
     * the mesh; {@code firstIndex} and {@code indexCount} say where each one's are. {@code box} is min xyz, max xyz in
     * the root space.
     */
    record Block(int key, Mesh mesh, int[] parts, int[] firstIndex, int[] indexCount, float[] box) {}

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
        int indices = 0, kept = 0;
        for (int i = 0; i < block.parts().length; i++) {
            if (drawn[i]) {
                indices += block.indexCount()[i];
                kept++;
            }
        }
        if (kept == block.parts().length) {
            return block.mesh();
        }
        if (kept == 0) {
            return null;
        }
        SubMesh all = block.mesh().submesh(0);
        int[] from = all.indices();
        int[] chosen = new int[indices];
        int at = 0;
        for (int i = 0; i < block.parts().length; i++) {
            if (drawn[i]) {
                System.arraycopy(from, block.firstIndex()[i], chosen, at, block.indexCount()[i]);
                at += block.indexCount()[i];
            }
        }
        SubMesh some = new SubMesh(0, all.positions(), all.normals(), all.uv0(), all.colors(), null, null, chosen);
        return new Mesh(block.mesh().name(), new String[0], new Matrix4f[0], new SubMesh[] {some});
    }

    private static void addBlock(List<Block> blocks, int key, List<Part> parts, List<Integer> run) {
        // one part alone draws as itself: merging it would only copy it
        if (run.size() >= 2) {
            blocks.add(merge(key, parts, run));
        }
    }

    private static Block merge(int key, List<Part> parts, List<Integer> run) {
        int vertices = 0, indices = 0;
        boolean colored = false;
        for (int i : run) {
            SubMesh submesh = parts.get(i).submesh();
            vertices += submesh.vertexCount();
            indices += submesh.indices().length;
            colored |= submesh.colors() != null;
        }
        float[] positions = new float[vertices * 3];
        float[] normals = new float[vertices * 3];
        float[] uv0 = new float[vertices * 2];
        byte[] colors = colored ? new byte[vertices * 4] : null;
        int[] merged = new int[indices];
        int[] order = new int[run.size()];
        int[] firstIndex = new int[run.size()];
        int[] indexCount = new int[run.size()];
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
        int vertex = 0, index = 0;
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
            // a mirrored part's triangles turn the other way once in the root space: flipped back so its front is still
            // the side drawn
            boolean mirrored = toRoot.determinant3x3() < 0f;
            int[] own = submesh.indices();
            order[k] = run.get(k);
            firstIndex[k] = index;
            indexCount[k] = own.length;
            for (int t = 0; t + 2 < own.length; t += 3) {
                merged[index++] = own[t] + vertex;
                merged[index++] = own[mirrored ? t + 2 : t + 1] + vertex;
                merged[index++] = own[mirrored ? t + 1 : t + 2] + vertex;
            }
            vertex += count;
        }
        SubMesh submesh = new SubMesh(0, positions, normals, uv0, colors, null, null, merged);
        Mesh mesh = new Mesh("static_batch", new String[0], new Matrix4f[0], new SubMesh[] {submesh});
        return new Block(key, mesh, order, firstIndex, indexCount, box);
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
