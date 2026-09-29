package com.lowdragmc.entitystudio.runtime.prefab;

import com.lowdragmc.entitystudio.runtime.animation.ESUpdateRate;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESMountFlags;
import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;

/**
 * One live tree, and everything about where it is living — what an entity <b>is</b> one of
 * (design doc 17 §2, D1).
 *
 * <p>Instantiating is a deep copy: the tree carries per-instance mutable state (playheads, resolved
 * bindings, poses), while everything it references — meshes, materials, skeletons, blueprints — is
 * shared (doc 17 §6).
 *
 * <h2>This is the object that owns the tree</h2>
 *
 * <p>Unreal puts an actor's data on the {@code AActor} and gives every component a <b>cached direct
 * pointer</b> back to it ({@code UActorComponent::OwnerPrivate}, checked in debug builds against the
 * answer a walk would give); Unity does the same with {@code Component.gameObject} and
 * {@code GameObject.scene}. Neither smears tree-wide data across the nodes, and neither walks up to
 * find it. This class is that slot, and {@link ESObject#tree()} is that pointer.
 *
 * <p>It absorbed what used to be a separate {@code PrefabContext}. The two were always one-to-one
 * and the context never changed after construction, so the second object bought nothing but a
 * question — "which of these two is the tree?" — and one genuinely bad answer: a tree could carry a
 * context while having no owner at all, which is what an editor document was.
 *
 * <h2>Where it sits</h2>
 *
 * <pre>
 * ESLevelRuntime    per level      — every entity that carries anything
 * ESEntityRuntime   per entity     — the N trees mounted on it, and the only channel between them
 * PrefabInstance    per mount      — this class: one tree plus its environment
 * ESObject          per node
 * ESComponent       per behaviour
 * </pre>
 *
 * <p><b>Trees on one entity are not isolated from each other</b> — a pair of wings must be able to
 * read the boss's mover. That is {@link #entity()}, and it is the <i>only</i> route: a component
 * asking {@code owner().getComponentInChildren} is asking about its own tree, nested prefabs
 * included, while a component asking
 * {@code tree().entity().find} is asking about the whole entity. Two different questions, two
 * different calls, neither one an accident of iteration.
 */
public final class PrefabInstance {

    /**
     * The asset this was instantiated from, or null for a tree that was <b>built</b> rather than
     * instantiated — an importer's output, a test fixture, an editor document that has never been
     * saved. Null is not a degraded state; it means "no library entry describes this".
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
    private final boolean editor;
    private final boolean beingEdited;

    /**
     * The entity-level owner, when this tree is mounted on one. Set by {@link ESEntityRuntime} as it
     * builds the tree, and null for an editor document or a test fixture — both of which are a tree
     * that is not one of several.
     */
    @Nullable
    private ESEntityRuntime entity;

    /** Set by {@link #destroy()}; see there for why once really has to mean once. */
    private boolean destroyed;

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
        this.editor = env.editor;
        this.beingEdited = env.beingEdited;
        Level level = level();
        if (level != null && !level.isClientSide()) {
            demoteClientOnly(root);
        }
        root.attachToTree(this);
    }

    /**
     * A server tree carries no {@link ESComponentType#clientOnly() client-only} component: each one
     * becomes an {@link UnknownComponent} with its data intact — the shape a dedicated server, which
     * never registers the type, has always had.
     *
     * <p>⚠️ Before {@code attachToTree}, which is what enables components. The integrated server
     * runs in the client's process and sees the client's registry, so without this it built the
     * real FX player on the server thread, enabled it, and had it ask Photon for an effect —
     * shaders compiled off the render thread, every Photon material broken for the session. The
     * side is decided here, from the host's level, not from which classes happen to be loaded.
     */
    private static void demoteClientOnly(ESObject root) {
        root.forEachInSubtree(object -> {
            for (ESComponent component : java.util.List.copyOf(object.components())) {
                if (component instanceof UnknownComponent || !component.componentType().isClientOnly()) {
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
     * @param controls whether the components in this tree may <b>write to</b> the host rather than
     *                 only read it. Comes from the mount's {@code ESMountFlags.CONTROL}, because
     *                 which prefab is in charge of an entity is a property of how it was attached.
     *
     *                 <p>⚠️ <b>A supplier, not a boolean, and that is load-bearing.</b> It used to be
     *                 read once and frozen into the tree, while everything else asked the mount's
     *                 flags live — so changing a mount's flags without changing its prefab left the
     *                 two disagreeing. The tree is only rebuilt when the <i>prefab</i> changes, so
     *                 nothing ever refreshed the frozen copy, and the result was the worst failure
     *                 this codebase has had: a mover that still owned the body while the vanilla
     *                 suppression had stopped, which is <b>two things moving one entity</b> — no
     *                 throw, no log, just a body travelling at twice the speed it animates at.
     *                 Confirmed with a GameTest before it was fixed; that test is
     *                 {@code ESMountGameTest}.
     */
    public static Builder forEntity(Entity host, BooleanSupplier controls) {
        // the side comes from the entity's own level, which is the only place it can honestly come
        // from: the same entity id exists on both sides of a single-player game, in one process,
        // and the two want different libraries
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
     * A tree with an explicit library and nothing else — importers and tests.
     *
     * <p>There is no zero-argument form on purpose. A tree with no library resolves nothing but what
     * is built in code, and the one thing worse than saying so is defaulting to a global one: the
     * same component classes run in the editor, on a client entity and on a server entity in one
     * process, and a global library hands the integrated server the client's meshes.
     */
    public static Builder in(ESAssets assets) {
        return new Builder(assets);
    }

    /**
     * A tree standing in {@code level} on its own, with no entity under it — Unreal's actor spawned into the
     * world. The side's library, as a mounted tree's.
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
        private boolean editor;
        private boolean beingEdited;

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

        /** Marks this an editor tree — bone objects, inspector refreshes, the transport. */
        public Builder editor(boolean editor) {
            this.editor = editor;
            return this;
        }

        /** Marks this the tree somebody is <b>editing</b> — see {@link PrefabInstance#beingEdited()}. */
        public Builder beingEdited(boolean beingEdited) {
            this.beingEdited = beingEdited;
            return this;
        }

        /**
         * A fresh tree of the named prefab: a built-in built anew ({@link BuiltInPrefabs}, which shadows a
         * file of the same id), else a copy of this environment's template. Null when neither has it.
         */
        @Nullable
        public PrefabInstance instantiate(ResourceLocation ref) {
            ESObject tree = BuiltInPrefabs.instantiate(ref);
            if (tree == null) {
                ESObject template = assets.get(ESAssetKinds.PREFAB, ref.toString());
                tree = template == null ? null : template.copy();
            }
            return tree == null ? null : new PrefabInstance(ref, tree, this);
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
     * <b>How much this prefab is scaled to fit its host</b> — 1 unless the mount asked for it.
     *
     * <p>⚠️ This used to apply to <b>every</b> mount, always, and that was the wrong default twice
     * over. It threw the authored size away: the factor is {@code hostHeight / unitHeight}, so a fox
     * and a dragon on the same entity came out the same height and no number an author typed could
     * change it. And it made a document a different size from the same prefab in the game, because a
     * document has no host — the fox was 79 model units tall, so it was 79 blocks tall in the editor
     * and 1.9 in the world. The import bakes the size into the asset now, so a prefab is simply the
     * size it is, in both; this is the opt-in for the case that rule was written for, one rig
     * standing in for whatever body it is put on — see {@link ESMountFlags#FIT_HOST}.
     *
     * <p>⚠️ The <b>standing</b> height, not {@code getBbHeight()}: that one is whatever the current
     * pose is, so a mount shrank to 83% when its host crouched and 11% when it slept.
     */
    public float hostScale() {
        float unit = unitHeight();
        if (unit <= 1e-3f || host == null || !fitsHost.getAsBoolean()) {
            return 1f;
        }
        float hostHeight = host instanceof LivingEntity living
                ? living.getDimensions(Pose.STANDING).height()
                : host.getBbHeight();
        return hostHeight / unit;
    }

    /**
     * <b>One unit of this tree, in blocks</b> — what anything read out of the rig has to pass
     * through to become a distance in the world.
     *
     * <p>Normally <b>1</b>, and that is the whole point of baking the import scale into the assets:
     * a clip's root-motion track, a bone length and a physics chain's reach are already in blocks,
     * because the mesh, the bind pose and the clips were converted into blocks at import
     * ({@code ImportSettings.fitHeight}). The only thing that can still stand between them and the
     * world is a mount that asked to be resized to its host.
     */
    public float modelToBlocks() {
        return hostScale() * root.transform().localScale().x();
    }

    /**
     * <b>A point in this prefab's own space, in the host's unrotated space.</b>
     *
     * <p>Scale, then the half turn Minecraft's models need — its own models face −Z, so a body
     * facing yaw is drawn at 180 − yaw, and a prefab authored facing the camera has to be turned to
     * match. ⚠️ <b>That half turn also appears in {@code ESMountRenderer.drawMounts}</b>, which is
     * where a mount is actually drawn; if one moves, the other has to.
     *
     * <p>What is <i>not</i> here is the body's orientation, which is per entity rather than per
     * prefab — an entity wearing four prefabs faces one way — and belongs to
     * {@code IESEntity.esOrientation}.
     */
    public Vector3f toHostSpace(Vector3f local, Vector3f dest) {
        return dest.set(local).mul(hostScale())
                .rotateY((float) Math.toRadians(MODEL_HALF_TURN));
    }

    /**
     * <b>The matrix from this tree's space to the level's</b>, when the tree rides an entity, <b>as
     * the frame being drawn sees the host</b>: the entity's position, its body orientation
     * ({@link IESEntity#esOrientation}), the half turn of {@link #toHostSpace} and the host scale.
     * Identity when there is no host: a preview's tree space is its scene's world.
     *
     * <p>The position is the host's own; the three that follow are exactly what
     * {@code ESMountRenderer.drawMounts} pushes onto the pose stack before it draws, in this order —
     * the renderer gets the position from the stack it is handed instead, which is the same place.
     * One transcription of it for all of them because there are several readers now — a bone
     * locator, an effect anchor, a camera — and a copy that drifts from the renderer's puts a thing
     * a metre from the body it is anchored to, which no test of drawing notices.
     *
     * <p>⚠️ {@code partialTicks} interpolates the position and the body angle between the last tick
     * and this one, which is where the renderer puts the body; {@code 1} is the tick itself.
     * Anything that follows the body every frame — an attached effect — must pass the frame's own.
     * Anchored at the tick's position it sits still for the frames of a tick and jumps on the first
     * frame of the next, while the body it is attached to glides: a stutter at exactly the tick
     * rate, plainest when walking with an effect on the hand.
     */
    public Matrix4f hostToWorld(Matrix4f dest, float partialTicks) {
        return hostToWorld(dest, partialTicks, 0.0, 0.0, 0.0);
    }

    /**
     * The same matrix, <b>measured from {@code origin} instead of from the level's zero</b>.
     *
     * <h2>⚠️ Why an origin has to be passed in at all</h2>
     *
     * <p>The line below is where a {@code double} world position becomes a {@code float} one, and
     * a float's resolution is <b>relative to its magnitude</b>. Near spawn the gap between two
     * representable numbers is a ten-thousandth of a block; at a million blocks out it is 6 cm; at
     * eleven million — where a game test's structures live — it is a <b>whole block</b>, and at the
     * world border two.
     *
     * <p>Everything composed after this point is tree-local and small, so this one translation is
     * the entire problem. Subtracting an origin near the body makes the number small too, and the
     * whole chain is then accurate to a micrometre.
     *
     * <p>It matters most to collision: a hurt box is <i>smaller than a block</i>, so an error of one
     * block is larger than the thing being tested, and two code paths that round independently
     * disagree by more than the volume's own size. It caught three collider tests out intermittently
     * before it was understood. Callers that only ever draw are unaffected — a renderer works in
     * camera-relative space and never takes an absolute position out of this — which is why the
     * zero-origin overload above is left exactly as it was.
     *
     * @param originX where the caller is measuring from; hits and positions are relative to it
     */
    public Matrix4f hostToWorld(Matrix4f dest, float partialTicks,
                                double originX, double originY, double originZ) {
        Entity host = this.host;
        if (host == null) {
            if (placedLevel == null) {
                return dest.identity();
            }
            // a placed tree is where it was put, turned as it was turned — then the half turn, as a mount
            dest.translation((float) (placedPosition.x - originX), (float) (placedPosition.y - originY),
                    (float) (placedPosition.z - originZ));
            dest.rotate(placedRotation);
            return dest.rotateY((float) Math.toRadians(MODEL_HALF_TURN));
        }
        net.minecraft.world.phys.Vec3 at = host.getPosition(partialTicks);
        dest.translation((float) (at.x - originX), (float) (at.y - originY),
                (float) (at.z - originZ));
        dest.rotate(IESEntity.of(host).esOrientation(partialTicks, new Quaternionf()));
        dest.rotateY((float) Math.toRadians(MODEL_HALF_TURN));
        float scale = hostScale();
        if (scale != 1f) {
            dest.scale(scale);
        }
        return dest;
    }

    /**
     * <b>The turn between a prefab's own space and the host's</b>, in degrees.
     *
     * <p>Minecraft's models face −Z, so a body facing yaw is drawn at 180 − yaw, and a prefab has to
     * be turned to match — {@code LivingEntityRenderer.setupRotations} does the same thing to the
     * same end.
     *
     * <p>⚠️ <b>A constant with two callers on purpose.</b> {@code ESMountRenderer} wants it as a pose
     * operation and {@link #toHostSpace} wants it as a rotation, so the two <i>expressions</i> cannot
     * be shared — but the number can, and it has to be: written out twice, one could be changed
     * without the other, and the result is a camera anchored on the opposite side of a body from the
     * mesh it is anchored to. That is invisible to any test of drawing (the mesh is still right) and
     * to any test of the camera on its own (three blocks to a side is three blocks to a side).
     *
     * <p>⚠️⚠️ <b>The value itself is pinned by nothing but the eye.</b> Measured: setting this to
     * zero leaves {@code es_character} passing 26 of 26 — a model drawn facing backwards fails no
     * assertion, because every one of them is about joint-local poses or about how far something
     * travelled. So what this constant buys is that the camera and the mesh <i>agree</i>; whether
     * they agree on the right answer is settled by looking at the screenshots, and that has not
     * changed with the camera layer arriving.
     */
    public static final float MODEL_HALF_TURN =
            com.lowdragmc.entitystudio.core.montage.MontageRootMotion.MODEL_HALF_TURN;

    // ---- environment ----

    /**
     * The entity this tree is running on, or null when there is not one.
     *
     * <p>Null is ordinary: the editor previews a tree with no entity anywhere. A component that
     * needs an entity has to cope with not having one rather than assume.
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
     * <b>Where this tree stands in the level</b>, in doubles: its entity's position, or the place it was put; the
     * origin for a document. The point {@link #hostToWorld(Matrix4f, float, double, double, double)} is best
     * measured from — see {@link ESObject#levelPosition(float)}.
     */
    public Vec3 levelOrigin(float partialTicks) {
        Entity host = this.host;
        if (host != null) {
            return host.getPosition(partialTicks);
        }
        return placedLevel != null ? placedPosition : Vec3.ZERO;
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
     * <b>Who a placed tree was spawned for</b> — Unreal's actor {@code Instigator}, the spawn's
     * {@code FActorSpawnParameters::Instigator}: the body responsible for what it does. Null when nobody said, and
     * for a mounted tree, whose body is its host.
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
     * The library this tree may ask about assets.
     *
     * <p>Never null and never global. A server tree gets the server's, which loads no client-only
     * kind; a client tree gets the whole library.
     */
    public ESAssets assets() {
        return assets;
    }

    /** Whether animation should advance this frame. */
    public boolean isPlaying() {
        return playGate.getAsBoolean();
    }

    /**
     * Whether this tree is being edited, as opposed to being run.
     *
     * <p>Editor-only work hangs off this: bone objects mirrored from the pose so they can be
     * selected and gizmo-dragged (design doc 17 §5), inspector refresh requests, and the transport.
     * An entity in the world pays for none of it.
     */
    public boolean isEditor() {
        return editor;
    }

    /**
     * <b>Whether this tree is the one somebody is editing</b>, as opposed to one being played.
     *
     * <p>True for the prefab editor's open document and nothing else — a preview viewport builds its
     * own tree and is false, and so is every tree in the world.
     *
     * <p>⚠️ What it buys is that <b>a pose source does not take the bone objects over</b>
     * ({@code PoseSourceComponent.bindBones}). A bound joint reads its matrix out of the live pose
     * and ignores its own TRS, so on a document with an animation blueprint on the rig every
     * transform in the Hierarchy was read-only: the Inspector's fields did nothing, the gizmo dragged
     * nothing, and the only way to move a bone was to switch the component off. An asset being
     * edited shows its authored transforms and lets you change them; anything else is a preview.
     */
    public boolean beingEdited() {
        return beingEdited;
    }

    /**
     * Whether this tree's components may write to {@link #host()} — asked <b>every time</b>,
     * because a mount's flags can change without its prefab changing.
     *
     * <p>The one question a movement component asks before deciding whether it is a driver or an
     * observer. Two prefabs on the same entity can disagree about where it should be; this is what
     * says which of them gets to act on that.
     */
    public boolean controlsHost() {
        return host != null && controls.getAsBoolean();
    }

    // ---- the other trees on the same entity ----

    /**
     * The entity-level owner, or null when this tree is not mounted on one.
     *
     * <p><b>The only route from one mount to another.</b> An entity may carry several prefabs and
     * they are deliberately not isolated — wings on a boss read the boss's mover — but "what else is
     * on this entity" is a different question from "what is in this asset", so it is a different
     * call. See the class javadoc.
     */
    @Nullable
    public ESEntityRuntime entity() {
        return entity;
    }

    /** Set by {@link ESEntityRuntime} when it builds this tree; nothing else may call it. */
    public void setEntity(@Nullable ESEntityRuntime entity) {
        this.entity = entity;
        // one rate object per ENTITY, shared by every mount on it: a character and the cape hanging
        // off it evaluating on different frames is exactly how a cape starts swimming
        this.updateRate = entity == null ? new ESUpdateRate(0) : entity.updateRate();
    }

    /**
     * How often the graphs on this tree are allowed to skip a frame.
     *
     * <p>The entity's when this tree is mounted on one, and a private full-rate one otherwise — an
     * editor preview and a test fixture are never throttled, because nothing has measured how big
     * they are on screen and "unmeasured" must not mean "distant".
     */
    public ESUpdateRate updateRate() {
        return updateRate;
    }

    private ESUpdateRate updateRate = new ESUpdateRate(0);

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
     * Advances every component of <b>this tree alone</b> by one tick. Both sides run this.
     *
     * <p>The frame counterpart is {@link #updateFrame(float, boolean)}, which only a client calls.
     *
     * <p>⚠️ <b>Only for a tree that is not on an entity</b> — an editor document, an importer's output,
     * a fixture. A mounted tree is pumped by {@code ESEntityRuntime}, from one list spanning every
     * mount, because tick order has to span them: a boss's mover must run before its wings' blueprint
     * reads it, and the wings are a different prefab. Ticking a mounted tree from here would run its
     * components a second time in the same tick, at the wrong point in the order — which would be a
     * body moved twice, and nothing anywhere would say so. Hence the throw rather than a comment.
     *
     * @return how many components were ticked — see {@link ESUpdateList#run(float, boolean)}
     * @throws IllegalStateException if this tree is mounted on an entity
     */
    public int updateTick() {
        if (entity != null) {
            throw new IllegalStateException(this + " is mounted on " + entity.entity()
                    + " and is ticked by its ESEntityRuntime, across every mount at once — "
                    + "ticking it here would run every component of it twice this tick");
        }
        timers.tick(ESUpdateList.TICK_SECONDS);   // before the components, as Unreal's timer manager is
        return ensure(ticking).runTick();
    }

    /**
     * Advances every component of <b>this tree alone</b> by one rendered frame. <b>Client only.</b>
     *
     * <p>Unlike the tick, this is <i>not</i> refused for a mounted tree — an entity's frame pass is
     * driven the same way, from {@code ESFrameDriver}, which calls this once per mount. The tick had
     * to refuse because its order spans mounts; the frame pass has the same list-per-tree shape but
     * its driver already visits each mount exactly once.
     *
     * @param deltaSeconds real seconds since the previous frame
     * @param ownerSeen    whether anything drew this tree recently — see
     *                     {@link ESComponentType.FrameVisibility}
     */
    public int updateFrame(float deltaSeconds, boolean ownerSeen) {
        return updateFrame(deltaSeconds, ownerSeen, null);
    }

    /** @param workers see {@link ESUpdateList#runFrame(float, boolean, java.util.List)} */
    public int updateFrame(float deltaSeconds, boolean ownerSeen,
                           @Nullable java.util.List<ESComponent> workers) {
        return ensure(framing).runFrame(deltaSeconds, ownerSeen, workers);
    }

    /**
     * The end of the frame {@link #updateFrame} began, once every worker half has been joined —
     * see {@link ESComponent#afterFrame}. <b>Client only</b>, and the caller's job to order after
     * the join: a tree pumped by hand (an editor document, a test) calls it straight after
     * {@code updateFrame}, whose worker halves ran inline.
     */
    public int afterFrame(float deltaSeconds) {
        return ensure(framing).runAfterFrame(deltaSeconds);
    }

    private boolean begunPlay;

    /**
     * <b>Puts the tree into play</b> — Unreal's {@code DispatchBeginPlay}: every running component's
     * {@link ESComponent#onBeginPlay()}, once. What spawns a placed prefab calls it after setting what the
     * prefab was spawned with, as Unreal's {@code FinishSpawning} does after the spawn pins.
     */
    public void beginPlay() {
        if (begunPlay || destroyed) {
            return;
        }
        begunPlay = true;
        root.forEachInSubtree(object -> {
            for (ESComponent component : List.copyOf(object.components())) {
                if (component.isActive()) {
                    component.onBeginPlay();
                }
            }
        });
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

    /**
     * <b>This tree is finished with.</b> Every component is told it has stopped running and then
     * that it is gone, in that order.
     *
     * <p>Called by whoever owned it: {@code ESEntityRuntime} when a mount is removed or repointed,
     * {@code ESLevelRuntime} when the entity despawns or the level unloads, the editor when a
     * document is closed.
     *
     * <p><b>There was no such call.</b> A tree used to be dropped by removing a map entry, which
     * told nothing in it anything — so a {@code PoseSourceComponent} on a despawned entity left
     * every bone it had bound pointing at a pose that would never be evaluated again. A map entry
     * disappearing is not a lifecycle.
     *
     * <p><b>Idempotent, and by a flag rather than by hope.</b> Two owners can both believe they are
     * the last — the editor closes a document and then loads another over it — and a second round of
     * {@code onDestroy} is not a harmless repeat: it is the last call a component gets, which is
     * exactly where a handle gets closed.
     */
    public void destroy() {
        if (destroyed) {
            return;
        }
        destroyed = true;
        entity = null;
        ticking.clear();
        timers.clear();   // nothing set on a tree that is going away fires
        // detach first, which is what delivers onDisable — a component releases while it can still
        // reach what it is holding
        root.attachToTree(null);
        root.destroySubtree();
        // then whoever attached themselves to the tree from outside it — after the components, so
        // a component's release runs while what it released into is still standing
        List<Runnable> listeners = destroyListeners;
        destroyListeners = null;
        if (listeners != null) {
            for (Runnable listener : listeners) {
                listener.run();
            }
        }
    }

    /** Whether {@link #destroy()} has run — after which nothing in the tree is to be trusted. */
    public boolean isDestroyed() {
        return destroyed;
    }

    /**
     * Runs {@code action} once when this tree is destroyed, after its components have been told.
     *
     * <p>For things that stand <i>beside</i> a tree rather than in it — a client-side registry keyed
     * on the tree, a handle in another system — and have to hear that it is gone without being a
     * component. Runs at once if the tree is already destroyed, so a late registration cannot
     * outlive the tree by being late.
     */
    public void onDestroyed(Runnable action) {
        if (destroyed) {
            action.run();
            return;
        }
        if (destroyListeners == null) {
            destroyListeners = new ArrayList<>(2);
        }
        destroyListeners.add(action);
    }

    @Nullable
    private List<Runnable> destroyListeners;

    @Override
    public String toString() {
        return "PrefabInstance(" + (prefabRef == null ? "<built>" : prefabRef) + ")";
    }
}
