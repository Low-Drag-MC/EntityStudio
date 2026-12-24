package com.lowdragmc.entitystudio.runtime.prefab;

import com.lowdragmc.entitystudio.core.montage.MontageRootMotion;
import com.lowdragmc.entitystudio.core.util.MulticastDelegate;
import com.lowdragmc.entitystudio.core.util.Subscription;
import com.lowdragmc.entitystudio.runtime.animation.ESUpdateRate;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESMountFlags;
import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
import com.lowdragmc.entitystudio.runtime.entity.MountOverrides;
import com.lowdragmc.entitystudio.runtime.prefab.nesting.PrefabBaker;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3d;
import org.joml.Vector3f;

/**
 * One live tree, and everything about where it is living — what an entity is one of (doc 17 §2, D1).
 *
 * <p>Instantiating is a deep copy: the tree carries per-instance mutable state (playheads, resolved bindings, poses),
 * while everything it references — meshes, materials, skeletons, blueprints — is shared (doc 17 §6).
 *
 * <p>The object that owns the tree. Unreal puts an actor's data on the {@code AActor} and gives every component a
 * cached pointer back to it ({@code UActorComponent::OwnerPrivate}); Unity does the same with
 * {@code Component.gameObject} and {@code GameObject.scene}. Neither spreads tree-wide data across the nodes nor walks
 * up to find it. This class is that slot, and {@link ESObject#tree()} that pointer. It absorbed a separate
 * {@code PrefabContext}, which was always one-to-one with it and let a tree carry a context with no owner at all (what
 * an editor document was).
 *
 * <pre>
 * ESLevelRuntime    per level      — every entity that carries anything
 * ESEntityRuntime   per entity     — the N trees mounted on it, and the only channel between them
 * PrefabInstance    per mount      — this class: one tree plus its environment
 * ESObject          per node
 * ESComponent       per behaviour
 * </pre>
 *
 * <p>Trees on one entity are not isolated — a pair of wings must read the boss's mover — but {@link #entity()} is the
 * only route: {@code owner().getComponentInChildren} asks about the component's own tree (nested prefabs included),
 * {@code tree().entity().find} about the whole entity. Two questions, two calls.
 */
public final class PrefabInstance {

    /**
     * The asset this was instantiated from, or null for a tree that was built rather than instantiated — an importer's
     * output, a test fixture, an editor document never saved. Null is not degraded; it means no library entry
     * describes this.
     */
    @Nullable
    private final ResourceLocation prefabRef;
    /** Swapped only for a document being edited ({@link #swapRoot}); a tree in the world keeps its root. */
    private ESObject root;

    // ---- environment: fixed at construction, because a tree does not move between hosts ----

    @Nullable
    private final Entity host;
    /**
     * The level a tree with no entity stands in by itself — a placed prefab ({@code LocalPrefabs}), Unreal's
     * actor spawned into the world. Null for a mounted tree (its level is its host's) and for a document.
     */
    @Nullable
    private final Level placedLevel;

    private Vec3 placedPosition = Vec3.ZERO;
    private final Quaternionf placedRotation = new Quaternionf();
    private final ESAssets assets;
    private final BooleanSupplier playGate;
    private final BooleanSupplier controls;
    private final BooleanSupplier fitsHost;
    private final BooleanSupplier givesWay;
    private final boolean editor;
    private final boolean beingEdited;

    /**
     * The entity-level owner, when this tree is mounted on one. Set by {@link ESEntityRuntime} as it builds the tree;
     * null for an editor document or a test fixture.
     */
    @Nullable
    private ESEntityRuntime entity;

    /** Set by {@link #destroy()}; see there for why once really has to mean once. */
    private boolean destroyed;

    /**
     * Weakly held: a tree keeps a copy, not its prefab, so a prefab let go of by its preload can be collected while
     * what was spawned from it lives on (doc 66 §7.1).
     */
    @Nullable
    private WeakReference<ESObject> template;

    /** The template held for the tree's life, when it was built to keep it ({@link Builder#keepingTemplate}). */
    @Nullable
    private ESObject keptTemplate;

    private PrefabInstance(@Nullable ResourceLocation prefabRef, ESObject root, Builder env) {
        this.prefabRef = prefabRef;
        this.root = root;
        this.host = env.host;
        this.placedLevel = env.host == null ? env.placedLevel : null;
        if (placedLevel != null) {
            this.placedPosition = env.placedPosition;
            this.placedRotation.set(env.placedRotation);
        }
        this.assets = env.assets;
        this.playGate = env.playGate;
        this.controls = env.controls;
        this.fitsHost = env.fitsHost;
        this.givesWay = env.givesWay;
        this.editor = env.editor;
        this.beingEdited = env.beingEdited;
        this.standingBy = env.standingBy;
        Level level = level();
        if (level != null && !level.isClientSide()) {
            demoteClientOnly(root);
        }
        root.attachToTree(this);
    }

    /**
     * A server tree carries no {@link ESComponentType#clientOnly() client-only} component: each becomes an
     * {@link UnknownComponent} with its data intact — what a dedicated server, which never registers the type, has
     * anyway.
     *
     * <p>Before {@code attachToTree}, which enables components. The integrated server sees the client's registry, so
     * without this it built the real FX player on the server thread and had it ask Photon for an effect: shaders
     * compiled off the render thread, every Photon material broken for the session. The side comes from the tree's
     * level, not from which classes happen to be loaded.
     */
    private static void demoteClientOnly(ESObject root) {
        root.forEachInSubtree(object -> {
            for (ESComponent component : List.copyOf(object.components())) {
                if (component instanceof UnknownComponent
                        || !component.componentType().isClientOnly()) {
                    continue;
                }
                UnknownComponent standIn = new UnknownComponent(component.type());
                standIn.deserialize(component.serialize());
                object.replaceComponentBeforeAttach(component, standIn);
            }
        });
    }

    // ---- construction ----

    /**
     * A tree that will run on {@code host}.
     *
     * @param controls whether the components in this tree may write to the host rather than only read it. From the
     *                 mount's {@code ESMountFlags.CONTROL}: which prefab is in charge of an entity is a property of
     *                 how it was attached. A supplier, not a boolean: read once and frozen, it disagreed with the
     *                 live flags whenever a mount's flags changed without its prefab (the tree is only rebuilt when
     *                 the prefab changes), and a mover kept the body while the vanilla suppression had stopped — two
     *                 things moving one entity, silently. {@code ESMountGameTest} covers it.
     */
    public static Builder forEntity(Entity host, BooleanSupplier controls) {
        // the side from the entity's own level: the same entity id exists on both sides of a single-player game, in
        // one process, and the two want different libraries
        Builder builder = new Builder(ESAssets.installed(host.level().isClientSide));
        builder.host = host;
        builder.controls = controls;
        return builder;
    }

    /** The editor's tree: its own transport, its own affordances, and the client's library. */
    public static Builder forEditor(BooleanSupplier playGate) {
        Builder builder = new Builder(ESAssets.installed(true));
        builder.playGate = playGate;
        builder.editor = true;
        return builder;
    }

    /**
     * A tree with an explicit library and nothing else — importers and tests. No zero-argument form on purpose: with no
     * library a tree resolves only what is built in code, and defaulting to a global one is worse — the same component
     * classes run in the editor, on a client entity and on a server entity in one process, and a global library hands
     * the integrated server the client's meshes.
     */
    public static Builder in(ESAssets assets) {
        return new Builder(assets);
    }

    /**
     * A tree standing in {@code level} on its own, with no entity under it — Unreal's actor spawned into the
     * world. The side's library, as a mounted tree's. {@code rotation} is its root's (doc 84): zero stands it as
     * authored, facing north.
     */
    public static Builder placedIn(Level level, Vec3 position, Quaternionf rotation) {
        Builder builder = new Builder(ESAssets.installed(level.isClientSide()));
        builder.placedLevel = level;
        builder.placedPosition = position;
        builder.placedRotation = new Quaternionf(rotation);
        return builder;
    }

    /** Collects the environment, then either instantiates a prefab or adopts a built tree. */
    public static final class Builder {
        private final ESAssets assets;

        @Nullable
        private Entity host;

        @Nullable
        private Level placedLevel;

        private Vec3 placedPosition = Vec3.ZERO;
        private Quaternionf placedRotation = new Quaternionf();
        private BooleanSupplier playGate = () -> true;
        private BooleanSupplier controls = () -> false;
        private BooleanSupplier fitsHost = () -> false;
        private BooleanSupplier givesWay = () -> false;
        private boolean editor;
        private boolean beingEdited;
        private boolean keepsTemplate;
        private boolean standingBy;

        private Builder(ESAssets assets) {
            this.assets = assets;
        }

        public Builder host(@Nullable Entity host) {
            this.host = host;
            return this;
        }

        public Builder controlledBy(BooleanSupplier controls) {
            this.controls = controls;
            return this;
        }

        /** Whether this mount asked to be scaled to its host — see {@link ESMountFlags#FIT_HOST}. */
        public Builder fittedToHost(BooleanSupplier fitsHost) {
            this.fitsHost = fitsHost;
            return this;
        }

        /** Whether this mount gives way to the entity's others — see {@link ESMountFlags#FALLBACK}. */
        public Builder givingWay(BooleanSupplier givesWay) {
            this.givesWay = givesWay;
            return this;
        }

        /** Marks this an editor tree — bone objects, inspector refreshes, the transport. */
        public Builder editor(boolean editor) {
            this.editor = editor;
            return this;
        }

        /** Marks this the tree somebody is editing — see {@link PrefabInstance#beingEdited()}. */
        public Builder beingEdited(boolean beingEdited) {
            this.beingEdited = beingEdited;
            return this;
        }

        /**
         * Whether the tree holds the prefab it is made from ({@link PrefabInstance#template()}) for its whole life, not
         * only while the library does: where the editor tells its values apart from the prefab's, which neither a
         * re-save of the prefab nor its preload letting go may take away.
         */
        public Builder keepingTemplate(boolean keepsTemplate) {
            this.keepsTemplate = keepsTemplate;
            return this;
        }

        /** Built ahead of its body's tick, to stand by until it: {@link PrefabInstance#isStandingBy()}. */
        public Builder standingBy(boolean standingBy) {
            this.standingBy = standingBy;
            return this;
        }

        /**
         * A fresh tree of the named prefab: a built-in built anew ({@link Prefabs}, which shadows a
         * file of the same id), else a copy of this environment's template. Null when neither has it.
         */
        @Nullable
        public PrefabInstance instantiate(ResourceLocation ref) {
            ESObject tree = Prefabs.instantiate(ref);
            ESObject template = null;
            if (tree == null) {
                template = assets.get(ESAssetKinds.PREFAB, ref.toString());
                tree = template == null ? null : template.copyTemplate();
            }
            if (tree == null) {
                return null;
            }
            PrefabInstance instance = new PrefabInstance(ref, tree, this);
            instance.madeFrom(template, keepsTemplate);
            return instance;
        }

        /**
         * The same with {@code overrides} applied, placed the way a nested prefab is (doc 42): the template copied,
         * each part's data changed as it is read. Null when there is no such prefab.
         */
        @Nullable
        public PrefabInstance instantiate(ResourceLocation ref, MountOverrides overrides) {
            if (overrides.isEmpty()) {
                return instantiate(ref);
            }
            ESObject template = templateOf(ref);
            ESObject tree = template == null
                    ? null
                    : new PrefabBaker(id -> id.equals(ref) ? template : templateOf(id)).place(overrides.record(ref));
            if (tree == null) {
                return null;
            }
            PrefabInstance instance = new PrefabInstance(ref, tree, this);
            instance.madeFrom(template, keepsTemplate);
            return instance;
        }

        @Nullable
        private ESObject templateOf(ResourceLocation ref) {
            ESObject builtIn = Prefabs.instantiate(ref);
            return builtIn != null ? builtIn : assets.get(ESAssetKinds.PREFAB, ref.toString());
        }

        /** Takes ownership of a tree that already exists — an import, a document, a fixture. */
        public PrefabInstance adopt(ESObject root) {
            return adopt(null, root);
        }

        public PrefabInstance adopt(@Nullable ResourceLocation ref, ESObject root) {
            return new PrefabInstance(ref, root, this);
        }
    }

    // ---- identity ----

    @Nullable
    public ResourceLocation prefabRef() {
        return prefabRef;
    }

    public ESObject root() {
        return root;
    }

    /**
     * The prefab this tree was made from, as the library had it then (a built-in is made anew), which values changed on
     * the tree are told apart from (doc 65 §10.18). Null for an adopted tree; and, unless it was built to keep it
     * ({@link Builder#keepingTemplate}), once the library no longer holds that prefab: let go of by its preload, or
     * re-saved since.
     */
    @Nullable
    public ESObject template() {
        if (keptTemplate != null) {
            return keptTemplate;
        }
        ESObject held = template == null ? null : template.get();
        if (held == null && prefabRef != null && Prefabs.has(prefabRef)) {
            // made anew, the tree's own: nothing anyone else would let go of
            keptTemplate = Prefabs.instantiate(prefabRef);
            return keptTemplate;
        }
        return held;
    }

    private void madeFrom(@Nullable ESObject template, boolean keep) {
        this.template = template == null ? null : new WeakReference<>(template);
        this.keptTemplate = keep ? template : null;
    }

    /**
     * Replaces an edited document's root (a variant's root placed again). The old root is detached like a
     * removed child, not destroyed, so undo can swap it back.
     *
     * @throws IllegalStateException for a tree that is not a document being edited
     */
    public void swapRoot(ESObject newRoot) {
        if (!beingEdited || destroyed) {
            throw new IllegalStateException("only a document being edited has its root swapped");
        }
        if (newRoot == root) {
            return;
        }
        root.attachToTree(null);
        root = newRoot;
        // the lists were collected from the old root, and the new one's epoch may happen to match
        ticking.clear();
        framing.clear();
        newRoot.attachToTree(this);
    }

    /** How tall this prefab is in blocks, or 0 when the asset did not record a height. */
    public float unitHeight() {
        return root.unitHeight();
    }

    /**
     * How much this prefab is scaled on its host: the living host's own scale ({@code generic.scale}), as vanilla draws
     * the whole entity at it ({@code LivingEntityRenderer.render}); or, when the mount asked to be fitted to its host
     * ({@link ESMountFlags#FIT_HOST}), the host's height over the prefab's, one rig standing in for whatever body it is
     * put on. 1 for a tree with no host.
     *
     * <p>Fitting is opt-in because applying it to every mount threw the authored size away (the factor is
     * {@code hostHeight / unitHeight}, so a fox and a dragon on one entity came out the same height) and made a
     * document, which has no host, a different size from the same prefab in the game. The import bakes the size into
     * the asset instead, so a prefab is the size it is in both.
     *
     * <p>The host's standing height, not {@code getBbHeight()}, which follows the current pose: a mount shrank when its
     * host crouched or slept. That height already carries the host's scale ({@code LivingEntity.getDimensions}).
     */
    public float hostScale() {
        Entity host = this.host;
        if (host == null) {
            return 1f;
        }
        float unit = unitHeight();
        if (unit > 1e-3f && fitsHost.getAsBoolean()) {
            float hostHeight = host instanceof LivingEntity living
                    ? living.getDimensions(Pose.STANDING).height()
                    : host.getBbHeight();
            return hostHeight / unit;
        }
        return host instanceof LivingEntity living ? living.getScale() : 1f;
    }

    /**
     * One unit of this tree, in blocks — what anything read out of the rig passes through to become a distance in the
     * world.
     *
     * <p>Normally 1: a clip's root-motion track, a bone length and a physics chain's reach are already in blocks,
     * because the mesh, the bind pose and the clips were converted at import ({@code ImportSettings.fitHeight}). What
     * can still stand between them and the world is {@link #hostScale} (the host's scale, or the fit to its height), and
     * the root's own scale.
     */
    public float modelToBlocks() {
        return hostScale() * root.transform().localScale().x();
    }

    /**
     * A point in this prefab's own space, in the host's unrotated space: scaled, then given the half turn
     * ({@link #MODEL_HALF_TURN}) Minecraft's −Z-facing models need. That half turn is also in
     * {@code ESMountRenderer.drawMounts}, where a mount is drawn; if one moves, the other has to.
     *
     * <p>Not the body's orientation, which is per entity rather than per prefab (an entity wearing four prefabs faces
     * one way) and belongs to {@code IESEntity.esOrientation}.
     */
    public Vector3f toHostSpace(Vector3f local, Vector3f dest) {
        return dest.set(local).mul(hostScale()).rotateY((float) Math.toRadians(MODEL_HALF_TURN));
    }

    /**
     * The matrix from this tree's space to the level's, as the frame being drawn sees the host: the entity's position,
     * its body orientation ({@link IESEntity#esOrientation}), the half turn of {@link #toHostSpace} and the host scale.
     * A placed tree uses the place and turn it was put at, no half turn: its rotation is already its root's (doc 84).
     * Identity for a tree in no level: a preview's tree space is its scene's world.
     *
     * <p>After the position, these are exactly what {@code ESMountRenderer.drawMounts} pushes onto the pose stack
     * before it draws, in this order. One transcription for every reader — a bone locator, an effect anchor, a camera —
     * since a copy that drifts from the renderer's puts a thing a metre from the body it is anchored to, which no test
     * of drawing notices.
     *
     * <p>{@code partialTicks} interpolates the position and the body angle between the last tick and this one, where
     * the renderer puts the body; {@code 1} is the tick itself. Anything that follows the body every frame (an attached
     * effect) must pass the frame's own, or it sits still for a tick's frames and jumps on the next while the body
     * glides: a stutter at exactly the tick rate.
     */
    public Matrix4f hostToWorld(Matrix4f dest, float partialTicks) {
        return hostToWorld(dest, partialTicks, 0.0, 0.0, 0.0);
    }

    /**
     * The same matrix, measured from {@code origin} instead of the level's zero.
     *
     * <p>The translation here is where a {@code double} world position becomes a {@code float}, and a float's
     * resolution follows its magnitude: a ten-thousandth of a block near spawn, 6 cm a million blocks out, a whole
     * block at eleven million (where game test structures live), two at the world border. Everything composed after
     * it is tree-local and small, so subtracting an origin near the body keeps the whole chain accurate to a
     * micrometre.
     *
     * <p>It matters most to collision: a hurt box is smaller than a block, so a block's error is larger than the thing
     * tested, and two paths rounding independently disagree by more than the volume's own size. A renderer works in
     * camera-relative space and never takes an absolute position out of this, so the zero-origin overload is fine for
     * drawing.
     *
     * @param originX where the caller is measuring from; hits and positions are relative to it
     */
    public Matrix4f hostToWorld(Matrix4f dest, float partialTicks, double originX, double originY, double originZ) {
        return hostToWorld(dest, partialTicks, originX, originY, originZ, new Quaternionf());
    }

    /**
     * The same, allocating nothing: {@code turn} is scratch for the host's orientation. For what asks every frame (a
     * cloth's frame).
     */
    public Matrix4f hostToWorld(
            Matrix4f dest, float partialTicks, double originX, double originY, double originZ, Quaternionf turn) {
        Entity host = this.host;
        if (host == null) {
            if (placedLevel == null) {
                return dest.identity();
            }
            dest.translation((float) (placedPosition.x - originX), (float) (placedPosition.y - originY), (float)
                    (placedPosition.z - originZ));
            return dest.rotate(placedRotation);
        }
        // Entity.getPosition's interpolation, without its Vec3
        double x = Mth.lerp(partialTicks, host.xo, host.getX());
        double y = Mth.lerp(partialTicks, host.yo, host.getY());
        double z = Mth.lerp(partialTicks, host.zo, host.getZ());
        dest.translation((float) (x - originX), (float) (y - originY), (float) (z - originZ));
        dest.rotate(IESEntity.of(host).esOrientation(partialTicks, turn));
        dest.rotateY((float) Math.toRadians(MODEL_HALF_TURN));
        float scale = hostScale();
        if (scale != 1f) {
            dest.scale(scale);
        }
        return dest;
    }

    /**
     * The turn between a prefab's own space and the host's, in degrees. Minecraft's models face −Z, so a body facing
     * yaw is drawn at 180 − yaw and a prefab has to be turned to match, as {@code LivingEntityRenderer.setupRotations}
     * does. Only between a body and its model: a rotation ES hands out already has it ({@code Orientation.asRotation},
     * doc 84).
     *
     * <p>One constant for its callers on purpose: {@code ESMountRenderer} wants a pose operation and
     * {@link #toHostSpace} a rotation, so the expressions cannot be shared, but the number must be. Written twice, one
     * could change alone and anchor the camera on the opposite side of the body from the mesh — invisible to a test of
     * drawing (the mesh is still right) and to a test of the camera alone.
     *
     * <p>The value itself is pinned by nothing but the eye: a model drawn facing backwards fails no assertion, since
     * they are all about joint-local poses or distances travelled. This constant makes the camera and the mesh agree;
     * whether on the right answer is settled by looking at screenshots.
     */
    public static final float MODEL_HALF_TURN = MontageRootMotion.MODEL_HALF_TURN;

    // ---- environment ----

    /**
     * The entity this tree is running on, or null. Null is ordinary — the editor previews a tree with no entity, and a
     * placed tree has none — so a component that needs one has to cope without.
     */
    @Nullable
    public Entity host() {
        return host;
    }

    /** The level this tree is in: its host's, the one it was placed in, or null for a document. */
    @Nullable
    public Level level() {
        return host != null ? host.level() : placedLevel;
    }

    /** Whether this tree stands in a level by itself, with no entity under it. */
    public boolean isPlaced() {
        return placedLevel != null;
    }

    /** Where a placed tree stands; the origin for any other. */
    public Vec3 placedPosition() {
        return placedPosition;
    }

    /**
     * Where this tree stands in the level, in doubles: its entity's position, or the place it was put; the origin for a
     * document. The point {@link #hostToWorld(Matrix4f, float, double, double, double)} is best measured from — see
     * {@link ESObject#levelPosition(float)}.
     */
    public Vec3 levelOrigin(float partialTicks) {
        Entity host = this.host;
        if (host != null) {
            return host.getPosition(partialTicks);
        }
        return placedLevel != null ? placedPosition : Vec3.ZERO;
    }

    /** The same, allocating nothing. */
    public Vector3d levelOrigin(float partialTicks, Vector3d dest) {
        Entity host = this.host;
        if (host != null) {
            return dest.set(
                    Mth.lerp(partialTicks, host.xo, host.getX()),
                    Mth.lerp(partialTicks, host.yo, host.getY()),
                    Mth.lerp(partialTicks, host.zo, host.getZ()));
        }
        return placedLevel != null ? dest.set(placedPosition.x, placedPosition.y, placedPosition.z) : dest.zero();
    }

    /** How a placed tree is turned — a copy. */
    public Quaternionf placedRotation() {
        return new Quaternionf(placedRotation);
    }

    /** Moves a placed tree; nothing for any other. */
    public void place(Vec3 position, Quaternionf rotation) {
        if (placedLevel != null) {
            this.placedPosition = position;
            this.placedRotation.set(rotation);
        }
    }

    /**
     * Who a tree Spawn Prefab made was spawned for — Unreal's actor {@code Instigator}, the spawn's
     * {@code FActorSpawnParameters::Instigator}: the body responsible for what it does. Null when nobody said, and for
     * a tree mounted on an entity any other way, whose body is its host.
     */
    @Nullable
    public Entity instigator() {
        return instigator;
    }

    public void setInstigator(@Nullable Entity instigator) {
        this.instigator = instigator;
    }

    @Nullable
    private Entity instigator;

    /**
     * The library this tree may ask about assets. Never null and never global: a server tree gets the server's, which
     * loads no client-only kind; a client tree the whole library.
     */
    public ESAssets assets() {
        return assets;
    }

    /** Whether animation should advance this frame. */
    public boolean isPlaying() {
        return playGate.getAsBoolean();
    }

    /**
     * Whether this is an editor tree (a document or a preview viewport), as opposed to one being run. Editor-only work
     * hangs off this: bone objects mirrored from the pose so they can be selected and gizmo-dragged (doc 17 §5),
     * Inspector refresh requests, the transport. An entity in the world pays for none of it.
     */
    public boolean isEditor() {
        return editor;
    }

    /**
     * Whether this is the tree somebody is editing: the prefab editor's open document and nothing else (a preview
     * viewport builds its own tree and is false, as is every tree in the world).
     *
     * <p>What it buys: a pose source does not take the bone objects over ({@code PoseSourceComponent.bindBones}). A
     * bound joint reads its matrix out of the live pose and ignores its own TRS, so on a document with an animation
     * blueprint every bone's transform was read-only — Inspector fields and gizmo did nothing until the component was
     * switched off. An asset being edited shows its authored transforms; anything else is a preview.
     */
    public boolean beingEdited() {
        return beingEdited;
    }

    /**
     * Whether this tree's components may write to {@link #host()} — asked every time, because a mount's flags can
     * change without its prefab changing. What a movement component asks to decide whether it drives or observes: two
     * prefabs on one entity can disagree about where it should be, and this says which may act on it.
     */
    public boolean controlsHost() {
        return host != null && controls.getAsBoolean();
    }

    // ---- the other trees on the same entity ----

    /**
     * The entity-level owner, or null when this tree is not mounted on one — the only route from one mount to another.
     * See the class javadoc.
     */
    @Nullable
    public ESEntityRuntime entity() {
        return entity;
    }

    /** Set by {@link ESEntityRuntime} when it builds this tree; nothing else may call it. */
    public void setEntity(@Nullable ESEntityRuntime entity) {
        this.entity = entity;
        // one rate object per entity, shared by every mount on it: a character and its cape evaluating on different
        // frames is how a cape starts swimming
        this.updateRate = entity == null ? new ESUpdateRate(0) : entity.updateRate();
    }

    /**
     * The trees this one stands with when it is on no entity — a preview of a prefab with Pre-mounts — or null.
     */
    @Nullable
    public PrefabGroup group() {
        return group;
    }

    /** Set by {@link PrefabGroup#join}. */
    void setGroup(@Nullable PrefabGroup group) {
        this.group = group;
    }

    @Nullable
    private PrefabGroup group;

    /**
     * The tree on another mount of the same entity — where an object attached to that mount looks for its target
     * ({@link ESObject#attachTarget}) — or of the same {@link #group()} on none. Null for a mount there is none of, and
     * for this tree's own.
     */
    @Nullable
    public PrefabInstance beside(String mountId) {
        ESEntityRuntime runtime = entity;
        PrefabGroup group = this.group;
        PrefabInstance found = runtime != null ? runtime.instance(mountId) : group != null ? group.get(mountId) : null;
        return found == this || found == null || found.destroyed ? null : found;
    }

    /** Every tree {@link #beside} can find: the others on this tree's entity, or of its {@link #group()} on none. */
    public List<PrefabInstance> besides() {
        ESEntityRuntime runtime = entity;
        PrefabGroup group = this.group;
        List<PrefabInstance> trees = runtime != null ? runtime.all() : group != null ? group.trees() : List.of();
        List<PrefabInstance> others = new ArrayList<>(trees.size());
        for (PrefabInstance each : trees) {
            if (each != this && !each.destroyed) {
                others.add(each);
            }
        }
        return others;
    }

    /** The mount this tree is on, of its entity or else its {@link #group()}; empty on neither. */
    public String mountId() {
        ESEntityRuntime runtime = entity;
        if (runtime != null) {
            return runtime.mountIdOf(this);
        }
        PrefabGroup group = this.group;
        return group == null ? "" : group.idOf(this);
    }

    /** Whether what this tree's entity also has on another mount is taken from there ({@code ESMounts.yields}). */
    public boolean givesWay() {
        return givesWay.getAsBoolean();
    }

    /**
     * How often the graphs on this tree may skip a frame: the entity's when mounted on one, otherwise a private
     * full-rate one — an editor preview or a test fixture is never throttled, since nothing measured how big it is on
     * screen and "unmeasured" must not mean "distant".
     */
    public ESUpdateRate updateRate() {
        return updateRate;
    }

    private ESUpdateRate updateRate = new ESUpdateRate(0);

    /** A placed tree's size bracket, measured by the client each frame: it has no entity whose rate does that */
    private int placedSizeBracket;

    /**
     * How big this tree is on screen, as a bracket: 0 for the biggest, one more per threshold crossed downwards
     * ({@link ESUpdateRate#tier}). An entity's tree reads its update rate's; a tree placed by itself is measured the
     * same way ({@link #setPlacedSizeBracket}), though its rate is never throttled; a document is always 0.
     */
    public int sizeBracket() {
        return host == null && placedLevel != null ? placedSizeBracket : updateRate.tier();
    }

    /** The client's measurement of a placed tree this frame ({@link ESUpdateRate#bracketOf}). */
    public void setPlacedSizeBracket(int bracket) {
        placedSizeBracket = Math.max(0, bracket);
    }

    // ---- lifecycle ----

    /**
     * The components of this tree that take part in each pass, flat and in that pass's order.
     *
     * <p>Rebuilt from {@link ESObject#structureEpoch()}, so nothing has to remember to invalidate them.
     */
    private final ESUpdateList ticking = new ESUpdateList(ESUpdateList.Phase.TICK);

    private final ESUpdateList framing = new ESUpdateList(ESUpdateList.Phase.FRAME);

    /**
     * This tree's timers — Unreal's timer manager, one per tree as Unreal keeps one per world.
     * Advanced by whoever ticks the tree, before its components; see {@link ESTimers}.
     */
    private final ESTimers timers = new ESTimers();

    public ESTimers timers() {
        return timers;
    }

    /**
     * Advances every component of this tree alone by one tick, timers first. Both sides run this; the frame
     * counterpart is {@link #updateFrame(float, boolean)}, client only.
     *
     * <p>Only for a tree not on an entity — an editor document, an importer's output, a fixture, a placed prefab. A
     * mounted tree is pumped by {@code ESEntityRuntime} from one list spanning every mount, because tick order has to
     * span them: a boss's mover must run before its wings' blueprint reads it, and the wings are a different prefab.
     * Ticking one from here would run its components twice in a tick, out of order — a body moved twice, silently.
     * Hence the throw.
     *
     * @return how many components were ticked — see {@link ESUpdateList#runTick()}
     * @throws IllegalStateException if this tree is mounted on an entity
     */
    public int updateTick() {
        if (entity != null) {
            throw new IllegalStateException(this + " is mounted on " + entity.entity()
                    + " and is ticked by its ESEntityRuntime, across every mount at once — "
                    + "ticking it here would run every component of it twice this tick");
        }
        timers.tick(ESUpdateList.TICK_SECONDS); // before the components: our order, see ESEntityRuntime.sync
        if (!begunPlay && !editor && level() != null) {
            // a tree in the world nothing put into play yet (one driven by hand) begins before anything of it ticks,
            // after the timers as an entity's new tree does (ESEntityRuntime.sync)
            beginPlay();
        }
        return ensure(ticking).runTick();
    }

    /**
     * Advances every component of this tree alone by one rendered frame. Client only.
     *
     * <p>Not refused for a mounted tree, unlike the tick: an entity's frame pass is driven through here, once per
     * mount, by {@code ESFrameDriver}. The tick refuses because its order spans mounts; the frame pass does not need
     * to.
     *
     * @param deltaSeconds real seconds since the previous frame
     * @param ownerSeen    whether anything drew this tree recently — see
     *                     {@link ESComponentType.FrameVisibility}
     */
    public int updateFrame(float deltaSeconds, boolean ownerSeen) {
        return updateFrame(deltaSeconds, ownerSeen, null);
    }

    /** @param workers see {@link ESUpdateList#runFrame(float, boolean, java.util.List)} */
    public int updateFrame(float deltaSeconds, boolean ownerSeen, @Nullable List<ESComponent> workers) {
        return ensure(framing).runFrame(deltaSeconds, ownerSeen, workers);
    }

    /**
     * Finishes a frame {@link #updateFrame} ran unseen, now that the tree is about to be drawn — see
     * {@link ESUpdateList#runFrameSkippedUnseen}. Client only.
     */
    public int updateFrameSkippedUnseen(float deltaSeconds) {
        return ensure(framing).runFrameSkippedUnseen(deltaSeconds);
    }

    /**
     * The end of the frame {@link #updateFrame} began, once every worker half has been joined — see
     * {@link ESComponent#afterFrame}. Client only, and the caller orders it after the join: a tree pumped by hand (an
     * editor document, a test) calls it straight after {@code updateFrame}, whose worker halves ran inline.
     */
    public int afterFrame(float deltaSeconds) {
        return ensure(framing).runAfterFrame(deltaSeconds);
    }

    private boolean begunPlay;

    private boolean standingBy;

    /**
     * Whether it was built for a body that has not ticked since ({@code ESLevelRuntime.standBy}): its parts are there to
     * be found, stood on and hit, and that is all of it — no Begin Play yet, no script run, its building told to nobody,
     * its state neither saved nor sent. Until the body's next tick.
     */
    public boolean isStandingBy() {
        return standingBy;
    }

    /** Its body ticks: what is told of a new tree is told, and it goes into play. */
    public void endStandBy() {
        standingBy = false;
    }

    /** Components that started running after the tree was put into play, owed their Begin Play ({@link #started}). */
    private List<ESComponent> owedBeginPlay = List.of();

    /** How deep in walks that start components this tree is: their Begin Play waits for the outermost to end. */
    private int startingTogether;

    /**
     * Puts the tree into play — Unreal's {@code DispatchBeginPlay}: every running component's
     * {@link ESComponent#onBeginPlay()}, once. What spawns a prefab ({@code LocalPrefabs},
     * {@code StudioEntities.spawn}) calls it after setting what the prefab was spawned with, as Unreal's
     * {@code FinishSpawning} does after the spawn pins; an entity's runtime calls it for any other tree it carries in the
     * tree's first tick, after the timers and before anything of the tree ticks ({@link #beginPlay(List)}).
     */
    public void beginPlay() {
        beginPlay(List.of(this));
    }

    /**
     * Puts trees into play together, as the parts of one actor: the trees an entity's runtime built in one tick. Every
     * running component of all of them begins before any that {@link ESComponent#beginsPlayLast() begins last}, so a
     * script on one mount reads a mover on another set up, whichever mount is declared first.
     */
    public static void beginPlay(List<PrefabInstance> trees) {
        List<PrefabInstance> starting = new ArrayList<>(trees.size());
        for (PrefabInstance tree : trees) {
            if (!tree.begunPlay && tree.endingFor == null) {
                tree.begunPlay = true;
                starting.add(tree);
            }
        }
        if (starting.isEmpty()) {
            return;
        }
        // numbered as the trees now are: a component added since the slots were built (a spawn's beforeBeginPlay, an
        // On Mount Built listener) makes remote calls from its Begin Play too
        for (PrefabInstance tree : starting) {
            if (tree.entity != null) {
                tree.entity.refreshRpcSlotsIfReshaped();
            }
        }
        List<ESComponent> running = new ArrayList<>();
        List<PrefabInstance> runningIn = new ArrayList<>();
        for (PrefabInstance tree : starting) {
            tree.root.forEachInSubtree(object -> {
                for (ESComponent component : object.components()) {
                    if (component.isActive()) {
                        running.add(component);
                        runningIn.add(tree);
                    }
                }
            });
            tree.startingTogether++;
        }
        try {
            for (int i = 0; i < running.size(); i++) {
                if (!running.get(i).beginsPlayLast()) {
                    running.get(i).beginPlayIfDue(runningIn.get(i));
                }
            }
            for (int i = 0; i < running.size(); i++) {
                if (running.get(i).beginsPlayLast()) {
                    running.get(i).beginPlayIfDue(runningIn.get(i));
                }
            }
        } finally {
            for (PrefabInstance tree : starting) {
                tree.startingTogether--;
            }
        }
        for (PrefabInstance tree : starting) {
            tree.tellOwedBeginPlay();
        }
    }

    /** Whether {@link #beginPlay()} has run. */
    public boolean hasBegunPlay() {
        return begunPlay;
    }

    /**
     * A component of this tree started running: once the tree is in play, it begins too, there and then, or when the
     * walk under way that started it (a branch moved in, an object switched on) is over.
     */
    void started(ESComponent component) {
        if (!begunPlay || endingFor != null) {
            return;
        }
        if (owedBeginPlay.isEmpty()) {
            owedBeginPlay = new ArrayList<>(2);
        }
        owedBeginPlay.add(component);
        if (startingTogether == 0) {
            tellOwedBeginPlay();
        }
    }

    /**
     * Runs {@code walk}, which starts components of this tree, holding their Begin Play until it is over: a branch's
     * components all run before any of them begins, as an actor's are all registered before it begins play.
     */
    void startTogether(Runnable walk) {
        startingTogether++;
        try {
            walk.run();
        } finally {
            startingTogether--;
        }
        if (startingTogether == 0) {
            tellOwedBeginPlay();
        }
    }

    private void tellOwedBeginPlay() {
        while (!owedBeginPlay.isEmpty() && endingFor == null) {
            List<ESComponent> owed = owedBeginPlay;
            owedBeginPlay = List.of();
            // numbered as the tree now is: a branch moved in mid-tick is not in the slots the tick started with, and a
            // remote call from its Begin Play would have nothing to be addressed by
            if (entity != null) {
                entity.refreshRpcSlotsIfReshaped();
            }
            startingTogether++;
            try {
                tellBeginPlay(owed);
            } finally {
                startingTogether--;
            }
        }
    }

    /** Every component's Begin Play, then those that begin last, each only while it still runs here. */
    private void tellBeginPlay(List<ESComponent> components) {
        for (ESComponent component : components) {
            if (!component.beginsPlayLast()) {
                component.beginPlayIfDue(this);
            }
        }
        for (ESComponent component : components) {
            if (component.beginsPlayLast()) {
                component.beginPlayIfDue(this);
            }
        }
    }

    /** Collects the list again if the tree has changed shape since it was built. */
    private ESUpdateList ensure(ESUpdateList updates) {
        int shape = root.structureEpoch();
        if (updates.isStale(shape)) {
            updates.begin(shape);
            updates.add(root);
            updates.end();
        }
        return updates;
    }

    /** {@link #destroy(EndPlayReason)} for the tree being thrown away for good. */
    public void destroy() {
        destroy(EndPlayReason.DESTROYED);
    }

    /**
     * This tree is finished with: its listeners hear it end, if it had begun play, and destroyed, if that is why
     * ({@link PrefabEvents}); then every component is told it has stopped running, then that it is gone.
     *
     * <p>Called by whoever owned it: {@code ESEntityRuntime} when a mount is removed or repointed,
     * {@code ESLevelRuntime} when the entity despawns or the level unloads, {@code LocalPrefabs} for a placed tree, the
     * editor when a document is closed. A tree used to be dropped by removing a map entry, which told nothing in it
     * anything — a {@code PoseSourceComponent} on a despawned entity left its bones bound to a pose never evaluated
     * again.
     *
     * <p>Idempotent by a flag: two owners can both believe they are the last (the editor closes a document, then loads
     * another over it), and a second {@code onDestroy} is not harmless — it is where a handle gets closed. Set before
     * the listeners are told, so one that destroys the tree again, or ends what carries it, is a no-op here.
     *
     * @param reason why, which the tree's listeners and every component stopping ({@link ESComponent#stopReason()})
     *     hear
     */
    public void destroy(EndPlayReason reason) {
        if (endingFor != null) {
            return;
        }
        endingFor = reason;
        // while everything still stands and runs, as an entity's end is told before its trees go (doc 90)
        PrefabEvents.ended(this, reason);
        destroyed = true;
        entity = null;
        ticking.clear();
        timers.clear(); // nothing set on a tree that is going away fires
        // detach first, which delivers onDisable while a component can still reach what it holds
        root.attachToTree(null);
        root.destroySubtree();
        // then whoever attached themselves from outside — after the components, so a component's release runs while
        // what it released into is still standing
        MulticastDelegate<PrefabInstance> after = afterDestroyed;
        afterDestroyed = null;
        if (after != null) {
            after.broadcast(this);
        }
        // nobody hears a tree that has gone, and nothing it was told keeps a listener alive
        endPlayListeners = null;
        destroyedListeners = null;
    }

    /** Whether {@link #destroy()} has run — after which nothing in the tree is to be trusted. */
    public boolean isDestroyed() {
        return destroyed;
    }

    /**
     * Why this tree is ending, from the moment {@link #destroy(EndPlayReason)} is called: null while it runs. Read by
     * a component stopping as the tree goes.
     */
    @Nullable
    public EndPlayReason endingFor() {
        return endingFor;
    }

    @Nullable
    private EndPlayReason endingFor;

    /**
     * Runs {@code action} once when this tree is destroyed, after its components have been told — for what stands
     * beside a tree rather than in it (a client-side registry keyed on the tree, a handle in another system). Runs at
     * once if the tree is already destroyed, so a late registration cannot outlive it.
     */
    public Subscription afterDestroyed(Runnable action) {
        if (destroyed) {
            action.run();
            return Subscription.NONE;
        }
        MulticastDelegate<PrefabInstance> made = afterDestroyed;
        if (made == null) {
            afterDestroyed = made = new MulticastDelegate<>();
        }
        return made.add(tree -> action.run());
    }

    @Nullable
    private MulticastDelegate<PrefabInstance> afterDestroyed;

    /**
     * Hears this tree leave play and why ({@link PrefabEvents#ON_END_PLAY}): only once it has begun play, a tree taken
     * away before then never having been in it. Nothing, once it has begun ending.
     */
    public Subscription onEndPlay(Consumer<? super PrefabEvents.Ended> listener) {
        if (endingFor != null) {
            return Subscription.NONE;
        }
        MulticastDelegate<PrefabEvents.Ended> made = endPlayListeners;
        if (made == null) {
            endPlayListeners = made = new MulticastDelegate<>();
        }
        return made.add(listener);
    }

    /** Hears this tree destroyed for good ({@link PrefabEvents#ON_DESTROYED}). Nothing, once it has begun ending. */
    public Subscription onDestroyed(Consumer<? super PrefabEvents.Destroyed> listener) {
        if (endingFor != null) {
            return Subscription.NONE;
        }
        MulticastDelegate<PrefabEvents.Destroyed> made = destroyedListeners;
        if (made == null) {
            destroyedListeners = made = new MulticastDelegate<>();
        }
        return made.add(listener);
    }

    @Nullable
    MulticastDelegate<PrefabEvents.Ended> endPlayListeners;

    @Nullable
    MulticastDelegate<PrefabEvents.Destroyed> destroyedListeners;

    @Override
    public String toString() {
        return "PrefabInstance(" + (prefabRef == null ? "<built>" : prefabRef) + ")";
    }
}
