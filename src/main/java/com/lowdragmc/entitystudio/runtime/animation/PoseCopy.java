package com.lowdragmc.entitystudio.runtime.animation;

import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.mesh.MorphDeformer;
import com.lowdragmc.entitystudio.core.mesh.SubMesh;
import com.lowdragmc.entitystudio.core.notify.BoneLocator;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.SkinnedMeshRendererComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ThirdPersonRender;
import java.util.ArrayList;
import java.util.List;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Vector3f;

/**
 * A body's skinned meshes frozen in the pose they hold right now, as one list of triangles: what an afterimage or a
 * phantom wears (doc 95).
 *
 * <p>Unreal's {@code UPoseableMeshComponent::CopyPoseFromSkeletalComponent} copies the bone transforms of a skeletal
 * mesh into a second mesh that nothing animates afterwards. Here the copy is the deformed geometry itself, because
 * what wears it (a Photon model emitter) draws a mesh and has no skeleton to pose.
 *
 * <p>What is copied is what the body draws in third person: every skinned mesh of its tree that is enabled, on an
 * enabled and visible object, set to draw in third person and bound to its bones, and of each the sections
 * {@link Sections} says it draws, with its morph targets at their weights and the bones hidden by name collapsed as
 * drawn. A section with no weights in such a mesh is copied where it is drawn, rigidly in the tree's space. Not static
 * meshes (a weapon in the hand is not the body, and Unreal's copy is of one skinned mesh too), not a mesh bound to no
 * bones (drawn where its object stands, a binding mistake the renderer reports), and a cloth at its skinned place
 * rather than where its simulation has it, as a poseable mesh has no cloth either; the stand-in a cloth is simulated
 * on is not drawn, so not copied.
 *
 * <p>Read off the bones as they stand. On a client the frame's pose evaluation may still be running on its workers
 * when a notify or a script asks, so whoever copies has to wait for it first ({@code ESAnimParallel.await()}).
 */
public final class PoseCopy {

    /** Which sections of a skinned mesh a copy takes: the ones its renderer draws. */
    @FunctionalInterface
    public interface Sections {

        boolean drawn(SkinnedMeshRendererComponent renderer, Mesh mesh, int section);

        /**
         * What any side can tell: the section is shown, its material slot is shown, and it is not the stand-in its
         * cloth is simulated on. A client also leaves out a section whose material draws nothing this frame, such as
         * an armour slot with no armour in it ({@code MeshDrawing.drawsSection}).
         */
        Sections SHOWN = (renderer, mesh, s) -> s != renderer.hiddenClothSubmesh(mesh)
                && renderer.isSectionShown(s)
                && renderer.isMaterialSectionShown(mesh.submesh(s).materialSlot());
    }

    private static final Matrix4fc IDENTITY = new Matrix4f();

    private final float[] positions;
    private final float[] normals;
    private final float[] uvs;
    private final int[] indices;

    private PoseCopy(float[] positions, float[] normals, float[] uvs, int[] indices) {
        this.positions = positions;
        this.normals = normals;
        this.uvs = uvs;
        this.indices = indices;
    }

    /** {@code body}'s pose now, from its own bones, laid out in a frame of the caller's choosing. */
    public static PoseCopy of(ESObject body, Matrix4fc treeToTarget) {
        return of(body, null, Sections.SHOWN).in(treeToTarget);
    }

    /**
     * {@code body}'s pose, in its tree's own space (where its bones' matrices are), each triangle's front as the mesh
     * has it.
     *
     * @param body     any object of the tree whose meshes are copied
     * @param posedAt  the bones from somewhere else, by joint name, in the tree's own space: an editor's replay of a
     *                 moment that has passed. Null for the bones as they stand; a joint it does not know is taken as
     *                 it stands. {@link #inTree} turns a locator's answers, which are the level's, into these
     * @param sections which sections of each mesh are taken
     */
    public static PoseCopy of(ESObject body, @Nullable BoneLocator posedAt, Sections sections) {
        List<SkinnedMeshRendererComponent> drawn = new ArrayList<>();
        collect(body.root(), drawn);
        List<Matrix4f[]> posed = new ArrayList<>();
        List<SubMesh[]> shown = new ArrayList<>();
        List<SkinnedMeshRendererComponent> kept = new ArrayList<>();
        int vertices = 0;
        int triangleIndices = 0;
        for (SkinnedMeshRendererComponent renderer : drawn) {
            Mesh mesh = renderer.mesh();
            Matrix4f[] bones = bonesOf(renderer, mesh, posedAt);
            if (bones == null) {
                continue;
            }
            SubMesh[] taken = new SubMesh[mesh.submeshCount()];
            int count = 0;
            for (int s = 0; s < taken.length; s++) {
                if (sections.drawn(renderer, mesh, s)) {
                    SubMesh submesh = mesh.submesh(s);
                    taken[s] = submesh;
                    count += submesh.vertexCount();
                    triangleIndices += submesh.indices().length;
                }
            }
            if (count == 0) {
                continue;
            }
            kept.add(renderer);
            posed.add(bones);
            shown.add(taken);
            vertices += count;
        }

        float[] positions = new float[vertices * 3];
        float[] normals = new float[vertices * 3];
        float[] uvs = new float[vertices * 2];
        int[] indices = new int[triangleIndices];
        CpuSkinner skinner = new CpuSkinner();
        float[] morphedPositions = new float[0];
        float[] morphedNormals = new float[0];
        int vertex = 0;
        int index = 0;
        for (int p = 0; p < kept.size(); p++) {
            SkinnedMeshRendererComponent renderer = kept.get(p);
            SkinPalette palette = new SkinPalette(renderer.mesh());
            palette.update(posed.get(p));
            for (SubMesh submesh : shown.get(p)) {
                if (submesh == null) {
                    continue;
                }
                int count = submesh.vertexCount();
                float[] fromPositions = submesh.positions();
                float[] fromNormals = submesh.normals();
                float[] weights = renderer.morphWeightsFor(submesh);
                if (weights != null) {
                    if (morphedPositions.length < count * 3) {
                        morphedPositions = new float[count * 3];
                        morphedNormals = new float[count * 3];
                    }
                    MorphDeformer.deform(submesh, weights, morphedPositions, morphedNormals);
                    fromPositions = morphedPositions;
                    fromNormals = morphedNormals;
                }
                // a section with no weights is drawn rigid where the mesh has it, in the tree's space (MeshDrawing)
                if (submesh.isSkinned()) {
                    skinner.skin(submesh, fromPositions, fromNormals, palette);
                    fromPositions = skinner.positions();
                    fromNormals = skinner.normals();
                }
                System.arraycopy(fromPositions, 0, positions, vertex * 3, count * 3);
                System.arraycopy(fromNormals, 0, normals, vertex * 3, count * 3);
                System.arraycopy(submesh.uv0(), 0, uvs, vertex * 2, count * 2);
                for (int i : submesh.indices()) {
                    indices[index++] = vertex + i;
                }
                vertex += count;
            }
        }
        return new PoseCopy(positions, normals, uvs, indices);
    }

    /**
     * This copy laid out in another frame, for something that draws it as it is.
     *
     * @param treeToTarget  from this copy's frame (the tree's own space, for one {@link #of(ESObject, BoneLocator,
     *                      Sections)} made) to the frame it is wanted in
     * @param targetToWorld how the drawer puts that frame in the world, which decides which way the triangles have to
     *                      wind: a drawer that does not turn its faces for a mirroring transform (Photon's model
     *                      emitter) shows a body that the two together mirror inside out, so its corners are swapped.
     *                      Only its turn and scale matter
     */
    public PoseCopy in(Matrix4fc treeToTarget, Matrix4fc targetToWorld) {
        int count = vertexCount();
        float[] laidPositions = new float[positions.length];
        float[] laidNormals = new float[normals.length];
        Matrix3f normalMatrix = treeToTarget.normal(new Matrix3f());
        Vector3f scratch = new Vector3f();
        for (int v = 0; v < count; v++) {
            int at = v * 3;
            treeToTarget.transformPosition(positions[at], positions[at + 1], positions[at + 2], scratch);
            laidPositions[at] = scratch.x;
            laidPositions[at + 1] = scratch.y;
            laidPositions[at + 2] = scratch.z;
            normalMatrix
                    .transform(normals[at], normals[at + 1], normals[at + 2], scratch)
                    .normalize();
            laidNormals[at] = scratch.x;
            laidNormals[at + 1] = scratch.y;
            laidNormals[at + 2] = scratch.z;
        }
        int[] laidIndices = indices;
        if (treeToTarget.determinant3x3() * targetToWorld.determinant3x3() < 0f) {
            laidIndices = new int[indices.length];
            for (int i = 0; i + 2 < indices.length; i += 3) {
                laidIndices[i] = indices[i];
                laidIndices[i + 1] = indices[i + 2];
                laidIndices[i + 2] = indices[i + 1];
            }
        }
        return new PoseCopy(laidPositions, laidNormals, uvs, laidIndices);
    }

    /** The same, for a frame drawn in the world as it is: each triangle's front counter-clockwise in it. */
    public PoseCopy in(Matrix4fc treeToTarget) {
        return in(treeToTarget, IDENTITY);
    }

    /**
     * {@code level}'s answers, the bones' matrices in the level measured from {@code origin}, taken into the tree's
     * own space: what {@link #of(ESObject, BoneLocator, Sections)} wants of a pose from somewhere else.
     *
     * @param treeToLevel from the tree's own space to the level measured from the same origin
     *                    ({@code PrefabInstance.hostToWorld} at it)
     */
    public static BoneLocator inTree(
            BoneLocator level,
            Matrix4fc treeToLevel,
            float partialTicks,
            double originX,
            double originY,
            double originZ) {
        Matrix4f levelToTree = treeToLevel.invert(new Matrix4f());
        return (bone, dest) -> {
            if (!level.boneWorld(bone, dest, partialTicks, originX, originY, originZ)) {
                return false;
            }
            levelToTree.mul(dest, dest);
            return true;
        };
    }

    /** The skinned meshes the body draws in third person, in tree order, as the draw walk finds them. */
    private static void collect(ESObject object, List<SkinnedMeshRendererComponent> out) {
        if (!object.isEnabled() || !object.isVisible()) {
            return;
        }
        List<ESComponent> components = object.components();
        for (int i = 0; i < components.size(); i++) {
            if (components.get(i) instanceof SkinnedMeshRendererComponent renderer
                    && renderer.isEnabled()
                    && renderer.thirdPersonRender() == ThirdPersonRender.DRAW
                    && renderer.mesh() != null
                    && renderer.mesh().isSkinned()) {
                out.add(renderer);
            }
        }
        List<ESObject> children = object.childObjects();
        for (int i = 0; i < children.size(); i++) {
            collect(children.get(i), out);
        }
    }

    /**
     * The renderer's bones as drawn in third person, copied (its own array is rewritten by the next draw); from
     * {@code posedAt} where it knows the joint, with the bones hidden by name collapsed where that pose has them. Null
     * for a renderer bound to nothing, which draws nothing posed.
     */
    @Nullable
    private static Matrix4f[] bonesOf(SkinnedMeshRendererComponent renderer, Mesh mesh, @Nullable BoneLocator posedAt) {
        Matrix4f[] live = renderer.boneMatrices(false);
        if (live == null) {
            return null;
        }
        Matrix4f[] bones = new Matrix4f[mesh.skinJointCount()];
        for (int i = 0; i < bones.length; i++) {
            bones[i] = new Matrix4f(live[i]);
            if (posedAt != null) {
                posedAt.boneWorld(mesh.skinJointName(i), bones[i]);
            }
        }
        if (posedAt != null) {
            // the pose from elsewhere put back the joints the drawing collapsed; they go again, to where it has them
            Matrix4f at = new Matrix4f();
            renderer.collapseHidden(bones, false, (bone, dest) -> {
                if (posedAt.boneWorld(bone.name(), at)) {
                    at.getTranslation(dest);
                } else {
                    bone.transform().localToWorld().getTranslation(dest);
                }
            });
        }
        return bones;
    }

    /** Whether nothing was copied: no skinned mesh drawn, or every section of each hidden. */
    public boolean isEmpty() {
        return indices.length == 0;
    }

    public int vertexCount() {
        return positions.length / 3;
    }

    /** xyz per vertex, in the frame asked for. */
    public float[] positions() {
        return positions;
    }

    /** Unit length, xyz per vertex, in the frame asked for. */
    public float[] normals() {
        return normals;
    }

    /** The meshes' own first texture coordinates, uv per vertex. */
    public float[] uvs() {
        return uvs;
    }

    /** Three per triangle. */
    public int[] indices() {
        return indices;
    }
}
