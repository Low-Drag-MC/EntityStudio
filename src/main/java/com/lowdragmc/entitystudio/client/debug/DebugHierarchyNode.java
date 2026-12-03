package com.lowdragmc.entitystudio.client.debug;

import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESLevelRuntime;
import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
import com.lowdragmc.entitystudio.runtime.entity.StudioBodied;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.scene.SceneEditState;
import com.lowdragmc.entitystudio.runtime.scene.SceneObjects;
import com.lowdragmc.lowdraglib2.gui.util.ITreeNode;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

/**
 * One row of the debugger's Hierarchy: a body, one of its mounts, an object of that mount's tree, or a component,
 * pruned or not by its {@link Listing}.
 *
 * <p>A value, compared by what it names: the {@code TreeList} re-asks every expanded row for its children each tick
 * and diffs them by {@code equals}, so a row is the same row as long as it names the same thing, however many times
 * it has been built.
 *
 * <p>Read live from this client's copies: the tree follows a mount being swapped or a body leaving without anyone
 * telling it.
 */
public final class DebugHierarchyNode implements ITreeNode<String, DebugHierarchyNode> {

    public enum Kind {
        ROOT,
        ENTITY,
        MOUNT,
        OBJECT,
        COMPONENT
    }

    /** What a Hierarchy lists; every row of it holds its own. */
    public enum Listing {
        /**
         * Only what leads to a component with a {@link ComponentDebugger}, so a skeleton's hundred bones are not in the
         * way — the debugger's window.
         */
        DEBUGGABLE,
        /** Every body with trees, and everything on them — the editor's Runtime pane (doc 63 §11.14). */
        EVERYTHING
    }

    private final Kind kind;
    private final Listing listing;

    @Nullable
    private final DebugHierarchyNode parent;

    private final int entityId;
    private final String mountId;

    @Nullable
    private final UUID object;

    @Nullable
    private final UUID component;

    private DebugHierarchyNode(
            Kind kind,
            Listing listing,
            @Nullable DebugHierarchyNode parent,
            int entityId,
            String mountId,
            @Nullable UUID object,
            @Nullable UUID component) {
        this.kind = kind;
        this.listing = listing;
        this.parent = parent;
        this.entityId = entityId;
        this.mountId = mountId;
        this.object = object;
        this.component = component;
    }

    private DebugHierarchyNode(
            Kind kind, DebugHierarchyNode parent, String mountId, @Nullable UUID object, @Nullable UUID component) {
        this(kind, parent.listing, parent, parent.entityId, mountId, object, component);
    }

    /** The root — the Hierarchy's "World" row: every body worth debugging. */
    public static DebugHierarchyNode root() {
        return root(Listing.DEBUGGABLE);
    }

    public static DebugHierarchyNode root(Listing listing) {
        return new DebugHierarchyNode(Kind.ROOT, listing, null, 0, "", null, null);
    }

    /** The row of one body, under a root. */
    public DebugHierarchyNode entity(int id) {
        return new DebugHierarchyNode(Kind.ENTITY, listing, this, id, "", null, null);
    }

    /**
     * The row a component sits on, with every row above it — its body, its mount, each object from the mount's
     * root down to its own — so the Hierarchy can be unfolded down to it; null for one on no body.
     */
    @Nullable
    public static DebugHierarchyNode of(ESComponent component) {
        return of(component, Listing.DEBUGGABLE);
    }

    @Nullable
    public static DebugHierarchyNode of(ESComponent component, Listing listing) {
        ESObject owner = component.owner();
        DebugHierarchyNode node = owner == null ? null : of(owner, listing);
        return node == null
                ? null
                : new DebugHierarchyNode(Kind.COMPONENT, node, node.mountId, owner.uuid(), component.id());
    }

    /** Null for an object on no body. */
    @Nullable
    public static DebugHierarchyNode of(ESObject object, Listing listing) {
        PrefabInstance tree = object.tree();
        Entity host = tree == null ? null : tree.host();
        if (host == null) {
            return null;
        }
        DebugHierarchyNode node = root(listing).entity(host.getId());
        node = new DebugHierarchyNode(Kind.MOUNT, node, object.mountId(), null, null);
        List<ESObject> chain = new ArrayList<>();
        for (ESObject at = object; at != null; at = at.parent()) {
            chain.add(at);
        }
        for (int i = chain.size() - 1; i >= 0; i--) {
            node = objectNode(node, chain.get(i));
        }
        return node;
    }

    public Kind kind() {
        return kind;
    }

    public Listing listing() {
        return listing;
    }

    public int entityId() {
        return entityId;
    }

    public String mountId() {
        return mountId;
    }

    // --------------------------------------------------------------------------------- resolving

    @Nullable
    public Entity resolveEntity() {
        ClientLevel level = Minecraft.getInstance().level;
        return level == null || kind == Kind.ROOT ? null : level.getEntity(entityId);
    }

    @Nullable
    public PrefabInstance resolveMount() {
        Entity entity = resolveEntity();
        return entity == null ? null : ESEntityRuntime.instance(entity, mountId);
    }

    @Nullable
    public ESObject resolveObject() {
        PrefabInstance tree = resolveMount();
        ESObject root = tree == null ? null : tree.root();
        return root == null || object == null ? null : root.findByUuid(object);
    }

    @Nullable
    public ESComponent resolveComponent() {
        ESObject owner = resolveObject();
        return owner == null || component == null ? null : owner.componentById(component);
    }

    /**
     * The body still wears the mount, but its tree is not built again yet: a reload drops trees till the next tick. A
     * body's own row: it wears mounts, none of them built.
     */
    public boolean awaitsItsTree() {
        Entity entity = resolveEntity();
        if (entity == null || !entity.isAlive()) {
            return false;
        }
        var worn = IESEntity.of(entity).esMounts();
        if (kind == Kind.ENTITY) {
            return !worn.isEmpty() && !lists(entity, listing);
        }
        return resolveMount() == null
                && worn.stream().anyMatch(mount -> mount.id().equals(mountId));
    }

    // ------------------------------------------------------------------------------------ ITreeNode

    @Override
    public int getDimension() {
        return parent == null ? 0 : parent.getDimension() + 1;
    }

    @Override
    public String getKey() {
        return listing + ":" + kind + ":" + entityId + ":" + mountId + ":" + object + ":" + component;
    }

    @Override
    public DebugHierarchyNode getContent() {
        return this;
    }

    @Nullable
    @Override
    public DebugHierarchyNode getParent() {
        return parent;
    }

    /** Overridden: the default asks for the children, and a component never has any. */
    @Override
    public boolean isLeaf() {
        return kind == Kind.COMPONENT || getChildren().isEmpty();
    }

    /**
     * Children, worked out once a twentieth of a second. Not just for the re-diff: every visible row's expand arrow
     * asks {@link #isLeaf} each frame, and the answer is a walk of the body's trees (a skeleton's worth of objects,
     * per row, per frame, without this). Wall clock rather than game time, so a paused game still sees a mount
     * appear.
     */
    private static final Map<DebugHierarchyNode, List<DebugHierarchyNode>> CHILDREN = new HashMap<>();

    private static long childrenTick = Long.MIN_VALUE;
    private static final long CHILDREN_PERIOD_NANOS = 50_000_000L;

    /** Lets the memo go — the last debugger window closed, and nothing will ask it until one opens. */
    static void forgetAll() {
        CHILDREN.clear();
        childrenTick = Long.MIN_VALUE;
    }

    /** How many rows' children the memo holds — for a test that everything is let go of. */
    public static int rememberedForTests() {
        return CHILDREN.size();
    }

    /** Ends the memo's period now, so the next question is answered afresh — what a twentieth of a second does. */
    public static void nextPeriodForTests() {
        childrenTick = Long.MIN_VALUE;
    }

    @Override
    public List<DebugHierarchyNode> getChildren() {
        if (Minecraft.getInstance().level == null) {
            return List.of();
        }
        long tick = System.nanoTime() / CHILDREN_PERIOD_NANOS;
        if (tick != childrenTick) {
            CHILDREN.clear();
            childrenTick = tick;
        }
        List<DebugHierarchyNode> cached = CHILDREN.get(this);
        if (cached == null) {
            cached = List.copyOf(computeChildren());
            CHILDREN.put(this, cached);
        }
        return cached;
    }

    private List<DebugHierarchyNode> computeChildren() {
        return switch (kind) {
            case ROOT -> bodies();
            case ENTITY -> mounts();
            case MOUNT -> {
                PrefabInstance tree = resolveMount();
                ESObject root = tree == null ? null : tree.root();
                yield root == null || !lists(root) ? List.of() : List.of(objectNode(this, root));
            }
            case OBJECT -> objectChildren();
            case COMPONENT -> List.of();
        };
    }

    /**
     * You first, then every body this lists, in the order the level tracks them — stable while somebody is reading
     * the list, unlike distance.
     */
    private List<DebugHierarchyNode> bodies() {
        Minecraft minecraft = Minecraft.getInstance();
        List<DebugHierarchyNode> found = new ArrayList<>();
        if (minecraft.level == null) {
            return found;
        }
        if (minecraft.player != null && lists(minecraft.player, listing)) {
            found.add(entity(minecraft.player.getId()));
        }
        for (ESEntityRuntime runtime : ESLevelRuntime.tracked(minecraft.level)) {
            Entity body = runtime.entity();
            if (body != null && body.isAlive() && body != minecraft.player && lists(body, listing)) {
                found.add(entity(body.getId()));
            }
        }
        if (listing == Listing.EVERYTHING) {
            // a studio body wearing nothing has no runtime to be tracked by, nor has a scene's entity
            for (Entity body : minecraft.level.entitiesForRendering()) {
                if (body.isAlive()
                        && body != minecraft.player
                        && ESEntityRuntime.of(body) == null
                        && lists(body, listing)) {
                    found.add(entity(body.getId()));
                }
            }
        }
        return found;
    }

    private List<DebugHierarchyNode> mounts() {
        Entity entity = resolveEntity();
        ESEntityRuntime runtime = entity == null ? null : ESEntityRuntime.of(entity);
        if (runtime == null) {
            return List.of();
        }
        List<DebugHierarchyNode> found = new ArrayList<>();
        for (String mount : runtime.mountIds()) {
            PrefabInstance tree = runtime.instance(mount);
            if (tree != null && tree.root() != null && lists(tree.root())) {
                found.add(new DebugHierarchyNode(Kind.MOUNT, this, mount, null, null));
            }
        }
        return found;
    }

    private List<DebugHierarchyNode> objectChildren() {
        ESObject owner = resolveObject();
        if (owner == null) {
            return List.of();
        }
        List<DebugHierarchyNode> found = new ArrayList<>();
        // the object's own components first, as an Inspector lists them above its children
        for (ESComponent each : owner.components()) {
            if (listing == Listing.EVERYTHING || ComponentDebuggers.has(each)) {
                found.add(new DebugHierarchyNode(Kind.COMPONENT, this, mountId, object, each.id()));
            }
        }
        for (ESObject child : owner.childObjects()) {
            if (lists(child)) {
                found.add(objectNode(this, child));
            }
        }
        return found;
    }

    private boolean lists(ESObject object) {
        return listing == Listing.EVERYTHING || leadsToDebugger(object);
    }

    private static DebugHierarchyNode objectNode(DebugHierarchyNode parent, ESObject object) {
        return new DebugHierarchyNode(Kind.OBJECT, parent, parent.mountId, object.uuid(), null);
    }

    /**
     * Listing everything: whatever wears something, and a studio body wearing nothing — it is a body all the same, one
     * whose last mount was taken off in the editor, to put something on again or delete (doc 63 §11.24). Editing a
     * scene, in its edit level or a simulation of it: every entity but players and riders (doc 65 §10.8).
     */
    public static boolean lists(Entity entity, Listing listing) {
        if (listing == Listing.DEBUGGABLE) {
            return hasDebugger(entity);
        }
        ESEntityRuntime runtime = ESEntityRuntime.of(entity);
        return runtime != null && !runtime.isEmpty()
                || entity instanceof StudioBodied
                || SceneEditState.editing() && SceneObjects.isObject(entity);
    }

    /** Whether a body carries anything the debugger can show. */
    public static boolean hasDebugger(Entity entity) {
        ESEntityRuntime runtime = ESEntityRuntime.of(entity);
        if (runtime == null) {
            return false;
        }
        for (PrefabInstance tree : runtime.all()) {
            if (tree.root() != null && leadsToDebugger(tree.root())) {
                return true;
            }
        }
        return false;
    }

    /**
     * Whether an object, or anything under it, has a component with a debugger — or is itself attached to another
     * mount, which its row says. Pruned by {@link ESObject#hasComponentsInSubtree()} first: a chain of bones answers
     * "nothing here" from one boolean, so a skeleton costs nothing.
     */
    public static boolean leadsToDebugger(ESObject object) {
        if (!object.attachedMount().isEmpty()) {
            return true;
        }
        if (!object.hasComponentsInSubtree()) {
            return false;
        }
        for (ESComponent each : object.components()) {
            if (ComponentDebuggers.has(each)) {
                return true;
            }
        }
        for (ESObject child : object.childObjects()) {
            if (leadsToDebugger(child)) {
                return true;
            }
        }
        return false;
    }

    /** Every component on a body that has a debugger, mount by mount, depth first. */
    public static List<ESComponent> debuggableComponents(Entity entity) {
        List<ESComponent> found = new ArrayList<>();
        ESEntityRuntime runtime = ESEntityRuntime.of(entity);
        if (runtime == null) {
            return found;
        }
        for (PrefabInstance tree : runtime.all()) {
            if (tree.root() != null) {
                collect(tree.root(), found);
            }
        }
        return found;
    }

    private static void collect(ESObject object, List<ESComponent> into) {
        if (!object.hasComponentsInSubtree()) {
            return;
        }
        for (ESComponent each : object.components()) {
            if (ComponentDebuggers.has(each)) {
                into.add(each);
            }
        }
        for (ESObject child : object.childObjects()) {
            collect(child, into);
        }
    }

    // ---------------------------------------------------------------------------------- identity

    @Override
    public boolean equals(Object other) {
        return other instanceof DebugHierarchyNode node
                && kind == node.kind
                && listing == node.listing
                && entityId == node.entityId
                && mountId.equals(node.mountId)
                && Objects.equals(object, node.object)
                && Objects.equals(component, node.component);
    }

    @Override
    public int hashCode() {
        return Objects.hash(kind, listing, entityId, mountId, object, component);
    }

    @Override
    public String toString() {
        return getKey();
    }
}
