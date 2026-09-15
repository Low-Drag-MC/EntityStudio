package com.lowdragmc.entitystudio.runtime.prefab;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigSetter;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import com.lowdragmc.lowdraglib2.syncdata.annotation.Persisted;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Deforms a mesh by a set of bone objects — the Unity SkinnedMeshRenderer analog.
 *
 * <p><b>It states which bones it uses.</b> The mesh carries its own list of skin joints (glTF puts
 * it there), and {@link #bones} holds one object reference per entry of that list, wired at import
 * by the thing that created both the bones and this component. At draw time there is no name
 * lookup, no ancestor search and no "which mode am I in" — the palette is
 * {@code bones[i].world × inverseBind[i]}, always.
 *
 * <p>That matters more than the cycles it saves: a renderer that finds its rig by looking around
 * cannot tell you what it depends on, degrades silently to the bind pose when the guess fails, and
 * changes behaviour when you move it in the hierarchy. This one can be pointed anywhere, and what
 * drives it is visible in the inspector.
 *
 * <p>Like Unity's, it ignores its own transform: vertices are authored in the rig's space, so the
 * draw happens at the tree root and the bones carry the rest.
 */
public class SkinnedMeshRendererComponent extends MeshRendererBase {

    /**
     * The rig this mesh belongs to. Not used for drawing — {@link #bones} is — but it is what
     * {@link #rebindByName()} searches, and what the inspector shows you as "the rig".
     */
    @Configurable(name = "entitystudio.renderer.root_bone")
    private ESObjectRef rootBone = new ESObjectRef();
    /**
     * One per MESH skin joint, in the mesh's own order. Unset entries do not deform.
     *
     * <p>Persisted but not configured: a hundred-bone character would render a hundred rows.
     * The rig is pointed at through {@link #rootBone} and filled in by {@link #rebindByName()}.
     */
    @Persisted
    private ESObjectRef[] bones = new ESObjectRef[0];

    /**
     * Which of the two deformation paths this character takes — see {@link DeformUsage}.
     *
     * <p>{@code AUTO} by default, so that a prefab nobody has touched keeps whatever the renderer
     * decides. The row exists because the automatic rule is <b>measurably</b> unable to see the
     * whole picture: it knows how much pool space is left and how far away the subject is, and it
     * cannot know that this particular model is high-detail and rarely moves — which is the case
     * where deforming once is worth the most.
     */
    @Configurable(name = "entitystudio.renderer.deform_usage",
            tips = "entitystudio.renderer.deform_usage.tips")
    private DeformUsage deformUsage = DeformUsage.AUTO;

    private ESObject[] resolved = new ESObject[0];
    @Nullable
    private ESObject resolvedAgainst;
    private Matrix4f[] boneWorld = new Matrix4f[0];
    private boolean warnedUnbound;

    @Override
    public String type() {
        return "skinned_mesh_renderer";
    }

    public ESObjectRef rootBone() {
        return rootBone;
    }

    @Override
    public DeformUsage deformUsage() {
        return deformUsage;
    }

    public void setDeformUsage(DeformUsage usage) {
        this.deformUsage = usage == null ? DeformUsage.AUTO : usage;
    }

    /** Points the renderer at a rig and re-derives {@link #bones} from it. */
    public void setRootBone(@Nullable ESObject root) {
        setRootBoneRef(new ESObjectRef(root));
    }

    /**
     * Re-deriving the bones is an authoring action, so it belongs on the write and not on the draw.
     * On the deserialization path it is a no-op — the mesh is not resolved yet — and the array that
     * was just read stands.
     */
    @ConfigSetter(field = "rootBone")
    public void setRootBoneRef(ESObjectRef ref) {
        rootBone = ref == null ? new ESObjectRef() : ref;
        rebindByName();
        InspectorRefresh.request();
    }

    public ESObjectRef[] bones() {
        return bones;
    }

    /**
     * Wires the bone array directly — what the importer does, since it has both halves in hand.
     *
     * @param boneObjects a null entry means "this joint drives nothing"; it is stored as an unset
     *                    reference rather than a null, so the array never contains one
     */
    public void setBones(ESObject[] boneObjects) {
        bones = new ESObjectRef[boneObjects.length];
        for (int i = 0; i < boneObjects.length; i++) {
            bones[i] = boneObjects[i] == null ? new ESObjectRef() : new ESObjectRef(boneObjects[i]);
        }
        resolvedAgainst = null;
    }

    /**
     * Fills {@link #bones} by matching the mesh's joint names against the objects under
     * {@link #rootBone}.
     *
     * <p>The one place a name lookup is allowed, and it is an <b>authoring action</b>, not something
     * the draw does: hand-built trees and re-pointed rigs need a way to produce the array that an
     * import writes directly. Its result is baked, so it happens once and never again.
     */
    public void rebindByName() {
        Mesh mesh = mesh();
        ESObject root = owner == null ? null : rootBone.resolve(owner.root());
        if (mesh == null || root == null) {
            return;
        }
        Map<String, ESObject> byName = new HashMap<>();
        ESObject.collectByName(root, byName);
        bones = new ESObjectRef[mesh.skinJointCount()];
        for (int i = 0; i < bones.length; i++) {
            bones[i] = new ESObjectRef(byName.get(mesh.skinJointName(i)));
        }
        resolvedAgainst = null;
    }

    /**
     * The world matrix of every skin joint, or null when nothing is bound.
     *
     * <p>Binding is <b>structure</b>, so it lives here rather than in the drawer: which objects
     * drive which joints is a fact about the tree, and a hit query against an animated body needs
     * exactly this array (design doc 16 §6). What the client additionally does with it — build a
     * palette and hand it to a shader — is drawing, and lives in the drawer.
     *
     * <p>Null is reported once, loudly. An unbound skinned renderer draws its bind pose, and a bind
     * pose looks enough like a working character to be mistaken for one.
     */
    @Nullable
    public Matrix4f[] boneMatrices() {
        Mesh mesh = mesh();
        if (mesh == null || owner == null || !mesh.isSkinned()) {
            return null;
        }
        ESObject root = owner.root();
        if (resolvedAgainst != root || resolved.length != bones.length) {
            resolvedAgainst = root;
            resolved = new ESObject[bones.length];
            boneWorld = new Matrix4f[bones.length];
            for (int i = 0; i < bones.length; i++) {
                resolved[i] = bones[i] == null ? null : bones[i].resolve(root);
                boneWorld[i] = new Matrix4f();
            }
        }
        if (bones.length != mesh.skinJointCount()) {
            return warnUnbound();
        }
        boolean any = false;
        for (int i = 0; i < resolved.length; i++) {
            if (resolved[i] == null) {
                boneWorld[i].identity();
            } else {
                // ⚠️ Copied out, not aliased. localToWorld() hands back the transform's own scratch
                // matrix, so the NEXT bone's call rewrites it — an array of aliases would be 256
                // references to whatever the last joint happened to be
                boneWorld[i].set(resolved[i].transform().localToWorld());
                any = true;
            }
        }
        return any ? boneWorld : warnUnbound();
    }

    @Nullable
    private Matrix4f[] warnUnbound() {
        if (!warnedUnbound) {
            warnedUnbound = true;
            EntityStudio.LOGGER.warn("SkinnedMeshRenderer '{}' has no bones bound — it will draw the "
                    + "bind pose. Set its Root Bone, or re-import the source.", meshName());
        }
        return null;
    }

    // ---- inspector / serialization ----

    @Override
    public void remapReferences(Map<UUID, UUID> oldToNew) {
        rootBone.remap(oldToNew);
        for (ESObjectRef bone : bones) {
            if (bone != null) {
                bone.remap(oldToNew);
            }
        }
        resolvedAgainst = null;
    }

    /** Re-deriving the rig is deferred to {@link #rebindByName()}; this only drops the cache. */
    @Override
    public void afterDeserialize() {
        super.afterDeserialize();
        resolvedAgainst = null;
    }
}
