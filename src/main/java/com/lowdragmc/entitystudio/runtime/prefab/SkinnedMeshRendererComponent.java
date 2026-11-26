package com.lowdragmc.entitystudio.runtime.prefab;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.cloth.ClothAsset;
import com.lowdragmc.entitystudio.core.cloth.ClothSimulation;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.script.ScriptPin;
import com.lowdragmc.entitystudio.core.script.ScriptProperty;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigList;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigSetter;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.syncdata.annotation.Persisted;
import java.lang.reflect.Field;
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

    /**
     * The cloth this mesh wears (doc 72 §4.2): which part of it is cloth and how it moves. Only a cloth made for this
     * renderer's mesh is put on; any other is left off and said once. A cape worn over a body is an object of its own:
     * its mesh, this renderer and this cloth, its bones bound to the body's.
     *
     * @implNote Unreal keeps its clothing on the skeletal mesh asset, which its component simulates; here the cloth is
     *           an asset of its own (an imported mesh is rewritten on reimport), put on by the renderer.
     */
    @Configurable(name = "es.renderer.cloth", tips = "es.renderer.cloth.tips")
    @ESAssetRef(ESAssetKinds.CLOTH_ID)
    private AssetRef cloth = AssetRef.EMPTY;

    /**
     * The last size bracket the cloth still simulates at — 0 the biggest on screen, 1 and 2 smaller (the update rate's
     * two thresholds) — and past it the cloth's part is drawn as skinned, starting again from rest when the body comes
     * closer. A body has to stay past it, or back, for a moment before that happens. -1 (the default) simulates it at
     * every size.
     *
     * @implNote Unreal stops simulating a cloth past a mesh LOD and has no other budget for it; with no mesh LODs here
     *           the bracket is the one skeletal controls' LOD thresholds are compared against (doc 72 §4.10):
     *           {@code ESUpdateRate.tier}, and so 0 for a blueprint opted out of its update rate.
     */
    @Configurable(name = "es.renderer.cloth_size_threshold", tips = "es.renderer.cloth_size_threshold.tips")
    @ConfigNumber(
            range = {-1, MAX_CLOTH_SIZE_THRESHOLD},
            wheel = 1)
    @ScriptProperty(getter = "clothSizeThreshold", setter = "setClothSizeThreshold", category = CLOTH_CATEGORY)
    private int clothSizeThreshold = -1;

    /** The last bracket there is with the update rate's thresholds: past it, a body is not drawn at all. */
    static final int MAX_CLOTH_SIZE_THRESHOLD = 2;

    /**
     * Whether the cloth also collides with the blocks around it: their collision boxes, found each frame near where the
     * cloth hangs. Off by default; costs more the more blocks are near. In an editor's preview there is no level, so
     * nothing to meet.
     *
     * @implNote Doc 72 §4.8. Unreal's {@code bCollideWithEnvironment} ({@code SkeletalMeshComponent.h:802-804}), off
     *           by default there too; the boxes and their padding are its {@code EnvironmentalCollisions.cpp}'s,
     *           gathered on the render thread ({@code ClothBlocks}).
     */
    @Configurable(name = "es.renderer.cloth_collide_with_blocks", tips = "es.renderer.cloth_collide_with_blocks.tips")
    @ScriptProperty(
            getter = "clothCollidesWithBlocks",
            setter = "setClothCollidesWithBlocks",
            category = CLOTH_CATEGORY,
            keywords = {"environment"})
    private boolean clothCollidesWithBlocks;

    /**
     * Whether the cloth is made at all: off, the cloth's part is drawn as skinned and nothing of it is simulated or
     * kept. Taken up when the cloth is next made — a cloth already running goes on until Recreate Clothing Actors.
     *
     * @implNote Unreal's {@code bAllowClothActors} ({@code SkeletalMeshComponent.h:757-762}), on by default, with
     *     {@code SetAllowClothActors} / {@code GetAllowClothActors} ({@code :1374-1378}).
     */
    @Configurable(name = "es.renderer.allow_cloth_actors", tips = "es.renderer.allow_cloth_actors.tips")
    @ScriptProperty(getter = "allowClothActors", setter = "setAllowClothActors", category = CLOTH_CATEGORY)
    private boolean allowClothActors = true;

    /**
     * Whether the cloth is held still and its part drawn as skinned, the animation alone: on, it is not simulated; off
     * again, it starts from rest where the body is then.
     *
     * @implNote Unreal's {@code bDisableClothSimulation} ({@code SkeletalMeshComponent.h:765-766}). Unreal keeps the
     *     stale state and carries on from it when switched back; here it starts from rest, as a cloth that was out of
     *     sight does, so it is not thrown by wherever the body went meanwhile.
     */
    @Configurable(name = "es.renderer.disable_cloth_simulation", tips = "es.renderer.disable_cloth_simulation.tips")
    @ScriptProperty(getter = "disableClothSimulation", setter = "setDisableClothSimulation", category = CLOTH_CATEGORY)
    private boolean disableClothSimulation;

    @Nullable
    private transient ClothInstance clothInstance;

    private final transient ClothInteractor clothInteractor = new ClothInteractor();

    private final transient ClothCollisionSources clothCollisionSources = new ClothCollisionSources();

    @Nullable
    private transient ClothAsset resolvedCloth;

    @Nullable
    private transient String resolvedClothFor;

    private transient int resolvedClothGeneration;
    private final transient AssetRetry clothRetry = new AssetRetry();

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
     * Every joint at or below a hidden bone shrinks to {@link #COLLAPSED} at the highest hidden bone above it, so a
     * hidden head takes its jaw and eyes to one point rather than each to its own.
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
                // shader's normalize of that is NaN — black or flickering pixels on a smooth seam stretched to the
                // point.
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
        resolveBones();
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

    private void resolveBones() {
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
    }

    /**
     * The object driving each mesh joint, in the mesh's order — a null for one that drives nothing. A new array when the
     * binding changes. Render thread.
     */
    ESObject[] boneObjects() {
        if (owner == null) {
            return resolved;
        }
        resolveBones();
        return resolved;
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

    // ---- cloth (doc 72) ----

    /** The cloth this renderer wears; empty for none. */
    @ScriptCallable(name = "getCloth", pure = true, category = CLOTH_CATEGORY)
    @ScriptPin(kind = "asset:" + ESAssetKinds.CLOTH_ID)
    public String clothRef() {
        return cloth.ref();
    }

    /**
     * Puts a cloth on this renderer's mesh, taking the one it wore off: only a cloth made for this mesh is worn. The new
     * one starts from rest on the next frame; empty for none.
     *
     * @param cloth the cloth to wear
     */
    @ScriptCallable(name = "setCloth", category = CLOTH_CATEGORY)
    public void setCloth(@ScriptPin(kind = "asset:" + ESAssetKinds.CLOTH_ID) String cloth) {
        setClothRef(AssetRef.of(cloth));
    }

    private static final String CLOTH_CATEGORY = "es_cloth";

    /** Takes the old cloth off at once; the new one starts from rest on the next frame its pose source runs. */
    @ConfigSetter(field = "cloth")
    public void setClothRef(@Nullable AssetRef ref) {
        AssetRef next = ref == null ? AssetRef.EMPTY : ref;
        if (next.equals(cloth)) {
            return;
        }
        cloth = next;
        dropCloth();
        notePostPoseChanged();
    }

    public int clothSizeThreshold() {
        return clothSizeThreshold;
    }

    /** See the field: the last size bracket the cloth simulates at, -1 for all of them. */
    public void setClothSizeThreshold(int threshold) {
        clothSizeThreshold = Math.clamp(threshold, -1, MAX_CLOTH_SIZE_THRESHOLD);
    }

    /** Whether the cloth collides with the blocks around it; see the field. */
    public boolean clothCollidesWithBlocks() {
        return clothCollidesWithBlocks;
    }

    /** Turns the cloth's collision with the blocks around it on or off, from the next frame. */
    public void setClothCollidesWithBlocks(boolean collide) {
        clothCollidesWithBlocks = collide;
    }

    /** Whether the cloth is made at all; see the field. */
    public boolean allowClothActors() {
        return allowClothActors;
    }

    /** Whether the cloth is made at all, from when it is next made (Recreate Clothing Actors makes it now). */
    public void setAllowClothActors(boolean allow) {
        allowClothActors = allow;
    }

    /** Whether the cloth is held still, its part drawn as skinned; see the field. */
    public boolean disableClothSimulation() {
        return disableClothSimulation;
    }

    /** Holds the cloth still and draws its part as skinned, or lets it simulate again from rest, from the next frame. */
    public void setDisableClothSimulation(boolean disable) {
        disableClothSimulation = disable;
    }

    /**
     * What changes this renderer's cloth while it runs: its material, its pull toward the animation, damping, gravity,
     * collision, how much of the body's movement it feels, the air, and the solver's counts; and what it reads back
     * of the last frame. Always there, cloth or not: what is set on it waits for a cloth, and lasts when the cloth is
     * put on again.
     *
     * @implNote Unreal's {@code GetClothingSimulationInteractor}, which also stands for the one cloth's own interactor
     *     ({@code GetClothingInteractor}: a renderer runs one cloth). What Unreal has on the component itself (blend
     *     weight, max distance scale, velocity scale, the teleport thresholds, suspend, resume, teleport) is on this
     *     renderer, as there.
     */
    @ScriptCallable(name = "getClothingSimulationInteractor", pure = true, category = CLOTH_CATEGORY)
    public ClothInteractor clothInteractor() {
        return clothInteractor;
    }

    /**
     * How far the drawn mesh goes from skinned toward the cloth: 0 drawn as skinned, 1 (the default) all cloth.
     *
     * @param weight 0 to 1
     * @implNote Unreal's {@code ClothBlendWeight}.
     */
    @ScriptCallable(name = "setClothBlendWeight", category = CLOTH_CATEGORY)
    public void setClothBlendWeight(float weight) {
        clothInteractor.setBlendWeight(weight);
    }

    /**
     * How far the drawn mesh goes from skinned toward the cloth: 0 drawn as skinned, 1 all cloth.
     *
     * @implNote Unreal's {@code ClothBlendWeight}.
     */
    @ScriptCallable(name = "getClothBlendWeight", pure = true, category = CLOTH_CATEGORY)
    public float clothBlendWeight() {
        return clothInteractor.blendWeight();
    }

    /**
     * Every painted max distance times this: below 1 the cloth keeps closer to where the animation has it, 0 holds it
     * there; 1 as painted.
     *
     * @param scale 0 or more
     * @implNote Unreal's {@code SetClothMaxDistanceScale}.
     */
    @ScriptCallable(name = "setClothMaxDistanceScale", category = CLOTH_CATEGORY)
    public void setClothMaxDistanceScale(float scale) {
        clothInteractor.setMaxDistanceScale(scale);
    }

    /**
     * What every painted max distance is multiplied by; 1 as painted.
     *
     * @implNote Unreal's {@code GetClothMaxDistanceScale}.
     */
    @ScriptCallable(name = "getClothMaxDistanceScale", pure = true, category = CLOTH_CATEGORY)
    public float clothMaxDistanceScale() {
        return clothInteractor.maxDistanceScale();
    }

    /**
     * How much of the body's movement the cloth feels at all: 1 (the default) all of it, 0 none, so it moves along with
     * the body like a part of it.
     *
     * @param scale 0 to 1
     * @implNote Unreal's {@code ClothVelocityScale}.
     */
    @ScriptCallable(name = "setClothVelocityScale", category = CLOTH_CATEGORY)
    public void setClothVelocityScale(float scale) {
        clothInteractor.setVelocityScale(scale);
    }

    /**
     * How much of the body's movement the cloth feels at all: 1 all of it, 0 none.
     *
     * @implNote Unreal's {@code ClothVelocityScale}.
     */
    @ScriptCallable(name = "getClothVelocityScale", pure = true, category = CLOTH_CATEGORY)
    public float clothVelocityScale() {
        return clothInteractor.velocityScale();
    }

    /**
     * How far, in blocks, the bone the cloth hangs from may move in one frame before the cloth is carried over with it
     * instead of being thrown by the move; 0 or less never. 3 to start with.
     *
     * @param threshold blocks
     * @implNote Unreal's {@code SetTeleportDistanceThreshold} ({@code SkeletalMeshComponent.h:1611-1619}), 300 cm
     *     there.
     */
    @ScriptCallable(name = "setTeleportDistanceThreshold", category = CLOTH_CATEGORY)
    public void setTeleportDistanceThreshold(float threshold) {
        clothInteractor.setTeleportDistanceThreshold(threshold);
    }

    /**
     * How far, in blocks, the bone the cloth hangs from may move in one frame before the cloth is carried over; 0 or
     * less never.
     *
     * @implNote Unreal's {@code GetTeleportDistanceThreshold}.
     */
    @ScriptCallable(name = "getTeleportDistanceThreshold", pure = true, category = CLOTH_CATEGORY)
    public float teleportDistanceThreshold() {
        return clothInteractor.teleportDistanceThreshold();
    }

    /**
     * How far, in degrees, the bone the cloth hangs from may turn in one frame before the cloth is carried over with it;
     * 0 (the default) or less never.
     *
     * @param threshold degrees
     * @implNote Unreal's {@code SetTeleportRotationThreshold} ({@code SkeletalMeshComponent.h:1595-1603}).
     */
    @ScriptCallable(name = "setTeleportRotationThreshold", category = CLOTH_CATEGORY)
    public void setTeleportRotationThreshold(float threshold) {
        clothInteractor.setTeleportRotationThreshold(threshold);
    }

    /**
     * How far, in degrees, the bone the cloth hangs from may turn in one frame before the cloth is carried over; 0 or
     * less never.
     *
     * @implNote Unreal's {@code GetTeleportRotationThreshold}.
     */
    @ScriptCallable(name = "getTeleportRotationThreshold", pure = true, category = CLOTH_CATEGORY)
    public float teleportRotationThreshold() {
        return clothInteractor.teleportRotationThreshold();
    }

    /**
     * Whether a jump past the teleport thresholds also puts the cloth back to how it hangs at rest; on to start with.
     *
     * @param reset back to rest after such a jump, or only carried over
     * @implNote Unreal's {@code bResetAfterTeleport} ({@code SkeletalMeshComponent.h:828-830}).
     */
    @ScriptCallable(name = "setResetAfterTeleport", category = CLOTH_CATEGORY)
    public void setResetAfterTeleport(boolean reset) {
        clothInteractor.setResetAfterTeleport(reset);
    }

    /**
     * Whether a jump past the teleport thresholds also puts the cloth back to how it hangs at rest.
     *
     * @implNote Unreal's {@code bResetAfterTeleport}.
     */
    @ScriptCallable(name = "getResetAfterTeleport", pure = true, category = CLOTH_CATEGORY)
    public boolean resetAfterTeleport() {
        return clothInteractor.resetAfterTeleport();
    }

    /**
     * What the cloth's next frame is asked to be: carried over (a teleport), put back to rest as well, or neither —
     * by Force Cloth Next Update Teleport and its like, or by the cloth itself on resuming.
     *
     * @implNote Unreal's {@code ClothTeleportMode} ({@code SkeletalMeshComponent.h:687-689}), read only.
     */
    @ScriptCallable(name = "getClothTeleportMode", pure = true, category = CLOTH_CATEGORY)
    public ClothSimulation.TeleportMode clothTeleportMode() {
        ClothInstance running = clothInstance;
        return clothInteractor.requestedTeleportMode(running == null ? null : running.simulation());
    }

    /**
     * Takes back a teleport or a reset asked for the cloth's next frame: it goes on as it was.
     *
     * @implNote Unreal's {@code ResetClothTeleportMode} ({@code SkeletalMeshComponent.h:1413-1417}).
     */
    @ScriptCallable(name = "resetClothTeleportMode", category = CLOTH_CATEGORY)
    public void resetClothTeleportMode() {
        clothInteractor.resetTeleportMode();
    }

    /**
     * Makes the cloth again on the next frame: a new simulation, from rest, with what is set on the interactor; Allow
     * Cloth Actors taken up as it is now.
     *
     * @implNote Unreal's {@code RecreateClothingActors} ({@code SkeletalMeshComponent.h:2555-2557}).
     */
    @ScriptCallable(name = "recreateClothingActors", category = CLOTH_CATEGORY)
    public void recreateClothingActors() {
        clothInteractor.recreate();
    }

    /**
     * Makes the cloth collide with another renderer's body too: the spheres, capsules and tapered capsules of a physics
     * asset, each where that renderer's bone of its name is, every frame. A cape worn over armour another renderer
     * draws, say. The same pair twice is added once.
     *
     * @param sourceComponent     the renderer whose bones carry the shapes
     * @param sourcePhysicsAsset  the shapes; its boxes and convex shapes are left out
     * @implNote Unreal's {@code AddClothCollisionSource} ({@code SkeletalMeshComponent.h:2598-2599}); the shapes it
     *     takes are its {@code ExtractCollisions}'. The other renderer's bones are read as it has them when this cloth's
     *     frame starts, which for a body whose pose runs alongside is the frame before: Unreal orders the two ticks.
     */
    @ScriptCallable(name = "addClothCollisionSource", category = CLOTH_CATEGORY)
    public void addClothCollisionSource(
            SkinnedMeshRendererComponent sourceComponent,
            @ScriptPin(kind = "asset:" + ESAssetKinds.PHYSICS_ASSET_ID) String sourcePhysicsAsset) {
        if (sourceComponent != null && sourcePhysicsAsset != null) {
            clothCollisionSources.add(sourceComponent, sourcePhysicsAsset);
        }
    }

    /**
     * Stops the cloth colliding with a renderer added by Add Cloth Collision Source, whatever physics assets it was
     * added with.
     *
     * @param sourceComponent the renderer added
     * @implNote Unreal's {@code RemoveClothCollisionSources}.
     */
    @ScriptCallable(name = "removeClothCollisionSources", category = CLOTH_CATEGORY)
    public void removeClothCollisionSources(SkinnedMeshRendererComponent sourceComponent) {
        clothCollisionSources.remove(sourceComponent);
    }

    /**
     * Stops the cloth colliding with one renderer and physics asset added by Add Cloth Collision Source.
     *
     * @param sourceComponent    the renderer added
     * @param sourcePhysicsAsset the physics asset it was added with
     * @implNote Unreal's {@code RemoveClothCollisionSource}.
     */
    @ScriptCallable(name = "removeClothCollisionSource", category = CLOTH_CATEGORY)
    public void removeClothCollisionSource(
            SkinnedMeshRendererComponent sourceComponent,
            @ScriptPin(kind = "asset:" + ESAssetKinds.PHYSICS_ASSET_ID) String sourcePhysicsAsset) {
        if (sourcePhysicsAsset != null) {
            clothCollisionSources.remove(sourceComponent, sourcePhysicsAsset);
        }
    }

    /**
     * Stops the cloth colliding with every renderer added by Add Cloth Collision Source.
     *
     * @implNote Unreal's {@code ResetClothCollisionSources}.
     */
    @ScriptCallable(name = "resetClothCollisionSources", category = CLOTH_CATEGORY)
    public void resetClothCollisionSources() {
        clothCollisionSources.clear();
    }

    /** The other renderers' shapes the cloth collides with: what the cloth reads each frame. */
    ClothCollisionSources clothCollisionSources() {
        return clothCollisionSources;
    }

    /** How many renderer and physics asset pairs the cloth collides with besides its own (for a test). */
    public int clothCollisionSourceCount() {
        return clothCollisionSources.size();
    }

    /**
     * Stops simulating the cloth: it keeps its last shape and is carried along with the body until Resume Clothing
     * Simulation.
     *
     * @implNote Unreal's {@code SuspendClothingSimulation}.
     */
    @ScriptCallable(name = "suspendClothingSimulation", category = CLOTH_CATEGORY)
    public void suspendClothingSimulation() {
        clothInteractor.suspend();
    }

    /**
     * Simulates the cloth again, from where the body is now, so the time it was stopped is not felt as one jerk.
     *
     * @implNote Unreal's {@code ResumeClothingSimulation}.
     */
    @ScriptCallable(name = "resumeClothingSimulation", category = CLOTH_CATEGORY)
    public void resumeClothingSimulation() {
        clothInteractor.resume();
    }

    /**
     * Whether the cloth is stopped by Suspend Clothing Simulation.
     *
     * @implNote Unreal's {@code IsClothingSimulationSuspended}.
     */
    @ScriptCallable(name = "isClothingSimulationSuspended", pure = true, category = CLOTH_CATEGORY)
    public boolean isClothingSimulationSuspended() {
        return clothInteractor.isSuspended();
    }

    /**
     * On the next frame, carries the cloth over with the body as it hangs, without the movement throwing it: for a body
     * moved far in one go.
     *
     * @implNote Unreal's {@code ForceClothNextUpdateTeleport}.
     */
    @ScriptCallable(name = "forceClothNextUpdateTeleport", category = CLOTH_CATEGORY)
    public void forceClothNextUpdateTeleport() {
        clothInteractor.teleport();
    }

    /**
     * On the next frame, puts the cloth back to how it hangs at rest, still.
     *
     * @implNote Unreal's {@code ForceClothNextUpdateTeleportAndReset}.
     */
    @ScriptCallable(name = "forceClothNextUpdateTeleportAndReset", category = CLOTH_CATEGORY)
    public void forceClothNextUpdateTeleportAndReset() {
        clothInteractor.teleportAndReset();
    }

    /**
     * The cloth as it runs: what it last left to draw and its simulation, for reading. Null while this renderer wears
     * none, or before the pose source driving it has run a frame.
     */
    @Nullable
    public ClothInstance clothInstance() {
        return clothInstance;
    }

    /**
     * Wears {@code asset} itself rather than the one {@link #clothRef()} names — a cloth that is not in the library as it
     * is now, such as one open in an editor with unsaved changes. Changing it in place is fine as long as it says so
     * ({@link ClothAsset#changed()}). Not saved; null goes back to the reference.
     */
    public void wearCloth(@Nullable ClothAsset asset) {
        if (asset == worn) {
            return;
        }
        worn = asset;
        dropCloth();
        notePostPoseChanged();
    }

    /** What {@link #wearCloth} put on, or null. */
    @Nullable
    public ClothAsset wornCloth() {
        return worn;
    }

    @Nullable
    private transient ClothAsset worn;

    /** The cloth's stage, made on first ask, or null with no cloth set: what a pose source runs after its pose. */
    @Nullable
    ClothInstance clothStage() {
        if (cloth.isEmpty() && worn == null) {
            return null;
        }
        if (clothInstance == null) {
            clothInstance = new ClothInstance(this);
        }
        return clothInstance;
    }

    /**
     * The part of {@code drawn} the cloth is only simulated on, never drawn — a stand-in driving the drawn part, when the
     * cloth says so ({@link ClothAsset#hideSimMesh}); -1 for none. Left out whether the cloth runs or not: held still,
     * too small on screen, its build on its way, or with no pose source to run it. Not once the cloth was left off this
     * mesh. Render thread.
     */
    public int hiddenClothSubmesh(Mesh drawn) {
        if (cloth.isEmpty() && worn == null) {
            return -1;
        }
        ClothInstance running = clothInstance;
        if (running != null && running.follows()) {
            return running.hiddenSubmesh(drawn);
        }
        // nothing ran it yet: a cloth named for this mesh is taken at its word, as its build would be until refused
        ClothAsset wearing = resolvedCloth();
        return wearing != null && wearing.mesh.equals(meshName()) ? ClothInstance.standIn(wearing, drawn) : -1;
    }

    /** The cloth asset, looked up again after a reload; null while it does not resolve. Render thread. */
    @Nullable
    ClothAsset resolvedCloth() {
        if (worn != null) {
            return worn;
        }
        String ref = cloth.ref();
        int generation = ESAssets.reloadGeneration();
        boolean same = ref.equals(resolvedClothFor) && generation == resolvedClothGeneration;
        if (same && (resolvedCloth != null || cloth.isEmpty() || clothRetry.waiting())) {
            return resolvedCloth;
        }
        resolvedClothFor = ref;
        resolvedClothGeneration = generation;
        resolvedCloth = assets().get(ESAssetKinds.CLOTH, ref);
        if (resolvedCloth == null) {
            clothRetry.failed();
        } else {
            clothRetry.resolved();
        }
        return resolvedCloth;
    }

    private void dropCloth() {
        clothInstance = null;
        resolvedClothFor = null;
        clothRetry.reset();
    }

    /** This tree's pose sources look for their stages again ({@link ESObject#postPoseEpoch}). */
    private void notePostPoseChanged() {
        if (owner != null) {
            owner.notePostPoseChanged();
        }
    }

    // ---- inspector / serialization ----

    /** The rows that say how a cloth runs: shown only while the renderer wears one. */
    private static final Set<String> CLOTH_ONLY_ROWS =
            Set.of("clothSizeThreshold", "clothCollidesWithBlocks", "allowClothActors", "disableClothSimulation");

    @Override
    public void buildConfigurator(ConfiguratorGroup father) {
        super.buildConfigurator(father);
        Configurator clothRow = null;
        List<Configurator> clothOnly = new ArrayList<>(CLOTH_ONLY_ROWS.size());
        for (Configurator row : father.getConfigurators()) {
            Field field = row.getSourceField();
            if (field == null || field.getDeclaringClass() != SkinnedMeshRendererComponent.class) {
                continue;
            }
            if (field.getName().equals("cloth")) {
                clothRow = row;
            } else if (CLOTH_ONLY_ROWS.contains(field.getName())) {
                clothOnly.add(row);
            }
        }
        if (clothRow == null || clothOnly.isEmpty()) {
            return;
        }
        showClothRows(clothOnly);
        // the Cloth row's tick, not theirs: a hidden row is not ticked, so it would never come back
        clothRow.addEventListener(UIEvents.TICK, e -> showClothRows(clothOnly));
    }

    private void showClothRows(List<Configurator> rows) {
        boolean wears = !cloth.isEmpty() || worn != null;
        for (int i = 0; i < rows.size(); i++) {
            rows.get(i).setDisplay(wears);
        }
    }

    /**
     * Re-deriving the rig is deferred to {@link #rebindByName()}; this only drops the cache. The tree's sources look for
     * cloths again only if this renderer wears one or wore one: reading in a body with none costs nobody a walk.
     */
    @Override
    public void afterDeserialize() {
        super.afterDeserialize();
        resolvedAgainst = null;
        boolean wore = clothInstance != null;
        dropCloth();
        if (wore || !cloth.isEmpty()) {
            notePostPoseChanged();
        }
    }
}
