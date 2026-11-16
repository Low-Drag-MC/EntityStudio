package com.lowdragmc.entitystudio.runtime.prefab;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.script.ScriptProperty;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigList;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigSetter;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import com.lowdragmc.lowdraglib2.syncdata.annotation.Persisted;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;

/**
 * Deforms a mesh by a set of bone objects — Unity's SkinnedMeshRenderer.
 *
 * <p>It states which bones it uses. The mesh carries its list of skin joints (glTF puts it there), and {@link #bones}
 * holds one object reference per entry, wired at import by what created both the bones and this component. At draw
 * time there is no name lookup or ancestor search: the palette is {@code bones[i].world × inverseBind[i]}. A renderer
 * that found its rig by looking around could not say what it depends on, would fall silently to the bind pose when the
 * guess failed, and would change behaviour when moved in the hierarchy; this one can be pointed anywhere and what
 * drives it is visible in the inspector.
 *
 * <p>Like Unity's, it ignores its own transform: vertices are authored in the rig's space, so the draw happens at the
 * tree root and the bones carry the rest.
 */
public class SkinnedMeshRendererComponent extends MeshRendererBase {

    /**
     * The rig this mesh belongs to. Not used for drawing ({@link #bones} is), but what {@link #rebindByName()}
     * searches and the inspector shows as the rig.
     */
    @Configurable(name = "es.renderer.root_bone")
    private ESObjectRef rootBone = new ESObjectRef();

    /**
     * Bounded by the mesh's own box as imported, carried by its root, never by its pose source's physics bodies.
     *
     * @implNote Unreal's {@code bComponentUseFixedSkelBounds}.
     */
    @Configurable(name = "es.bounds.use_fixed_skel_bounds", tips = "es.bounds.use_fixed_skel_bounds.tips")
    @ScriptProperty(
            name = "componentUseFixedSkelBounds",
            getter = "useFixedSkelBounds",
            setter = "setUseFixedSkelBounds",
            category = "es_rendering")
    private boolean useFixedSkelBounds;

    /**
     * Bounded by every body of its pose source's physics asset, not only those set to Consider for Bounds.
     *
     * @implNote Unreal's {@code bConsiderAllBodiesForBounds}.
     */
    @Configurable(name = "es.bounds.consider_all_bodies", tips = "es.bounds.consider_all_bodies.tips")
    @ScriptProperty(
            getter = "considerAllBodiesForBounds",
            setter = "setConsiderAllBodiesForBounds",
            category = "es_rendering")
    private boolean considerAllBodiesForBounds;

    public boolean useFixedSkelBounds() {
        return useFixedSkelBounds;
    }

    public void setUseFixedSkelBounds(boolean useFixedSkelBounds) {
        this.useFixedSkelBounds = useFixedSkelBounds;
    }

    public boolean considerAllBodiesForBounds() {
        return considerAllBodiesForBounds;
    }

    public void setConsiderAllBodiesForBounds(boolean considerAllBodiesForBounds) {
        this.considerAllBodiesForBounds = considerAllBodiesForBounds;
    }

    /**
     * One per mesh skin joint, in the mesh's own order. Unset entries do not deform. Persisted but not configured (a
     * hundred-bone character would show a hundred rows): set through {@link #rootBone} and {@link #rebindByName()}.
     */
    @Persisted
    private ESObjectRef[] bones = new ESObjectRef[0];

    /**
     * Whether this character's deformed vertices are cached — see {@link DeformCacheUsage}. {@code AUTO} by default,
     * which today means no (doc 35 §6.5). A row because what would change the answer is invisible to the renderer:
     * how many passes a shader pack adds, whether this character moves, whether the frame is CPU-bound.
     */
    @Configurable(name = "es.renderer.deform_cache", tips = "es.renderer.deform_cache.tips")
    private DeformCacheUsage deformCache = DeformCacheUsage.AUTO;

    /**
     * Bones collapsed while this mesh is drawn from inside its own body, in first person (doc 67 §6.4): the head of a
     * body drawn again for first person, which would otherwise fill the camera. Each takes the bones below it along,
     * and the vertices they carry shrink to the point the bone stands at. Nothing changes in third person.
     *
     * @implNote Unreal's {@code USkinnedMeshComponent::HideBoneByName}, which scales the bone to zero; there it is
     *           called at run time, here it is a setting of the mesh, as the head of a body does not move.
     */
    @Configurable(name = "es.renderer.hidden_in_first_person", tips = "es.renderer.hidden_in_first_person.tips")
    @ConfigList(canReorder = false)
    private List<ESObjectRef> hiddenInFirstPerson = new ArrayList<>();

    /** How small a collapsed joint is: far under a pixel, and still a direction for its normals. */
    private static final float COLLAPSED = 1e-4f;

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
    public DeformCacheUsage deformCacheUsage() {
        return deformCache;
    }

    public void setDeformCacheUsage(DeformCacheUsage usage) {
        this.deformCache = usage == null ? DeformCacheUsage.AUTO : usage;
    }

    /** Points the renderer at a rig and re-derives {@link #bones} from it. */
    public void setRootBone(@Nullable ESObject root) {
        setRootBoneRef(new ESObjectRef(root));
    }

    /**
     * Re-derives the bones: an authoring action, so on the write and not the draw. A no-op while deserializing (the
     * mesh is not resolved yet), so the array just read stands.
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
     * Wires the bone array directly, as the importer does with both halves in hand.
     *
     * @param boneObjects a null entry means "this joint drives nothing", stored as an unset reference so the array
     *                    never holds a null
     */
    public void setBones(ESObject[] boneObjects) {
        bones = new ESObjectRef[boneObjects.length];
        for (int i = 0; i < boneObjects.length; i++) {
            bones[i] = boneObjects[i] == null ? new ESObjectRef() : new ESObjectRef(boneObjects[i]);
        }
        resolvedAgainst = null;
    }

    /**
     * Fills {@link #bones} by matching the mesh's joint names against the objects under {@link #rootBone}. The one
     * place a name lookup is allowed, as an authoring action: hand-built trees and re-pointed rigs need a way to
     * produce the array an import writes directly. The result is baked.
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
     * <p>Here rather than in the drawer: which objects drive which joints is a fact about the tree, and a hit query
     * against an animated body needs this array (doc 16 §6). Building a palette for a shader is drawing, in the
     * drawer.
     *
     * <p>Null is logged once: an unbound renderer draws its bind pose, which looks enough like a working character to
     * be mistaken for one.
     */
    @Nullable
    public Matrix4f[] boneMatrices() {
        return boneMatrices(false);
    }

    /**
     * As {@link #boneMatrices()}, and seen from inside the body when {@code firstPerson}: the bones in
     * {@link #hiddenInFirstPerson}, and those below them, collapsed to a point.
     */
    @Nullable
    public Matrix4f[] boneMatrices(boolean firstPerson) {
        Matrix4f[] matrices = posedBoneMatrices();
        if (matrices != null && firstPerson && !hiddenInFirstPerson.isEmpty()) {
            collapseHidden();
        }
        return matrices;
    }

    public List<ESObjectRef> hiddenInFirstPerson() {
        return hiddenInFirstPerson;
    }

    /**
     * Every joint at or below a hidden bone shrinks to {@link #COLLAPSED} at the highest hidden bone above it, so a hidden head
     * takes its jaw and eyes to one point rather than each to its own.
     */
    private void collapseHidden() {
        ESObject root = owner.root();
        Set<ESObject> hidden = Collections.newSetFromMap(new IdentityHashMap<>());
        for (ESObjectRef ref : hiddenInFirstPerson) {
            ESObject bone = ref == null ? null : ref.resolve(root);
            if (bone != null) {
                hidden.add(bone);
            }
        }
        if (hidden.isEmpty()) {
            return;
        }
        for (int i = 0; i < resolved.length; i++) {
            ESObject highest = null;
            for (ESObject object = resolved[i]; object != null; object = object.parent()) {
                if (hidden.contains(object)) {
                    highest = object;
                }
            }
            if (highest != null) {
                Matrix4f at = highest.transform().localToWorld();
                float x = at.m30();
                float y = at.m31();
                float z = at.m32();
                // Not zero: a vertex carried only by collapsed joints would skin its normal to nothing, and the
                // shader's
                // normalize of that is NaN — black or flickering pixels on a smooth seam stretched to the point.
                boneWorld[i].scaling(COLLAPSED).setTranslation(x, y, z);
            }
        }
    }

    @Nullable
    private Matrix4f[] posedBoneMatrices() {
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
                // copied, not aliased: localToWorld() returns the transform's scratch matrix, rewritten by its next
                // call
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
            EntityStudio.LOGGER.warn(
                    "SkinnedMeshRenderer '{}' has no bones bound — it will draw the "
                            + "bind pose. Set its Root Bone, or re-import the source.",
                    meshName());
        }
        return null;
    }

    // ---- inspector / serialization ----

    /** Re-deriving the rig is deferred to {@link #rebindByName()}; this only drops the cache. */
    @Override
    public void afterDeserialize() {
        super.afterDeserialize();
        resolvedAgainst = null;
    }
}
