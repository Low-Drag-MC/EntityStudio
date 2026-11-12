package com.lowdragmc.entitystudio.runtime.prefab;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.script.ScriptPin;
import com.lowdragmc.entitystudio.core.skeleton.ModelPose;
import com.lowdragmc.entitystudio.core.util.Destroyable;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESMount;
import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntities;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.prefab.nesting.PrefabBaker;
import com.lowdragmc.entitystudio.runtime.prefab.nesting.PrefabLink;
import com.lowdragmc.entitystudio.runtime.script.ScriptContext;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;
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
import org.joml.Vector3f;

/**
 * The generic object of a prefab — Unity GameObject analog: a name, an {@link ESTransform}, a list
 * of children and a list of {@link ESComponent}s. An entity in the world <b>is</b> an instance of one
 * of these trees (design doc 17 §2), which is why this class is deliberately self-contained.
 *
 * <p><b>It is not a scene-editor object</b> (doc 17 §3'.4). Entity data must not require an
 * editor's scene graph to exist, so nothing here extends LDLib2's {@code SceneObject}; the editor
 * adapts <i>to</i> this ({@code gui/editor/prefab/PrefabSceneAdapter}), the same direction as
 * {@link InspectorRefresh}.
 *
 * <p>⚠️ That inversion is about the <b>object</b>, not about the transform. {@link ESTransform}
 * implements LDLib2's {@code ITransform}, so the editor's gizmo drives it directly — which is a
 * change made <i>in</i> LDLib2 (2.2.38) rather than adapted around, and it deleted the shadow
 * transform the editor used to keep beside every object.
 *
 * <p><b>Bones are objects</b> (doc 17 §4), in the editor and in the world alike — an import
 * creates one per joint, and hanging a sword on a hand is parenting it under that hand, nothing
 * more. What does <i>not</i> happen is a per-frame push of the pose down through them: a driven
 * bone reads its world matrix straight out of the {@link ModelPose} the animation already computed
 * as an array ({@link ESTransform#bindToJoint}).
 *
 * <p><b>Identity, not value, equality.</b> Two objects with the same name and transform are two
 * objects; the Hierarchy's tree nodes and selection sets are keyed on these instances.
 *
 * <p><b>From a script</b> (doc 47) an object is the target of its own members — wired, or unwired the script's
 * owner; a component wired in means the object it sits on. Where it is lives on its {@link ESTransform}.
 */
@ScriptClass(category = "es_script")
public class ESObject implements ESTarget, Destroyable {

    private String name;
    /** Stable, persisted, and kept by {@link #copy()}. */
    private UUID uuid = UUID.randomUUID();
    /**
     * <b>Whether this object runs at all</b> — Unity's {@code activeSelf}, Unreal's
     * {@code bIsActive}. Saved; covers the whole subtree.
     *
     * <p>Switching it off stops the tick, the per-frame animation and the drawing, in that order of
     * importance: a disabled object is not a hidden one, it is one that is not <i>happening</i>.
     * That distinction is why this is a separate flag from {@link #visible} rather than a stronger
     * setting of it — a boss's second phase is authored disabled and turned on, and it must not be
     * animating in the meantime.
     *
     * <p>⚠️ Off is a stronger statement than it looks, and the one thing it must not do quietly is
     * take a body with it: see {@link ESComponent#isActive()} and
     * {@code ESEntityRuntime.drivingMover}, which hands the entity back to vanilla rather than
     * leaving it steered by a mover that is no longer running.
     */
    private boolean enabled = true;
    /**
     * <b>Whether this object is drawn</b> — Unreal's {@code bVisible}. Saved; covers the subtree.
     *
     * <p>Only drawing. A hidden object still ticks, still animates, still moves whatever it moves —
     * which is what makes it useful for an invisible collision proxy or a rig that drives something
     * else.
     *
     * <p>⚠️ <b>Not the Hierarchy's eye toggle.</b> It was, and that meant hiding something to look at
     * what was behind it <i>wrote that into the asset</i> and hid it in the game too. The eye is a
     * property of this editing session and lives in {@code gui/editor/prefab/EditorVisibility}.
     */
    private boolean visible = true;
    /** Set when a nested prefab placed this object (editor trees and templates only); neither saved nor copied. */
    @Nullable
    private PrefabLink prefabLink;
    /**
     * Root-only: the model-space height the geometry was authored at, or 0 when unknown.
     *
     * <p>glTF carries no unit convention — the Khronos Fox is ~100 units tall, a Mixamo rig ~1 — so
     * an entity normalises against this instead of demanding that every asset be re-exported to a
     * house scale. Measured once at import rather than per frame.
     */
    private float unitHeight;

    @Nullable
    private ESObject parent;

    private final List<ESObject> children = new ArrayList<>();
    private final List<ESComponent> components = new ArrayList<>();
    // views over the live lists, handed out instead of wrapping on every call: the render walk asks
    // both of these for every object of every entity, every frame
    private final List<ESObject> childrenView = Collections.unmodifiableList(children);
    private final List<ESComponent> componentsView = Collections.unmodifiableList(components);

    /** Where this object is. One object per {@code ESObject}, never null, never replaced. */
    private final ESTransform transform = new ESTransform(this);

    /**
     * Whether anything in this subtree has a component, or -1 for "not worked out yet".
     *
     * <p>A rig is mostly bones, and a bone carries no components at all: for 1744 entities the
     * per-frame update was visiting 43,600 objects to run nothing. Skipping a whole branch on one
     * check costs a flag; skipping it per object costs a virtual call each.
     */
    private int subtreeComponents = -1;

    /**
     * The tree this object belongs to — <b>a cached direct pointer, not a walk</b>.
     *
     * <p>Unreal's {@code UActorComponent::OwnerPrivate} exactly: every member of a tree holds the
     * owner rather than deriving it, because deriving it is a walk up a chain that is asked for on
     * every asset resolution of every component. Unreal keeps the cache honest with a debug-build
     * assertion against the walked answer ({@code checkSlow(OwnerPrivate == GetActorOwnerNoninline())});
     * ours is {@code PrefabInstanceTreeTest}, which walks a whole tree checking every node — because
     * a missed maintenance path here is silent, and silence is what this project keeps paying for.
     *
     * <p>Null means <b>nobody owns this tree</b>: a subtree that has been detached, a tree part-way
     * through {@link #copy()}, an object built by hand and not yet adopted. Components resolve
     * nothing in that state, which is the honest answer — there is no side, so there is no library
     * they could correctly be asked about.
     */
    @Nullable
    private PrefabInstance tree;

    public ESObject() {
        this("Object");
    }

    public ESObject(String name) {
        this.name = name;
    }

    /** What this object is called — the Hierarchy's row, and what Get ESObject finds it by. */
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
     * This object's own switch, whatever its parents' are — Unity's {@code activeSelf}, the Hierarchy's check box.
     * Whether it actually runs is Is Active In Tree.
     */
    @ScriptCallable(name = "isObjectEnabled", pure = true, keywords = "active self")
    public boolean isEnabled() {
        return enabled;
    }

    /**
     * Switches this object — and everything under it — on or off: Unity's {@code SetActive}. Off stops its ticking,
     * its animation and its drawing; every component on it and below hears it at once.
     *
     * @param enabled on or off
     * @implNote Telling every component that stopped or started running ({@link ESComponent#onEnable},
     * {@link ESComponent#onDisable}), <b>immediately and in both directions</b>, because "you are off now" is only
     * useful before the thing it wants to release has been missed for a frame.
     */
    @ScriptCallable(name = "setObjectEnabled", keywords = "set active")
    public void setEnabled(boolean enabled) {
        if (this.enabled == enabled) {
            return;
        }
        this.enabled = enabled;
        refreshActiveSubtree();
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
     * <b>Whether this object is actually running</b> — Unity's {@code activeInHierarchy}: switched on here and at
     * every parent, and part of a live tree.
     *
     * @implNote {@link #isEnabledInTree()} <i>and</i> in a tree somebody owns. The ownership half is what makes this
     * safe to act on: a tree part-way through being deserialized has no owner, so nothing in it is ever briefly
     * "active" while its parents and siblings do not exist yet. That was the shape of the bug {@code onAttach} has
     * always had. The two are separate because they answer for different audiences. Anything that <i>acts</i> — the
     * mover deciding whether vanilla keeps the body, a component being told it has started — needs the ownership.
     * Anything merely <i>describing</i> the document, like a Hierarchy row greying itself out, wants the flags: a
     * tree the editor has not adopted yet is not a tree whose every row should read as switched off.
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
        this.visible = visible;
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
     * <b>The height an import is brought to, in blocks</b> — the starting size of anything measured
     * off a glTF, and the number the old draw-time fitting used to force everything to.
     *
     * <p>1.9 because that is {@code studio_entity}'s standing height, so a model imported and
     * mounted straight onto one comes out the size it always did. It is a <i>starting point</i>: the
     * scale it produces is on the prefab root's transform, where an author can see it and change it.
     */
    public static final float AUTHORED_HEIGHT = 1.9f;

    /**
     * <b>How tall this prefab is, in blocks</b>, or 0 when nothing measured it.
     *
     * <p>⚠️ It used to be "how tall in the model's own units", which is what the renderer divided by
     * to fit a prefab to its host. The measurement is now spent at import ({@code PrefabBuilder}),
     * on the root's scale, so this records the result rather than the raw number. Two things still
     * read it: nesting a prefab inside another one's unit space, and {@code ESMountFlags.FIT_HOST}.
     */
    public float unitHeight() {
        return unitHeight;
    }

    public void setUnitHeight(float unitHeight) {
        this.unitHeight = unitHeight;
    }

    // ---- the tree this belongs to ----

    /** The tree that owns this object, or null when nothing does. One field read. */
    @Nullable
    public PrefabInstance tree() {
        return tree;
    }

    // ---- where it is in the level ----

    /**
     * <b>This object's matrix in the level</b>: its {@link ESTransform#localToWorld() tree-space} matrix, lifted
     * through where the tree is — the entity it rides, or the place it was put ({@link PrefabInstance#hostToWorld}).
     * A tree in no level (an editor's document, a preview) answers in its own space.
     *
     * <p>⚠️ The one composition of the two. Written out at each caller, it was written "only when there is an
     * entity" often enough that a prefab put in the level by itself played its effects at the level's origin and
     * never registered its colliders.
     */
    public Matrix4f levelMatrix(Matrix4f dest, float partialTicks) {
        return levelMatrix(dest, partialTicks, 0.0, 0.0, 0.0);
    }

    /**
     * The same, <b>measured from {@code origin}</b>: far from the level's zero a float cannot say where a thing is
     * to the block, and a caller that measures near it keeps its precision — see
     * {@link PrefabInstance#hostToWorld(Matrix4f, float, double, double, double)}.
     */
    public Matrix4f levelMatrix(Matrix4f dest, float partialTicks, double originX, double originY, double originZ) {
        Matrix4f local = transform.localToWorld();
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
        return levelMatrix(new Matrix4f(), partialTicks)
                .getUnnormalizedRotation(new Quaternionf())
                .normalize();
    }

    public Quaternionf levelRotation() {
        return levelRotation(1f);
    }

    /**
     * Adopts this whole subtree into {@code owner} — <b>and tells its components what that means</b>.
     * Called by {@link PrefabInstance}'s constructor, {@link PrefabInstance#destroy()} and
     * {@link #setParent}; nothing else should.
     *
     * <p>Joining an owned tree is the moment a component may start running, and it is the right
     * moment rather than a convenient one: a tree is only ever owned once it is <i>whole</i>
     * (instantiating deep-copies a finished template, adopting takes a finished tree), so unlike
     * {@code onAttach} there is no window in which a component can look around and find half a tree.
     * Leaving one is the moment it must stop.
     */
    void attachToTree(@Nullable PrefabInstance owner) {
        if (owner == null) {
            // ⚠️ Announced BEFORE the pointer goes, and the order is the whole promise onDisable
            // makes: a component releases what it is holding there, and half of what it might be
            // holding is reached through the tree — the library, the host entity, a sibling mount.
            // Clearing first would hand it the news and the inability to act on it in one step.
            refreshActiveSubtree(false);
            setTreePointer(null);
            return;
        }
        setTreePointer(owner);
        refreshActiveSubtree();
    }

    /**
     * The pointer half, on its own.
     *
     * <p>The early return is not an optimisation, it is the invariant stated as code: every node of
     * a tree holds the same pointer, so an object that already holds this one has a subtree that
     * does too. It is also what keeps deserialization cheap — a tree is built bottom-up out of
     * objects whose owner is null, and null-to-null costs one comparison per {@code addChild}
     * instead of a walk.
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
     * Re-delivers {@link ESComponent#onEnable} / {@link ESComponent#onDisable} through this subtree
     * after something changed the answer for a whole branch at once — a flag flipped on an ancestor,
     * a branch reparented, a tree adopted or destroyed.
     *
     * <p><b>Pushed rather than polled, and that is the half everybody gets wrong.</b> A component
     * whose own flag never changed can stop running because something above it did, and there is no
     * later moment at which it could notice: the walks that would have visited it are exactly the
     * walks that have just stopped descending into it.
     */
    private void refreshActiveSubtree() {
        // the parent's answer, so the recursion below can AND in each object's own flag as it goes
        // rather than walking back up to the root once per object
        refreshActiveSubtree(tree != null && (parent == null || parent.isActiveInTree()));
    }

    private void refreshActiveSubtree(boolean parentActive) {
        // nothing to tell. A rig is mostly bones, and deserialization reparents every one of them
        // one at a time — without this, building a 250-joint skeleton walks a subtree per joint
        if (!hasComponentsInSubtree()) {
            return;
        }
        boolean active = parentActive && enabled;
        for (int i = 0; i < components.size(); i++) {
            components.get(i).setTreeActive(active);
        }
        for (int i = 0; i < children.size(); i++) {
            children.get(i).refreshActiveSubtree(active);
        }
    }

    /**
     * Tells every component in this subtree that its tree is being thrown away.
     *
     * <p>Reached from {@link PrefabInstance#destroy()}, which detaches first — so a component has
     * already had {@link ESComponent#onDisable} and has already let go of whatever it was holding by
     * the time this arrives. This is the second, final notice, and the one a component cannot come
     * back from.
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

    /**
     * Whether its tree has been thrown away — Unreal's actor and its components marked garbage ({@code DestroyActor},
     * {@code LevelActor.cpp:1055-1057}).
     */
    @Override
    public boolean isDestroyed() {
        return destroyed;
    }

    // ---- hierarchy ----

    /** The object above this one — Unity's {@code transform.parent}. Nothing at the tree's root. */
    @Nullable
    @ScriptCallable(name = "getParent", pure = true)
    public ESObject parent() {
        return parent;
    }

    /**
     * The top of this object's tree. ⚠️ The <b>tree's</b> root, which a nested prefab's contents are part of — a
     * sword mounted under a hand answers the character's root, not the sword's.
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
     * The objects directly under this one, in Hierarchy order — <b>not</b> the whole subtree; Get ESObjects with an
     * empty name gives that.
     *
     * @implNote A read-only view of the live list; a script's pin gets a copy.
     */
    @ScriptCallable(name = "getChildren", pure = true)
    public List<ESObject> childObjects() {
        return childrenView;
    }

    // ---- across to the entity ----

    /**
     * The entity this object's prefab is mounted on — for <b>any</b> object, not only a script's own. Feed it to the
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
     * Which prefab this object belongs to, by id — {@code entitystudio:character}: the answer to "what is this
     * thing I just found".
     *
     * @return the id; empty for a tree built in code, or none
     */
    @ScriptCallable(name = "getPrefabId", pure = true)
    public String prefabId() {
        return tree == null || tree.prefabRef() == null ? "" : tree.prefabRef().toString();
    }

    /**
     * Who the prefab this object is in was spawned for — Unreal's {@code GetInstigator}: the Instigator pin of the
     * Spawn Prefab that made it, the body responsible for what it does.
     *
     * <p>The spawning side's: a client's copy of a body a server spawned does not know it, where Unreal replicates it.
     *
     * @return who it was spawned for; nobody when the spawn said nobody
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
        return tree == null || tree.entity() == null ? "" : tree.entity().mountIdOf(tree);
    }

    /**
     * Puts a prefab into the world — Unreal's {@code Spawn Actor from Class} ({@code K2Node_SpawnActorFromClass}): the
     * class picked on the node, its spawn parameters the pins under it, set before its {@code Begin Play}, which runs
     * before the node goes on.
     *
     * <p>⚠️ On the machine that runs it. On the server it stands on a body of its own ({@link StudioEntities}), which every
     * player near it is told about — Unreal's actor that replicates — unless {@code serverOnly} keeps it there. On a
     * client it goes into that client's level alone ({@link LocalPrefabs}), as Unreal's spawn on a client does. A script
     * runs on the server and on every client that has its body, so gate the spawn on the side that should make it.
     *
     * @param context     the run
     * @param prefabClass the prefab, and what to set on it first
     * @param location    where it stands, in the level
     * @param rotation    pitch, yaw and roll in degrees, in the level — the three {@code Set World Rotation} takes
     * @param serverOnly  spawned on the server, told to no player — Unreal's actor with {@code Replicates} off
     * @param instigator  who it is spawned for — Unreal's {@code Instigator}; unwired, nobody
     * @return its root; nothing when the class could not be spawned here
     */
    @Nullable
    @ScriptCallable(keywords = "spawn actor from class")
    public static ESObject spawnPrefab(
            ScriptContext context,
            @ScriptPin(name = "Class") PrefabClass<ESComponent> prefabClass,
            Vector3f location,
            Vector3f rotation,
            boolean serverOnly,
            @Nullable Entity instigator) {
        Level level = context.level();
        if (level == null || prefabClass == null) {
            WarnOnce.warn(
                    "spawn-prefab-class:" + (prefabClass == null ? "" : prefabClass.prefab()),
                    level == null
                            ? "[es] Spawn Prefab ran with no level to spawn into — an editor's document"
                            : "[es] Spawn Prefab has no class picked, so it spawned nothing");
            return null;
        }
        // built as Set World Rotation builds it, so a Get Transform's reading round-trips
        Quaternionf inLevel = new Quaternionf()
                .rotationYXZ((float) Math.toRadians(rotation.y), (float) Math.toRadians(rotation.x), (float)
                        Math.toRadians(rotation.z));
        return spawnPrefab(
                level, prefabClass, new Vec3(location.x, location.y, location.z), inLevel, serverOnly, instigator);
    }

    /**
     * {@link #spawnPrefab(ScriptContext, PrefabClass, Vector3f, Vector3f, boolean, Entity)} from Java, at a place and a
     * rotation in the level — what an ability task that spawns spawns with.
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
        Consumer<PrefabInstance> beforeBeginPlay = spawned -> {
            spawned.setInstigator(instigator);
            SpawnParameters.apply(spawned, prefabClass.parameters());
        };
        PrefabInstance made;
        if (level instanceof ServerLevel server) {
            StudioEntity body = StudioEntities.spawn(
                    server,
                    prefabClass.prefab(),
                    where,
                    inLevel,
                    StudioEntities.Options.DEFAULT.withServerOnly(serverOnly),
                    beforeBeginPlay);
            made = body == null ? null : ESEntityRuntime.instance(body, ESMount.BODY);
        } else {
            made = LocalPrefabs.spawn(level, prefabClass.prefab(), where, inLevel, beforeBeginPlay);
        }
        return made == null ? null : made.root();
    }

    /**
     * Takes the prefab this object is in out of the world — Unreal's {@code DestroyActor}: its body with it, when it
     * is a body's own ({@link StudioEntities}); the mount it is worn as, when some other entity wears it; the tree,
     * when it stands by itself.
     *
     * <p>⚠️ A body and a mount are the server's to take away, as a replicated actor is its authority's: on a client
     * this says so and does nothing.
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
                    "[es] Destroy Prefab ran on a client for {}, which is the server's to take away — gate it on "
                            + "Has Authority",
                    owner.prefabRef());
        } else if (host instanceof StudioEntity body && ESEntityRuntime.instance(body, ESMount.BODY) == owner) {
            body.discard();
        } else if (host != null) {
            ESEntityRuntime runtime = ESEntityRuntime.of(host);
            String worn = runtime == null ? "" : runtime.mountIdOf(owner);
            if (!worn.isEmpty()) {
                IESEntity.of(host).removeESMount(worn);
            }
        }
    }

    /**
     * <b>Where this object's children hang</b>, in the tree's space: its own matrix, unless one of
     * its components says otherwise ({@link IChildSpace} — a spring arm, whose children sit at the
     * end of the arm). The first active one that answers decides.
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
     * Attaches a child KEEPING ITS LOCAL TRS — builders set local transforms first and then parent
     * (bind pose construction, deserialization). Interactive reparenting that should preserve world
     * position uses {@link #setParent(ESObject, boolean)} with {@code keepWorldTransform=true}.
     */
    public void addChild(ESObject child) {
        child.setParent(this, false);
    }

    /**
     * How many times this subtree's shape has changed — objects or components added or removed.
     *
     * <p>Every path that changes the shape bumps this object's counter <b>and every ancestor's</b>,
     * so an object's own number covers itself and everything under it. That is more precise than one
     * counter on the root would be: a change in one branch does not invalidate a cache built over a
     * sibling branch.
     *
     * <p>What reads it is whatever caches a walk, and there are two. {@link ESUpdateList} holds the
     * components that tick, flat and in tick order; {@code ESEntityRuntime} holds the replicating ones
     * in slot order. Both are only correct while the shape is: a script can add an object with
     * components on a tick long after the tree was instantiated, and a component inside it would
     * otherwise never tick and never be given a slot — silently, because everything else about it
     * would work.
     *
     * <p>Bumped on mutation rather than polled, so reading it is one field access and the walk up
     * only happens when something really changed.
     */
    private int structureEpoch;

    public int structureEpoch() {
        return structureEpoch;
    }

    /**
     * A component on this object changed what it exposes to the entity's runtime — the remote
     * calls a script declares, once its asset resolved — so the runtime's slot tables are stale.
     * Bumps the structure epoch, which is what the runtime rebuilds them on, and rebuilds the rpc
     * slots at once so a call made this very tick can already be addressed.
     */
    public void noteShapeChanged() {
        bumpStructure();
        PrefabInstance owning = tree();
        net.minecraft.world.entity.Entity host = owning == null ? null : owning.host();
        if (host != null) {
            var runtime = com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime.of(host);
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
        Matrix4f world = keepWorldTransform ? new Matrix4f(transform.localToWorld()) : null;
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
            // against the space this object's local TRS is actually expressed in, which for a
            // mount is the joint's basis and NOT the new parent's world — inverting the parent's
            // world instead would bake the joint matrix into the local TRS, and the mount branch
            // would then apply it a second time on the next frame
            Matrix4f local = transform.parentSpace(new Matrix4f()).invert().mul(world);
            local.getTranslation(transform.localPosition());
            local.getScale(transform.localScale());
            local.getUnnormalizedRotation(transform.localRotation()).normalize();
        }
        // LAST, once the parent chain, the shape counters and the transform have all settled. This
        // subtree just changed owner — including to nobody, when it was detached — and doing it here
        // rather than at the call sites is the point: reparenting is the one operation that moves a
        // hundred objects between trees, and a path that forgot to say so would leave them resolving
        // assets against a library they are no longer in.
        //
        // It also re-answers "is this running": a branch dragged under a disabled parent stops, and
        // one dragged out from under it starts, without either branch's own flag changing. A
        // component told that while the tree was half-reparented would be looking at a lie.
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
    }

    /**
     * Tells every component in the subtree that the simulation was corrected.
     *
     * <p>Not a tick: it happens <i>instead of</i> history, at most once per correction however many
     * ticks were replayed. Anything a component derived from the ticks being thrown away — a
     * playhead, a spawned effect, a cached blend — was derived from something that did not happen.
     *
     * <p>⚠️ <b>A walk, where the tick is a flat list</b> ({@link ESUpdateList}), and that difference is
     * the point rather than an oversight. The list holds what takes part in the simulation; this has
     * to reach everything that <i>watched</i> it, including the kinds that take no part in the tick
     * at all — a clip player's playhead advanced during ticks that are now being withdrawn, and it is
     * in the frame list rather than the ticking one.
     *
     * <p>Prunes on {@link #hasComponentsInSubtree()}: a bone chain with nothing attached costs one
     * boolean.
     *
     * <p>⚠️ <b>Deliberately not gated on {@code enabled}</b>, unlike the tick. A component that was
     * running during the ticks now being withdrawn, and has been switched off since, still derived
     * things from a history that did not happen — and it is the one that will hand those things back
     * when it is switched on again. Skipping it would make "disable, correct, enable" a way to keep
     * stale state, silently.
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
     * Forgets the cached answer here and all the way up.
     *
     * <p>Every path that can change it has to call this — a missed one means a component that
     * silently never ticks, so they are deliberately few: attaching or detaching a component, and
     * reparenting (which moves a whole subtree's worth of them).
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
     * An object of the tree by path, from this one down — Unity's {@code Transform.Find}: {@code arm/hand/sword} walks
     * the children by name, one segment a level, and pins one object down when a name is shared; a single name
     * searches the whole subtree — this one first, then its children, depth first, so a grandchild counts — and takes
     * the first match. Several matches are Find Objects' business.
     *
     * @param path the object's name as the Hierarchy shows it, or a path of names from here down: {@code brain/hand}
     * @return the object; nothing when nothing matches — and a call given an empty target does nothing, so a missing
     *         child fails quietly rather than acting on the wrong object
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
     * Attaches a component. A refused one is NOT added (warn + returned unattached), so the Add
     * Component library and deserialization of a hand-edited save converge on the same rule — see
     * {@link #addRefusalReason}, which is that rule and which both of them ask.
     *
     * <p><b>Whether a duplicate is a duplicate is the type's business</b>
     * ({@link ESComponentType#disallowMultiple()}), not this method's: several of a kind by default,
     * as in Unity, where {@code [DisallowMultipleComponent]} is what you opt into. It used to be
     * written here, one of each for everybody.
     *
     * <p>And a duplicate is one by <b>type</b>, not by class. Those differ in both directions: two ids
     * can share a class, and a subclass declaring its parent's id is one kind of component as far as
     * everything that saves, sends or draws it is concerned. The type is the identity everywhere else,
     * so it is the identity here.
     */
    public <T extends ESComponent> T addComponent(T component) {
        String refusal = addRefusalReason(component);
        if (refusal != null) {
            EntityStudio.LOGGER.warn("Not adding '{}' to object '{}': {}", component.type(), name, refusal);
            return component;
        }
        // ⚠️ A client-only kind never runs on a server tree, whether it arrived with the prefab or
        // afterwards. {@code PrefabInstance.demoteClientOnly} does this swap for a tree being built;
        // this is the same swap for a tree that is already live — an importer, a script, the
        // Inspector's Add Component. It has to be here as well, because the integrated server shares
        // the client's registry: without it the real component would be attached and enabled on the
        // server thread. The caller's component is left unattached, as a refused one is, and the
        // object gets the stand-in with its data.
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
        // AFTER the refusals, not before them. Both of the returns above leave the object exactly as
        // it was, and announcing a shape change for a change that did not happen makes every cache
        // built on structureEpoch — the ticking list, the replication slots — rebuild itself for
        // nothing, once per refused add
        bumpStructure();
        invalidateSubtreeComponents();
        component.onAttach();
        // AFTER onAttach, which is only promised an owner. This is the stronger promise — a whole
        // tree, in a library, on whichever side is running it — and a component added to something
        // already running gets it in the same breath
        component.setTreeActive(isActiveInTree());
        return component;
    }

    /**
     * Whether this object belongs to a tree riding an entity on a <b>server</b> level. The side is
     * read from the host's own level, as {@link PrefabInstance} reads it: which classes happen to
     * be loaded says nothing in a single-player game, where one process holds both sides.
     */
    private boolean onAServerTree() {
        // the tree's level, as the constructor's demotion asks: a tree put in a server level by itself is a server's
        net.minecraft.world.level.Level level = tree == null ? null : tree.level();
        return level != null && !level.isClientSide();
    }

    /**
     * <b>Why {@link #addComponent} would refuse this one</b>, or null if it would take it.
     *
     * <p>Public because the Inspector's Add Component list has to ask: an entry it offers and this
     * method then drops is a click that does nothing and says nothing. It used to answer that question
     * itself, with its own predicate, and the two <b>had already drifted</b> — the menu compared
     * classes while this compares types, so two ids sharing a class were wrongly withheld and a
     * subclass reusing its parent's id was wrongly offered. There is one predicate now and both sides
     * ask it.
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
        // One pose source per object, for the same reason there is one Transform: consumers take
        // "the" pose from the nearest ancestor that has one, so a second source on the same object
        // does not blend with the first — it silently hides it, and the losing component keeps
        // evaluating with nothing reading it.
        if (component instanceof IPoseSource && getComponent(IPoseSource.class) != null) {
            return "it already has an animation source; remove that one first";
        }
        return null;
    }

    /**
     * Takes a component off this object and <b>ends it</b>: stopped, detached, destroyed, in that
     * order.
     *
     * <p>⚠️ <b>{@link ESComponent#onDestroy()} belongs here</b>, and it was missing. Removing a
     * component is the other way one is finished with — the Inspector's remove button, an importer
     * stripping a clip component before it adds a blueprint — and it is final: nothing in this
     * codebase ever puts a removed component back. A component that closed a handle in
     * {@code onDestroy} was therefore released when its <i>entity despawned</i> and leaked when
     * somebody <i>deleted it</i>, which is the wrong way round and entirely silent.
     *
     * <p>Both engines fire it here. Unreal's {@code UActorComponent::DestroyComponent}
     * ({@code ActorComponent.cpp:2153}) runs {@code EndPlay} → {@code UninitializeComponent} →
     * unregister → remove from the owner's arrays → <b>{@code OnComponentDestroyed}</b>; Unity's
     * {@code Destroy(component)} calls {@code OnDestroy}. Neither has a way to be removed without
     * being told.
     *
     * <p>The order is what {@code onDisable} promises: a component lets go while it can still reach
     * what it was holding, so the owner is cleared last.
     */
    public void removeComponent(ESComponent component) {
        if (components.remove(component)) {
            bumpStructure();
            invalidateSubtreeComponents();
            component.setTreeActive(false);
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
     * <b>Moves a component within this object's list</b> — Unity's Move Up / Move Down, and the
     * counterpart of {@link #setSiblingIndex} for the other axis of the tree.
     *
     * <p>Objects could be reordered from the day they existed; components could not be reordered at
     * all, and the only way to change the order was to remove one and add it back — which
     * {@linkplain ESComponent#onDestroy() ends} it and loses everything it held.
     *
     * <p><b>The order is not decoration.</b> Four things read it:
     * <ul>
     *   <li>{@link #getComponent(Class)} answers with the <b>first</b> match, so the order decides
     *       which of two candidates every consumer in the codebase gets;</li>
     *   <li>{@link ESUpdateList} sorts by {@link ESComponentType#tickOrder()} <b>stably</b>, so within
     *       one order this list is the tick order;</li>
     *   <li>it is the order they are written to NBT, and so the order they come back in;</li>
     *   <li>it is the order the Inspector stacks their groups in.</li>
     * </ul>
     *
     * <p>Out-of-range indices clamp rather than throw: the caller is a menu whose "up" on the first
     * row means "nothing to do", and making that the caller's arithmetic to get right is how an
     * off-by-one becomes an exception in a UI event handler.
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
     * A component of a kind on this object — Unreal's {@code GetComponentByClass}. This object's own only: a component
     * on a child is the child's. Get Component In Parent looks up, Get Components lists them all.
     *
     * @param type  the kind, as the Add Component menu lists it; empty for any kind, so Index counts every component
     * @param index which one, when the object has several of the kind (a second script component) — 0 is the first in
     *              the Inspector's order; past the last gives nothing
     * @return the component, or nothing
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
     * Every component of a kind on this object, in the order they sit on it — Unreal's {@code GetComponentsByClass}.
     *
     * @param type the kind, as the Add Component menu lists it; empty for every component of the object
     * @return the components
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
     * The nearest component of a kind on this object or an ancestor — Unity's {@code GetComponentInParent}: the
     * other direction from Get Component, and the one that finds the character's mover from a bone. A nested prefab is
     * no wall: from inside a sword nested in a hand, it finds the sword's own if it carries one, and the character's if
     * it does not.
     *
     * @param type the kind, as the Add Component menu lists it; empty for any
     * @return the component, or nothing
     */
    @Nullable
    @ScriptCallable(name = "getComponentInParent", pure = true)
    public ESComponent componentInParentOfType(@ScriptPin(kind = "component_type") String type) {
        return getComponentInParent(ESComponent.class, candidate -> ESComponents.isOfType(candidate, type));
    }

    /**
     * The nearest {@code type} on this object or an ancestor — Unity's GetComponentInParent.
     *
     * <p><b>Not interchangeable with {@link #getComponentInChildren}</b>, and the difference is
     * load-bearing rather than incidental. This one answers "which one am I inside", which is what a
     * component asking about its own surroundings means — an Animation Blueprint resolves the mover
     * it is about this way. The other answers "what does this tree contain", which is what
     * something holding a tree means. On a one-object prefab they are the same component; on a
     * deeper tree they are deliberately allowed to differ, because a graph on a child of a winged
     * mount is about the wing and not about whatever else is in there.
     *
     * <p>Nested prefabs are no boundary (doc 42 §7.1), as in Unity.
     */
    @Nullable
    public <T> T getComponentInParent(Class<T> type) {
        return getComponentInParent(type, ANYTHING);
    }

    /**
     * The same, of the ones {@code accept} wants — the upward twin of
     * {@link #getComponentInChildren(Class, Predicate)}.
     *
     * <p>A method rather than a loop at the call site, so that a caller picking by something other
     * than the Java type (a component's type id, say) does not write its own walk.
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
     * <p><b>Filtering here rather than at the call site is the whole point.</b> Callers do not want
     * "a component of this type", they want a usable one: the entity's mover has to be one that is
     * actually running. Asking afterwards discards the rest of the tree — a switched-off component
     * sitting earlier in document order makes the prefab look as though it carries none, and what a
     * caller does with "none" is hand the body back to vanilla while a perfectly good mover sits one
     * object away. A rejected match is not an answer; it is a reason to keep looking.
     */
    @Nullable
    public <T> T getComponentInChildren(Class<T> type, Predicate<? super T> accept) {
        // a rig is mostly bones, and a bone carries nothing: skipping the branch is one boolean,
        // walking it is a call and a type test per joint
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
            T found = children.get(i).getComponentInChildren(type, accept);
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    /** Accepts every match — what the unfiltered search means, without allocating a lambda per call. */
    private static final Predicate<Object> ANYTHING = candidate -> true;

    /**
     * Every {@code type} on this object or below it, appended to {@code out} — the plural of
     * {@link #getComponentInChildren}, same order and same rule.
     *
     * <p>Takes the list rather than returning one because its caller keeps the result across ticks
     * and would otherwise allocate one per mover per tick.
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
                // ⚠️ kept, not dropped: a kind this installation has no class for rides through a
                // copy as it rides through a load — see UnknownComponent. Dropping it here made an
                // instance of a prefab lose what its template had faithfully kept
                clone = new UnknownComponent(component.type());
            }
            clone.deserialize(plan.componentData(this, component, component.serialize()));
            // before addComponent: its server-side stand-in swap takes the id it finds
            clone.setId(plan.componentIdOf(this, component));
            copy.addComponent(clone);
        }
        for (ESObject child : children) {
            ESObject childCopy = child.copy(plan);
            if (childCopy != null) {
                copy.addChild(childCopy);
            }
        }
        plan.copied(this, copy);
        return copy;
    }

    /**
     * Swaps a component for a stand-in in the same slot, <b>before the tree is live</b> — what a
     * server tree does to a {@link ESComponentType#clientOnly() client-only} kind. No hooks run on
     * either: the outgoing one was never attached to a tree, and the stand-in has nothing to run.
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
        if (unitHeight > 0f) {
            tag.putFloat("unitHeight", unitHeight);
        }
        transform.writeInto(tag);
        return tag;
    }

    /** Applies {@link #ownProperties()} to a live object through the setters, so switches notify components. */
    public void applyOwnProperties(CompoundTag tag) {
        setName(tag.getString("name"));
        setEnabled(!tag.contains("enabled") || tag.getBoolean("enabled"));
        setVisible(!tag.contains("visible") || tag.getBoolean("visible"));
        setUnitHeight(tag.getFloat("unitHeight"));
        transform.readFrom(tag);
    }

    /** As {@link #applyOwnProperties}, for an object not live yet: sets fields without notifying. */
    private void readOwnProperties(CompoundTag tag) {
        name = tag.getString("name");
        // absent switches mean on
        enabled = !tag.contains("enabled") || tag.getBoolean("enabled");
        visible = !tag.contains("visible") || tag.getBoolean("visible");
        unitHeight = tag.getFloat("unitHeight");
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
            // kept as UnknownComponent so its data survives a save
            component = new UnknownComponent(type);
        }
        component.setId(readId(envelope, object, type, indexOfType));
        component.deserialize(envelope.getCompound("data"));
        return component;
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
