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
 * enabled and visible object, set to draw in third person, bound to its bones, and only its shown sections, with its
 * morph targets at their weights and the bones hidden by name collapsed as drawn. Not static meshes (a weapon in the
 * hand is not the body, and Unreal's copy is of one skinned mesh too), and a cloth at its skinned place rather than
 * where its simulation has it, as a poseable mesh has no cloth either.
 */
public final class PoseCopy {

    /**
     * One skinned mesh's share of the copy.
     *
     * @param bones       the bone matrices it was posed with, in the tree's space, in the mesh's own joint order
     * @param firstVertex where its vertices start in the copy
     * @param vertexCount how many there are
     */
    public record Part(SkinnedMeshRendererComponent renderer, Matrix4f[] bones, int firstVertex, int vertexCount) {}

    private final float[] positions;
    private final float[] normals;
    private final float[] uvs;
    private final int[] indices;
    private final List<Part> parts;

    private PoseCopy(float[] positions, float[] normals, float[] uvs, int[] indices, List<Part> parts) {
        this.positions = positions;
        this.normals = normals;
        this.uvs = uvs;
        this.indices = indices;
        this.parts = parts;
    }

    /** {@code body}'s pose now, from its own bones. */
    public static PoseCopy of(ESObject body, Matrix4fc treeToTarget) {
        return of(body, treeToTarget, null);
    }

    /**
     * {@code body}'s pose, laid out in a frame of the caller's choosing.
     *
     * @param body         any object of the tree whose meshes are copied
     * @param treeToTarget from the tree's own space (where its bones' matrices are) to the frame the copy is wanted in
     * @param posedAt      the bones from somewhere else, by joint name, in the tree's own space: an editor's replay of a
     *                     moment that has passed (a preview's tree stands at the level's zero, so the level matrices its
     *                     locator answers are these). Null for the bones as they stand; a joint it does not know is
     *                     taken as it stands
     */
    public static PoseCopy of(ESObject body, Matrix4fc treeToTarget, @Nullable BoneLocator posedAt) {
        List<SkinnedMeshRendererComponent> drawn = new ArrayList<>();
        collect(body.root(), drawn);
        List<Part> parts = new ArrayList<>();
        List<SubMesh[]> shown = new ArrayList<>();
        int vertices = 0;
        int triangleIndices = 0;
        for (SkinnedMeshRendererComponent renderer : drawn) {
            Mesh mesh = renderer.mesh();
            Matrix4f[] bones = bonesOf(renderer, mesh, posedAt);
            if (bones == null) {
                continue;
            }
            SubMesh[] sections = new SubMesh[mesh.submeshCount()];
            int count = 0;
            for (int s = 0; s < sections.length; s++) {
                SubMesh submesh = mesh.submesh(s);
                if (renderer.isSectionShown(s)
                        && renderer.isMaterialSectionShown(submesh.materialSlot())
                        && submesh.isSkinned()) {
                    sections[s] = submesh;
                    count += submesh.vertexCount();
                    triangleIndices += submesh.indices().length;
                }
            }
            if (count == 0) {
                continue;
            }
            parts.add(new Part(renderer, bones, vertices, count));
            shown.add(sections);
            vertices += count;
        }

        float[] positions = new float[vertices * 3];
        float[] normals = new float[vertices * 3];
        float[] uvs = new float[vertices * 2];
        int[] indices = new int[triangleIndices];
        Matrix3f normalMatrix = treeToTarget.normal(new Matrix3f());
        // a frame that mirrors turns every triangle inside out; its corners are swapped to keep the front the front
        boolean mirrored = treeToTarget.determinant3x3() < 0f;
        CpuSkinner skinner = new CpuSkinner();
        Vector3f scratch = new Vector3f();
        float[] morphedPositions = new float[0];
        float[] morphedNormals = new float[0];
        int vertex = 0;
        int index = 0;
        for (int p = 0; p < parts.size(); p++) {
            Part part = parts.get(p);
            SkinPalette palette = new SkinPalette(part.renderer().mesh());
            palette.update(part.bones());
            for (SubMesh submesh : shown.get(p)) {
                if (submesh == null) {
                    continue;
                }
                int count = submesh.vertexCount();
                float[] weights = part.renderer().morphWeightsFor(submesh);
                if (weights != null) {
                    if (morphedPositions.length < count * 3) {
                        morphedPositions = new float[count * 3];
                        morphedNormals = new float[count * 3];
                    }
                    MorphDeformer.deform(submesh, weights, morphedPositions, morphedNormals);
                    skinner.skin(submesh, morphedPositions, morphedNormals, palette);
                } else {
                    skinner.skin(submesh, palette);
                }
                float[] skinnedPositions = skinner.positions();
                float[] skinnedNormals = skinner.normals();
                for (int v = 0; v < count; v++) {
                    int at = v * 3;
                    int to = (vertex + v) * 3;
                    treeToTarget.transformPosition(
                            skinnedPositions[at], skinnedPositions[at + 1], skinnedPositions[at + 2], scratch);
                    positions[to] = scratch.x;
                    positions[to + 1] = scratch.y;
                    positions[to + 2] = scratch.z;
                    normalMatrix
                            .transform(skinnedNormals[at], skinnedNormals[at + 1], skinnedNormals[at + 2], scratch)
                            .normalize();
                    normals[to] = scratch.x;
                    normals[to + 1] = scratch.y;
                    normals[to + 2] = scratch.z;
                }
                System.arraycopy(submesh.uv0(), 0, uvs, vertex * 2, count * 2);
                int[] source = submesh.indices();
                for (int i = 0; i + 2 < source.length; i += 3) {
                    indices[index++] = vertex + source[i];
                    indices[index++] = vertex + source[mirrored ? i + 2 : i + 1];
                    indices[index++] = vertex + source[mirrored ? i + 1 : i + 2];
                }
                vertex += count;
            }
        }
        return new PoseCopy(positions, normals, uvs, indices, List.copyOf(parts));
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
     * {@code posedAt} where it knows the joint. Null for a renderer bound to nothing, which draws nothing posed.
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

    /** Three per triangle, its front counter-clockwise in the frame asked for. */
    public int[] indices() {
        return indices;
    }

    /** Which meshes are in it and the bones each was posed with. */
    public List<Part> parts() {
        return parts;
    }
}
