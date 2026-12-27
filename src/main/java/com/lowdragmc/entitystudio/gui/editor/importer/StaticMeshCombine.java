package com.lowdragmc.entitystudio.gui.editor.importer;

import com.lowdragmc.entitystudio.core.io.AssetNames;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.mesh.MeshLod;
import com.lowdragmc.entitystudio.core.mesh.MeshReduction;
import com.lowdragmc.entitystudio.core.mesh.MorphTarget;
import com.lowdragmc.entitystudio.core.mesh.SubMesh;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;

/**
 * Meshes merged as {@link ImportSettings#combineMeshes} says: Unreal's Combine Static Meshes, and by group.
 *
 * <p>A static mesh has no joint table, and its vertices are already in model space, as the importer baked each node's
 * transform in. A mesh hung under a joint is a one-joint skin following that joint, its vertices in model space at the
 * bind pose. Either way merging is concatenation: a submesh per material, in order of first use, each piece's indices
 * moved past the vertices before it. Meshes on one joint merge only with each other, keeping the joint, so what moves
 * with a bone still does.
 *
 * <p>A merged mesh is named after what it merges: by group, its group's node; all on one joint, the joint; every static
 * mesh, or a group under no node, its first part, as Unreal's is. All come from the file's contents, so the import
 * dialog (converting the picked file) and the cache (converting the library's renamed copy) agree on them, as they
 * would not on a name made from the file's. A group merged by group is in the group its node was in.
 *
 * <p>A mesh with shapes stays apart: shapes are driven by name, so two meshes' {@code Smile} merged would become one
 * control moving both, and a shapeless part merged with them would carry their deltas for nothing. So does a mesh
 * weighted to more than one joint: a skin's.
 *
 * <p>What is picked ({@link ImportSelection}) plays no part: a merged mesh is one row of what the file holds, picked
 * or left out whole, so which parts it holds and its name do not change with the ticks.
 */
final class StaticMeshCombine {
    private StaticMeshCombine() {}

    /** Which meshes merge with which: the group they are under ({@link MeshGroup#TOP} for all), and the joint. */
    private record Bin(int group, @Nullable String joint, @Nullable Matrix4f inverseBind) {}

    /** All the static meshes of {@link CombineMeshes#ALL}, whatever group they are in. */
    private static final int EVERY_GROUP = Integer.MIN_VALUE;

    /** {@code result} with its meshes merged as {@code mode} says; as it was when nothing merges. */
    static ImportResult combine(ImportResult result, CombineMeshes mode) {
        if (mode == CombineMeshes.NONE) {
            return result;
        }
        Map<Bin, List<Mesh>> bins = new LinkedHashMap<>();
        for (Mesh mesh : result.meshes()) {
            Bin bin = binOf(mesh, mode, result);
            if (bin != null) {
                bins.computeIfAbsent(bin, b -> new ArrayList<>()).add(mesh);
            }
        }
        bins.values().removeIf(members -> members.size() < 2);
        if (bins.isEmpty()) {
            return result;
        }

        Map<Mesh, List<Mesh>> mergedAt = new IdentityHashMap<>();
        Set<Mesh> merged = Collections.newSetFromMap(new IdentityHashMap<>());
        for (List<Mesh> members : bins.values()) {
            mergedAt.put(members.getFirst(), members);
            merged.addAll(members);
        }
        // names stay free of every mesh left as it was, whatever the letters' case: on Windows two files differing in
        // case only are one
        Set<String> taken = new HashSet<>();
        for (Mesh mesh : result.meshes()) {
            if (!merged.contains(mesh)) {
                taken.add(mesh.name().toLowerCase(Locale.ROOT));
            }
        }

        List<Mesh> meshes = new ArrayList<>();
        Map<String, List<String>> meshMaterials = new LinkedHashMap<>();
        Map<String, MeshGroup> meshGroups = new LinkedHashMap<>();
        int count = 0;
        for (Mesh mesh : result.meshes()) {
            List<Mesh> members = mergedAt.get(mesh);
            if (members != null) {
                MeshGroup group = result.groupOf(mesh.name());
                String name = free(nameFor(mode, group, mesh), taken);
                List<Integer> levels = levelsWorth(members);
                Map<String, List<Piece>> byMaterial = byMaterial(
                        levels.isEmpty() ? members.stream().map(Mesh::finest).toList() : members,
                        result.meshMaterials());
                Mesh combined = merge(name, mesh, byMaterial, levels);
                meshes.add(combined);
                meshMaterials.put(name, List.copyOf(byMaterial.keySet()));
                if (mode == CombineMeshes.BY_GROUP && group.outer() != null) {
                    meshGroups.put(name, group.outer());
                }
                count += members.size();
            } else if (!merged.contains(mesh)) {
                meshes.add(mesh);
                meshMaterials.put(mesh.name(), result.meshMaterials().getOrDefault(mesh.name(), List.of()));
                MeshGroup group = result.meshGroups().get(mesh.name());
                if (group != null) {
                    meshGroups.put(mesh.name(), group);
                }
            }
        }
        List<ImportIssue> issues = new ArrayList<>(result.issues());
        issues.add(ImportIssue.info(
                "meshes_combined", count + " meshes were combined into " + bins.size() + " mesh(es)."));
        return new ImportResult(
                result.skeleton(),
                meshes,
                result.materials(),
                result.textures(),
                result.clips(),
                meshMaterials,
                issues,
                result.physics(),
                meshGroups);
    }

    /** Which meshes {@code mesh} merges with, or null when it stays as it is. */
    @Nullable
    private static Bin binOf(Mesh mesh, CombineMeshes mode, ImportResult result) {
        if (mesh.skinJointCount() > 1) {
            return null;
        }
        for (int i = 0; i < mesh.submeshCount(); i++) {
            SubMesh piece = mesh.submesh(i);
            // a piece of a jointed mesh that is not weighted to the joint: what draws it is not this class's to say
            if (piece.morphTargets().length > 0 || piece.isSkinned() != mesh.isSkinned()) {
                return null;
            }
        }
        int group = mode == CombineMeshes.BY_GROUP ? result.groupOf(mesh.name()).node() : EVERY_GROUP;
        return mesh.skinJointCount() == 0
                ? new Bin(group, null, null)
                : new Bin(group, mesh.skinJointName(0), mesh.inverseBind(0));
    }

    /**
     * A group's merged mesh takes the group's name; all the static meshes, or those under no node, their first part's,
     * as Unreal names them; all those on one joint, the joint's.
     */
    private static String nameFor(CombineMeshes mode, MeshGroup group, Mesh first) {
        if (mode == CombineMeshes.BY_GROUP && group.node() != MeshGroup.TOP) {
            return group.name();
        }
        if (mode == CombineMeshes.ALL && first.skinJointCount() == 1) {
            return first.skinJointName(0);
        }
        return first.name();
    }

    /** {@code wanted} as a file name, or with the first number after it no other mesh has. */
    private static String free(String wanted, Set<String> taken) {
        String base = AssetNames.fileSafe(wanted);
        if (base.isBlank()) {
            base = "mesh";
        }
        String name = base;
        for (int n = 2; !taken.add(name.toLowerCase(Locale.ROOT)); n++) {
            name = base + "_" + n;
        }
        return name;
    }

    /** A submesh of a mesh to be merged. */
    private record Piece(Mesh mesh, int section) {

        SubMesh submesh() {
            return mesh.submesh(section);
        }

        /** Its triangles at a level of the merged mesh: at its own coarsest past that. */
        int[] indices(int level) {
            return mesh.indices(Math.min(level, mesh.lodCount()), section);
        }

        float error(int level) {
            int own = Math.min(level, mesh.lodCount());
            return own == 0 ? 0f : mesh.lod(own).error();
        }
    }

    /** The members' pieces by the material filling their slot, in order of first use. */
    private static Map<String, List<Piece>> byMaterial(List<Mesh> members, Map<String, List<String>> materials) {
        Map<String, List<Piece>> byMaterial = new LinkedHashMap<>();
        for (Mesh mesh : members) {
            for (int i = 0; i < mesh.submeshCount(); i++) {
                byMaterial
                        .computeIfAbsent(materialOf(mesh, i, materials), m -> new ArrayList<>())
                        .add(new Piece(mesh, i));
            }
        }
        return byMaterial;
    }

    /** The material filling a submesh's slot; a slot the file leaves unfilled is one material too, the empty one. */
    static String materialOf(Mesh mesh, int section, Map<String, List<String>> materials) {
        List<String> slots = materials.getOrDefault(mesh.name(), List.of());
        int slot = mesh.submesh(section).materialSlot();
        return slot < slots.size() ? slots.get(slot) : "";
    }

    /**
     * The members' levels of detail that take enough off all of them together. None does when few of them have any: a
     * statue's on a large ground would keep the ground whole, where the two of them merged can be given levels.
     */
    private static List<Integer> levelsWorth(List<Mesh> members) {
        List<Integer> worth = new ArrayList<>();
        int levels = members.stream().mapToInt(Mesh::lodCount).max().orElse(0);
        long last = 0;
        for (int level = 0; level <= levels; level++) {
            long triangles = 0;
            for (Mesh mesh : members) {
                triangles += mesh.triangleCount(Math.min(level, mesh.lodCount()));
            }
            if (level == 0) {
                last = triangles;
            } else if (triangles <= last * MeshReduction.WORTH) {
                worth.add(level);
                last = triangles;
            }
        }
        return worth;
    }

    /**
     * One mesh of {@code byMaterial}'s pieces, on {@code first}'s joint if it has one, with those of their levels of
     * detail {@code levels} says.
     */
    private static Mesh merge(String name, Mesh first, Map<String, List<Piece>> byMaterial, List<Integer> levels) {
        List<List<Piece>> slots = List.copyOf(byMaterial.values());
        SubMesh[] submeshes = new SubMesh[slots.size()];
        for (int slot = 0; slot < submeshes.length; slot++) {
            List<SubMesh> pieces = slots.get(slot).stream().map(Piece::submesh).toList();
            submeshes[slot] = joined(slot, pieces, indices(slots.get(slot), 0), new MorphTarget[0]);
        }
        MeshLod[] lods = new MeshLod[levels.size()];
        for (int made = 0; made < lods.length; made++) {
            int level = levels.get(made);
            int[][] indices = new int[submeshes.length][];
            float error = 0f;
            for (int slot = 0; slot < submeshes.length; slot++) {
                indices[slot] = indices(slots.get(slot), level);
                for (Piece piece : slots.get(slot)) {
                    error = Math.max(error, piece.error(level));
                }
            }
            lods[made] = new MeshLod(indices, error);
        }
        return first.skinJointCount() == 0
                ? new Mesh(name, new String[0], new Matrix4f[0], submeshes, lods)
                : new Mesh(
                        name,
                        new String[] {first.skinJointName(0)},
                        new Matrix4f[] {new Matrix4f(first.inverseBind(0))},
                        submeshes,
                        lods);
    }

    /** The pieces' triangles at one level, one piece's after another's, each moved past the vertices before its own. */
    private static int[] indices(List<Piece> pieces, int level) {
        int count = 0;
        for (Piece piece : pieces) {
            count += piece.indices(level).length;
        }
        int[] merged = new int[count];
        int vertex = 0;
        int index = 0;
        for (Piece piece : pieces) {
            for (int i : piece.indices(level)) {
                merged[index++] = i + vertex;
            }
            vertex += piece.submesh().vertexCount();
        }
        return merged;
    }

    /**
     * The vertices of all of {@code pieces}, one piece's after another's, under {@code indices}. All of them are
     * weighted to joints of one table, or none is.
     */
    static SubMesh joined(int slot, List<SubMesh> pieces, int[] indices, MorphTarget[] morphTargets) {
        if (pieces.size() == 1) {
            SubMesh only = pieces.getFirst();
            return new SubMesh(
                    slot,
                    only.positions(),
                    only.normals(),
                    only.uv0(),
                    only.colors(),
                    only.joints(),
                    only.weights(),
                    indices,
                    morphTargets);
        }
        int vertices = 0;
        boolean colored = false;
        for (SubMesh piece : pieces) {
            vertices += piece.vertexCount();
            colored |= piece.colors() != null;
        }
        boolean skinned = pieces.getFirst().isSkinned();
        float[] positions = new float[vertices * 3];
        float[] normals = new float[vertices * 3];
        float[] uv0 = new float[vertices * 2];
        byte[] colors = colored ? new byte[vertices * 4] : null;
        byte[] joints = skinned ? new byte[vertices * 4] : null;
        float[] weights = skinned ? new float[vertices * 4] : null;
        int vertex = 0;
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
            if (skinned) {
                System.arraycopy(piece.joints(), 0, joints, vertex * 4, count * 4);
                System.arraycopy(piece.weights(), 0, weights, vertex * 4, count * 4);
            }
            vertex += count;
        }
        return new SubMesh(slot, positions, normals, uv0, colors, joints, weights, indices, morphTargets);
    }
}
