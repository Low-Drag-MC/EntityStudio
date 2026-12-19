package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.mesh.MorphDeformer;
import com.lowdragmc.entitystudio.core.mesh.SubMesh;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.prefab.SkinnedMeshRendererComponent;
import com.lowdragmc.photon.client.gameobject.emitter.data.model.PhotonMesh;
import com.lowdragmc.photon.client.gameobject.emitter.data.shape.MeshData;
import com.lowdragmc.photon.client.gameobject.emitter.particle.ParticleEmitter;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * What the pose copy scenarios hold an emitter's copied body against, worked out here rather than through the copy's
 * own code (doc 95): each vertex skinned from the mesh's own data and the bones the body drew with, put in the world by
 * the body's tree; and the emitter's mesh put in the world as Photon draws a particle at its origin. Which sections
 * the body draws is the caller's: what its assets and what the wearer has on say, not what the copy decides.
 */
final class PoseCopyChecks {

    private PoseCopyChecks() {}

    /** Which sections of a renderer's mesh the body is known to draw. */
    @FunctionalInterface
    interface Drawn {
        boolean drawn(SkinnedMeshRendererComponent renderer, int section);
    }

    /** The bones the body would draw with, and where its tree is drawn, at one moment, measured from {@code origin}. */
    record Frame(Map<SkinnedMeshRendererComponent, Matrix4f[]> bones, Matrix4f treeToWorld, double[] origin) {

        static Frame of(ESObject body, double[] origin, float partialTicks) {
            Map<SkinnedMeshRendererComponent, Matrix4f[]> bones = new IdentityHashMap<>();
            collect(body.root(), bones);
            PrefabInstance tree = body.tree();
            Matrix4f treeToWorld = tree == null
                    ? new Matrix4f()
                    : tree.hostToWorld(new Matrix4f(), partialTicks, origin[0], origin[1], origin[2]);
            return new Frame(bones, treeToWorld, origin);
        }

        /** The same bones as {@code other}, mesh for mesh. */
        boolean sameBones(Frame other) {
            if (bones.isEmpty() || !bones.keySet().equals(other.bones.keySet())) {
                return false;
            }
            for (var entry : bones.entrySet()) {
                Matrix4f[] them = other.bones.get(entry.getKey());
                if (them.length != entry.getValue().length) {
                    return false;
                }
                for (int i = 0; i < them.length; i++) {
                    if (!entry.getValue()[i].equals(them[i], 1e-5f)) {
                        return false;
                    }
                }
            }
            return true;
        }

        /** How far the bones of {@code other} stand from these, at most. */
        float furthestFrom(Frame other) {
            float most = 0f;
            for (var entry : bones.entrySet()) {
                Matrix4f[] them = other.bones.get(entry.getKey());
                if (them == null) {
                    continue;
                }
                for (int i = 0; i < them.length; i++) {
                    Vector3f a = entry.getValue()[i].getTranslation(new Vector3f());
                    most = Math.max(most, a.distance(them[i].getTranslation(new Vector3f())));
                }
            }
            return most;
        }
    }

    private static void collect(ESObject object, Map<SkinnedMeshRendererComponent, Matrix4f[]> out) {
        for (ESComponent component : object.components()) {
            if (component instanceof SkinnedMeshRendererComponent renderer) {
                Matrix4f[] live = renderer.boneMatrices(false);
                if (live != null) {
                    Matrix4f[] copy = new Matrix4f[live.length];
                    for (int i = 0; i < live.length; i++) {
                        copy[i] = new Matrix4f(live[i]);
                    }
                    out.put(renderer, copy);
                }
            }
        }
        for (ESObject child : object.childObjects()) {
            collect(child, out);
        }
    }

    /**
     * The body's vertices as {@code frame} draws them, in the world measured from its origin: its skinned meshes on
     * enabled, visible objects in tree order, of each the sections {@code drawn} names, in order.
     */
    static List<Vector3f> expected(Frame frame, ESObject body, Drawn drawn) {
        List<Vector3f> out = new ArrayList<>();
        walk(body.root(), frame, drawn, out);
        return out;
    }

    private static void walk(ESObject object, Frame frame, Drawn drawn, List<Vector3f> out) {
        if (!object.isEnabled() || !object.isVisible()) {
            return;
        }
        for (ESComponent component : object.components()) {
            if (component instanceof SkinnedMeshRendererComponent renderer && renderer.isEnabled()) {
                Matrix4f[] bones = frame.bones().get(renderer);
                Mesh mesh = renderer.mesh();
                if (bones != null && mesh != null) {
                    skin(renderer, mesh, bones, frame.treeToWorld(), drawn, out);
                }
            }
        }
        for (ESObject child : object.childObjects()) {
            walk(child, frame, drawn, out);
        }
    }

    private static void skin(
            SkinnedMeshRendererComponent renderer,
            Mesh mesh,
            Matrix4f[] bones,
            Matrix4f treeToWorld,
            Drawn drawn,
            List<Vector3f> out) {
        Matrix4f[] skin = new Matrix4f[bones.length];
        for (int i = 0; i < bones.length; i++) {
            skin[i] = new Matrix4f(treeToWorld).mul(bones[i]).mul(mesh.inverseBind(i));
        }
        for (int s = 0; s < mesh.submeshCount(); s++) {
            if (!drawn.drawn(renderer, s)) {
                continue;
            }
            SubMesh submesh = mesh.submesh(s);
            float[] positions = submesh.positions();
            float[] weights = renderer.morphWeightsFor(submesh);
            if (weights != null) {
                positions = new float[submesh.vertexCount() * 3];
                MorphDeformer.deform(submesh, weights, positions, new float[positions.length]);
            }
            for (int v = 0; v < submesh.vertexCount(); v++) {
                if (!submesh.isSkinned()) {
                    out.add(treeToWorld.transformPosition(
                            new Vector3f(positions[v * 3], positions[v * 3 + 1], positions[v * 3 + 2])));
                    continue;
                }
                Vector3f sum = new Vector3f();
                Vector3f one = new Vector3f();
                float total = 0f;
                for (int c = 0; c < 4; c++) {
                    total += Math.max(0f, submesh.weights()[v * 4 + c]);
                }
                for (int c = 0; c < 4 && total > 0f; c++) {
                    float weight = Math.max(0f, submesh.weights()[v * 4 + c]) / total;
                    if (weight == 0f) {
                        continue;
                    }
                    skin[submesh.joints()[v * 4 + c] & 0xFF].transformPosition(
                            positions[v * 3], positions[v * 3 + 1], positions[v * 3 + 2], one);
                    sum.fma(weight, one);
                }
                out.add(sum);
            }
        }
    }

    /** The mesh an emitter draws now, or null while it draws none. */
    @Nullable
    static PhotonMesh meshOf(@Nullable ParticleEmitter emitter) {
        MeshData model =
                emitter == null ? null : emitter.runtime().renderer.model.get();
        return model == null ? null : model.currentMesh();
    }

    /** How Photon draws a particle born at the emitter's origin, unturned, at size 1: measured from {@code origin}. */
    static Matrix4f drawnBy(ParticleEmitter emitter, double[] origin) {
        Vector3f at = emitter.getEffectiveEmitterToWorld().getTranslation(new Vector3f());
        return new Matrix4f()
                .translation((float) (at.x - origin[0]), (float) (at.y - origin[1]), (float) (at.z - origin[2]))
                .rotate(new Quaternionf(emitter.getSimSpaceRotation()))
                .scale(emitter.getSimSpaceScale());
    }

    /** The mesh's vertices, put in the world by {@code drawnBy}. */
    static List<Vector3f> inWorld(PhotonMesh mesh, Matrix4f drawnBy) {
        float[] geometry = mesh.geometry();
        List<Vector3f> out = new ArrayList<>(mesh.vertexCount());
        for (int v = 0; v < mesh.vertexCount(); v++) {
            int at = PhotonMesh.geometryOffset(v);
            out.add(drawnBy.transformPosition(new Vector3f(geometry[at], geometry[at + 1], geometry[at + 2])));
        }
        return out;
    }

    /** The furthest two lists of points stand apart, point for point; infinite when they differ in length. */
    static float furthest(List<Vector3f> a, List<Vector3f> b) {
        if (a.size() != b.size() || a.isEmpty()) {
            return Float.POSITIVE_INFINITY;
        }
        float worst = 0f;
        for (int i = 0; i < a.size(); i++) {
            worst = Math.max(worst, a.get(i).distance(b.get(i)));
        }
        return worst;
    }

    /**
     * Of the mesh's triangles as drawn by {@code drawnBy}, the share whose front, counter-clockwise as Photon culls,
     * faces the way the mesh's own normal at its first corner says: 1 for a body right way out, 0 for one inside out.
     */
    static float frontFacing(PhotonMesh mesh, Matrix4f drawnBy) {
        float[] geometry = mesh.geometry();
        int[] indices = mesh.indices();
        Matrix3f normals = drawnBy.normal(new Matrix3f());
        int facing = 0;
        int counted = 0;
        for (int i = 0; i + 2 < indices.length; i += 3) {
            Vector3f a = corner(geometry, indices[i], drawnBy);
            Vector3f face = corner(geometry, indices[i + 1], drawnBy)
                    .sub(a)
                    .cross(corner(geometry, indices[i + 2], drawnBy).sub(a));
            if (face.lengthSquared() < 1e-12f) {
                continue;
            }
            int at = PhotonMesh.geometryOffset(indices[i]);
            Vector3f normal = normals.transform(new Vector3f(geometry[at + 3], geometry[at + 4], geometry[at + 5]));
            counted++;
            if (face.dot(normal) > 0f) {
                facing++;
            }
        }
        return counted == 0 ? 0f : facing / (float) counted;
    }

    private static Vector3f corner(float[] geometry, int vertex, Matrix4f drawnBy) {
        int at = PhotonMesh.geometryOffset(vertex);
        return drawnBy.transformPosition(new Vector3f(geometry[at], geometry[at + 1], geometry[at + 2]));
    }
}
