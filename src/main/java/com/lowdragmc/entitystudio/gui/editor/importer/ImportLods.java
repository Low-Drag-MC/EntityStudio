package com.lowdragmc.entitystudio.gui.editor.importer;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.mesh.MeshLod;
import com.lowdragmc.entitystudio.core.mesh.MeshReduction;
import com.lowdragmc.entitystudio.core.mesh.MorphTarget;
import com.lowdragmc.entitystudio.core.mesh.SubMesh;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;

/**
 * The coarser levels of detail an import gives its meshes when asked ({@link ImportSettings#generateLods}, doc 99 §2.2):
 * those the file has, as meshes named {@code Statue_LOD1}, {@code Statue_LOD2} beside {@code Statue} or
 * {@code Statue_LOD0} (the names a modelling tool shows, so a node's before its mesh's), then as many made from the mesh
 * ({@link MeshReduction}) as it is short of {@link MeshReduction#LEVELS}.
 *
 * <p>A level lies over its mesh's own vertices ({@link MeshLod}): one the file has brings its vertices with it, added
 * behind the mesh's.
 */
final class ImportLods {
    private ImportLods() {}

    /** {@code Statue_LOD1}; and {@code Statue_LOD1.001}, as Blender names a copy of it, the level of {@code Statue.001}. */
    private static final Pattern LEVEL_NAME = Pattern.compile("(?i)^(.+)_LOD(\\d)(\\.\\d+)?$");

    /**
     * How large on the screen, in pixels from end to end, a mesh is where its own level 1 takes over; half that for level
     * 2, and so on. How different an author's level looks is the author's choice, so it is not measured.
     */
    private static final double FIRST_LEVEL_SIZE = 540;

    /** What a mesh's name says: which level of what, 0 for the mesh itself; -1 for a name that says nothing of levels. */
    private record Named(String stem, int level) {

        static Named of(String name) {
            Matcher matcher = LEVEL_NAME.matcher(name);
            if (!matcher.matches()) {
                return new Named(name.toLowerCase(Locale.ROOT), -1);
            }
            String copy = matcher.group(3) == null ? "" : matcher.group(3);
            return new Named((matcher.group(1) + copy).toLowerCase(Locale.ROOT), Integer.parseInt(matcher.group(2)));
        }
    }

    // ---- the levels a file has

    /**
     * {@code result} with each mesh that is another's level taken into that one. One that cannot be stays a mesh of its
     * own, as it is without the setting, and the report says why.
     */
    static ImportResult takeAuthored(ImportResult result) {
        // a mesh's own name only where no node's says it: copies in a modelling tool share the first one's
        Map<String, List<Mesh>> byNode = new HashMap<>(), byName = new HashMap<>();
        Map<Mesh, Named> levels = new IdentityHashMap<>();
        for (Mesh mesh : result.meshes()) {
            Named own = Named.of(mesh.name());
            Named node = Named.of(result.meshNodes().getOrDefault(mesh.name(), mesh.name()));
            Named said = node.level() < 0 && own.level() > 0 ? own : node;
            if (said.level() > 0) {
                levels.put(mesh, said);
            } else {
                byNode.computeIfAbsent(node.stem(), stem -> new ArrayList<>()).add(mesh);
                byName.computeIfAbsent(own.stem(), stem -> new ArrayList<>()).add(mesh);
            }
        }
        if (levels.isEmpty()) {
            return result;
        }
        List<ImportIssue> issues = new ArrayList<>(result.issues());
        Map<Mesh, TreeMap<Integer, Mesh>> levelsOf = new IdentityHashMap<>();
        for (Mesh mesh : result.meshes()) {
            Named named = levels.get(mesh);
            if (named == null) {
                continue;
            }
            List<Mesh> ofThatName = byNode.getOrDefault(named.stem(), byName.getOrDefault(named.stem(), List.of()));
            Mesh of = meshFor(mesh, ofThatName, result);
            if (of == null) {
                issues.add(left(mesh, "the file has no mesh, or more than one, that name makes it a level of"));
                continue;
            }
            Mesh other = levelsOf.computeIfAbsent(of, key -> new TreeMap<>()).putIfAbsent(named.level(), mesh);
            if (other != null) {
                issues.add(left(mesh, "'" + other.name() + "' is that level of '" + of.name() + "'"));
            }
        }
        Set<Mesh> taken = Collections.newSetFromMap(new IdentityHashMap<>());
        List<Mesh> meshes = new ArrayList<>();
        for (Mesh mesh : result.meshes()) {
            TreeMap<Integer, Mesh> own = levelsOf.get(mesh);
            meshes.add(own == null ? mesh : withLevels(mesh, own, result.meshMaterials(), taken, issues));
        }
        meshes.removeAll(taken);
        return result.withMeshes(meshes).withIssues(issues);
    }

    private static ImportIssue left(Mesh mesh, String why) {
        return ImportIssue.warning(
                "lod_not_taken",
                "'" + mesh.name() + "' is named as a level of detail and stays a mesh of its own: " + why + ".");
    }

    /** The one of {@code named} beside {@code level}, or the only one there is; null when that is not one mesh. */
    @Nullable
    private static Mesh meshFor(Mesh level, List<Mesh> named, ImportResult result) {
        MeshGroup group = result.groupOf(level.name());
        List<Mesh> beside = named.stream()
                .filter(mesh -> result.groupOf(mesh.name()).node() == group.node())
                .toList();
        List<Mesh> from = beside.isEmpty() ? named : beside;
        return from.size() == 1 ? from.getFirst() : null;
    }

    /** @param taken the levels it has now are added here */
    private static Mesh withLevels(
            Mesh mesh,
            TreeMap<Integer, Mesh> levels,
            Map<String, List<String>> materials,
            Set<Mesh> taken,
            List<ImportIssue> issues) {
        List<List<SubMesh>> pieces = new ArrayList<>();
        int[] vertices = new int[mesh.submeshCount()];
        for (int s = 0; s < vertices.length; s++) {
            pieces.add(new ArrayList<>(List.of(mesh.submesh(s))));
            vertices[s] = mesh.submesh(s).vertexCount();
        }
        List<MeshLod> lods = new ArrayList<>();
        int triangles = mesh.triangleCount(0);
        for (Map.Entry<Integer, Mesh> entry : levels.entrySet()) {
            Mesh level = entry.getValue();
            int[] into = new int[level.submeshCount()];
            byte[] joints = new byte[level.skinJointCount()];
            String problem = level.triangleCount(0) >= triangles
                    ? "it has no fewer triangles than what it would be drawn in place of"
                    : misfit(mesh, level, materials, into, joints);
            if (problem != null) {
                issues.add(left(level, problem));
                continue;
            }
            IntArrayList[] indices = new IntArrayList[vertices.length];
            for (int s = 0; s < indices.length; s++) {
                indices[s] = new IntArrayList();
            }
            for (int s = 0; s < into.length; s++) {
                SubMesh piece = level.submesh(s);
                for (int index : piece.indices()) {
                    indices[into[s]].add(vertices[into[s]] + index);
                }
                pieces.get(into[s]).add(onJoints(piece, joints));
                vertices[into[s]] += piece.vertexCount();
            }
            int[][] ofLevel = new int[indices.length][];
            for (int s = 0; s < indices.length; s++) {
                ofLevel[s] = indices[s].toIntArray();
            }
            double pixels = FIRST_LEVEL_SIZE / (1 << (entry.getKey() - 1));
            lods.add(new MeshLod(ofLevel, (float) (diagonal(mesh) / pixels)));
            triangles = level.triangleCount(0);
            taken.add(level);
        }
        if (lods.isEmpty()) {
            return mesh;
        }
        String[] jointNames = new String[mesh.skinJointCount()];
        Matrix4f[] inverseBind = new Matrix4f[jointNames.length];
        for (int j = 0; j < jointNames.length; j++) {
            jointNames[j] = mesh.skinJointName(j);
            inverseBind[j] = mesh.inverseBind(j);
        }
        SubMesh[] submeshes = new SubMesh[vertices.length];
        for (int s = 0; s < submeshes.length; s++) {
            SubMesh own = mesh.submesh(s);
            submeshes[s] =
                    StaticMeshCombine.joined(own.materialSlot(), pieces.get(s), own.indices(), shapes(pieces.get(s)));
        }
        return new Mesh(mesh.name(), jointNames, inverseBind, submeshes, lods.toArray(new MeshLod[0]));
    }

    /**
     * What keeps {@code level} from being drawn in {@code mesh}'s place, or null when nothing does.
     *
     * @param into   filled with the submesh of {@code mesh} each of its own goes to
     * @param joints filled with the joint of {@code mesh} each of its own is
     */
    @Nullable
    private static String misfit(
            Mesh mesh, Mesh level, Map<String, List<String>> materials, int[] into, byte[] joints) {
        float[] box = mesh.bounds(), of = level.bounds();
        for (int axis = 0; axis < 3; axis++) {
            double apart = Math.abs(box[axis] + box[axis + 3] - of[axis] - of[axis + 3]) / 2;
            // along each axis: levels put in a row beside a tall one are nearer to it than it is tall
            if (apart > (box[axis + 3] - box[axis]) / 2 + diagonal(mesh) / 20) {
                return "it is not where '" + mesh.name() + "' is";
            }
        }
        for (int s = 0; s < into.length; s++) {
            String material = StaticMeshCombine.materialOf(level, s, materials);
            into[s] = -1;
            for (int k = mesh.submeshCount() - 1; k >= 0; k--) {
                if (mesh.submesh(k).isSkinned() == level.submesh(s).isSkinned()
                        && StaticMeshCombine.materialOf(mesh, k, materials).equals(material)) {
                    into[s] = k;
                }
            }
            if (into[s] < 0) {
                return "nothing of '" + mesh.name() + "' has the material '" + material + "' and moves as it does";
            }
        }
        Set<String> weighted = level.weightedJointNames(new HashSet<>());
        for (int j = 0; j < joints.length; j++) {
            for (int k = 0; k < mesh.skinJointCount(); k++) {
                if (mesh.skinJointName(k).equals(level.skinJointName(j))) {
                    joints[j] = (byte) k;
                    weighted.remove(level.skinJointName(j));
                }
            }
        }
        return weighted.isEmpty()
                ? null
                : "'" + mesh.name() + "' has no joint '" + weighted.iterator().next() + "'";
    }

    private static double diagonal(Mesh mesh) {
        float[] box = mesh.bounds();
        double x = box[3] - box[0], y = box[4] - box[1], z = box[5] - box[2];
        return Math.sqrt(x * x + y * y + z * z);
    }

    private static SubMesh onJoints(SubMesh piece, byte[] joints) {
        if (!piece.isSkinned()) {
            return piece;
        }
        byte[] own = piece.joints(), moved = new byte[own.length];
        for (int i = 0; i < own.length; i++) {
            int joint = own[i] & 0xFF;
            moved[i] = joint < joints.length ? joints[joint] : 0;
        }
        return new SubMesh(
                piece.materialSlot(),
                piece.positions(),
                piece.normals(),
                piece.uv0(),
                piece.colors(),
                moved,
                piece.weights(),
                piece.indices(),
                piece.morphTargets());
    }

    /**
     * The shapes of the first of {@code pieces}, each with what the shape of that name moves in the others, joined as
     * {@link StaticMeshCombine#joined} joins their vertices.
     */
    private static MorphTarget[] shapes(List<SubMesh> pieces) {
        MorphTarget[] shapes = pieces.getFirst().morphTargets();
        for (int m = 0; m < shapes.length; m++) {
            MorphTarget shape = shapes[m];
            int first = pieces.getFirst().vertexCount();
            for (SubMesh piece : pieces.subList(1, pieces.size())) {
                int same = piece.morphTargetIndexOf(shape.name());
                if (same >= 0) {
                    shape = joined(shape, piece.morphTarget(same), first);
                }
                first += piece.vertexCount();
            }
            shapes[m] = shape;
        }
        return shapes;
    }

    private static MorphTarget joined(MorphTarget shape, MorphTarget more, int firstVertex) {
        int own = shape.count(), all = own + more.count();
        int[] vertices = Arrays.copyOf(shape.vertices(), all);
        for (int i = own; i < all; i++) {
            vertices[i] = more.vertices()[i - own] + firstVertex;
        }
        float[] positions = Arrays.copyOf(shape.positionDeltas(), all * 3);
        System.arraycopy(more.positionDeltas(), 0, positions, own * 3, more.count() * 3);
        float[] normals = null;
        if (shape.hasNormals() || more.hasNormals()) {
            normals = new float[all * 3];
            if (shape.hasNormals()) {
                System.arraycopy(shape.normalDeltas(), 0, normals, 0, own * 3);
            }
            if (more.hasNormals()) {
                System.arraycopy(more.normalDeltas(), 0, normals, own * 3, more.count() * 3);
            }
        }
        return new MorphTarget(shape.name(), vertices, positions, normals);
    }

    // ---- those made from the mesh

    /** {@code result} with the levels its meshes are short of; what was made is added to {@code issues}. */
    static ImportResult generate(ImportResult result, List<ImportIssue> issues) {
        List<ImportIssue> failed = Collections.synchronizedList(new ArrayList<>());
        List<Mesh> meshes = result.meshes().parallelStream()
                .map(mesh -> {
                    try {
                        return withReduced(mesh);
                    } catch (RuntimeException e) {
                        EntityStudio.LOGGER.error("Making levels of detail of {} failed", mesh.name(), e);
                        failed.add(ImportIssue.warning(
                                "lods_failed", "No levels of detail were made of '" + mesh.name() + "': " + e));
                        return mesh;
                    }
                })
                .toList();
        issues.addAll(failed);
        int count = 0;
        long finest = 0, coarsest = 0;
        for (Mesh mesh : meshes) {
            if (mesh.lodCount() > 0) {
                count++;
                finest += mesh.triangleCount(0);
                coarsest += mesh.triangleCount(mesh.lodCount());
            }
        }
        if (!meshes.isEmpty()) {
            issues.add(ImportIssue.info(
                    "lods_made",
                    count == 0
                            ? "No mesh was given levels of detail: one of fewer than " + MeshReduction.MIN_TRIANGLES
                                    + " triangles, or that loses its shape with fewer, has none."
                            : count + " of " + meshes.size() + " mesh(es) have levels of detail, together from "
                                    + finest + " triangles down to " + coarsest + "."));
        }
        return result.withMeshes(meshes);
    }

    static Mesh withReduced(Mesh mesh) {
        int authored = mesh.lodCount();
        if (authored >= MeshReduction.LEVELS) {
            return mesh;
        }
        List<MeshLod> lods = new ArrayList<>();
        for (int level = 1; level <= authored; level++) {
            lods.add(mesh.lod(level));
        }
        int last = mesh.triangleCount(authored);
        for (MeshLod made : MeshReduction.levels(mesh)) {
            if (lods.size() == MeshReduction.LEVELS) {
                break;
            }
            if (made.triangleCount() > last * MeshReduction.WORTH) {
                continue;
            }
            // farther off than the author's coarsest, however close it is: that one is seen for a while first
            float error = authored == 0
                    ? made.error()
                    : Math.max(made.error(), 2 * lods.getLast().error());
            lods.add(new MeshLod(made.indices(), error));
            last = made.triangleCount();
        }
        return lods.size() == authored ? mesh : mesh.withLods(lods.toArray(new MeshLod[0]));
    }
}
