package com.lowdragmc.entitystudio.runtime.prefab;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.skeleton.ModelPose;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Predicate;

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
 */
public class ESObject implements ESTarget {

    private String name;
    /**
     * Stable identity, persisted. Survives save/load so references and the editor's scene-graph
     * mirror can address an object across sessions — and survives instantiation too
     * ({@link #copy()}), so every copy of a prefab, on either side of the wire, calls the same object
     * by the same id. Only {@link #copyWithNewIds()} mints new ones, for a copy that has to live
     * beside its original in one tree.
     */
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
    /**
     * Where this object came from, when a nested prefab placed it — on editor trees and baked
     * templates only (doc 42 §4.1). Not saved: the prefab that contains the occurrence saves it as a
     * record. Not copied: see {@link #copy(CopyPlan)}.
     */
    @Nullable
    private com.lowdragmc.entitystudio.runtime.prefab.nesting.PrefabLink prefabLink;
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

    /** This object's own {@link #enabled} flag, ignoring its ancestors — Unity's activeSelf. */
    public boolean isEnabled() {
        return enabled;
    }

    /**
     * Turns this object and its subtree on or off, telling every component that stopped or started
     * running ({@link ESComponent#onEnable}, {@link ESComponent#onDisable}).
     *
     * <p>The notification is <b>immediate and in both directions</b>, because "you are off now" is
     * only useful before the thing it wants to release has been missed for a frame.
     */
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
     * <b>Is this object actually running</b> — Unity's {@code activeInHierarchy}.
     *
     * <p>{@link #isEnabledInTree()} <i>and</i> in a tree somebody owns. The ownership half is what
     * makes this safe to act on: a tree part-way through being deserialized has no owner, so nothing
     * in it is ever briefly "active" while its parents and siblings do not exist yet. That was the
     * shape of the bug {@code onAttach} has always had.
     *
     * <p>The two are separate because they answer for different audiences. Anything that <i>acts</i>
     * — the mover deciding whether vanilla keeps the body, a component being told it has started —
     * needs the ownership. Anything merely <i>describing</i> the document, like a Hierarchy row
     * greying itself out, wants the flags: a tree the editor has not adopted yet is not a tree whose
     * every row should read as switched off.
     */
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
     * Visible here and at every ancestor.
     *
     * <p>Not the whole of "will it be drawn" — a disabled object is not drawn either, and the editor
     * may be hiding it for this session only. The authority on drawing is the walk that does it
     * ({@code client/prefab/PrefabRenderWalk}), which checks all three as it descends and so pays
     * nothing for the ancestry.
     */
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
    public com.lowdragmc.entitystudio.runtime.prefab.nesting.PrefabLink prefabLink() {
        return prefabLink;
    }

    public void setPrefabLink(@Nullable com.lowdragmc.entitystudio.runtime.prefab.nesting.PrefabLink link) {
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
        for (int i = 0; i < components.size(); i++) {
            components.get(i).destroy();
        }
        for (int i = 0; i < children.size(); i++) {
            children.get(i).destroySubtree();
        }
    }

    // ---- hierarchy ----

    @Nullable
    public ESObject parent() {
        return parent;
    }

    public ESObject root() {
        ESObject object = this;
        while (object.parent != null) {
            object = object.parent;
        }
        return object;
    }

    /** Children in order (read-only view of the live list). */
    public List<ESObject> childObjects() {
        return childrenView;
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
            // Unity's "Cannot restructure Prefab instance": an occurrence of a nested prefab can say
            // what it changed and what it left out, but not that one of its source's objects moved —
            // the next read would put it back and the move would be lost without a word. Taking one
            // out (a null parent) is leaving it out, and attaching a detached one is how that is
            // undone, so only a move from one parent straight to another is refused (doc 42 §6.1).
            // Detaching and re-attaching elsewhere gets past this; the writer says so when it saves.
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
     * ({@link ESComponentType#allowMultiple()}), not this method's. It used to be written here, for
     * everybody — which is Unity's rule inverted, since there {@code [DisallowMultipleComponent]} is
     * what you opt into. The default is unchanged; what changed is that a kind of component that
     * genuinely wants several can now say so instead of the tree deciding for it.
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
        if (!(component instanceof UnknownComponent) && component.componentType().isClientOnly() && onAServerTree()) {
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
        net.minecraft.world.entity.Entity host = tree == null ? null : tree.host();
        return host != null && !host.level().isClientSide();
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
     * <p><b>A nested prefab is no wall</b> (doc 42 §7.1). Searches used to stop at the top of one;
     * they go straight through now, because once a prefab is read a nested one is simply part of its
     * tree — which is how Unity has it, and what "a character with its model nested inside" needs:
     * the model's meshes finding the character's blueprint, the blueprint inside the model finding
     * the character's mover. The price, knowingly paid: a sword with a mover of its own, hung off a
     * hand, is inside the character's tree like anything else.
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
     * The nearest {@code type} on this object or anywhere <b>below</b> it — Unity's
     * GetComponentInChildren. Nested prefabs included: see {@link #getComponentInParent(Class)}.
     *
     * <p>Depth first, in child order, so "the first one" is a property of the document rather than
     * of how the search happens to run.
     *
     * <p><b>One rule for every search.</b> It used to be decided per call site — this search went
     * into nested prefabs, the pose search, a mover's producer walk and the hit walks did not, the
     * replication walk did. That was not four decisions but none: what a component found depended on
     * which method somebody reached for.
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

    /**
     * The pose driving this object: its own animation component, or the nearest ancestor's.
     *
     * <p>Ancestor lookup rather than "the prefab root's" answers doc 17 Q3 without inventing
     * anything: a mount-and-rider prefab is two subtrees with a pose source each, and every renderer
     * under one of them resolves to the right skeleton. A nested prefab with an animation of its own
     * is driven by it; one without is driven by whatever drives the object it hangs from — the way a
     * Unity Animator's reach is the hierarchy under it.
     *
     * <p>Kept as a name — "which pose drives me" deserves a word — but not as a separate walk.
     */
    @Nullable
    public IPoseSource findPoseSource() {
        return getComponentInParent(IPoseSource.class);
    }

    // ---- copying ----

    /**
     * <b>The same tree, again</b> — an independent copy whose objects and components keep their ids.
     * What instantiating a prefab into the world means (doc 17 §6, doc 42 §2.5).
     *
     * <p>Components are copied through their own NBT, which is the only definition of a component's
     * state that already exists and is guaranteed to stay in step with saving.
     *
     * <p>⚠️ <b>Ids are kept, and that is the point, not a shortcut.</b> They used to be re-minted per
     * copy, which meant every copy of one prefab — the server's and the client's of the same entity
     * included — named its hand by a different uuid: an object reference sent over the wire named
     * something the receiver did not have, and every component holding a reference had to remember to
     * rewrite it after the copy, which one of them (the Animation Blueprint) never did. Unreal addresses
     * a component on the network by its authored name for the same reason
     * ({@code UActorComponent::IsNameStableForNetworking}). Two trees sharing ids is fine: every lookup
     * by id is scoped to one tree's root.
     *
     * <p>Where a tree has to receive a <i>second</i> copy of the same content — an author duplicating
     * something — that is {@link #copyWithNewIds()}.
     */
    public ESObject copy() {
        return copy(CopyPlan.SAME_IDS);
    }

    /**
     * An independent copy whose objects all get <b>new</b> ids, with every reference inside it
     * re-pointed at the copy's own objects ({@link ESReferences}) — for when the copy is going into a
     * tree that may already hold the original, where two objects answering to one id would make
     * every lookup by id answer with whichever came first.
     *
     * <p>Component ids are kept: a component is addressed through its object, and the object's id is
     * new.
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
     * <b>How a copy is shaped</b> — which ids it answers to, what it leaves out, what it changes on
     * the way. Every method answers what a plain copy would, so a plan says only what is different.
     *
     * <p>One mechanism for every copy there is: an instantiation ({@link #SAME_IDS}), an author's
     * duplicate ({@link #copyWithNewIds()}), and a nested prefab placed inside another, which is a
     * copy of the nested prefab's template with ids derived from the occurrence, some objects and
     * components left out, some values changed, and a link back to where each came from (doc 42 §4).
     */
    public interface CopyPlan {

        /** The plain copy: every id kept, nothing left out, nothing changed. */
        CopyPlan SAME_IDS = new CopyPlan() {
        };

        /** The id the copy of {@code original} answers to. */
        default UUID idOf(ESObject original) {
            return original.uuid;
        }

        /** Whether {@code original} — and so its whole subtree — is copied at all. */
        default boolean keeps(ESObject original) {
            return true;
        }

        /** The copy's {@linkplain #ownProperties() own properties}, given the original's. */
        default CompoundTag ownProperties(ESObject original, CompoundTag properties) {
            return properties;
        }

        /** Whether one of the original's components is copied. */
        default boolean keeps(ESObject original, ESComponent component) {
            return true;
        }

        /** The saved data the copy of {@code component} is read from, given the original's. */
        default CompoundTag componentData(ESObject original, ESComponent component, CompoundTag data) {
            return data;
        }

        /**
         * The id the copy of {@code component} answers to — its own, as a component is always
         * addressed through its object. An import re-identifying what it built is the one caller
         * that decides otherwise (doc 42 §2.4).
         */
        default UUID componentIdOf(ESObject original, ESComponent component) {
            return component.id();
        }

        /** Told once the copy of {@code original} exists, components and children included. */
        default void copied(ESObject original, ESObject copy) {
        }
    }

    /**
     * A copy of this subtree, shaped by {@code plan}; null when the plan leaves this object out.
     *
     * <p>Components are copied through their own NBT, which is the only definition of a component's
     * state guaranteed to stay in step with saving — and which is also what makes the plan's
     * {@link CopyPlan#componentData} possible: a change to a copy is a change to data, before any
     * component sees it. ⚠️ Read once, whole: some components clear what they hold before reading
     * ({@code ScriptComponent} and the Animation Blueprint drop their variable overrides), so a copy
     * built by reading part of the data and then the rest would lose the first part.
     *
     * <p>{@link #prefabLink()} is not copied: a copy is a new tree, and whether its objects came from
     * a nested prefab is for the plan to say, in {@link CopyPlan#copied}.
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
            // the copy's component is that component, in another tree. ⚠️ Before addComponent: the
            // server swap in there takes the id it finds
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

    /**
     * <b>This object's own saved properties</b> — what it is apart from its components and children:
     * its name, its two switches, its height, its transform. The part of {@link #serialize()} that is
     * about this object alone, and the unit a nested prefab's override of an object is taken against
     * (doc 42 §5.3).
     */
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

    /**
     * Takes on what {@link #ownProperties()} describes, <b>on a live object</b> — through the setters,
     * so a switch that turns tells the components under it. What putting an object's properties back
     * the way its nested prefab has them does (doc 42 §6.4).
     */
    public void applyOwnProperties(CompoundTag tag) {
        setName(tag.getString("name"));
        setEnabled(!tag.contains("enabled") || tag.getBoolean("enabled"));
        setVisible(!tag.contains("visible") || tag.getBoolean("visible"));
        setUnitHeight(tag.getFloat("unitHeight"));
        transform.readFrom(tag);
    }

    /**
     * Takes on what {@link #ownProperties()} describes — on an object that is not live yet, since it
     * sets the switches without telling anybody.
     */
    private void readOwnProperties(CompoundTag tag) {
        name = tag.getString("name");
        // an absent switch means on, for both: a tree written by anything that did not know about
        // them is a tree that was running and drawn
        enabled = !tag.contains("enabled") || tag.getBoolean("enabled");
        visible = !tag.contains("visible") || tag.getBoolean("visible");
        unitHeight = tag.getFloat("unitHeight");
        transform.readFrom(tag);
    }

    /** A component as an object saves it: its id, its kind and its data. */
    public static CompoundTag writeComponent(ESComponent component) {
        CompoundTag tag = new CompoundTag();
        tag.putString("id", component.id().toString());
        tag.putString("type", component.type());
        tag.put("data", component.serialize());
        return tag;
    }

    /**
     * A component back from what {@link #writeComponent} wrote. Not attached to anything.
     *
     * @param object      the object it is on — only used to give a component saved without an id
     *                    the one it has always had ({@link ESComponent#legacyId})
     * @param indexOfType how many of its type come before it there, for the same reason
     */
    public static ESComponent readComponent(CompoundTag envelope, UUID object, int indexOfType) {
        String type = envelope.getString("type");
        ESComponent component = ESComponents.create(type);
        if (component == null) {
            // NOT dropped: an unknown type keeps its bytes and writes them back untouched. Dropping
            // it silently deleted data from any tree that was loaded and saved without the add-on
            // that declares the type — see UnknownComponent
            component = new UnknownComponent(type);
        }
        component.setId(readId(envelope, object, type, indexOfType));
        component.deserialize(envelope.getCompound("data"));
        return component;
    }

    /**
     * How one child is saved, or null to leave it out — {@link #serialize(ChildWriter)}'s hook, which
     * a nested prefab's writer uses to save an occurrence of another prefab as a record rather than
     * as the objects it expanded into (doc 42 §3).
     */
    @FunctionalInterface
    public interface ChildWriter {
        @Nullable
        CompoundTag write(ESObject child);
    }

    /** The whole subtree, every child as an object. */
    public CompoundTag serialize() {
        return serialize(ESObject::serialize);
    }

    /** This object, its components, and each child as {@code children} writes it. */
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
     * How one saved child entry becomes an object — {@link #deserialize(CompoundTag, ChildReader)}'s
     * hook, which a nested prefab's reader uses to turn a record back into the objects it stands for.
     *
     * @param parent the uuid of the object it is read under
     * @param index  its place among that object's children
     */
    @FunctionalInterface
    public interface ChildReader {
        ESObject read(CompoundTag entry, UUID parent, int index);
    }

    /** A saved subtree, every child entry read as an object. */
    public static ESObject deserialize(CompoundTag tag) {
        return deserialize(tag, null, 0, ESObject::deserializePlain);
    }

    /** A saved subtree whose child entries {@code children} reads. */
    public static ESObject deserialize(CompoundTag tag, ChildReader children) {
        return deserialize(tag, null, 0, children);
    }

    /**
     * One saved object whose child entries {@code children} reads.
     *
     * @param parent       the uuid of the object this one is being read under, or null for a root —
     *                     only used to give an object saved without a uuid a stable one
     * @param siblingIndex its place among its parent's children, for the same reason
     */
    public static ESObject deserialize(CompoundTag tag, @Nullable UUID parent, int siblingIndex,
                                       ChildReader children) {
        ESObject object = new ESObject(tag.getString("name"));
        object.uuid = readUuid(tag, parent, siblingIndex);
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
        for (int i = 0; i < childrenTag.size(); i++) {
            object.addChild(children.read(childrenTag.getCompound(i), object.uuid, i));
        }
        return object;
    }

    private static ESObject deserializePlain(CompoundTag entry, UUID parent, int index) {
        return deserialize(entry, parent, index, ESObject::deserializePlain);
    }

    /** A saved object's child entries, as {@link #serialize(ChildWriter)} writes them — for walking a file without reading it. */
    public static List<CompoundTag> childEntries(CompoundTag tag) {
        ListTag childrenTag = tag.getList("children", Tag.TAG_COMPOUND);
        List<CompoundTag> entries = new ArrayList<>(childrenTag.size());
        for (int i = 0; i < childrenTag.size(); i++) {
            entries.add(childrenTag.getCompound(i));
        }
        return entries;
    }

    /**
     * An object's saved uuid, or a stable one for an object saved without it (a hand-written file):
     * derived from where it sits, never random. A random one would give the same file different ids
     * on every load, and everything that addresses an object by id — a reference, a nested prefab's
     * override (doc 42 §2.1) — would lose it between one load and the next.
     */
    private static UUID readUuid(CompoundTag tag, @Nullable UUID parent, int siblingIndex) {
        if (tag.contains("uuid", Tag.TAG_STRING)) {
            try {
                return UUID.fromString(tag.getString("uuid"));
            } catch (IllegalArgumentException ignored) {
                // damaged: fall through to the derived one rather than a random one
            }
        }
        return UUID.nameUUIDFromBytes((parent + "|" + siblingIndex + "|" + tag.getString("name"))
                .getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    /**
     * A component's saved id, or — for one saved before components had ids, or a hand-edited file —
     * {@link ESComponent#legacyId}: derived, never random, so the file agrees with itself on every
     * load and an old "type and place" reference converts to this very component.
     */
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
