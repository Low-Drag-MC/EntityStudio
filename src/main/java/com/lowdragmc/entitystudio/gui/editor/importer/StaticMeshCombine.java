package com.lowdragmc.entitystudio.gui.editor.importer;

import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.mesh.SubMesh;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.joml.Matrix4f;

/**
 * Every mesh no joint moves, merged into one: {@link ImportSettings#combineStaticMeshes}, Unreal's Combine Static
 * Meshes.
 *
 * <p>Such a mesh has no joint table: it is not skinned, and does not hang under a joint (that one is a one-joint skin
 * following its joint). Its vertices are already in model space, as the importer baked each node's transform in, so
 * merging is concatenation: a submesh per material, in order of first use, each piece's indices moved past the
 * vertices before it.
 *
 * <p>The merged mesh takes the name of its first part, as Unreal's does: a name from the file's contents, so the import
 * dialog (converting the picked file) and the cache (converting the library's renamed copy) agree on it, as they would
 * not on one made from the file's name.
 *
 * <p>A mesh with shapes stays apart: shapes are driven by name, so two meshes' {@code Smile} merged would become one
 * control moving both, and a shapeless part merged with them would carry their deltas for nothing.
 *
 * <p>What is picked ({@link ImportSelection}) plays no part: the merged mesh is one row of what the file holds, picked
 * or left out whole. Were a part left out kept apart, which parts merge would follow the ticks, while the rows are
 * listed once: a part ticked back after listing would be written inside a mesh, an unticked one maybe, and the merged
 * mesh's name would change with what is ticked, breaking what refers to it.
 */
final class StaticMeshCombine {
    private StaticMeshCombine() {}

    /** {@code result} with its static meshes merged into one, or as it was with fewer than two. */
    static ImportResult combine(ImportResult result) {
        Set<Mesh> merged = Collections.newSetFromMap(new IdentityHashMap<>());
        Mesh first = null;
        for (Mesh mesh : result.meshes()) {
            if (combinable(mesh)) {
                merged.add(mesh);
                first = first == null ? mesh : first;
            }
        }
        if (merged.size() < 2) {
            return result;
        }
        Map<String, List<SubMesh>> byMaterial = new LinkedHashMap<>();
        for (Mesh mesh : result.meshes()) {
            if (!merged.contains(mesh)) {
                continue;
            }
            List<String> slots = result.meshMaterials().getOrDefault(mesh.name(), List.of());
            for (int i = 0; i < mesh.submeshCount(); i++) {
                SubMesh piece = mesh.submesh(i);
                // a slot the file leaves unfilled is one material too: the empty one
                String material = piece.materialSlot() < slots.size() ? slots.get(piece.materialSlot()) : "";
                byMaterial.computeIfAbsent(material, m -> new ArrayList<>()).add(piece);
            }
        }
        SubMesh[] submeshes = new SubMesh[byMaterial.size()];
        int slot = 0;
        for (List<SubMesh> pieces : byMaterial.values()) {
            submeshes[slot] = concatenate(slot, pieces);
            slot++;
        }
        Mesh combined = new Mesh(first.name(), new String[0], new Matrix4f[0], submeshes);

        List<Mesh> meshes = new ArrayList<>();
        Map<String, List<String>> meshMaterials = new LinkedHashMap<>();
        for (Mesh mesh : result.meshes()) {
            if (mesh == first) {
                meshes.add(combined);
                meshMaterials.put(combined.name(), List.copyOf(byMaterial.keySet()));
            } else if (!merged.contains(mesh)) {
                meshes.add(mesh);
                meshMaterials.put(mesh.name(), result.meshMaterials().getOrDefault(mesh.name(), List.of()));
            }
        }
        List<ImportIssue> issues = new ArrayList<>(result.issues());
        issues.add(ImportIssue.info(
                "static_meshes_combined",
                merged.size() + " static meshes were combined into '" + combined.name() + "'."));
        return new ImportResult(
                result.skeleton(),
                meshes,
                result.materials(),
                result.textures(),
                result.clips(),
                meshMaterials,
                issues,
                result.physics());
    }

    private static boolean combinable(Mesh mesh) {
        if (mesh.skinJointCount() > 0) {
            return false;
        }
        for (int i = 0; i < mesh.submeshCount(); i++) {
            if (mesh.submesh(i).morphTargets().length > 0) {
                return false;
            }
        }
        return true;
    }

    private static SubMesh concatenate(int slot, List<SubMesh> pieces) {
        if (pieces.size() == 1) {
            SubMesh only = pieces.getFirst();
            return new SubMesh(
                    slot, only.positions(), only.normals(), only.uv0(), only.colors(), null, null, only.indices());
        }
        int vertices = 0;
        int indices = 0;
        boolean colored = false;
        for (SubMesh piece : pieces) {
            vertices += piece.vertexCount();
            indices += piece.indices().length;
            colored |= piece.colors() != null;
        }
        float[] positions = new float[vertices * 3];
        float[] normals = new float[vertices * 3];
        float[] uv0 = new float[vertices * 2];
        byte[] colors = colored ? new byte[vertices * 4] : null;
        int[] merged = new int[indices];
        int vertex = 0;
        int index = 0;
        for (SubMesh piece : pieces) {
            int count = piece.vertexCount();
            System.arraycopy(piece.positions(), 0, positions, vertex * 3, count * 3);
            System.arraycopy(piece.normals(), 0, normals, vertex * 3, count * 3);
            System.arraycopy(piece.uv0(), 0, uv0, vertex * 2, count * 2);
            if (colors != null) {
                if (piece.colors() != null) {
                    System.arraycopy(piece.colors(), 0, colors, vertex * 4, count * 4);
                } else {
                    // a part without vertex colours draws as if they were white
                    Arrays.fill(colors, vertex * 4, (vertex + count) * 4, (byte) 0xFF);
                }
            }
            for (int i : piece.indices()) {
                merged[index++] = i + vertex;
            }
            vertex += count;
        }
        return new SubMesh(slot, positions, normals, uv0, colors, null, null, merged);
    }
}
