package com.lowdragmc.entitystudio.runtime.prefab;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.script.ScriptPin;
import com.lowdragmc.entitystudio.core.skeleton.ModelPose;
import com.lowdragmc.entitystudio.core.util.AffineInverse;
import com.lowdragmc.entitystudio.core.util.Destroyable;
import com.lowdragmc.entitystudio.core.util.Rotations;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESMount;
import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
import com.lowdragmc.entitystudio.runtime.entity.StudioBodied;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntities;
import com.lowdragmc.entitystudio.runtime.far.FarBodies;
import com.lowdragmc.entitystudio.runtime.prefab.nesting.PrefabBaker;
import com.lowdragmc.entitystudio.runtime.prefab.nesting.PrefabLink;
import com.lowdragmc.entitystudio.runtime.script.ScriptContext;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3d;
import org.joml.Vector3f;

/**
 * The generic object of a prefab — Unity's GameObject: a name, an {@link ESTransform}, children and
 * {@link ESComponent}s. An entity in the world is an instance of one of these trees (doc 17 §2), which is why this
 * class is self-contained.
 *
 * <p>Not a scene-editor object (doc 17 §3'.4): entity data must not need an editor's scene graph, so nothing here
 * extends LDLib2's {@code SceneObject}; the editor adapts to this ({@code gui/editor/prefab/PrefabSceneAdapter}), the
 * same direction as {@link InspectorRefresh}. The transform is the exception: {@link ESTransform} implements
 * LDLib2's {@code ITransform}, so the editor's gizmo drives it directly.
 *
 * <p>Bones are objects (doc 17 §4), in the editor and the world alike: an import creates one per joint, and hanging a
 * sword on a hand is parenting it under that hand. The pose is not pushed down through them each frame; a driven
 * bone reads its matrix out of the {@link ModelPose} the animation already computed ({@link ESTransform#bindToJoint}).
 *
 * <p>Identity equality: two objects with the same name and transform are two objects, and the Hierarchy's tree nodes
 * and selection sets are keyed on instances.
 *
 * <p>From a script (doc 47) an object is the target of its own members — wired, or unwired the script's owner; a
 * component wired in means the object it sits on. Where it is lives on its {@link ESTransform}.
 */
@ScriptClass(category = "es_script")
public class ESObject implements ESTarget, Destroyable {

    private String name;
    /** Stable, persisted, and kept by {@link #copy()}. */
    private UUID uuid = UUID.randomUUID();
    /**
     * Whether this object runs at all — Unity's {@code activeSelf}, Unreal's {@code bIsActive}. Saved; covers the
     * whole subtree.
     *
     * <p>Off stops the tick, the per-frame animation and the drawing: a disabled object is not a hidden one, it is not
     * happening. Hence a separate flag from {@link #visible}: a boss's second phase is authored disabled and turned
     * on, and must not be animating in the meantime.
     *
     * <p>Off must not quietly take a body with it: see {@link ESComponent#isActive()} and
     * {@code ESEntityRuntime.drivingMover}, which hands the entity back to vanilla rather than leaving it steered by a
     * mover that is no longer running.
     */
    private boolean enabled = true;
    /**
     * Whether this object is drawn — Unreal's {@code bVisible}. Saved; covers the subtree. Only drawing: a hidden
     * object still ticks, animates and moves whatever it moves (an invisible collision proxy, a rig driving something
     * else).
     *
     * <p>Not the Hierarchy's eye toggle. It was, and hiding something to see past it wrote that into the asset and hid
     * it in the game too; the eye belongs to the editing session ({@code gui/editor/prefab/EditorVisibility}).
     */
    private boolean visible = true;
    /** See {@link #visibleDistance()}. */
    private float visibleDistance;
    /** Root-only: bumped whenever an object of this tree is given another {@link #visibleDistance}. */
    private int visibleDistanceEpoch;
    /** What {@link #visibleWithin()} found, under which root and at which of its shapes and distances. */
    private float within;

    @Nullable
    private ESObject withinRoot;

    private int withinShape, withinDistances;
    /**
     * Whether what the server changes about this object reaches clients: its two switches, how far away it is seen, its
     * local position, rotation and scale, and what it is attached to ({@link #attachTo}). Saved; off by default, since a
     * prefab and the scripts in it set an object up the same way on both sides. Unreal's {@code bReplicates} on a scene
     * component. Not the parent: re-parenting changes what the entity's state is numbered by.
     */
    private boolean replicates;
    /** The slot {@link #replicates} sends through, made the first time it is asked for. */
    @Nullable
    private ESObjectState replicatedState;
    /** Set when a nested prefab placed this object (editor trees and templates only); neither saved nor copied. */
    @Nullable
    private PrefabLink prefabLink;
    /** Root-only: how tall the prefab is, in blocks, or 0 when nothing measured it — see {@link #unitHeight()}. */
    private float unitHeight;
    /** Root-only: see {@link #wornAs()}. */
    private int wornAs = WORN_AS_AUTO;
    /** Root-only: see {@link #preMounts()}. */
    private List<PreMount> preMounts = List.of();
    /** Root-only: see {@link #preMountedAs()}. */
    private String preMountedAs = "";
    /** See {@link #attachedMount()}; blank while this object follows its own parent. */
    private String attachMount = "";
    /** See {@link #attachedObjectName()}. */
    private String attachObject = "";
    /** What {@link #attachTarget()} found, in which tree and at which of its shapes: a name is looked up once a shape. */
    @Nullable
    private ESObject attachFound;

    @Nullable
    private ESObject attachFoundIn;

    private int attachFoundEpoch;
    private AttachStatus attachStatus = AttachStatus.NONE;
    /** Root-only: bumped whenever an object of this tree is attached elsewhere or detached. */
    private int attachEpoch;

    /** {@link #wornAs()} left to whoever wears it. */
    public static final int WORN_AS_AUTO = -1;

    @Nullable
    private ESObject parent;

    private final List<ESObject> children = new ArrayList<>();
    private final List<ESComponent> components = new ArrayList<>();
    // views handed out instead of wrapping on every call: the render walk asks both for every object of every entity,
    // every frame
    private final List<ESObject> childrenView = Collections.unmodifiableList(children);
    private final List<ESComponent> componentsView = Collections.unmodifiableList(components);

    /** Where this object is. One object per {@code ESObject}, never null, never replaced. */
    private final ESTransform transform = new ESTransform(this);

    /**
     * Whether anything in this subtree has a component, or -1 for "not worked out yet". A rig is mostly bones with no
     * components, so the per-frame walks skip a whole branch on one check instead of a virtual call per object.
     */
    private int subtreeComponents = -1;

    /**
     * The tree this object belongs to: a cached pointer, not a walk — Unreal's {@code UActorComponent::OwnerPrivate},
     * because it is asked on every asset resolution of every component. Unreal checks the cache against the walked
     * answer in debug builds; ours is {@code PrefabInstanceTreeTest}, since a missed maintenance path is silent.
     *
     * <p>Null means nobody owns this tree: a detached subtree, a tree part-way through {@link #copy()}, an object built
     * by hand and not yet adopted. Components resolve nothing then: there is no side, so no library to ask.
     */
    @Nullable
    private PrefabInstance tree;

    public ESObject() {
        this("Object");
    }

    public ESObject(String name) {
        this.name = name;
    }

    /** What this object is called — the Hierarchy's row, and what Find Object finds it by. */
    @ScriptCallable(name = "getObjectName", pure = true)
    public String name() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public UUID uuid() {
        return uuid;
    }

    /** An object is the place it is: {@code this}. See {@link ESTarget}. */
    @Override
    public ESObject targetObject() {
        return this;
    }

    // ---- switches ----

    /**
     * This object's own switch, whatever its parents' are — the Hierarchy's check box. Whether it actually runs is Is
     * Active In Tree.
     *
     * @implNote Unity's {@code activeSelf}.
     */
    @ScriptCallable(name = "isObjectEnabled", pure = true, keywords = "active self")
    public boolean isEnabled() {
        return enabled;
    }

    /**
     * Switches this object — and everything under it — on or off. Off stops its ticking, its animation and its
     * drawing; every component on it and below hears it at once.
     *
     * @param enabled on or off
     * @implNote Unity's {@code SetActive}. Tells every component that stopped or started running
     * ({@link ESComponent#onEnable}, {@link ESComponent#onDisable}) at once, in both directions: "you are off now" is
     * only useful before what it should release has been missed for a frame.
     */
    @ScriptCallable(name = "setObjectEnabled", keywords = "set active")
    public void setEnabled(boolean enabled) {
        if (this.enabled == enabled) {
            return;
        }
        this.enabled = enabled;
        stateChanged();
        refreshActiveSubtree();
        seenFromAfar();
    }

    /** Enabled here and at every ancestor, saying nothing about whether anyone owns the tree. */
    public boolean isEnabledInTree() {
        for (ESObject object = this; object != null; object = object.parent) {
            if (!object.enabled) {
                return false;
            }
        }
        return true;
    }

    /**
     * Whether this object is actually running: switched on here and at every parent, and part of a live tree.
     *
     * @implNote Unity's {@code activeInHierarchy}. {@link #isEnabledInTree()} and in a tree somebody owns. The
     * ownership half makes it safe to act on: a tree part-way through deserialization has no owner, so nothing in it is
     * briefly "active" before its parents and siblings exist (the problem {@code onAttach} has). Anything that acts —
     * the mover deciding whether vanilla keeps the body, a component told it has started — needs this. Anything
     * describing the document, like a Hierarchy row greying out, wants {@link #isEnabledInTree()}: a tree the editor
     * has not adopted yet should not read as all off.
     */
    @ScriptCallable(name = "isActiveInTree", pure = true, keywords = "active in hierarchy")
    public boolean isActiveInTree() {
        return tree != null && isEnabledInTree();
    }

    /** This object's own {@link #visible} flag, ignoring its ancestors. */
    public boolean isVisible() {
        return visible;
    }

    public void setVisible(boolean visible) {
        if (this.visible != visible) {
            this.visible = visible;
            stateChanged();
        }
    }

    /** The furthest an object is seen from, blocks. */
    public static final float MAX_VISIBLE_DISTANCE = 4096f;

    /**
     * How far away this object, with everything under it, is seen, in blocks; 0 for no distance of its own. Only
     * drawing: it goes on as it was, seen or not.
     *
     * <p>A prefab's root says it for the whole entity: 0 is as far as Minecraft shows it, and any other distance takes
     * the place of that, nearer or further — past the render distance, and where its chunk is not loaded. An object
     * under it is hidden sooner than the rest at most, never seen from further.
     *
     * @implNote At a root Unreal's {@code AActor::NetCullDistanceSquared}, how far an actor is sent ({@code FarBodies},
     *     doc 99 §2.3); under it {@code UPrimitiveComponent::LDMaxDrawDistance} for a whole branch, measured as that is,
     *     to the nearest point of what each renderer draws ({@code RenderBounds}).
     */
    @ScriptCallable(name = "getVisibleDistance", pure = true, keywords = "far draw cull render view range")
    public float visibleDistance() {
        return visibleDistance;
    }

    /**
     * Sets how far away this object, with everything under it, is seen. Set on the server alone it reaches the players
     * when this object is set to replicate.
     *
     * @param distance in blocks, up to 4096; 0 for no distance of its own
     */
    @ScriptCallable(name = "setVisibleDistance", keywords = "far draw cull render view range")
    public void setVisibleDistance(float distance) {
        float now = visibleDistanceOf(distance);
        if (now == visibleDistance) {
            return;
        }
        visibleDistance = now;
        root().visibleDistanceEpoch++;
        stateChanged();
        seenFromAfar();
    }

    private static float visibleDistanceOf(float distance) {
        return distance > 0f ? Math.min(distance, MAX_VISIBLE_DISTANCE) : 0f;
    }

    public int visibleDistanceEpoch() {
        return visibleDistanceEpoch;
    }

    /**
     * The least {@link #visibleDistance} of this object and those above it, less the root's, which is the whole
     * entity's; 0 for none.
     */
    public float visibleWithin() {
        ESObject root = tree == null ? root() : tree.root();
        if (withinRoot != root || withinShape != root.structureEpoch || withinDistances != root.visibleDistanceEpoch) {
            float least = 0f;
            for (ESObject object = this; object.parent != null; object = object.parent) {
                float distance = object.visibleDistance;
                if (distance > 0f && (least == 0f || distance < least)) {
                    least = distance;
                }
            }
            within = least;
            withinRoot = root;
            withinShape = root.structureEpoch;
            withinDistances = root.visibleDistanceEpoch;
        }
        return within;
    }

    /** The server hears of a body whose prefab may have it seen from further than Minecraft sends it. */
    private void seenFromAfar() {
        Entity host = parent != null || visibleDistance == 0f || tree == null ? null : tree.host();
        if (host != null) {
            FarBodies.arrived(host);
        }
    }

    /** Whether this object sends its own state — see {@link #replicates}. */
    public boolean isReplicated() {
        return replicates;
    }

    /**
     * Switches {@link #replicates}. Part of what the tree is, as adding a component is — see
     * {@link ESComponent#setReplicated}: set it the same on both sides, in the prefab or before the tree runs.
     */
    public void setReplicated(boolean replicates) {
        if (this.replicates != replicates) {
            this.replicates = replicates;
            stateChanged();
            noteShapeChanged();
        }
    }

    /** The slot this object's own state goes through, or null while it does not replicate. */
    @Nullable
    public ESComponent replicatedState() {
        if (!replicates) {
            return null;
        }
        if (replicatedState == null) {
            replicatedState = new ESObjectState(this);
        }
        return replicatedState;
    }

    /** Something {@link #replicatedState()} sends changed: its switches, or its transform. */
    void stateChanged() {
        if (replicatedState != null) {
            replicatedState.markStateDirty();
        }
    }

    /**
     * This object was just put somewhere as a teleport: every component that went with it hears so
     * ({@link ESComponent#onTeleported}), as Unreal passes a teleport down its attachment tree
     * ({@code UpdateChildTransforms}). What went with it is what hangs from it ({@link ESTransform#parentSpace}): its
     * subtree less what is attached to another mount, and whatever another mount has attached to it or under it.
     */
    void teleported() {
        forEachInSubtree(object -> object.toldIfHangingFrom(this));
        PrefabInstance tree = this.tree;
        if (tree != null) {
            for (PrefabInstance other : tree.besides()) {
                other.root().forEachInSubtree(object -> object.toldIfHangingFrom(this));
            }
        }
    }

    private void toldIfHangingFrom(ESObject moved) {
        ESObject at = this;
        // bounded like closesLoop: attachTarget refuses a loop, but a walk must not trust that to end
        for (int steps = 0; at != null && steps < 4096; steps++) {
            if (at == moved) {
                for (int i = 0; i < components.size(); i++) {
                    components.get(i).onTeleported();
                }
                return;
            }
            ESObject target = at.attachTarget();
            at = target != null ? target : at.parent;
        }
    }

    /**
     * Visible here and at every parent. Not the whole of "will it be drawn": a switched-off object is not drawn
     * either.
     *
     * @implNote Nor is an object the editor hides for this session only. The authority on drawing is the walk that
     * does it ({@code client/prefab/PrefabRenderWalk}), which checks all three as it descends and so pays nothing for
     * the ancestry.
     */
    @ScriptCallable(name = "isVisibleInTree", pure = true)
    public boolean isVisibleInTree() {
        for (ESObject object = this; object != null; object = object.parent) {
            if (!object.visible) {
                return false;
            }
        }
        return true;
    }

    /** Where a nested prefab placed this object from, or null when it is this tree's own. */
    @Nullable
    public PrefabLink prefabLink() {
        return prefabLink;
    }

    public void setPrefabLink(@Nullable PrefabLink link) {
        this.prefabLink = link;
    }

    /**
     * The height an import is brought to, in blocks: {@code studio_entity}'s standing height, which the old draw-time
     * fitting forced every model to, so a model imported and mounted straight onto one comes out the size it always
     * did. A starting point only: the import bakes the scale into the asset ({@code ImportSettings.fitHeight}, where an
     * author changes it), and the prefab root stays at scale 1.
     */
    public static final float AUTHORED_HEIGHT = 1.9f;

    /**
     * How tall this prefab is, in blocks, or 0 when nothing measured it.
     *
     * <p>glTF carries no unit convention (the Khronos Fox is about 79 units tall, a Mixamo rig ~1). It used to hold the
     * model's own units, which the renderer divided by to fit a prefab to its host; the import now bakes the fitted
     * scale into the asset, and {@code PrefabBuilder} measures the result and records it here. Read by
     * {@link PrefabInstance#hostScale} ({@code ESMountFlags.FIT_HOST}).
     */
    public float unitHeight() {
        return unitHeight;
    }

    public void setUnitHeight(float unitHeight) {
        this.unitHeight = unitHeight;
    }

    /**
     * Root-only: how this prefab is worn (its {@code ESMountFlags}) when it is put on an entity without saying how
     * ({@code /es mount} without flags, the editor's Play as Player), or {@link #WORN_AS_AUTO} to leave it to each of
     * those. A body that stands in for its wearer says Skin (the built-in player).
     */
    public int wornAs() {
        return wornAs;
    }

    public void setWornAs(int wornAs) {
        this.wornAs = wornAs < 0 ? WORN_AS_AUTO : wornAs;
    }

    /**
     * Root-only: the prefabs put on a body before this one when it is simulated, in order — what a weapon is tried on
     * (the built-in player) — each under its own mount id and worn its own way. This one then goes on under
     * {@link #preMountedAs()}. Only a simulation reads it: a prefab worn in the game is worn on whatever it is put on.
     */
    public List<PreMount> preMounts() {
        return preMounts;
    }

    public void setPreMounts(List<PreMount> preMounts) {
        this.preMounts = preMounts == null ? List.of() : List.copyOf(preMounts);
    }

    /**
     * Root-only: the mount id this prefab goes on under when it is simulated ({@code mainhand} for a
     * weapon worn over {@link #preMounts()}); blank for the simulation's own.
     */
    public String preMountedAs() {
        return preMountedAs;
    }

    public void setPreMountedAs(String id) {
        this.preMountedAs = id == null ? "" : id;
    }

    // ---- the tree this belongs to ----

    /** The tree that owns this object, or null when nothing does. One field read. */
    @Nullable
    public PrefabInstance tree() {
        return tree;
    }

    // ---- attached to an object of another mount (doc 76 §10.3) ----

    /**
     * Which mount of the entity this object is attached to — the Inspector's Attach To. The object stays in its own
     * tree: its parent, its children, what refers to it and its lifetime are unchanged. Only where it is measured from
     * changes: an object of that mount's tree instead of its parent, its own position, rotation and scale the offset
     * from there.
     *
     * @return the mount's id; empty when it follows its own parent
     * @implNote Unreal's attach parent, across an entity's mounts; the target is {@link #attachedObjectName()}. Within
     *     one tree that is {@link #setParent}.
     */
    @ScriptCallable(name = "getAttachMount", pure = true)
    public String attachedMount() {
        return attachMount;
    }

    /**
     * Which object of the attached mount's tree this one is attached to, by name — usually a bone.
     *
     * @return the name; empty when not attached, or attached to that tree's root
     * @implNote Unreal's {@code GetAttachSocketName}.
     */
    @ScriptCallable(name = "getAttachObjectName", pure = true)
    public String attachedObjectName() {
        return attachObject;
    }

    /**
     * Sets what this object is attached to, its local transform left as it is — what a prefab file, the Inspector and a
     * replicated change do. {@link #attachTo} is the call with rules for the transform.
     *
     * @param mount  the other mount's id; blank to follow the own parent again
     * @param object the object's name in that tree; blank for its root
     */
    public void setAttachment(@Nullable String mount, @Nullable String object) {
        String toMount = mount == null ? "" : mount;
        String toObject = toMount.isEmpty() || object == null ? "" : object;
        if (toMount.equals(attachMount) && toObject.equals(attachObject)) {
            return;
        }
        attachMount = toMount;
        attachObject = toObject;
        forgetAttachTarget();
        root().attachEpoch++;
        stateChanged();
    }

    private void forgetAttachTarget() {
        attachFound = null;
        attachFoundIn = null;
        // NONE until looked up, so the first answer is the one reported
        attachStatus = AttachStatus.NONE;
    }

    /** Root-only: changes whenever an object of this tree is attached elsewhere or detached. */
    public int attachEpoch() {
        return attachEpoch;
    }

    /**
     * The object this one is attached to, or nothing while it follows its own parent: not attached, its mount not on the
     * entity (yet), or refused because it would close a loop. A name that mount's tree does not have gives the tree's
     * root. A mount put on again (another skin) or arriving late is found again.
     *
     * @return the object; nothing when following its own parent
     * @implNote Unreal's {@code GetAttachParent}, for an attachment across mounts only; a missing name falls back to the
     *     root as Unreal's missing socket falls back to the parent. Looked up by name once for each shape of the
     *     target's tree ({@code structureEpoch}).
     */
    @Nullable
    @ScriptCallable(name = "getAttachTarget", pure = true)
    public ESObject attachTarget() {
        if (attachMount.isEmpty()) {
            return null;
        }
        PrefabInstance other = tree == null ? null : tree.beside(attachMount);
        if (other == null) {
            // the tree last found may be gone for good: nothing of it is held
            attachFound = null;
            attachFoundIn = null;
            noteAttach(AttachStatus.NO_MOUNT);
            return null;
        }
        ESObject in = other.root();
        if (attachFound != null && attachFoundIn == in && attachFoundEpoch == in.structureEpoch) {
            return attachFound;
        }
        ESObject found = attachObject.isEmpty() ? in : in.findByPath(attachObject);
        AttachStatus status = found != null ? AttachStatus.ATTACHED : AttachStatus.NO_OBJECT;
        if (found == null) {
            found = in;
        }
        if (closesLoop(found)) {
            attachFound = null;
            attachFoundIn = null;
            noteAttach(AttachStatus.LOOP);
            return null;
        }
        attachFound = found;
        attachFoundIn = in;
        attachFoundEpoch = in.structureEpoch;
        noteAttach(status);
        return found;
    }

    /** How the attachment stands now — what the debugger shows beside the object. */
    public AttachStatus attachStatus() {
        attachTarget();
        return attachStatus;
    }

    private void noteAttach(AttachStatus status) {
        if (status == attachStatus) {
            return;
        }
        attachStatus = status;
        // not on an entity is no mistake: a document, a preview
        if (status == AttachStatus.ATTACHED || tree == null || tree.entity() == null) {
            return;
        }
        String where = attachMount + "/" + attachObject;
        switch (status) {
            case NO_OBJECT ->
                WarnOnce.warn(
                        "attach-no-object:" + prefabId() + ":" + name + ":" + where,
                        "'{}' in {} is attached to '{}', which that mount's tree does not have: on its root instead",
                        name,
                        prefabId(),
                        where);
            case NO_MOUNT ->
                WarnOnce.warn(
                        "attach-no-mount:" + prefabId() + ":" + name + ":" + where,
                        "'{}' in {} is attached to mount '{}', which its entity does not have: it follows its own parent"
                                + " until the mount comes",
                        name,
                        prefabId(),
                        attachMount);
            case LOOP ->
                WarnOnce.warn(
                        "attach-loop:" + prefabId() + ":" + name + ":" + where,
                        "'{}' in {} attached to '{}' would close a loop: refused, it follows its own parent",
                        name,
                        prefabId(),
                        where);
            default -> {}
        }
    }

    /**
     * Whether attaching to {@code target} would bring this object back to itself: up from the target, through its
     * parents and through what they are attached to. One already refused is walked past, so of two things attached to
     * each other the one looked up second is the one kept. Bounded, so a loop elsewhere cannot hang it.
     */
    private boolean closesLoop(ESObject target) {
        ESObject at = target;
        for (int steps = 0; at != null && steps < 4096; steps++) {
            if (at == this) {
                return true;
            }
            ESObject over = at.attachMount.isEmpty() || at.attachStatus == AttachStatus.LOOP ? null : at.peekTarget();
            at = over != null ? over : at.parent;
        }
        return false;
    }

    /** {@link #attachTarget()} without looking for a loop or remembering anything, for {@link #closesLoop}'s walk. */
    @Nullable
    private ESObject peekTarget() {
        PrefabInstance other = tree == null ? null : tree.beside(attachMount);
        if (other == null) {
            return null;
        }
        ESObject in = other.root();
        if (attachFound != null && attachFoundIn == in && attachFoundEpoch == in.structureEpoch) {
            return attachFound;
        }
        ESObject found = attachObject.isEmpty() ? null : in.findByPath(attachObject);
        return found != null ? found : in;
    }

    /**
     * Attaches this object to an object of another mount of the same entity: a sword to the body's hand, a helmet to its
     * head. The object stays in its own tree; only where it is measured from changes, and each part of its transform
     * does what its rule says.
     *
     * <p>Refused, changing nothing, when the mount is this object's own (within its own tree an object follows its
     * parent) or when it would close a loop. A mount the entity does not have yet is kept: the object follows its own
     * parent until the mount comes, and goes onto it then.
     *
     * <p>Reaches other machines only when the object's Replicates is on; otherwise run it where it should happen.
     *
     * @param mount        the other mount's id — {@code body}
     * @param objectName   the object's name in that tree, usually a bone; empty for its root
     * @param locationRule what the position does
     * @param rotationRule what the rotation does
     * @param scaleRule    what the scale does
     * @return whether it is attached as asked — true also when it already was
     * @implNote Unreal's {@code AttachToComponent}, the socket being the object's name. Unreal's welding of simulated
     *     bodies is not here: there is nothing to weld across trees.
     */
    @ScriptCallable(keywords = "attach component to component socket")
    public boolean attachTo(
            String mount,
            String objectName,
            AttachmentRule locationRule,
            AttachmentRule rotationRule,
            AttachmentRule scaleRule) {
        if (mount == null || mount.isEmpty()) {
            return false;
        }
        String object = objectName == null ? "" : objectName;
        if (mount.equals(attachMount) && object.equals(attachObject)) {
            return attachStatus() != AttachStatus.LOOP;
        }
        if (mount.equals(mountId())) {
            WarnOnce.warn(
                    "attach-own-mount:" + prefabId() + ":" + name,
                    "'{}' in {} cannot be attached to its own mount '{}': within its tree an object follows its parent",
                    name,
                    prefabId(),
                    mount);
            return false;
        }
        // where the tick has it, kept against where the tick has the new parent: a frame's in-between place kept would
        // stay off the server's copy after the move stopped
        boolean asOfTick = ESTransform.beginAsOfTick();
        try {
            Matrix4f world = new Matrix4f(transform.localToWorld());
            String wasMount = attachMount;
            String wasObject = attachObject;
            setAttachment(mount, object);
            if (attachStatus() == AttachStatus.LOOP) {
                setAttachment(wasMount, wasObject);
                return false;
            }
            transform.settle(world, locationRule, rotationRule, scaleRule);
            return true;
        } finally {
            ESTransform.endAsOfTick(asOfTick);
        }
    }

    /**
     * Detaches this object from the other mount's object it is attached to: it follows its own parent again, and each
     * part of its transform does what its rule says. Nothing happens when it is not attached elsewhere.
     *
     * @param locationRule what the position does
     * @param rotationRule what the rotation does
     * @param scaleRule    what the scale does
     * @implNote Unreal's {@code DetachFromComponent}.
     */
    @ScriptCallable(keywords = "detach from component")
    public void detach(DetachmentRule locationRule, DetachmentRule rotationRule, DetachmentRule scaleRule) {
        if (attachMount.isEmpty()) {
            return;
        }
        boolean asOfTick = ESTransform.beginAsOfTick();
        try {
            Matrix4f world = new Matrix4f(transform.localToWorld());
            setAttachment("", "");
            transform.settle(world, kept(locationRule), kept(rotationRule), kept(scaleRule));
        } finally {
            ESTransform.endAsOfTick(asOfTick);
        }
    }

    private static AttachmentRule kept(@Nullable DetachmentRule rule) {
        return rule == DetachmentRule.KEEP_WORLD ? AttachmentRule.KEEP_WORLD : AttachmentRule.KEEP_RELATIVE;
    }

    // ---- where it is in the level ----

    /**
     * This object's matrix in the level: its {@link ESTransform#localToWorld() tree-space} matrix, lifted through
     * where the tree is — the entity it rides, or the place it was put ({@link PrefabInstance#hostToWorld}). A tree in
     * no level (an editor's document, a preview) answers in its own space.
     *
     * <p>The one place the two are composed. Written out at each caller, it was often written for the entity case only,
     * and a prefab put in the level by itself played its effects at the level's origin and registered no colliders.
     */
    public Matrix4f levelMatrix(Matrix4f dest, float partialTicks) {
        return levelMatrix(dest, partialTicks, 0.0, 0.0, 0.0);
    }

    /**
     * The same, measured from {@code origin}: far from the level's zero a float cannot say where a thing is to the
     * block, and a caller that measures near it keeps its precision — see
     * {@link PrefabInstance#hostToWorld(Matrix4f, float, double, double, double)}.
     */
    public Matrix4f levelMatrix(Matrix4f dest, float partialTicks, double originX, double originY, double originZ) {
        // asked as of the tick, the whole of it as of the tick: the body where its tick put it and a part between
        // ticks is somewhere neither is drawn nor was
        boolean asOfTick = !(partialTicks < 1f) && ESTransform.beginAsOfTick();
        Matrix4f local;
        try {
            local = transform.localToWorld();
        } finally {
            ESTransform.endAsOfTick(asOfTick);
        }
        PrefabInstance owner = tree;
        return owner == null
                ? dest.set(local)
                : owner.hostToWorld(dest, partialTicks, originX, originY, originZ)
                        .mul(local);
    }

    /** Where this object is in the level, in doubles — precise however far out the tree stands. */
    public Vec3 levelPosition(float partialTicks) {
        PrefabInstance owner = tree;
        Vec3 origin = owner == null ? Vec3.ZERO : owner.levelOrigin(partialTicks);
        Vector3f offset = levelMatrix(new Matrix4f(), partialTicks, origin.x, origin.y, origin.z)
                .getTranslation(new Vector3f());
        return origin.add(offset.x, offset.y, offset.z);
    }

    /** {@link #levelPosition(float)} as of the last tick — what a server, which has no frames, always asks. */
    public Vec3 levelPosition() {
        return levelPosition(1f);
    }

    /** How this object is turned in the level — a fresh quaternion. */
    public Quaternionf levelRotation(float partialTicks) {
        return Rotations.of(levelMatrix(new Matrix4f(), partialTicks), new Quaternionf())
                .normalize();
    }

    public Quaternionf levelRotation() {
        return levelRotation(1f);
    }

    /**
     * Adopts this whole subtree into {@code owner} and tells its components. Called by {@link PrefabInstance}
     * (construction, {@link PrefabInstance#swapRoot}, {@link PrefabInstance#destroy()}) and {@link #setParent};
     * nothing else should.
     *
     * <p>Joining an owned tree is when a component may start running; leaving one is when it must stop. A tree is only
     * ever owned once it is whole (instantiating deep-copies a finished template, adopting takes a finished tree), so
     * unlike {@code onAttach} a component never finds half a tree here.
     */
    void attachToTree(@Nullable PrefabInstance owner) {
        if (owner == null) {
            // announced before the pointer goes, as onDisable promises: what a component releases there is often
            // reached through the tree (the library, the host entity, a sibling mount)
            refreshActiveSubtree(false, true);
            setTreePointer(null);
            return;
        }
        setTreePointer(owner);
        refreshActiveSubtree();
        seenFromAfar();
    }

    /**
     * The pointer half alone. The early return is the invariant: every node of a tree holds the same pointer, so an
     * object that already holds this one has a subtree that does too. It also keeps deserialization cheap: a tree is
     * built bottom-up from ownerless objects, and null-to-null is one comparison per {@code addChild}.
     */
    private void setTreePointer(@Nullable PrefabInstance owner) {
        if (tree == owner) {
            return;
        }
        tree = owner;
        for (int i = 0; i < children.size(); i++) {
            children.get(i).setTreePointer(owner);
        }
    }

    /**
     * Re-delivers {@link ESComponent#onEnable} / {@link ESComponent#onDisable} through this subtree after something
     * changed the answer for a whole branch — a flag flipped on an ancestor, a branch reparented, a tree adopted or
     * destroyed.
     *
     * <p>Pushed, not polled: a component whose own flag never changed can stop running because something above it did,
     * and could never notice later — the walks that would visit it are the ones that just stopped descending into it.
     */
    private void refreshActiveSubtree() {
        // the parent's answer, so the recursion ANDs in each object's flag instead of walking to the root per object
        PrefabInstance owning = tree;
        if (owning == null || !hasComponentsInSubtree()) {
            refreshActiveSubtree(false, false);
            return;
        }
        boolean parentActive = parent == null || parent.isActiveInTree();
        // what starts in the walk begins once the whole branch runs
        owning.startTogether(() -> refreshActiveSubtree(parentActive, false));
    }

    /** @param leaving the subtree is leaving its tree, not being switched off: see {@link ESComponent#onDeactivated} */
    private void refreshActiveSubtree(boolean parentActive, boolean leaving) {
        // nothing to tell. Deserialization reparents a rig's bones one at a time; without this, building a skeleton
        // walks a subtree per joint
        if (!hasComponentsInSubtree()) {
            return;
        }
        boolean active = parentActive && enabled;
        // over copies: what is told (a script, an activation listener) may take a sibling off as it goes, which would
        // skip the next one; one taken off was already told as it went
        if (components.size() > 1) {
            for (ESComponent component : components.toArray(ESComponent[]::new)) {
                if (component.owner() == this) {
                    component.setTreeActive(active, leaving);
                }
            }
        } else if (!components.isEmpty()) {
            components.getFirst().setTreeActive(active, leaving);
        }
        if (children.size() > 1) {
            for (ESObject child : children.toArray(ESObject[]::new)) {
                if (child.parent == this) {
                    child.refreshActiveSubtree(active, leaving);
                }
            }
        } else if (!children.isEmpty()) {
            children.getFirst().refreshActiveSubtree(active, leaving);
        }
    }

    /**
     * Tells every component in this subtree that its tree is being thrown away. Reached from
     * {@link PrefabInstance#destroy()}, which detaches first, so a component has already had
     * {@link ESComponent#onDisable} and let go of what it held; this is the final notice.
     */
    void destroySubtree() {
        destroyed = true;
        for (int i = 0; i < components.size(); i++) {
            components.get(i).destroy();
        }
        for (int i = 0; i < children.size(); i++) {
            children.get(i).destroySubtree();
        }
    }

    /** Set by {@link #destroySubtree()}. */
    private boolean destroyed;

    /** Whether its tree has been thrown away — Unreal's actor and components marked garbage ({@code DestroyActor}). */
    @Override
    public boolean isDestroyed() {
        return destroyed;
    }

    // ---- hierarchy ----

    /**
     * The object above this one. Nothing at the tree's root.
     *
     * @implNote Unity's {@code transform.parent}.
     */
    @Nullable
    @ScriptCallable(name = "getParent", pure = true)
    public ESObject parent() {
        return parent;
    }

    /**
     * The top of this object's tree. The tree's root, which a nested prefab's contents are part of — a sword nested
     * under a hand answers the character's root, not the sword's.
     */
    @ScriptCallable(name = "getRoot", pure = true)
    public ESObject root() {
        ESObject object = this;
        while (object.parent != null) {
            object = object.parent;
        }
        return object;
    }

    /**
     * The objects directly under this one, in Hierarchy order — not the whole subtree; Find Objects with an empty
     * name gives that.
     *
     * @implNote A read-only view of the live list; a script's pin gets a copy.
     */
    @ScriptCallable(name = "getChildren", pure = true)
    public List<ESObject> childObjects() {
        return childrenView;
    }

    // ---- across to the entity ----

    /**
     * The entity this object's prefab is mounted on — for any object, not only a script's own. Feed it to the
     * entity and world nodes: damage it, teleport it, ask where it is looking.
     *
     * @return the entity, or nothing for a tree on no entity — a document, a prefab placed in a world
     */
    @Nullable
    @ScriptCallable(name = "getHostEntityOf", pure = true)
    public Entity hostEntity() {
        return tree == null ? null : tree.host();
    }

    /**
     * Which prefab this object belongs to, by id — {@code es:character}: the answer to "what is this
     * thing I just found".
     *
     * @return the id; empty for a tree built in code, or none
     */
    @ScriptCallable(name = "getPrefabId", pure = true)
    public String prefabId() {
        return tree == null || tree.prefabRef() == null ? "" : tree.prefabRef().toString();
    }

    /**
     * Who the prefab this object is in was spawned for: the Instigator pin of the Spawn Prefab that made it, the body
     * responsible for what it does.
     *
     * <p>Only the spawning side knows it: a client's copy of a body a server spawned does not.
     *
     * @return who it was spawned for; nobody when the spawn said nobody
     * @implNote Unreal's {@code GetInstigator}, which Unreal replicates and we do not.
     */
    @Nullable
    @ScriptCallable(name = "getInstigator", pure = true)
    public Entity instigator() {
        return tree == null ? null : tree.instigator();
    }

    /**
     * Which mount of its entity this object's tree is on — {@code body}.
     *
     * @return the mount's id; empty when the tree is on no mount
     */
    @ScriptCallable(name = "getMountId", pure = true)
    public String mountId() {
        return tree == null ? "" : tree.mountId();
    }

    /**
     * Puts a prefab into the world: the class picked on the node, with its spawn parameters as the pins under it, set
     * before its {@code Begin Play}, which runs before the node goes on.
     *
     * <p>It spawns on the machine that runs it. On the server it stands on a body of its own, which every player near
     * it is told about, unless Server Only keeps it there. On a client it goes into that client's level alone. A
     * script runs on the server and on every client that has its body, so gate the spawn on the side that should make
     * it.
     *
     * <p>The server's body is living or not as Body says: a living one has health and can be hurt and killed, a summoned
     * monster's; a non-living one is a prop, a projectile, an effect. A living body stands upright: it takes only the
     * rotation's yaw.
     *
     * @param context     the run
     * @param prefabClass the prefab, and what to set on it first
     * @param location    where it stands, in the level
     * @param rotation    pitch, yaw and roll in degrees, in the level — the three {@code Set World Rotation} takes
     * @param serverOnly  spawned on the server, told to no player
     * @param instigator  who it is spawned for; unwired, nobody
     * @param body        Auto: living when the prefab has an Ability System. Living or Non-living: that, whatever it
     *     has. Only on the server; a client's spawn has no body
     * @return its root; nothing when the class could not be spawned here
     * @implNote Unreal's {@code Spawn Actor from Class}. The server's body is Unreal's actor that replicates, Server
     *     Only its {@code Replicates} off, and a client's spawn stays on that client as Unreal's does.
     */
    @Nullable
    @ScriptCallable(keywords = "spawn actor from class")
    public static ESObject spawnPrefab(
            ScriptContext context,
            @ScriptPin(name = "Class") PrefabClass<ESComponent> prefabClass,
            Vector3d location,
            Vector3f rotation,
            boolean serverOnly,
            @Nullable Entity instigator,
            @ScriptPin(defaultValue = "AUTO") SpawnBody body) {
        Level level = context.level();
        if (level == null || prefabClass == null) {
            WarnOnce.warn(
                    "spawn-prefab-class:" + (prefabClass == null ? "" : prefabClass.prefab()),
                    level == null
                            ? "Spawn Prefab ran with no level to spawn into — an editor's document"
                            : "Spawn Prefab has no class picked, so it spawned nothing");
            return null;
        }
        // built as Set World Rotation builds it, so a Get Transform's reading round-trips
        Quaternionf inLevel = new Quaternionf()
                .rotationYXZ((float) Math.toRadians(rotation.y), (float) Math.toRadians(rotation.x), (float)
                        Math.toRadians(rotation.z));
        return spawnPrefab(
                level,
                prefabClass,
                new Vec3(location.x, location.y, location.z),
                inLevel,
                serverOnly,
                instigator,
                body == null ? SpawnBody.AUTO : body);
    }

    /**
     * {@link #spawnPrefab(ScriptContext, PrefabClass, Vector3d, Vector3f, boolean, Entity, SpawnBody)} from Java, at a
     * place and a rotation in the level, on a body living by {@link SpawnBody#AUTO}.
     *
     * @return its root; nothing when the class could not be spawned here
     */
    @Nullable
    public static ESObject spawnPrefab(
            Level level,
            PrefabClass<? extends ESComponent> prefabClass,
            Vec3 where,
            Quaternionf inLevel,
            boolean serverOnly,
            @Nullable Entity instigator) {
        return spawnPrefab(level, prefabClass, where, inLevel, serverOnly, instigator, SpawnBody.AUTO);
    }

    /**
     * {@link #spawnPrefab(ScriptContext, PrefabClass, Vector3d, Vector3f, boolean, Entity, SpawnBody)} from Java, at a
     * place and a rotation in the level — what an ability task that spawns spawns with.
     *
     * @param body on the server, whether its body is living; a client's spawn has none
     * @return its root; nothing when the class could not be spawned here
     */
    @Nullable
    public static ESObject spawnPrefab(
            Level level,
            PrefabClass<? extends ESComponent> prefabClass,
            Vec3 where,
            Quaternionf inLevel,
            boolean serverOnly,
            @Nullable Entity instigator,
            SpawnBody body) {
        Consumer<PrefabInstance> beforeBeginPlay = spawned -> {
            spawned.setInstigator(instigator);
            SpawnParameters.apply(spawned, prefabClass.parameters());
        };
        PrefabInstance made;
        if (level instanceof ServerLevel server) {
            StudioEntities.Options options = StudioEntities.Options.DEFAULT.withServerOnly(serverOnly);
            boolean living = body.living(SpawnParameters.classTemplate(prefabClass.prefab(), ESAssets.server()));
            Entity spawned = living
                    ? StudioEntities.spawnLiving(server, prefabClass.prefab(), where, inLevel, options, beforeBeginPlay)
                    : StudioEntities.spawn(server, prefabClass.prefab(), where, inLevel, options, beforeBeginPlay);
            made = spawned == null ? null : ESEntityRuntime.instance(spawned, ESMount.BODY);
        } else {
            made = LocalPrefabs.spawn(level, prefabClass.prefab(), where, inLevel, beforeBeginPlay);
        }
        return made == null ? null : made.root();
    }

    /**
     * Takes the prefab this object is in out of the world: its body with it, when it is a body's own; the mount it is
     * worn as, when some other entity wears it; the tree, when it stands by itself.
     *
     * <p>A body and a mount are the server's to take away: on a client this logs a warning and does nothing.
     *
     * @implNote Unreal's {@code DestroyActor}; a body and a mount are the server's as a replicated actor is its
     *     authority's.
     */
    @ScriptCallable(keywords = "destroy actor")
    public void destroyPrefab() {
        PrefabInstance owner = tree;
        if (owner == null) {
            return;
        }
        Entity host = owner.host();
        if (owner.isPlaced()) {
            LocalPrefabs.destroy(owner);
        } else if (host != null && host.level().isClientSide()) {
            WarnOnce.warn(
                    "destroy-prefab-client:" + owner.prefabRef(),
                    "Destroy Prefab ran on a client for {}, which is the server's to take away — gate it on "
                            + "Has Authority",
                    owner.prefabRef());
        } else if (host instanceof StudioBodied && ESEntityRuntime.instance(host, ESMount.BODY) == owner) {
            // living or not: a body that is its prefab goes with it
            host.discard();
        } else if (host != null) {
            ESEntityRuntime runtime = ESEntityRuntime.of(host);
            String worn = runtime == null ? "" : runtime.mountIdOf(owner);
            if (!worn.isEmpty()) {
                IESEntity.of(host).removeESMount(worn);
            }
        }
    }

    /**
     * Where this object's children hang, in the tree's space: its own matrix, unless one of its components says
     * otherwise ({@link IChildSpace} — a spring arm, whose children sit at the end of the arm). The first active one
     * that answers decides.
     */
    public Matrix4f childSpace(Matrix4f dest) {
        for (int i = 0; i < components.size(); i++) {
            if (components.get(i) instanceof IChildSpace provider
                    && components.get(i).isActive()
                    && provider.childSpace(dest) != null) {
                return dest;
            }
        }
        return dest.set(transform.localToWorld());
    }

    /**
     * Attaches a child keeping its local TRS — builders set local transforms first and then parent (bind pose
     * construction, deserialization). Interactive reparenting that should keep the world position uses
     * {@link #setParent(ESObject, boolean)} with {@code keepWorldTransform=true}.
     */
    public void addChild(ESObject child) {
        child.setParent(this, false);
    }

    /**
     * How many times this subtree's shape has changed — objects or components added or removed, or components
     * reordered. Bumped here and at every ancestor, so an object's number covers its subtree, and a change in one
     * branch does not invalidate a cache built over a sibling.
     *
     * <p>Read by what caches a walk: {@link ESUpdateList} (the ticking components, in tick order) and
     * {@code ESEntityRuntime} (the replicating ones, in slot order). Both are only right while the shape is: a script
     * can add an object with components long after instantiation, and a component in it would otherwise silently never
     * tick and never get a slot. Bumped on mutation, so reading it is one field access.
     */
    private int structureEpoch;

    public int structureEpoch() {
        return structureEpoch;
    }

    /**
     * Root-only: how many times something a pose source runs after its pose — a renderer's cloth — was put on or taken
     * off in this tree, which the tree's sources look for those again on. Its own number per tree, so a body spawned
     * elsewhere, or one with no cloth at all, sends nobody looking.
     */
    private int postPoseEpoch;

    public int postPoseEpoch() {
        return postPoseEpoch;
    }

    /** Something run after a pose was put on or taken off at this object: its tree's sources look again. */
    public void notePostPoseChanged() {
        root().postPoseEpoch++;
    }

    /**
     * A component on this object changed what it exposes to the entity's runtime — the remote calls a script declares,
     * once its asset resolved — so the runtime's slot tables are stale. Bumps the structure epoch they are rebuilt on,
     * and rebuilds the rpc slots at once so a call made this very tick can be addressed.
     */
    public void noteShapeChanged() {
        bumpStructure();
        PrefabInstance owning = tree();
        Entity host = owning == null ? null : owning.host();
        if (host != null) {
            var runtime = ESEntityRuntime.of(host);
            if (runtime != null) {
                runtime.refreshRpcSlots();
            }
        }
    }

    private void bumpStructure() {
        for (ESObject object = this; object != null; object = object.parent) {
            object.structureEpoch++;
        }
    }

    /**
     * Reparents this object.
     *
     * @param keepWorldTransform when true the local TRS is recomputed so the object does not move
     *                           in the world — what a drag in the Hierarchy means. When false the
     *                           local TRS is left alone, which is what a builder wants.
     */
    public void setParent(@Nullable ESObject newParent, boolean keepWorldTransform) {
        if (newParent == this) {
            throw new IllegalArgumentException("an object cannot parent itself");
        }
        if (newParent != null && newParent.isDescendantOf(this)) {
            throw new IllegalArgumentException("cannot parent to a descendant");
        }
        if (parent == newParent) {
            return;
        }
        if (parent != null && newParent != null && prefabLink != null && !prefabLink.isRootOf(this)) {
            // Unity's "Cannot restructure Prefab instance": a record cannot express a move. Detaching
            // (removal) and re-attaching (its undo) stay allowed; the writer warns if that is abused.
            throw new IllegalStateException("'" + name + "' is part of a nested prefab ("
                    + prefabLink.instance().prefab() + ") and stays where that prefab put it");
        }
        Matrix4f world = null;
        if (keepWorldTransform) {
            // kept where the tick has it, as an attachment keeps it
            boolean asOfTick = ESTransform.beginAsOfTick();
            try {
                world = new Matrix4f(transform.localToWorld());
            } finally {
                ESTransform.endAsOfTick(asOfTick);
            }
        }
        ESObject wasUnder = parent;
        if (parent != null) {
            parent.children.remove(this);
            parent.invalidateSubtreeComponents();
        }
        parent = newParent;
        if (newParent != null) {
            newParent.children.add(this);
        }
        invalidateSubtreeComponents();
        // both trees changed shape: the one this left and the one it joined
        if (wasUnder != null) {
            wasUnder.bumpStructure();
        }
        bumpStructure();
        if (world != null) {
            // against the space the local TRS is expressed in, which for a mount is the joint's basis and not the new
            // parent's world: inverting the parent's world would bake the joint matrix into the local TRS, and the
            // mount branch would apply it a second time on the next frame
            Matrix4f space = new Matrix4f();
            boolean asOfTick = ESTransform.beginAsOfTick();
            try {
                transform.parentSpace(space);
            } finally {
                ESTransform.endAsOfTick(asOfTick);
            }
            Matrix4f local = AffineInverse.invert(space).mul(world);
            local.getTranslation(transform.localPosition());
            local.getScale(transform.localScale());
            Rotations.of(local, transform.localRotation()).normalize();
        }
        transform.stopMoving();
        // last, once the parent chain, the shape counters and the transform have settled, so no component is told
        // anything about a half-reparented tree. Here rather than at the call sites: reparenting moves whole subtrees
        // between trees (or to none), and a path that forgot would leave them resolving assets against a library they
        // are no longer in. It also re-answers "is this running": a branch dragged under a disabled parent stops, one
        // dragged out from under it starts, without either branch's own flag changing.
        attachToTree(newParent == null ? null : newParent.tree);
    }

    /** True when {@code ancestor} is this object or one of its ancestors. */
    public boolean isDescendantOf(ESObject ancestor) {
        for (ESObject object = this; object != null; object = object.parent) {
            if (object == ancestor) {
                return true;
            }
        }
        return false;
    }

    public int siblingIndex() {
        return parent == null ? -1 : parent.children.indexOf(this);
    }

    public void setSiblingIndex(int index) {
        if (parent == null) {
            return;
        }
        List<ESObject> siblings = parent.children;
        int current = siblings.indexOf(this);
        if (current < 0 || current == index) {
            return;
        }
        siblings.remove(current);
        siblings.add(Math.max(0, Math.min(index, siblings.size())), this);
        // which of two matches a search finds first; not the structure epoch, which numbers what replicates
        ESObject root = root();
        root.kindsInTree = null;
        root.orderEpoch++;
    }

    /**
     * Bumped on a root whenever an object anywhere in its tree has its children put in another order
     * ({@link #setSiblingIndex}), which the {@link #structureEpoch} leaves alone: what a walk meets in which order. A
     * still tree's draws are written down in the walk's ({@code StillDraws}).
     */
    public int orderEpoch() {
        return orderEpoch;
    }

    private int orderEpoch;

    /**
     * Tells every component in the subtree that the simulation was corrected. Not a tick: it happens instead of
     * history, at most once per correction however many ticks were replayed. Whatever a component derived from the
     * withdrawn ticks — a playhead, a spawned effect, a cached blend — came from something that did not happen.
     *
     * <p>A walk, not the flat tick list ({@link ESUpdateList}): the list holds what takes part in the simulation, and
     * this has to reach what watched it too, including kinds with no tick at all — a clip player's playhead, which is
     * in the frame list.
     *
     * <p>Not gated on {@code enabled}, unlike the tick: a component switched off since the withdrawn ticks still
     * derived things from them, and will hand them back when switched on again. Skipping it would make "disable,
     * correct, enable" a silent way to keep stale state.
     */
    public void rollbackSubtree() {
        if (!hasComponentsInSubtree()) {
            return;
        }
        for (int i = 0; i < components.size(); i++) {
            components.get(i).onSimulationRollback();
        }
        for (int i = 0; i < children.size(); i++) {
            children.get(i).rollbackSubtree();
        }
    }

    /** False when nothing in this subtree carries a component — a bone chain, typically. */
    public boolean hasComponentsInSubtree() {
        if (subtreeComponents < 0) {
            boolean any = !components.isEmpty();
            for (int i = 0; i < children.size() && !any; i++) {
                any = children.get(i).hasComponentsInSubtree();
            }
            subtreeComponents = any ? 1 : 0;
        }
        return subtreeComponents == 1;
    }

    /**
     * Forgets the cached answer here and all the way up. Every path that can change it must call this — a missed one
     * is a component that silently never ticks — so they are kept few: attaching, detaching or swapping a component,
     * and reparenting.
     */
    private void invalidateSubtreeComponents() {
        for (ESObject object = this; object != null; object = object.parent) {
            object.subtreeComponents = -1;
        }
    }

    /** Applies {@code action} to this object and every descendant, parents before children. */
    public void forEachInSubtree(Consumer<ESObject> action) {
        action.accept(this);
        // indexed, and over a snapshot-free list: components are allowed to add children (a script
        // adding an object from its own update) and a for-each would throw
        for (int i = 0; i < children.size(); i++) {
            children.get(i).forEachInSubtree(action);
        }
    }

    /**
     * name -> object over the whole subtree, first occurrence wins — the shared lookup for every
     * name-binding component (clip tracks, skin tables, root bone).
     */
    public static void collectByName(ESObject root, Map<String, ESObject> out) {
        out.putIfAbsent(root.name(), root);
        for (ESObject child : root.children) {
            collectByName(child, out);
        }
    }

    @Nullable
    public ESObject findByUuid(UUID id) {
        if (uuid.equals(id)) {
            return this;
        }
        for (int i = 0; i < children.size(); i++) {
            ESObject found = children.get(i).findByUuid(id);
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    @Nullable
    public ESObject findByName(String childName) {
        if (name.equals(childName)) {
            return this;
        }
        for (ESObject child : children) {
            ESObject found = child.findByName(childName);
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    /**
     * An object of the tree by path, from this one down: {@code arm/hand/sword} walks the children by name, one
     * segment a level, and pins one object down when a name is shared; a single name searches the whole subtree — this
     * one first, then its children, depth first, so a grandchild counts — and takes the first match. Several matches
     * are Find Objects' business.
     *
     * @param path the object's name as the Hierarchy shows it, or a path of names from here down: {@code brain/hand}
     * @return the object; nothing when nothing matches — and a call given an empty target does nothing, so a missing
     *         child fails quietly rather than acting on the wrong object
     * @implNote Unity's {@code Transform.Find}.
     */
    @Nullable
    @ScriptCallable(name = "findObject", pure = true)
    public ESObject findByPath(String path) {
        if (path == null || path.isEmpty()) {
            return null;
        }
        if (path.indexOf('/') < 0) {
            return findByName(path);
        }
        ESObject at = this;
        for (String segment : path.split("/")) {
            if (segment.isEmpty()) {
                continue;
            }
            ESObject next = null;
            for (ESObject child : at.children) {
                if (segment.equals(child.name)) {
                    next = child;
                    break;
                }
            }
            if (next == null) {
                return null;
            }
            at = next;
        }
        return at == this ? null : at;
    }

    /**
     * Every object with that name, this one and those below it, in hierarchy order — for a name shared on purpose
     * (every socket, every hitbox). Feed it to the list nodes, or to For Each.
     *
     * @param name the name; empty lists every object below this one
     * @return the objects, depth first
     */
    @ScriptCallable(name = "findObjects", pure = true)
    public List<ESObject> findAllByName(String name) {
        List<ESObject> found = new ArrayList<>();
        String wanted = name == null ? "" : name;
        // this one counts when it has the name, as Find Object's search answers it first; an empty name lists below
        if (!wanted.isEmpty() && wanted.equals(this.name)) {
            found.add(this);
        }
        collectByName(wanted, found);
        return found;
    }

    private void collectByName(String wanted, List<ESObject> out) {
        for (ESObject child : children) {
            if (wanted.isEmpty() || wanted.equals(child.name)) {
                out.add(child);
            }
            child.collectByName(wanted, out);
        }
    }

    // ---- transform ----

    /**
     * Where this object is — its local TRS, its matrices, and its joint binding.
     *
     * <p>Never null and never replaced, so it may be held: {@code object.transform()} is the handle
     * a gizmo, an importer or an animation keeps, exactly as Unity's {@code Transform} is.
     */
    public ESTransform transform() {
        return transform;
    }

    // ---- components ----

    /**
     * Attaches a component. A refused one is not added (warned, returned unattached), so the Add Component menu and
     * loading a hand-edited save follow one rule: {@link #addRefusalReason}, which both ask.
     *
     * <p>Whether a duplicate is allowed is the type's business ({@link ESComponentType#disallowMultiple()}): several
     * of a kind by default, as in Unity, where {@code [DisallowMultipleComponent]} is opt-in. A duplicate is one by
     * type, not class: two ids can share a class, and a subclass declaring its parent's id is one kind as far as
     * everything that saves, sends or draws it is concerned.
     */
    public <T extends ESComponent> T addComponent(T component) {
        String refusal = addRefusalReason(component);
        if (refusal != null) {
            EntityStudio.LOGGER.warn("Not adding '{}' to object '{}': {}", component.type(), name, refusal);
            return component;
        }
        // A client-only kind never runs on a server tree. PrefabInstance.demoteClientOnly swaps it for a tree being
        // built; this is the same swap for a live one (an importer, a script, Add Component). Needed because the
        // integrated server shares the client's registry and would otherwise attach and enable the real component on
        // the server thread. The caller's component is left unattached, like a refused one; the object gets the
        // stand-in with its data.
        if (!(component instanceof UnknownComponent)
                && component.componentType().isClientOnly()
                && onAServerTree()) {
            UnknownComponent standIn = new UnknownComponent(component.type());
            standIn.deserialize(component.serialize());
            // the stand-in IS that component as far as the server is concerned: a reference made on
            // the client names it by this id, and has to find the slot it took
            standIn.setId(component.id());
            addComponent(standIn);
            return component;
        }
        component.setOwner(this);
        components.add(component);
        // after the refusals: they leave the object as it was, and a bump would rebuild every cache on
        // structureEpoch (the ticking list, the replication slots) for nothing
        bumpStructure();
        invalidateSubtreeComponents();
        component.onAttach();
        // after onAttach, which is only promised an owner: a component added to a running tree starts here
        component.setTreeActive(isActiveInTree());
        return component;
    }

    /**
     * Whether this object belongs to a tree in a server level — its host's, or the one it was placed in by itself.
     * Read from the level, as {@link PrefabInstance}'s constructor reads it: which classes are loaded says nothing in
     * single-player, where one process holds both sides.
     */
    private boolean onAServerTree() {
        Level level = tree == null ? null : tree.level();
        return level != null && !level.isClientSide();
    }

    /**
     * Why {@link #addComponent} would refuse this one, or null if it would take it. Public so the Inspector's Add
     * Component menu asks the same predicate: an entry it offers and this then drops is a click that does nothing. A
     * menu-side copy of the rule had already drifted (it compared classes, not types).
     */
    @Nullable
    public String addRefusalReason(ESComponent component) {
        if (!component.componentType().allowsMultiple()) {
            for (ESComponent existing : components) {
                if (existing.componentType() == component.componentType()) {
                    return "it already has one, and this kind does not allow several";
                }
            }
        }
        // one pose source per object, as there is one Transform: consumers take the pose from the nearest ancestor
        // that has one, so a second source does not blend with the first — it silently hides it, and keeps
        // evaluating with nothing reading it
        if (component instanceof IPoseSource && getComponent(IPoseSource.class) != null) {
            return "it already has an animation source; remove that one first";
        }
        return null;
    }

    /**
     * Takes a component off this object and ends it: stopped, detached, destroyed, in that order — the order
     * {@code onDisable} promises (a component lets go while it can still reach what it held), so the owner is cleared
     * last.
     *
     * <p>{@link ESComponent#onDestroy()} fires here too. Removal is final (nothing puts a removed component back), and
     * without it a component closing a handle in {@code onDestroy} was released when its entity despawned but leaked
     * when somebody deleted it. Both engines fire it on removal: Unreal's {@code DestroyComponent} ends in
     * {@code OnComponentDestroyed}, Unity's {@code Destroy(component)} calls {@code OnDestroy}.
     */
    public void removeComponent(ESComponent component) {
        if (components.remove(component)) {
            bumpStructure();
            invalidateSubtreeComponents();
            component.setTreeActive(false, true);
            component.onDetach();
            component.destroy();
            component.setOwner(null);
        }
    }

    public List<ESComponent> components() {
        return componentsView;
    }

    @Nullable
    public ESComponent componentById(UUID id) {
        for (ESComponent component : components) {
            if (component.id().equals(id)) {
                return component;
            }
        }
        return null;
    }

    /**
     * Moves a component within this object's list — Unity's Move Up / Move Down, the component counterpart of
     * {@link #setSiblingIndex}. Removing and adding back is no substitute: that {@linkplain ESComponent#onDestroy()
     * ends} the component and loses what it held.
     *
     * <p>The order matters to four readers:
     * <ul>
     *   <li>{@link #getComponent(Class)} answers with the first match, so it decides which of two candidates every
     *       consumer gets;</li>
     *   <li>{@link ESUpdateList} sorts by {@link ESComponentType#tickOrder()} stably, so within one order this is the
     *       tick order;</li>
     *   <li>it is the order they are saved, and so the order they load in;</li>
     *   <li>it is the order the Inspector stacks them in.</li>
     * </ul>
     *
     * <p>Out-of-range indices clamp rather than throw: the caller is a menu whose "up" on the first row means "nothing
     * to do", and an off-by-one there should not become an exception in a UI event handler.
     *
     * @return whether anything moved
     */
    public boolean setComponentIndex(ESComponent component, int index) {
        int from = components.indexOf(component);
        if (from < 0) {
            return false;
        }
        int to = Math.max(0, Math.min(index, components.size() - 1));
        if (to == from) {
            return false;
        }
        components.remove(from);
        components.add(to, component);
        // the ticking list and the replication slots are both built from this order
        bumpStructure();
        return true;
    }

    @SuppressWarnings("unchecked")
    @Nullable
    public <T> T getComponent(Class<T> type) {
        for (ESComponent component : components) {
            if (type.isInstance(component)) {
                return (T) component;
            }
        }
        return null;
    }

    /**
     * A component of a kind on this object. This object's own only: a component on a child is the child's. Get
     * Component In Parent looks up, Get Components lists them all.
     *
     * @param type  the kind, as the Add Component menu lists it; empty for any kind, so Index counts every component
     * @param index which one, when the object has several of the kind (a second script component) — 0 is the first in
     *              the Inspector's order; past the last gives nothing
     * @return the component, or nothing
     * @implNote Unreal's {@code GetComponentByClass}.
     */
    @Nullable
    @ScriptCallable(name = "getComponent", pure = true)
    public ESComponent componentOfType(@ScriptPin(kind = "component_type") String type, int index) {
        int seen = 0;
        for (ESComponent candidate : components) {
            if (ESComponents.isOfType(candidate, type) && seen++ == index) {
                return candidate;
            }
        }
        return null;
    }

    /**
     * Every component of a kind on this object, in the order they sit on it.
     *
     * @param type the kind, as the Add Component menu lists it; empty for every component of the object
     * @return the components
     * @implNote Unreal's {@code GetComponentsByClass}.
     */
    @ScriptCallable(name = "getComponents", pure = true)
    public List<ESComponent> componentsOfType(@ScriptPin(kind = "component_type") String type) {
        List<ESComponent> found = new ArrayList<>();
        for (ESComponent candidate : components) {
            if (ESComponents.isOfType(candidate, type)) {
                found.add(candidate);
            }
        }
        return found;
    }

    /**
     * The nearest component of a kind on this object or an ancestor: the other direction from Get Component, and the
     * one that finds the character's mover from a bone. A nested prefab is no wall: from inside a sword nested in a
     * hand, it finds the sword's own if it carries one, and the character's if it does not.
     *
     * @param type the kind, as the Add Component menu lists it; empty for any
     * @return the component, or nothing
     * @implNote Unity's {@code GetComponentInParent}.
     */
    @Nullable
    @ScriptCallable(name = "getComponentInParent", pure = true)
    public ESComponent componentInParentOfType(@ScriptPin(kind = "component_type") String type) {
        return getComponentInParent(ESComponent.class, candidate -> ESComponents.isOfType(candidate, type));
    }

    /**
     * The nearest {@code type} on this object or an ancestor — Unity's GetComponentInParent.
     *
     * <p>Not interchangeable with {@link #getComponentInChildren}. This one answers "which one am I inside", what a
     * component asking about its own surroundings means — an Animation Blueprint resolves its mover this way. The other
     * answers "what does this tree contain", what something holding a tree means. On a deeper tree they may differ on
     * purpose: a graph on a child of a winged mount is about the wing.
     *
     * <p>Nested prefabs are no boundary (doc 42 §7.1), as in Unity.
     */
    @Nullable
    public <T> T getComponentInParent(Class<T> type) {
        return getComponentInParent(type, ANYTHING);
    }

    /**
     * The same, of the ones {@code accept} wants — the upward twin of
     * {@link #getComponentInChildren(Class, Predicate)}, so a caller picking by something other than the Java type (a
     * type id, say) does not write its own walk.
     */
    @Nullable
    public <T> T getComponentInParent(Class<T> type, Predicate<? super T> accept) {
        for (ESObject object = this; object != null; object = object.parent) {
            for (ESComponent candidate : object.components()) {
                if (type.isInstance(candidate)) {
                    T typed = type.cast(candidate);
                    if (accept.test(typed)) {
                        return typed;
                    }
                }
            }
        }
        return null;
    }

    /**
     * The nearest {@code type} on this object or anywhere below it, depth first in child order —
     * Unity's GetComponentInChildren. Nested prefabs included.
     */
    @Nullable
    public <T> T getComponentInChildren(Class<T> type) {
        return getComponentInChildren(type, ANYTHING);
    }

    /**
     * The nearest {@code type} that {@code accept} agrees with — same order, same rule.
     *
     * <p>Filtered here, not at the call site, because callers want a usable one: the entity's mover has to be running.
     * Filtering afterwards discards the rest of the tree — a switched-off component earlier in document order makes the
     * prefab look as though it carries none, and the caller hands the body back to vanilla while a good mover sits one
     * object away. A rejected match is a reason to keep looking.
     */
    @Nullable
    public <T> T getComponentInChildren(Class<T> type, Predicate<? super T> accept) {
        // a rig is mostly bones that carry nothing: skipping the branch is one boolean, walking it a call per joint
        if (!hasComponentsInSubtree()) {
            return null;
        }
        if (parent == null) {
            Object[] candidates = kindInTree(type);
            for (Object candidate : candidates) {
                T typed = type.cast(candidate);
                if (accept.test(typed)) {
                    return typed;
                }
            }
            return null;
        }
        return searchComponentInChildren(type, accept);
    }

    @Nullable
    private <T> T searchComponentInChildren(Class<T> type, Predicate<? super T> accept) {
        if (!hasComponentsInSubtree()) {
            return null;
        }
        for (int i = 0; i < components.size(); i++) {
            if (type.isInstance(components.get(i))) {
                T candidate = type.cast(components.get(i));
                if (accept.test(candidate)) {
                    return candidate;
                }
            }
        }
        for (int i = 0; i < children.size(); i++) {
            T found = children.get(i).searchComponentInChildren(type, accept);
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    /** Accepts every match — what the unfiltered search means, without allocating a lambda per call. */
    private static final Predicate<Object> ANYTHING = candidate -> true;

    /**
     * Every {@code type} in this tree, in the order {@link #getComponentInChildren} meets them, kept while its shape is
     * ({@link #structureEpoch}): a root is asked for its mover several times a frame and a tick, and walking a scene of
     * two thousand objects for it each time was a twentieth of a level's render thread (doc 79 §6.12). Whether one is
     * wanted is still asked every time, as its switches are not part of the shape.
     *
     * <p>Each answer is a new snapshot, never written after it is made, so a thread asking while another refreshes it
     * at worst works it out again.
     */
    private Object[] kindInTree(Class<?> type) {
        KindsInTree kept = kindsInTree;
        int epoch = structureEpoch;
        if (kept != null && kept.epoch == epoch) {
            for (int i = 0; i < kept.types.length; i++) {
                if (kept.types[i] == type) {
                    return kept.found[i];
                }
            }
        }
        List<Object> found = new ArrayList<>();
        collectKind(type, found);
        Object[] answer = found.toArray();
        kindsInTree = kept != null && kept.epoch == epoch && kept.types.length < KINDS_IN_TREE
                ? kept.with(type, answer)
                : new KindsInTree(epoch, new Class<?>[] {type}, new Object[][] {answer});
        return answer;
    }

    private void collectKind(Class<?> type, List<Object> out) {
        if (!hasComponentsInSubtree()) {
            return;
        }
        for (int i = 0; i < components.size(); i++) {
            if (type.isInstance(components.get(i))) {
                out.add(components.get(i));
            }
        }
        for (int i = 0; i < children.size(); i++) {
            children.get(i).collectKind(type, out);
        }
    }

    /** The most kinds a root keeps the components of; asked for another, it starts again from that one. */
    private static final int KINDS_IN_TREE = 8;

    private record KindsInTree(int epoch, Class<?>[] types, Object[][] found) {
        KindsInTree with(Class<?> type, Object[] answer) {
            Class<?>[] moreTypes = Arrays.copyOf(types, types.length + 1);
            Object[][] moreFound = Arrays.copyOf(found, found.length + 1);
            moreTypes[types.length] = type;
            moreFound[found.length] = answer;
            return new KindsInTree(epoch, moreTypes, moreFound);
        }
    }

    /** See {@link #kindInTree}; on roots only. */
    @Nullable
    private transient KindsInTree kindsInTree;

    /**
     * Every {@code type} on this object or below it, appended to {@code out} — the plural of
     * {@link #getComponentInChildren}, same order and rule. Takes the list because its caller keeps the result across
     * ticks and would otherwise allocate one per mover per tick.
     */
    public <T> List<T> getComponentsInChildren(Class<T> type, List<T> out) {
        if (!hasComponentsInSubtree()) {
            return out;
        }
        for (int i = 0; i < components.size(); i++) {
            if (type.isInstance(components.get(i))) {
                out.add(type.cast(components.get(i)));
            }
        }
        for (int i = 0; i < children.size(); i++) {
            children.get(i).getComponentsInChildren(type, out);
        }
        return out;
    }

    /** The pose driving this object: its own animation component, or the nearest ancestor's (doc 17 Q3). */
    @Nullable
    public IPoseSource findPoseSource() {
        return getComponentInParent(IPoseSource.class);
    }

    // ---- copying ----

    /**
     * An independent copy keeping every id — what instantiating a prefab means (doc 42 §2.5). Server
     * and client copies must name the same objects by the same ids (cf. Unreal's
     * {@code IsNameStableForNetworking}); lookups by id are scoped to one tree.
     */
    public ESObject copy() {
        return copy(CopyPlan.SAME_IDS);
    }

    /**
     * A copy with new object ids and inner references re-pointed, for a copy living beside its
     * original. Component ids are kept (they are addressed through their object).
     */
    public ESObject copyWithNewIds() {
        Map<UUID, UUID> remap = new HashMap<>();
        forEachInSubtree(object -> remap.put(object.uuid, UUID.randomUUID()));
        return copy(new CopyPlan() {
            @Override
            public UUID idOf(ESObject original) {
                return remap.get(original.uuid);
            }

            @Override
            public CompoundTag componentData(ESObject original, ESComponent component, CompoundTag data) {
                return ESReferences.remap(data, remap);
            }
        });
    }

    /**
     * How a copy is shaped: ids, what is left out, data rewritten on the way. Defaults are a plain copy.
     * Used for instantiation, duplication and placing nested prefabs (doc 42 §4).
     */
    public interface CopyPlan {

        CopyPlan SAME_IDS = new CopyPlan() {};

        default UUID idOf(ESObject original) {
            return original.uuid;
        }

        /** Whether {@code original} and its subtree are copied. */
        default boolean keeps(ESObject original) {
            return true;
        }

        default CompoundTag ownProperties(ESObject original, CompoundTag properties) {
            return properties;
        }

        default boolean keeps(ESObject original, ESComponent component) {
            return true;
        }

        default CompoundTag componentData(ESObject original, ESComponent component, CompoundTag data) {
            return data;
        }

        /** Kept by default; only an import re-identifying what it built decides otherwise (doc 42 §2.4). */
        default UUID componentIdOf(ESObject original, ESComponent component) {
            return component.id();
        }

        /** Called once the copy of {@code original} is complete, children included. */
        default void copied(ESObject original, ESObject copy) {}
    }

    /**
     * A copy of this subtree shaped by {@code plan}; null when the plan leaves this object out.
     * Component data is read once, whole: some components clear state before reading. The prefab link
     * is not copied; the plan may set one in {@link CopyPlan#copied}.
     */
    @Nullable
    public ESObject copy(CopyPlan plan) {
        return copy(plan, ESComponent::serialize);
    }

    @Nullable
    private volatile Map<ESComponent, CompoundTag> templateData;

    /**
     * {@link #copy()} of a baked template, as every spawn makes: its components are serialized once and each copy reads
     * a copy of that. Only for a tree nobody changes — a baked template never is ({@code PrefabTemplates}).
     */
    public ESObject copyTemplate() {
        Map<ESComponent, CompoundTag> data = templateData;
        if (data == null) {
            Map<ESComponent, CompoundTag> made = new IdentityHashMap<>();
            collectComponentData(made);
            data = made;
            templateData = made;
        }
        Map<ESComponent, CompoundTag> saved = data;
        return copy(CopyPlan.SAME_IDS, component -> {
            CompoundTag tag = saved.get(component);
            return tag != null ? tag.copy() : component.serialize();
        });
    }

    private void collectComponentData(Map<ESComponent, CompoundTag> into) {
        for (ESComponent component : components) {
            into.put(component, component.serialize());
        }
        for (ESObject child : children) {
            child.collectComponentData(into);
        }
    }

    @Nullable
    private ESObject copy(CopyPlan plan, Function<ESComponent, CompoundTag> data) {
        if (!plan.keeps(this)) {
            return null;
        }
        ESObject copy = new ESObject(name);
        copy.uuid = plan.idOf(this);
        copy.readOwnProperties(plan.ownProperties(this, ownProperties()));
        for (ESComponent component : components) {
            if (!plan.keeps(this, component)) {
                continue;
            }
            ESComponent clone = ESComponents.create(component.type());
            if (clone == null) {
                // kept, not dropped: a kind with no class here rides through a copy as through a load;
                // dropping it made an instance lose what its template kept
                clone = placeholderFor(component.type());
            }
            clone.deserialize(plan.componentData(this, component, data.apply(component)));
            // before addComponent: its server-side stand-in swap takes the id it finds
            clone.setId(plan.componentIdOf(this, component));
            copy.addComponent(clone);
        }
        for (ESObject child : children) {
            ESObject childCopy = child.copy(plan, data);
            if (childCopy != null) {
                copy.addChild(childCopy);
            }
        }
        plan.copied(this, copy);
        return copy;
    }

    /**
     * Swaps a component for a stand-in in the same slot, before the tree is live — what a server tree does to a
     * {@link ESComponentType#clientOnly() client-only} kind. No hooks run on either: the outgoing one was never
     * attached to a tree, and the stand-in has nothing to run.
     */
    void replaceComponentBeforeAttach(ESComponent current, ESComponent replacement) {
        int at = components.indexOf(current);
        if (at < 0) {
            return;
        }
        components.set(at, replacement);
        // the slot, and with it the identity: a server's stand-in has to answer to the id the
        // client's component has, or a reference from one side misses on the other
        replacement.setId(current.id());
        current.setOwner(null);
        replacement.setOwner(this);
        bumpStructure();
        invalidateSubtreeComponents();
    }

    // ---- serialization (recursive; the NBT shape is the stable contract) ----

    /** Saved properties of this object alone (name, switches, height, transform); the unit of an object override. */
    public CompoundTag ownProperties() {
        CompoundTag tag = new CompoundTag();
        tag.putString("name", name);
        tag.putBoolean("enabled", enabled);
        tag.putBoolean("visible", visible);
        if (visibleDistance > 0f) {
            tag.putFloat("visibleDistance", visibleDistance);
        }
        if (replicates) {
            tag.putBoolean("replicates", true);
        }
        if (unitHeight > 0f) {
            tag.putFloat("unitHeight", unitHeight);
        }
        if (wornAs != WORN_AS_AUTO) {
            tag.putInt("wornAs", wornAs);
        }
        if (!preMounts.isEmpty() || !preMountedAs.isEmpty()) {
            tag.put(PreMount.KEY, PreMount.writeAll(preMounts, preMountedAs));
        }
        if (!attachMount.isEmpty()) {
            CompoundTag attach = new CompoundTag();
            attach.putString("mount", attachMount);
            if (!attachObject.isEmpty()) {
                attach.putString("object", attachObject);
            }
            tag.put(ATTACH_KEY, attach);
        }
        transform.writeInto(tag);
        return tag;
    }

    /**
     * The own-property key an attachment is saved under ({@link #attachedMount()}): one Inspector row, marked and
     * reverted together. A variant still keeps the mount and the object as two values, so one that changed only the
     * object keeps the prefab's mount if the prefab later moves it.
     *
     * @implNote Unreal's {@code AttachParent} and {@code AttachSocketName} are two properties, each its own override.
     */
    public static final String ATTACH_KEY = "attach";

    /** Applies {@link #ownProperties()} to a live object through the setters, so switches notify components. */
    public void applyOwnProperties(CompoundTag tag) {
        setName(tag.getString("name"));
        setEnabled(!tag.contains("enabled") || tag.getBoolean("enabled"));
        setVisible(!tag.contains("visible") || tag.getBoolean("visible"));
        setVisibleDistance(tag.getFloat("visibleDistance"));
        setReplicated(tag.getBoolean("replicates"));
        setUnitHeight(tag.getFloat("unitHeight"));
        setWornAs(tag.contains("wornAs") ? tag.getInt("wornAs") : WORN_AS_AUTO);
        CompoundTag pre = tag.getCompound(PreMount.KEY);
        setPreMounts(PreMount.readAll(pre));
        setPreMountedAs(PreMount.readOwnId(pre));
        CompoundTag attach = tag.getCompound(ATTACH_KEY);
        setAttachment(attach.getString("mount"), attach.getString("object"));
        transform.readFrom(tag);
    }

    /** As {@link #applyOwnProperties}, for an object not live yet: sets fields without notifying. */
    private void readOwnProperties(CompoundTag tag) {
        name = tag.getString("name");
        // absent switches mean on
        enabled = !tag.contains("enabled") || tag.getBoolean("enabled");
        visible = !tag.contains("visible") || tag.getBoolean("visible");
        visibleDistance = visibleDistanceOf(tag.getFloat("visibleDistance"));
        replicates = tag.getBoolean("replicates");
        unitHeight = tag.getFloat("unitHeight");
        wornAs = tag.contains("wornAs") ? Math.max(WORN_AS_AUTO, tag.getInt("wornAs")) : WORN_AS_AUTO;
        CompoundTag pre = tag.getCompound(PreMount.KEY);
        preMounts = PreMount.readAll(pre);
        preMountedAs = PreMount.readOwnId(pre);
        CompoundTag attach = tag.getCompound(ATTACH_KEY);
        attachMount = attach.getString("mount");
        attachObject = attachMount.isEmpty() ? "" : attach.getString("object");
        forgetAttachTarget();
        transform.readFrom(tag);
    }

    /** The component envelope {@code {id, type, data}}. */
    public static CompoundTag writeComponent(ESComponent component) {
        CompoundTag tag = new CompoundTag();
        tag.putString("id", component.id().toString());
        tag.putString("type", component.type());
        tag.put("data", component.serialize());
        return tag;
    }

    /**
     * Reads an envelope into an unattached component. {@code object} and {@code indexOfType} only
     * derive {@link ESComponent#legacyId} for a component saved without an id.
     */
    public static ESComponent readComponent(CompoundTag envelope, UUID object, int indexOfType) {
        String type = envelope.getString("type");
        ESComponent component = ESComponents.create(type);
        if (component == null) {
            // kept so its data survives a save
            component = placeholderFor(type);
        }
        component.setId(readId(envelope, object, type, indexOfType));
        component.deserialize(envelope.getCompound("data"));
        return component;
    }

    /** An inert {@link UnknownComponent} for a kind with no class here; said once per kind. */
    private static ESComponent placeholderFor(String type) {
        WarnOnce.warn(
                "unregistered-component:" + type,
                "No class registered for component type '{}' — kept as an inert placeholder, its data preserved",
                type);
        return new UnknownComponent(type);
    }

    /** How one child is saved, or null to leave it out; nested occurrences are written as records. */
    @FunctionalInterface
    public interface ChildWriter {
        @Nullable
        CompoundTag write(ESObject child);
    }

    /** The whole subtree, every child as a plain object. */
    public CompoundTag serialize() {
        return serialize(ESObject::serialize);
    }

    public CompoundTag serialize(ChildWriter children) {
        CompoundTag tag = ownProperties();
        tag.putString("uuid", uuid.toString());

        ListTag componentsTag = new ListTag();
        for (ESComponent component : components) {
            componentsTag.add(writeComponent(component));
        }
        tag.put("components", componentsTag);

        ListTag childrenTag = new ListTag();
        for (ESObject child : this.children) {
            CompoundTag entry = children.write(child);
            if (entry != null) {
                childrenTag.add(entry);
            }
        }
        tag.put("children", childrenTag);
        return tag;
    }

    /**
     * How one saved child entry becomes an object; records become placed occurrences.
     * {@code index} counts the siblings before it that carry the same name.
     */
    @FunctionalInterface
    public interface ChildReader {
        ESObject read(CompoundTag entry, UUID parent, int index);
    }

    /** A saved subtree with no library: nested prefab records become stand-ins that save them back. */
    public static ESObject deserialize(CompoundTag tag) {
        return new PrefabBaker(id -> null).read(tag);
    }

    public static ESObject deserialize(CompoundTag tag, ChildReader children) {
        return deserialize(tag, null, 0, children);
    }

    /**
     * {@code parent} and {@code nameIndex} (same-named siblings before it) only derive a stable uuid
     * for an object saved without one (doc 42 §2.1).
     */
    public static ESObject deserialize(CompoundTag tag, @Nullable UUID parent, int nameIndex, ChildReader children) {
        ESObject object = new ESObject(tag.getString("name"));
        object.uuid = readUuid(tag, parent, nameIndex);
        object.readOwnProperties(tag);

        ListTag componentsTag = tag.getList("components", Tag.TAG_COMPOUND);
        // how many of each type came before, for a component saved before components had ids
        Map<String, Integer> seenOfType = new HashMap<>();
        for (int i = 0; i < componentsTag.size(); i++) {
            CompoundTag envelope = componentsTag.getCompound(i);
            int indexOfType = seenOfType.merge(envelope.getString("type"), 1, Integer::sum) - 1;
            object.addComponent(readComponent(envelope, object.uuid, indexOfType));
        }

        ListTag childrenTag = tag.getList("children", Tag.TAG_COMPOUND);
        Map<String, Integer> seenOfName = new HashMap<>();
        for (int i = 0; i < childrenTag.size(); i++) {
            CompoundTag entry = childrenTag.getCompound(i);
            int childIndex = seenOfName.merge(entry.getString("name"), 1, Integer::sum) - 1;
            object.addChild(children.read(entry, object.uuid, childIndex));
        }
        return object;
    }

    /** A saved object's child entries, for walking a file without reading it. */
    public static List<CompoundTag> childEntries(CompoundTag tag) {
        ListTag childrenTag = tag.getList("children", Tag.TAG_COMPOUND);
        List<CompoundTag> entries = new ArrayList<>(childrenTag.size());
        for (int i = 0; i < childrenTag.size(); i++) {
            entries.add(childrenTag.getCompound(i));
        }
        return entries;
    }

    /** The saved uuid, or one derived from parent, name and same-name index (never random, so stable across loads). */
    private static UUID readUuid(CompoundTag tag, @Nullable UUID parent, int nameIndex) {
        if (tag.contains("uuid", Tag.TAG_STRING)) {
            try {
                return UUID.fromString(tag.getString("uuid"));
            } catch (IllegalArgumentException ignored) {
                // damaged: fall through to the derived one rather than a random one
            }
        }
        return UUID.nameUUIDFromBytes(
                (parent + "|" + nameIndex + "|" + tag.getString("name")).getBytes(StandardCharsets.UTF_8));
    }

    /** The saved id, or the derived {@link ESComponent#legacyId}. */
    private static UUID readId(CompoundTag componentTag, UUID object, String type, int indexOfType) {
        if (componentTag.contains("id", Tag.TAG_STRING)) {
            try {
                return UUID.fromString(componentTag.getString("id"));
            } catch (IllegalArgumentException ignored) {
                // damaged: fall through to the derived one rather than a random one
            }
        }
        return ESComponent.legacyId(object, type, indexOfType);
    }

    @Override
    public String toString() {
        return "ESObject(" + name + ")";
    }
}
