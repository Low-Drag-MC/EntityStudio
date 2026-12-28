package com.lowdragmc.entitystudio.runtime.movement;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.montage.MontageAssets;
import com.lowdragmc.entitystudio.core.montage.MontagePlayer;
import com.lowdragmc.entitystudio.core.movement.*;
import com.lowdragmc.entitystudio.core.movement.graph.CompiledMoveGraph;
import com.lowdragmc.entitystudio.core.movement.graph.MoveGraphAssets;
import com.lowdragmc.entitystudio.core.movement.instant.*;
import com.lowdragmc.entitystudio.core.movement.layered.*;
import com.lowdragmc.entitystudio.core.movement.modes.WalkingMode;
import com.lowdragmc.entitystudio.core.movement.modifier.MovementModifier;
import com.lowdragmc.entitystudio.core.movement.modifier.MovementModifierType;
import com.lowdragmc.entitystudio.core.movement.settings.PlanarConstraintSettings;
import com.lowdragmc.entitystudio.core.movement.turn.TurnOverride;
import com.lowdragmc.entitystudio.core.movement.turn.TurnOverrideIntentBlock;
import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.script.ScriptPin;
import com.lowdragmc.entitystudio.core.script.ScriptProperty;
import com.lowdragmc.entitystudio.core.script.ScriptStruct;
import com.lowdragmc.entitystudio.core.state.ESStateField;
import com.lowdragmc.entitystudio.core.state.ESStateSchema;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.core.util.MulticastDelegate;
import com.lowdragmc.entitystudio.core.util.Subscription;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.core.warp.MotionWarpingIntentBlock;
import com.lowdragmc.entitystudio.core.warp.WarpTarget;
import com.lowdragmc.entitystudio.core.warp.WarpTargetSet;
import com.lowdragmc.entitystudio.mixin.EntityInvoker;
import com.lowdragmc.entitystudio.mixin.LivingEntityInvoker;
import com.lowdragmc.entitystudio.runtime.body.BodyShapeComponent;
import com.lowdragmc.entitystudio.runtime.body.BodyShapes;
import com.lowdragmc.entitystudio.runtime.body.TaggedShape;
import com.lowdragmc.entitystudio.runtime.control.ControllerComponent;
import com.lowdragmc.entitystudio.runtime.control.InputProducerComponent;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESLevelRuntime;
import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
import com.lowdragmc.entitystudio.runtime.entity.MovedBetweenTicks;
import com.lowdragmc.entitystudio.runtime.entity.ProxyTimeline;
import com.lowdragmc.entitystudio.runtime.entity.Rideable;
import com.lowdragmc.entitystudio.runtime.event.ESEvent;
import com.lowdragmc.entitystudio.runtime.event.ESEventLocators;
import com.lowdragmc.entitystudio.runtime.movement.base.MovementBaseKinds;
import com.lowdragmc.entitystudio.runtime.movement.base.ShipObstacles;
import com.lowdragmc.entitystudio.runtime.prefab.*;
import com.lowdragmc.entitystudio.runtime.script.EsMovementTypeHandles;
import com.lowdragmc.entitystudio.runtime.script.EsTagTypeHandles;
import com.lowdragmc.entitystudio.runtime.script.ScriptContext;
import com.lowdragmc.entitystudio.runtime.script.ScriptTargets;
import com.lowdragmc.entitystudio.runtime.warp.MotionWarpingComponent;
import com.lowdragmc.entitystudio.runtime.warp.WarpEvents;
import com.lowdragmc.entitystudio.runtime.warp.WorldEntityLocator;
import com.lowdragmc.lowdraglib2.configurator.ConfiguratorParser;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.utils.LocalizationUtils;
import com.lowdragmc.lowdraglib2.utils.PersistedParser;
import com.lowdragmc.minebox3d.mc.LevelPhysics;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.function.Consumer;
import java.util.function.Predicate;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.animal.FlyingAnimal;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaterniond;
import org.joml.Quaternionf;
import org.joml.Vector3d;
import org.joml.Vector3dc;
import org.joml.Vector3f;
import org.joml.Vector3fc;

/**
 * The mover: velocity, the thing it moves, the modes it can be in, and the intent something steers it with.
 *
 * <p>Unreal Mover 2.0's {@code UMoverComponent}, and like it one class rather than old Unreal's chain
 * ({@code UMovementComponent → UPawnMovementComponent → UCharacterMovementComponent}). Mover collapsed that on
 * purpose and so have we: "is anything steering this" is a fact about a tick, not a class, and with inheritance a
 * projectile that later wanted to be driven had to change type. A body nothing steers pays one zeroed vector.
 *
 * <p>Subclasses decide which modes exist ({@link #buildModes}) and the queries that follow, as Mover's one subclass
 * {@code UCharacterMoverComponent} does.
 *
 * <p>Runs on the tick, never the frame: movement has to be deterministic and replayable, and an off-screen entity has
 * to keep moving.
 *
 * <p>Its script functions are {@code UMoverComponent}'s Blueprint ones, aimed at a body the way every movement node
 * aims — the mover driving the entity wired in, else the one the hit being answered struck, else the script's own
 * body.
 */
@ScriptClass(category = "es_movement")
public abstract class MovementComponent extends ESComponent
        implements MovementView, MoveIntent.MoveTarget, LayeredMoveQueue, MoveWindows {

    /** Where a mode's authored numbers live inside {@code _additional}. */
    public static final String MODES_KEY = "modes";
    /** Where a transition's authored numbers live inside {@code _additional}. */
    public static final String TRANSITIONS_KEY = "transitions";
    /**
     * Where a mode's own transitions' numbers live, by mode id then transition id. Apart from the global ones because
     * the same rule may be on two modes and on the table, each with its own numbers.
     */
    public static final String MODE_TRANSITIONS_KEY = "mode_transitions";
    /**
     * Where a shared settings bundle's authored numbers live inside {@code _additional}.
     *
     * <p>Keyed by the root settings type's id (the slot), never by position and never by the class filling it.
     * Registration order differs between installations once a mod adds a bundle, so positions would give one bundle
     * another's numbers; and a prefab saved with the plain character bundle has to load into a mover that now carries
     * a subclass of it (and back) without silently dropping the author's numbers.
     */
    public static final String SETTINGS_KEY = "settings";

    /**
     * The bundles of authored numbers this mover carries — Unreal's {@code UMoverComponent::SharedSettings}.
     *
     * <p>Which bundles exist is decided by the modes and transitions {@link #buildModes} puts on the table, each
     * declaring what it reads, plus {@link #sharedSettingsClasses()} for the body's own;
     * {@link #refreshSharedSettings()} materialises the union.
     */
    protected final SharedSettings settings = new SharedSettings();

    protected final MoveState state = new MoveState();
    protected final MoveSolver.Scratch scratch = new MoveSolver.Scratch();
    protected final MoveEnv env = new MoveEnv();

    {
        env.modeChanged = this::movementModeChanged;
        env.transitionTriggered = this::transitionTriggered;
    }

    /**
     * What the world was like around the body at its last move — the speed factors under it, the fluid, the ground.
     * Read only: the mover samples it afresh every move, and what is read between two of them is the last one's.
     */
    public MoveEnv sampledEnv() {
        return env;
    }

    /**
     * Wraps this tick's executor so a sweep the world refused becomes something a script can answer
     * ({@link ImpactRecorder}). Re-armed each tick, so a body that never hits anything allocates nothing.
     */
    private final ImpactRecorder impacts = new ImpactRecorder();

    /**
     * What this body stands on when that moves ({@link BasedMovement}). Also this mover's
     * {@link com.lowdragmc.entitystudio.core.movement.MovementBaseResolver}: how a state from the wire re-finds the
     * platform it names.
     */
    private final BasedMovement based = new BasedMovement();

    /** The base's speed at the last tick lived through — what a replay leaves with, from a base that cannot say. */
    private final Vector3f liveBaseVelocity = new Vector3f();
    /** The level's riders this mover is listed among for {@link #carryAfterTick}, or null. */
    @Nullable
    BasedRiders listedIn;

    /**
     * This tick's input, handed to the solver. Separate from {@link MoveSolver.Scratch#slice}, which the solver
     * narrows to the part of the tick a mode simulates; one shared buffer rewrote the input under whoever assembled
     * it.
     */
    protected final MoveInput pending = new MoveInput();

    @Nullable
    private ModeTable modes;

    @Nullable
    protected IMovementTarget target;

    /**
     * How this mover's ticks are driven ({@link MoveBackend}). Authoritative by default: a server entity, an entity
     * nobody drives and a client's copy of somebody else's character all are.
     */
    private MoveBackend backend = StandaloneBackend.INSTANCE;

    /**
     * Whose copy this is ({@link MovementRole}). Kept apart from the backend: the role is a fact about the connection,
     * the backend a choice of how to honour it, and a test may want a replay backend on an authoritative mover.
     */
    private MovementRole role = MovementRole.AUTHORITY;

    // ---- intent, accumulated between ticks ----

    private final Vector3f pendingInput = new Vector3f();
    private int pendingFlags;
    private float controlYaw;
    private float controlPitch;
    private boolean controlRotationSet;
    private final Vector3f pendingOrientation = new Vector3f();
    /** {@link #setVelocityInput}'s, and whether it was called this tick — see there. */
    private final Vector3f pendingVelocityInput = new Vector3f();

    private boolean pendingIsVelocity;
    private String pendingSuggestedMode = "";
    /** See {@link MoveInput#baseYawApplied}. */
    private float pendingBaseYawApplied = Float.NaN;

    private int rollbackEpoch;

    // ---- a client's copy of a body somebody else moves (Unreal's interpolated simulated proxy) ----

    /**
     * Everything the server has said about this body so far, which its next difference applies on top of. Only for
     * a copy that {@linkplain #interpolating draws the server's frames}; see {@link #replicationTarget}.
     */
    private final MoveState received = new MoveState();

    /** What {@link #received} was at each frame the server said something — see {@link ProxyStateBuffer}. */
    private final ProxyStateBuffer replicated = new ProxyStateBuffer();

    /**
     * Whether this copy puts the server's frames on the timeline, and draws its body as the server had it at one unless
     * it runs it here ({@link #isInterpolating}): a client's copy of a body this mover drives and somebody else moves.
     * Settled at the top of each tick ({@link #settleInterpolating}).
     */
    private boolean interpolating;

    /** Whether the target is this mover's to move — see {@link #setTarget(IMovementTarget, boolean)}. */
    private boolean ownsTarget;

    /**
     * Whether {@link #ownsTarget} follows the mount's {@code ESMountFlags.CONTROL}, which can change under it.
     *
     * <p>True only for a target this mover found for itself (the entity its prefab tree runs on). An explicit
     * {@link #setTarget} says "this is yours" about something that may not be a mounted host, and a mount flag must
     * not overrule it: a detached context answers "no" to everything, which silently demoted every mover a test or a
     * mod had handed a target.
     */
    private boolean ownershipFollowsMount;

    /**
     * The input the solver last ran on. Read only.
     *
     * <p>What this mover was asked for, which cannot be inferred from what it did: a body that is not moving may have
     * been asked for nothing, or had its request refused, and those are different faults.
     *
     * <p>Live, not a copy, since it is reused every tick: a caller that keeps it sees next tick's input.
     */
    public MoveInput consumedInput() {
        return pending;
    }

    public MoveState state() {
        return state;
    }

    /**
     * This mover's authored numbers — Unreal's {@code FindSharedSettings}, one level up. Builds the table first,
     * since the table decides which bundles exist; otherwise a fresh component would answer null.
     */
    public SharedSettings settings() {
        modes();
        return settings;
    }

    /**
     * Settings this mover carries for what it is, not for how it moves; subclasses extend this to add their own.
     *
     * <p>Unreal gathers {@code SharedSettings} from modes and transitions only and keeps the planar constraint as a
     * component field with a setter. A setter mutates the component, which a correction rewinding past the call cannot
     * put back, so here the constraint is a bundle declared by the component.
     */
    protected List<MovementSettingsType<?>> sharedSettingsClasses() {
        return List.of(PlanarConstraintSettings.TYPE);
    }

    /**
     * Materialises the union of what everything on this mover declared — Unreal's {@code RefreshSharedSettings}.
     *
     * <p>Clears first, so every bundle comes back at its defaults, where Unreal's keeps the bundles still declared.
     * Harmless because it runs once, as the table is built, before anything (a load included) has written into a
     * bundle; a second call would reset every number.
     */
    protected final void refreshSharedSettings() {
        settings.clear();
        for (MovementSettingsType<?> type : sharedSettingsClasses()) {
            settings.install(type);
        }
        for (MovementMode mode : modes.all()) {
            for (MovementSettingsType<?> type : mode.sharedSettingsClasses()) {
                settings.install(type);
            }
        }
        // each mode's own rules as well as the global ones — Unreal gathers both
        for (MoveTransition transition : modes.allTransitions()) {
            for (MovementSettingsType<?> type : transition.sharedSettingsClasses()) {
                settings.install(type);
            }
        }
    }

    /** Gives this mover something to move, and says it is its to move. */
    public void setTarget(@Nullable IMovementTarget target) {
        setTarget(target, true);
    }

    /**
     * Gives this mover something to move, or something to watch.
     *
     * <p>A mover does not always own the body it is attached to. A {@code character_movement} authored into a prefab
     * mounted on a pig gets the pig as its host on purpose, so an animation graph there blends on a real velocity
     * instead of differencing a position. It must not move the pig, which its AI and vanilla's interpolation already
     * move: two things moving one body throws nothing, it shows as a body travelling at twice the speed it animates
     * at.
     *
     * <p>Unreal cannot express this (a {@code UMoverComponent} owns its one {@code UpdatedComponent}); mounting a
     * prefab onto somebody else's entity is ours, so the rule is written down instead of structural.
     */
    public void setTarget(@Nullable IMovementTarget target, boolean owned) {
        if (this.target instanceof PhysicsBodyTarget physical && physical != target) {
            endPhysics(physical); // its body would go on walking at its last ask, for good
        }
        this.target = target;
        this.ownsTarget = owned && target != null;
        // said explicitly, so the mount does not get to change its mind about it
        this.ownershipFollowsMount = false;
        if (target != null) {
            // Seeded, not zero: the facing is simulation state from here on, and a body already pointing somewhere
            // would turn due north on the first tick. From the body's yaw, not the look (yaw()), which on a living
            // entity is the head and differs by however far it was turned.
            state.yaw = target.bodyYaw();
            state.pitch = 0f;
            state.roll = 0f;
            renderYawO = state.yaw;
            renderPitchO = state.pitch;
            renderRollO = state.roll;
        }
    }

    /**
     * Re-reads whether this mover may write to its host: a mount's flags can change without its prefab changing, and
     * then nothing rebuilds the tree.
     *
     * <p>Ownership used to be frozen at the first tick while {@code ESEntityRuntime.drivingMover} read the flags live.
     * Clearing {@code CONTROL} then let vanilla move the body while this mover still did (two things moving one
     * entity, silent, a body at twice its animated speed); setting it froze the body.
     *
     * <p>Not a call to {@link #setTarget}, which also seeds the orientation from the body: right once, a snap back to
     * the host's facing every tick.
     */
    private void refreshOwnership(Entity entity) {
        boolean may = tree() != null && tree().controlsHost();
        /*
         * And only one mover may: a body can wear two prefabs that both control the host, and then two movers drove
         * it. The second, with no input producer, braked the body every tick while the first walked it, each read
         * the other's write as an external shove, and the server corrected the owner several times a second.
         * ESEntityRuntime.drivingMover names the one that drives. Asked only when the answer could be yes, so a
         * mover on a decorative mount (the common case) never pays for the search.
         */
        if (may) {
            may = amTheDrivingMover(entity);
        }
        if (may == ownsTarget) {
            return;
        }
        ownsTarget = may;
        // adoptProxyRoleIfNotOurs only ever demotes an authority to a proxy; without this, turning CONTROL back on
        // would leave the mover owning the body while running the backend that only reads it.
        if (may && role == MovementRole.SIMULATED && !entity.level().isClientSide) {
            assumeRole(MovementRole.AUTHORITY);
        }
    }

    /**
     * Whether this mover is the one {@code ESEntityRuntime} elects to drive {@code entity} (for
     * {@link #refreshOwnership}).
     *
     * <p>Cached against the tree's {@code structureEpoch}, as {@code producers()} is: the answer is a walk over
     * objects, asked every tick, and it changes only when something is attached, detached or reparented.
     */
    private boolean amTheDrivingMover(Entity entity) {
        ESObject root = owner();
        int epoch = root == null ? -1 : root.structureEpoch();
        if (epoch != drivingEpoch) {
            MovementComponent driving = ESEntityRuntime.drivingMover(entity);
            isDriving = driving == null || driving == this;
            drivingEpoch = epoch;
        }
        return isDriving;
    }

    private boolean isDriving = true;
    private int drivingEpoch = -1;

    @Nullable
    public IMovementTarget target() {
        return target;
    }

    /**
     * Whether this mover has found anything to move or watch — see {@link MovementView#hasBody()}. A mover is handed
     * a target or finds the entity its tree runs on as it begins play; neither happens in the editor, so this is false
     * there for the whole preview.
     */
    @Override
    public boolean hasBody() {
        return target != null;
    }

    /** Whether this mover may move its target, or only read it. See {@link #setTarget}. */
    public boolean ownsTarget() {
        return ownsTarget;
    }

    public MoveBackend backend() {
        return backend;
    }

    public MovementRole role() {
        return role;
    }

    public void setRole(MovementRole role) {
        this.role = Objects.requireNonNull(role, "role");
    }

    /**
     * Swaps the driver; the mover itself does not change. A backend's history lives on the backend, so a mover handed
     * from prediction back to authority drops its replay ring with it.
     *
     * <p>Everything kept against frame numbers goes too (the rollback blackboard's history, what is scheduled): the
     * numbering is the backend's, and a fresh {@link ReplayBackend} counts from zero where the one before counted game
     * ticks. See {@link #restartFrames}.
     */
    public void setBackend(MoveBackend backend) {
        this.backend = Objects.requireNonNull(backend, "backend");
        restartFrames();
    }

    /**
     * Which state blocks this kind of mover keeps. Derived from the modes it builds, so a mode brings its block with
     * it: a mode reaching for a block nobody declared keeps it in memory and never replicates it, a divergence with
     * nothing to see.
     *
     * <p>Override for state no mode of its own asks for, or to list blocks outright. Override this, not
     * {@link #moveStateSchema()} (final for this reason): a built schema puts the generation check and id ordering
     * into every subclass, and one cached in a {@code static final} goes stale when another mod registers a block,
     * after which every correction is dropped for a shape mismatch.
     */
    protected List<MoveStateBlockType<?>> stateBlocks() {
        List<MoveStateBlockType<?>> found = new ArrayList<>(2);
        // this mover's own table, not a throwaway one: buildModes constructs a mode per entry
        for (MovementMode mode : modes().all()) {
            for (MoveStateBlockType<?> type : mode.stateBlocks()) {
                if (!found.contains(type)) {
                    found.add(type);
                }
            }
        }
        return found;
    }

    /**
     * The shape of this kind of mover's state, computed once per class. Cached because it is asked on the correction
     * path, where rebuilding the block list allocated on every correction.
     *
     * <p>Per class, as {@code ESComponent.stateSchema} is: two instances of one class that disagreed about their shape
     * would be decoded differently by the same watcher. The generation is part of the key because a block can register
     * late (a third party's mode class loading), which changes the id ordering that decides field positions.
     */
    public final ESStateSchema<MoveState> moveStateSchema() {
        int generation = ESStateSchema.generation();
        CachedMoveSchema cached = MOVE_SCHEMAS.get(getClass());
        if (cached == null || cached.generation() != generation) {
            cached = new CachedMoveSchema(generation, MoveState.schema(stateBlocks()));
            MOVE_SCHEMAS.put(getClass(), cached);
        }
        return cached.schema();
    }

    private record CachedMoveSchema(int generation, ESStateSchema<MoveState> schema) {}

    /** One per mover class. Concurrent because trees are pumped on two threads in single player. */
    private static final Map<Class<?>, CachedMoveSchema> MOVE_SCHEMAS = new ConcurrentHashMap<>();

    /**
     * What every mover tells a watching client, what a rollback correction carries and what is saved: one embed of
     * {@link #moveStateSchema()}, so the three are masks over one description and cannot drift. A correction gets
     * {@link ESStateSchema#allMask()} because a replay has to reproduce everything; a watcher gets the {@code NET}
     * fields and the save the {@code SAVE} ones.
     *
     * <p>The embed's flags are ANDed into every field's, so they have to let {@code SAVE} through. With {@code NET}
     * alone nothing the state marks {@code SAVE} (orientation, layered moves, modifiers, gravity, flying) was saved.
     */
    @Override
    protected void defineState(ESStateSchema.Builder<ESComponent> builder) {
        super.defineState(builder);
        builder.as(MovementComponent.class)
                .embed(
                        "",
                        moveStateSchema(),
                        ESStateField.NET | ESStateField.SAVE,
                        MovementComponent::replicationTarget,
                        mover -> mover.state);
    }

    /**
     * Where a replicated state is read into: for a copy that {@linkplain #interpolating draws the server's frames},
     * what it has been told so far, filed under its frame once read ({@link #onStateReceived}) and drawn when the
     * timeline gets there; for everything else, the state itself.
     */
    private MoveState replicationTarget() {
        return interpolating ? received : state;
    }

    @Override
    protected void onStateReceived(long frame) {
        if (interpolating) {
            replicated.put(frame, received);
        }
    }

    /**
     * A mover predicting its own movement does not take the broadcast. The broadcast is the server a round trip ago;
     * this copy has simulated past it, and its corrections arrive on their own channel naming their move. Taking both
     * rolled the mode back while the position stayed predicted: a body mid-jump reporting itself as walking. Unreal
     * draws the same line ({@code FRepMovement} for a simulated proxy, {@code ClientAdjustPosition} for an autonomous
     * one).
     */
    @Override
    public boolean acceptsState() {
        return role != MovementRole.AUTONOMOUS;
    }

    /**
     * Settles the mode and the location before the state is read. {@link MoveState#modeId} starts at
     * {@code MovementModes.NONE} until the table is first consulted, and the location is read from the world at the
     * top of a tick. A mover asked to publish before its first tick (a full snapshot to a player who arrived on the
     * same tick) would otherwise send "undecided" and the origin, and one asked after its body moved between ticks (a
     * teleport, a new watcher) would send where it was. A watcher draws its body from what it is told.
     */
    @Override
    protected void beforeStateWrite() {
        modes();
        syncLocationFromWorld();
    }

    /**
     * Switched off, the body is vanilla's and nothing declares where it went: the location is read off the world as it
     * is sent, and goes out when the audit comes round. Nothing of a switched-off mover is reported, so a setter missing
     * its declaration goes unnoticed while it is off.
     */
    @Override
    public boolean declaresEveryStateChange() {
        return isActive();
    }

    /** What a client asked this mover to do and is not simulated yet. Server side, made when something arrives. */
    @Nullable
    private ServerPrediction prediction;

    /**
     * Whether a client's recorded moves drive this copy — a server replaying somebody's input, which asks no
     * producer of its own (see {@link #updateTick}). Something on the server that would steer it, a path follower,
     * would never be asked.
     */
    public boolean isDrivenByAClient() {
        return role == MovementRole.AUTHORITY && prediction != null;
    }

    /** The queue, making one if this is the first request. Only a server should call this. */
    public ServerPrediction prediction() {
        if (prediction == null) {
            prediction = new ServerPrediction();
        }
        return prediction;
    }

    /**
     * From this tick on, this body's frames are the driving client's request numbers ({@link #simulateAsFrame}), so
     * whatever was kept against game ticks starts again. Called by {@link ServerPrediction} on the server thread on
     * its first tick, not from {@link #prediction()}, which is reached from the network thread where nothing may touch
     * the simulation.
     */
    void startNumberingByRequests() {
        restartFrames();
    }

    /** The queue, or null when nothing is driving this mover. */
    @Nullable
    public ServerPrediction peekPrediction() {
        return prediction;
    }

    /** Whether a client is driving this mover — i.e. whether anything has ever asked. */
    public boolean isDriven() {
        return prediction != null;
    }

    /**
     * Whether the owner's request stream is live: requests have arrived and not gone quiet. Decides whether a decision
     * the owner makes about this body (a montage's travel, {@link #requestMontageMove}) will arrive in a request or
     * has to be made here. A body whose owner never sent one (a montage from Begin Play, before the owner's first
     * tick) or stopped sending gets its move queued by this copy; a request arriving after all replaces it on the tick
     * it names.
     */
    public boolean isSteeredByRequests() {
        return prediction != null && !prediction.isStopped();
    }

    /**
     * Holds a flag down for exactly one simulated tick. Intent is normally re-supplied every tick by whatever steers;
     * a command has no such supplier, so {@code /es jump} used to leave the flag set for good.
     */
    public void pulseIntentFlag(int flag) {
        commandedFlags |= flag;
        pulsedFlags |= flag;
    }

    /** Flags to take back after the next simulated tick — see {@link #pulseIntentFlag}. */
    private int pulsedFlags;

    /**
     * Flags something outside the input system is holding down.
     *
     * <p>Apart from {@link #pendingFlags} because the gather overwrites that one: {@link MoveIntent#applyTo} sets and
     * clears every bit it knows, which is what makes releasing a key mean something. Written into the same field, a
     * command's flag lasted until the next gather, so {@code /es jump} worked on an idle entity and did nothing on a
     * walking one.
     *
     * <p>OR-ed on after the gather, so a producer and a command cannot take each other's flags away. A level, not an
     * edge ({@code /es flag sneak true} means "hold it"); {@link #pulseIntentFlag} is the one-tick form.
     *
     * <p>Neither replicated nor saved: a debug and gameplay override, and a predicting client predicts its own input,
     * not somebody's console.
     */
    private int commandedFlags;

    /** Holds a flag down until told otherwise, over whatever is steering. */
    public void commandIntentFlag(int flag, boolean on) {
        commandedFlags = MoveFlags.with(commandedFlags, flag, on);
    }

    // Deliberately no stopBeingDriven(): the queue lives as long as the tree, and a prefab taken off takes the mover
    // with it. A driver going quiet must not clear it; ServerPrediction stops the body and waits, because a
    // connection that dropped for a moment is not letting go.

    /**
     * The modes this kind of mover can be in. Override, add, and hand the table back.
     *
     * <p>Declared at the level that knows nothing about floors or legs, because several ways to move is orthogonal
     * to being steered: a homing sword is armed, seeking or returning, and nothing drives it. On
     * {@link CharacterMovementComponent} anything wanting a mode machine had to inherit a jump budget and walk speed
     * it never read, the mistake Unreal made by welding its mode machine to {@code UCharacterMovementComponent}.
     *
     * <p>Modes are constructed per mover, not shared singletons, so a boss can walk faster than the zombie beside it
     * and the inspector has something to edit. Calling {@code super} is the extension path: a dragon adds a glide to
     * what a character already had.
     */
    protected abstract ModeTable buildModes(ModeTable table);

    /**
     * The modes this kind of mover is built with, by id, in {@link #buildModes} order, from a table of its own so
     * asking does not build, register or start this mover. What the movement-mode pin offers: a prefab tunes a mode's
     * numbers but not which modes there are. A mode added at run time ({@link #addMovementMode}) is not here.
     */
    public final List<String> declaredModeIds() {
        List<String> ids = new ArrayList<>();
        buildModes(new ModeTable()).ids().forEach(ids::add);
        return List.copyOf(ids);
    }

    /**
     * The input blocks this component itself reads outside any mode, say one a pre-simulation hook reads. The
     * character block need not be named ({@link #inputBlocksRead()}). See {@link MovementMode#inputBlocks()}; empty
     * by default.
     */
    public List<MoveIntentBlockType<?>> inputBlocks() {
        return List.of();
    }

    /**
     * Every input block this kind of mover reads: the character block, which every mover hands to its simulation
     * ({@code gatherAndApply}, {@code MoveIntent.applyTo}); its own ({@link #inputBlocks()}); and those of every mode
     * {@link #buildModes} gives it. What an editor lists a mover's inputs by (ours, not Unreal's; see
     * {@link MovementMode#inputBlocks()}). Asked of a table of its own; a mode added at run time is in
     * {@link #liveInputBlocksRead()} only.
     */
    public final Set<MoveIntentBlockType<?>> inputBlocksRead() {
        return readBy(buildModes(new ModeTable()));
    }

    /**
     * {@link #inputBlocksRead()} for this mover as it is now, with the modes {@link #addMovementMode} gave it; a
     * script writing a block outside it is warned.
     */
    public final Set<MoveIntentBlockType<?>> liveInputBlocksRead() {
        Set<MoveIntentBlockType<?>> read = liveInputBlocksRead;
        if (read == null) {
            read = readBy(modes());
            liveInputBlocksRead = read;
        }
        return read;
    }

    /** {@link #liveInputBlocksRead()}, remembered until the table changes. */
    @Nullable
    private Set<MoveIntentBlockType<?>> liveInputBlocksRead;

    private Set<MoveIntentBlockType<?>> readBy(ModeTable table) {
        Set<MoveIntentBlockType<?>> read = new LinkedHashSet<>();
        read.add(CharacterIntentBlock.TYPE);
        read.addAll(inputBlocks());
        for (String id : table.ids()) {
            read.addAll(table.get(id).inputBlocks());
        }
        return Collections.unmodifiableSet(read);
    }

    /**
     * The table, built once.
     *
     * <p>Final, because building it also decides where a fresh mover starts; a subclass that overrode this and forgot
     * would leave the state at {@link com.lowdragmc.entitystudio.core.movement.MovementModes#NONE}, a mover that
     * silently never moves.
     *
     * <p>The starting mode is filled in only when nothing has decided yet, or it would clobber a mode that already
     * arrived from the server (on the client the first to ask is usually the animation graph, well after the state
     * was replicated). And it is checked on every call, not once: a
     * rollback restores a whole {@link MoveState}, and one captured before the mover chose carries {@code NONE},
     * which the solver treats as "stay where you are" for good.
     */
    protected final ModeTable modes() {
        if (modes == null) {
            modes = buildModes(new ModeTable());
            // Here and nowhere else: the table says which settings exist, so the two are built in one step, as
            // Unreal calls RefreshSharedSettings from the same places.
            refreshSharedSettings();
            // and what a tag the state names means: this table's modes
            env.tags.bind(modes);
            // and every mode and rule told it is on a mover — Unreal's OnRegistered, with the context modes declare
            // their blackboard entries in
            for (String id : modes.ids()) {
                modes.get(id).onRegistered(id, env);
            }
            for (MoveTransition rule : modes.allTransitions()) {
                rule.onRegistered();
            }
        }
        if (state.modeId.isEmpty()) {
            // entered as Unreal enters it, queued: the game's decision, so a body that starts in flight stays there —
            // flight's own rule takes out only a body that asked to fly
            state.modeId = startingMode(modes);
            state.modeRequested = true;
        }
        return modes;
    }

    /**
     * The movement mode a fresh body begins in, and stays in until something changes it. Empty, or a mode its mover
     * does not have, for the mover's own.
     *
     * @implNote Unreal's Starting Movement Mode.
     */
    @Configurable(name = "es.movement.starting_mode", tips = "es.movement.starting_mode.tips")
    @ScriptProperty(readOnly = true, getter = "startingMovementMode", kind = "movement_mode")
    protected String startingMovementMode = "";

    public String startingMovementMode() {
        return startingMovementMode;
    }

    /** Where this mover begins from now on; a mover that has begun stays where it is. */
    public void setStartingMovementMode(String id) {
        this.startingMovementMode = id == null ? "" : id;
    }

    private String startingMode(ModeTable table) {
        return table.get(startingMovementMode) != null ? startingMovementMode : table.startingMode();
    }

    /**
     * One of this mover's modes, by id, to read or to tune — Unreal's {@code UMoverComponent::FindMode_Mutable},
     * public there for the same reason: a mode's authored numbers belong to whoever built the body, and a walking
     * mode's turn generator cannot be chosen by anything that cannot reach the mode.
     *
     * <p>{@link #modes} itself stays protected: editing the table directly would skip what adding and removing owe
     * (registering, installing the settings a mode needs, moving a body out of a mode that is going). That is
     * {@link #addMovementMode} and {@link #removeMovementMode}, Unreal's shape too.
     *
     * @return the mode, or null when this mover's {@code buildModes} has none by that id (not an error)
     */
    @Nullable
    public final MovementMode findMode(String modeId) {
        return modes().get(modeId);
    }

    /**
     * Puts a mode on this running mover — Unreal's {@code AddMovementModeFromObject}: a mode already under that id is
     * removed first, and the new one is registered with the rules it brings.
     *
     * <p>Call it on every copy that simulates (server and predicting client), as in Unreal: the end without the mode
     * finds none of that name when the body is sent into it, skips the tick, and the ends disagree from there on.
     *
     * <p>The settings bundles the mode and its rules declare are installed if missing and left alone if present; a
     * refresh from scratch would throw away every authored number.
     *
     * <p>Replacing the mode the body is in exits the old one and enters the new one under the same id. Unreal swaps
     * the object only, so the new mode's first tick runs without activation, which a mode that sets itself up on
     * entry does not survive.
     *
     * @return whether it was added (false only for a mode with a blank id)
     */
    public boolean addMovementMode(MovementMode mode) {
        String id = mode.id();
        if (id == null || id.isEmpty()) {
            return false;
        }
        ModeTable table = modes();
        MovementMode old = table.get(id);
        boolean current = old != null && id.equals(state.modeId);
        if (old != null) {
            if (current) {
                old.onExit(state, id, env);
            }
            unregister(table, id, old);
        }
        List<MoveTransition> alreadyRunning = table.allTransitions();
        table.put(mode);
        liveInputBlocksRead = null;
        for (MovementSettingsType<?> type : mode.sharedSettingsClasses()) {
            settings.install(type);
        }
        mode.onRegistered(id, env);
        for (MoveTransition rule : table.transitionsOf(id)) {
            if (alreadyRunning.contains(rule)) {
                continue; // also on another mode, and registered there
            }
            for (MovementSettingsType<?> type : rule.sharedSettingsClasses()) {
                settings.install(type);
            }
            rule.onRegistered();
        }
        if (current) {
            mode.onEnter(state, id, env);
            markStateDirty();
        }
        return true;
    }

    /**
     * Takes a mode off this running mover and unregisters it — Unreal's {@code RemoveMovementMode}.
     *
     * <p>Removing the mode the body is in exits it properly and puts the body into the table's starting mode (or,
     * when that was the one removed, the first mode left). Unreal leaves that to the caller; here it would leave a
     * body in no mode, which the solver skips: silently frozen.
     *
     * @return whether there was such a mode
     */
    public boolean removeMovementMode(String modeId) {
        ModeTable table = modes();
        MovementMode removing = table.get(modeId);
        if (removing == null) {
            return false;
        }
        liveInputBlocksRead = null;
        boolean current = modeId.equals(state.modeId);
        if (current) {
            // where the body goes is decided without the mode, so it cannot be sent back into it
            String to = startingModeWithout(table, modeId);
            removing.onExit(state, to, env);
            unregister(table, modeId, removing);
            state.modeId = to;
            state.modeRequested = false;
            MovementMode entering = table.get(to);
            if (entering != null) {
                entering.onEnter(state, modeId, env);
            }
            markStateDirty();
        } else {
            unregister(table, modeId, removing);
        }
        return true;
    }

    /**
     * This mover's blackboard — Unreal's {@code GetSimBlackboard} / {@code GetSimBlackboard_Mutable}, one method since
     * Java has no {@code const}. What the modes and moves left for each other; see
     * {@link com.lowdragmc.entitystudio.core.movement.MoverBlackboard}. Local to this copy and forgotten on every
     * correction; a proxy, which does not simulate, has an empty one.
     */
    public final MoverBlackboard simBlackboard() {
        return env.blackboard;
    }

    // ---- how proposals are combined, and the last say over them ----

    /**
     * How this mover combines proposals — Unreal's {@code UMoverComponent::MovementMixer}. Made by
     * {@link #createMovementMixer} when first asked for, as Unreal makes a default one at {@code BeginPlay} when none
     * was set.
     */
    public final MovementMixer movementMixer() {
        if (movementMixer == null) {
            movementMixer = createMovementMixer();
        }
        return movementMixer;
    }

    /**
     * Replaces how this mover combines proposals; Unreal's {@code MovementMixer} is {@code BlueprintReadWrite},
     * "typically set at BeginPlay time".
     *
     * <p>Call it on every copy that simulates, as {@link #addMovementMode}: two ends mixing by different rules arrive
     * at different bodies, and the correction is the only symptom. A subclass that always wants its own mixer
     * overrides {@link #createMovementMixer}, which both ends run.
     */
    public void setMovementMixer(MovementMixer mixer) {
        this.movementMixer = Objects.requireNonNull(mixer, "mixer");
    }

    /** The mixer this kind of mover starts with: Unreal's default {@code UMovementMixer}. A subclass returns its own. */
    protected MovementMixer createMovementMixer() {
        return new MovementMixer();
    }

    @Nullable
    private transient MovementMixer movementMixer;

    /**
     * Gives something the last say over each slice's proposal — Unreal's {@code BindProcessGeneratedMovement}. One at
     * a time, as there: binding again replaces it.
     *
     * <p>Runs inside the simulation (see {@link com.lowdragmc.entitystudio.core.movement.ProcessGeneratedMovement} for
     * what that asks of it), so bind it on every copy that simulates, like the mixer.
     */
    public void bindProcessGeneratedMovement(ProcessGeneratedMovement process) {
        this.processGeneratedMovement = Objects.requireNonNull(process, "process");
    }

    /** Unreal's {@code UnbindProcessGeneratedMovement}. */
    public void unbindProcessGeneratedMovement() {
        this.processGeneratedMovement = null;
    }

    @Nullable
    private transient ProcessGeneratedMovement processGeneratedMovement;

    /** The starting mode as it will be once {@code leaving} is gone. */
    private String startingModeWithout(ModeTable table, String leaving) {
        String starting = startingMode(table);
        if (!starting.equals(leaving)) {
            return starting;
        }
        for (String id : table.ids()) {
            if (!id.equals(leaving)) {
                return id;
            }
        }
        return MovementModes.NONE;
    }

    /**
     * Off the table and told so, with every rule that can no longer run ({@link ModeTable#allTransitions()} is the
     * definition of registered). A rule added for the id stays for the next mode under it and is registered again
     * then; a rule also on another mode still runs there and is not told.
     */
    private void unregister(ModeTable table, String modeId, MovementMode mode) {
        List<MoveTransition> itsRules = List.copyOf(table.transitionsOf(modeId));
        table.remove(modeId);
        List<MoveTransition> stillRunning = table.allTransitions();
        for (MoveTransition rule : itsRules) {
            if (!stillRunning.contains(rule)) {
                rule.onUnregistered();
            }
        }
        mode.onUnregistered(env);
    }

    /**
     * The same, cast — Unreal's typed {@code FindMode_Mutable<ModeT>}.
     *
     * @return the mode, or null when there is none by that id or it is not of that type. One answer on purpose: a
     *         caller that wanted a {@code WalkingMode} and found something else has nothing to tune either way, and a
     *         class cast exception from inside a prefab builder says less than a null.
     */
    @Nullable
    public final <T extends MovementMode> T findMode(String modeId, Class<T> type) {
        MovementMode mode = findMode(modeId);
        return type.isInstance(mode) ? type.cast(mode) : null;
    }

    // ---- velocity ----

    @Override
    public Vector3f velocity(Vector3f dest) {
        return dest.set(state.velocity);
    }

    /**
     * How fast the body is moving, blocks per second, world space. The movement's own number, the one its modes and
     * blueprints go by — not the entity's motion per tick, which for a driven body is what is left of what the mover
     * wrote. It is the velocity carried into the next tick: on a ladder, the climb speed it was given (4 by default),
     * from which a tick of gravity comes off before the body moves, so it climbs about 2.4 blocks a second.
     *
     * @implNote Unreal's {@code GetVelocity}.
     */
    @ScriptCallable(pure = true, threadSafe = true)
    public Vector3f getVelocity() {
        return velocity(new Vector3f());
    }

    /**
     * How fast the body moves through the world, blocks per second: Get Velocity plus Get Movement Base Velocity. A
     * shot leading a target on a moving deck aims by this. Get Velocity leaves the base out because the walk an
     * animation plays is the body's own.
     *
     * @implNote Unreal's {@code GetVelocity} leaves the base out too.
     */
    @ScriptCallable(
            pure = true,
            keywords = {"velocity with base", "absolute velocity", "platform"})
    public Vector3f getWorldVelocity() {
        return movementBaseVelocity(new Vector3f()).add(state.velocity);
    }

    // ---- what the body stands on (doc 58) ----

    /**
     * What the body stands on and is carried by: a boat, a lift, a rigid body's deck, a shulker. None on the ground
     * and in the air. A body that jumped off a deck has none until it lands, even though it is still measured against
     * the deck so the two ends agree where it is. The Based Movement functions ask about it.
     *
     * @implNote Unreal's {@code GetMovementBase}, which has none after a jump off until landing too.
     */
    @Nullable
    @ScriptCallable(
            pure = true,
            keywords = {"platform", "standing on", "base", "floor"})
    public MovementBase getMovementBase() {
        return state.isCarriedByBase() ? state.liveMovementBase() : null;
    }

    /**
     * Which part of its base the body stands on. -1 for the whole of it, and with no base. The parts are the rigid
     * bodies of an entity's prefab other than its root object's, which counts as the whole; the number tells them
     * apart and means nothing more.
     *
     * @implNote Unreal's {@code GetMovementBaseBoneName}. The mount's index and the body's index in that tree
     * ({@code MineBox3DBodyKind.childBodyIndex}).
     */
    @ScriptCallable(pure = true, threadSafe = true)
    public int getMovementBasePart() {
        return state.isCarriedByBase() ? state.movementBasePart() : BaseRef.NO_PART;
    }

    /**
     * How fast the base moves where the body stands, blocks per second, world space; zero with no base. Its turn is
     * included: a body near the rim of a turntable reads the rim's speed. It is what the body takes with it when it
     * jumps off.
     */
    // titled apart from the library's Get Movement Base Velocity, which is the base's origin and not where the body is
    @ScriptCallable(
            pure = true,
            displayName = "Get Movement Base Velocity At Body",
            keywords = {"platform speed", "base speed"})
    public Vector3f getMovementBaseVelocity() {
        return movementBaseVelocity(new Vector3f());
    }

    /** {@link #getMovementBaseVelocity} into {@code dest}. */
    public Vector3f movementBaseVelocity(Vector3f dest) {
        MovementBase base = getMovementBase();
        Entity entity = hostEntity();
        if (base == null || entity == null || !base.isValidBase()) {
            return dest.zero();
        }
        if (base.velocityAt(entity.getX(), entity.getY(), entity.getZ(), baseVelocityRead)) {
            return dest.set((float) baseVelocityRead.x, (float) baseVelocityRead.y, (float) baseVelocityRead.z);
        }
        return dest.set(liveBaseVelocity); // a kind that cannot tell: the last tick's carry over its length
    }

    private final Vector3d baseVelocityRead = new Vector3d();

    /**
     * Which way, and how hard, the body was last asked to move: world space, and never longer than 1, so half a stick
     * is half. What a walk starts on before the body has any speed, and stops on while it still has plenty. Only the
     * copy that simulates the body has one — the player's own, the server's, which has it a round trip after the
     * player's keys did; a body watched from another client answers zero.
     *
     * For animation, which has to look the same on every client, read Get Movement Intent.
     *
     * @implNote Unreal's {@code GetLastInputVector}; a simulated proxy's last input is zero in Unreal too.
     */
    @ScriptCallable(
            pure = true,
            threadSafe = true,
            keywords = {"requested move", "input vector"})
    public Vector3f getLastInputVector() {
        return requestedMove(new Vector3f());
    }

    /**
     * Which way, and how hard, the body is being asked to move right now: world space, never longer than 1. On the
     * client whose keys steer it, this frame's push, before any tick has taken it — what a move started by a key
     * pressed in the same frame goes by, a dodge toward the direction held with it. Nothing while its walk is locked.
     * Anywhere else, the last input (Get Last Input Vector) — on the server, a round trip behind the keys. A move
     * predicted on both ends that needs the direction reads it on the client and sends it to the server as target
     * data, rather than reading it again there.
     *
     * @implNote Unreal's {@code GetPendingMovementInputVector}, which a locked input ({@code IsMoveInputIgnored}) adds
     *     nothing to either. Its pending vector ({@code ControlInputVector}) is filled only where input handlers run,
     *     the owning client; a server's copy of a remote player has none, and a predicted ability that needs the
     *     direction there gets it as replicated target data.
     */
    @ScriptCallable(
            pure = true,
            keywords = {"pending input", "input this frame", "movement keys"})
    public Vector3f getPendingInputVector() {
        Vector3f out = new Vector3f();
        List<InputProducerComponent> found = producers();
        for (int i = 0; i < found.size(); i++) {
            if (found.get(i).pendingPush(out, inputLocks)) {
                return out;
            }
        }
        return requestedMove(out);
    }

    /**
     * Which way the body is trying to go: world space, length 0 to 1, the intent its movement mode settled on this
     * tick. It is kept in the replicated state, so every client has it, a
     * body watched from another player's client included. That makes it the one an animation graph reads for "is
     * it trying to move": full while the body walks into a wall with no speed at all, zero while a platform or a
     * knockback carries it along with plenty.
     *
     * @implNote Unreal Mover's {@code GetMovementIntent}. Unreal lerps it between states on a simulated proxy; a
     * watcher here takes each tick's value as it comes.
     */
    @ScriptCallable(
            pure = true,
            threadSafe = true,
            keywords = {"movement intent", "move direction intent", "acceleration", "should move"})
    public Vector3f getMovementIntent() {
        return movementIntent(new Vector3f());
    }

    /**
     * The movement mode the body is in; empty before it has one.
     *
     * @implNote Unreal's {@code GetMovementModeName}.
     */
    @ScriptCallable(pure = true, threadSafe = true)
    @ScriptPin(kind = "movement_mode")
    public String getMovementModeName() {
        String mode = modeId();
        return mode == null ? "" : mode;
    }

    /**
     * Whether the body is in the movement mode named — the mode, not a tag: a state machine keyed on "in the air"
     * reads Is Falling or Has Gameplay Tag instead, so a mode added later carries on working.
     *
     * @param mode the mode's id
     */
    @ScriptCallable(pure = true, threadSafe = true)
    public boolean isMovementMode(
            @ScriptPin(kind = "movement_mode", defaultValue = MovementModes.WALKING) String mode) {
        String now = modeId();
        return now != null && now.equals(mode);
    }

    /**
     * How fast the body moves along its ground, blocks per second — the speed a walk or a run is picked by: its
     * velocity with the part along its up left out, the body's own up rather than the world's.
     *
     * @implNote Unreal's {@code VSizeXY(Velocity)}, taken across the body's own up.
     */
    @ScriptCallable(
            pure = true,
            threadSafe = true,
            keywords = {"speed", "horizontal speed", "vsize xy"})
    public float getGroundSpeed() {
        return horizontalSpeed();
    }

    /**
     * The fastest the body's mode lets it go right now, blocks per second: the mode's own top speed, the walk's for a
     * mode that sets none; zero for a mover with no character movement settings.
     *
     * @implNote Unreal's {@code GetMaxSpeed}.
     */
    @ScriptCallable(pure = true, threadSafe = true)
    public float getMaxSpeed() {
        return maxSpeed();
    }

    /**
     * Which way the body faces, degrees, an entity's yaw: 0 south, 90 west. An object's rotation counts its yaw from
     * north.
     *
     * @implNote Unreal's {@code GetActorRotation().Yaw}.
     */
    @ScriptCallable(
            pure = true,
            threadSafe = true,
            keywords = {"facing", "body yaw", "actor rotation"})
    public float getActorYaw() {
        return yaw();
    }

    /**
     * How far the body is tipped nose-up or down, degrees, positive nose-down, as Minecraft measures it.
     *
     * @implNote The opposite sign of Unreal's {@code GetActorRotation().Pitch}.
     */
    @ScriptCallable(pure = true, threadSafe = true, keywords = "actor rotation")
    public float getActorPitch() {
        return pitch();
    }

    /**
     * How far the body is rolled, degrees, positive right side down.
     *
     * @implNote Unreal's {@code GetActorRotation().Roll}.
     */
    @ScriptCallable(pure = true, threadSafe = true, keywords = "actor rotation")
    public float getActorRoll() {
        return roll();
    }

    /**
     * How fast the body is turning, degrees per second, as (pitch, yaw, roll): the turn the last tick did, not the one
     * anything asked for. The yaw is positive turning right, Minecraft's yaw growing; a body turning on the spot is one
     * whose speed is nothing and whose yaw rate is not.
     *
     * <p>These are the rates of the three angles, not a turn about one axis: the yaw rate is {@code Y}, and {@code Z}
     * is the roll's.
     *
     * <p>On a client's copy of a body somebody else moves, it is blended between two of the server's frames as the
     * body is drawn — the last frame's rate to this one's — so the rate does not step at each tick under a body drawn
     * turning smoothly.
     *
     * @implNote Unreal's {@code GetAngularVelocityDegreesFromSyncState}. Unlike Unreal's world-space axis, these are
     * the rates of the three angles: a graph written from Unreal's reads the yaw at {@code .Y}, not {@code .Z}. For a
     * body that stays upright the yaw rate is the same number either way. The blend on a watched body is as Unreal's
     * interpolated sync state's.
     */
    @ScriptCallable(
            pure = true,
            threadSafe = true,
            keywords = {"turn rate", "turning", "spin", "rotation speed"})
    public Vector3f getAngularVelocityDegrees() {
        if (isInterpolating()) {
            return new Vector3f(drawnAngularVelocityFrom).lerp(state.angularVelocityDegrees, FrameTime.partialTicks());
        }
        return new Vector3f(state.angularVelocityDegrees);
    }

    /** The rate the frame before the drawn one had — see {@link #getAngularVelocityDegrees}. */
    private final Vector3f drawnAngularVelocityFrom = new Vector3f();

    /**
     * Where the body is being told to look, as an entity's yaw in degrees (0 south, 90 west) — the facing itself until
     * anything steers it, so an aim offset worked out from the two is zero on a body nobody aims.
     *
     * @implNote Unreal's {@code GetBaseAimRotation().Yaw}, which is the controller's rotation when there is one and
     * the actor's otherwise.
     */
    @ScriptCallable(
            pure = true,
            threadSafe = true,
            keywords = {"aim", "look", "control rotation", "base aim rotation"})
    public float getControlYaw() {
        return controlYaw();
    }

    /**
     * Where the body is being told to look, pitch, degrees, positive down, as Minecraft measures it; the body's own
     * pitch until anything steers it.
     *
     * @implNote The opposite sign of Unreal's {@code GetBaseAimRotation().Pitch}.
     */
    @ScriptCallable(
            pure = true,
            threadSafe = true,
            keywords = {"aim", "look", "control rotation", "base aim rotation"})
    public float getControlPitch() {
        return controlPitch();
    }

    /**
     * See {@link MovementView#requestedMove}. The push the last simulated tick was given ({@code MoveInput.intent},
     * world space).
     *
     * <p>Clamped here because {@code intent} is an accumulator and is not: the character block clamps forward and
     * strafe to ±1 independently (W+D is √2 long) and {@code addInputVector} adds world pushes on top. The solver's
     * clamp never writes back, so a graph reading it raw would get 1.41 for a stick deflection and blend toward a run
     * while the body walked diagonally.
     *
     * <p>Clamped to length 1, not normalised, as Unreal's {@code ScaleInputAcceleration} clamps the same vector
     * ({@code GetClampedToMaxSize(1.f)}): half a stick still means half speed.
     */
    @Override
    public Vector3f requestedMove(Vector3f dest) {
        MovementUtils.clampIntent(pending.intent, dest);
        return dest;
    }

    /** See {@link MovementView#movementIntent} — {@link MoveState#moveDirectionIntent}, as it was replicated. */
    @Override
    public Vector3f movementIntent(Vector3f dest) {
        return dest.set(state.moveDirectionIntent);
    }

    /**
     * Gives the body this velocity, in blocks per second, in the level, replacing the one it has.
     *
     * <p>Predicted and replayed: it is queued as an {@link ApplyVelocityEffect} ({@link #queueInstantEffect}), so it
     * takes effect on the next tick this body simulates, not at once, and the client steering the body applies it
     * again when a correction replays that tick. A proxy refuses it, as it refuses every instant effect. For an
     * additive push or a forced mode, queue the effect yourself.
     *
     * @implNote Not written straight into the state: no replay reproduces that, so in multiplayer the next correction
     * dropped it and pulled the body back.
     */
    public void setVelocity(float x, float y, float z) {
        queueInstantEffect(ApplyVelocityEffect.of(x, y, z));
    }

    /**
     * Starts a layered move: a knockback, an explosion, a dash, a montage's root motion.
     *
     * <p>Not an impulse added to {@link MoveState#velocity}: a replayed tick is reproduced from a snapshot, a
     * {@code MoveInput} and the world, and such an impulse is in none of them, so the first correction after a shove
     * dropped it. A layered move lives in the state, so it is snapshotted, restored and re-run. See
     * {@link com.lowdragmc.entitystudio.core.movement.layered.LayeredMove}.
     *
     * <p>Server side for anything gameplay cares about: a move started only on a predicting client is a guess the
     * server never made, and the next correction removes it. The server's copy replicates it to everyone. So a client
     * refuses one queued between its ticks, and says so once; one queued from inside its simulation (a pre-simulation
     * hook, a mode change) is the simulation's, on every copy that runs it, and is taken.
     *
     * @return false when the group was full and the move was refused — see {@code LayeredMoveGroup.MAX_MOVES} — or
     *         on a client outside the simulation
     */
    @Override
    public boolean queueLayeredMove(LayeredMove move) {
        return !refusedOutsideTheSimulation("queueLayeredMove") && addLayeredMove(move);
    }

    private boolean addLayeredMove(LayeredMove move) {
        boolean added = state.layered.add(move);
        if (added) {
            markStateDirty();
        }
        return added;
    }

    /**
     * Ends every layered move of a kind. The server's call, as queueing one is: a client refuses one between its ticks
     * ({@link #queueLayeredMove}), as it does each cancel below.
     */
    @Override
    public boolean cancelLayeredMoves(LayeredMoveType<?> type) {
        if (refusedOutsideTheSimulation("cancelLayeredMoves")) {
            return false;
        }
        boolean removed = state.layered.cancel(type);
        if (removed) {
            markStateDirty();
        }
        return removed;
    }

    /**
     * Ends one layered move, if that exact move is still running — see
     * {@link com.lowdragmc.entitystudio.core.movement.layered.LayeredMoveGroup#cancel(com.lowdragmc.entitystudio.core.movement.layered.LayeredMove)}.
     */
    @Override
    public boolean cancelLayeredMove(@Nullable LayeredMove move) {
        if (refusedOutsideTheSimulation("cancelLayeredMove")) {
            return false;
        }
        boolean removed = state.layered.cancel(move);
        if (removed) {
            markStateDirty();
        }
        return removed;
    }

    /**
     * Ends every layered move at once, a montage's own travel included, on purpose: a parry that interrupts a
     * knock-up also interrupts the lunge carrying the body, and a cancel that spared some kinds would not cancel. To
     * end one kind use {@link #cancelLayeredMoves}; to end the exact move started, {@link #cancelLayeredMove}.
     */
    public boolean clearLayeredMoves() {
        if (refusedOutsideTheSimulation("clearLayeredMoves")) {
            return false;
        }
        boolean cleared = state.layered.cancelAll();
        if (cleared) {
            markStateDirty();
        }
        return cleared;
    }

    /**
     * Ends every push the body is under — every layered move, a montage's own travel included: a parry that cancels
     * a knock-up, a cleanse, a landing that cuts a dash short. A cancel that spared some kinds would not be one; to
     * end only some, tag them and Cancel Features With Tag. The server's call, since what it ends is in the state
     * the server sends. A client's run does nothing and says so once in the log.
     *
     * @return how many were ended
     * @implNote Not in Unreal, where tagging is the only way.
     */
    @ScriptCallable(name = "cancelMovementEffects")
    public int cancelMovementEffectsFrom(ScriptContext run) {
        return refusedInAClientRun(run, "Cancel Movement Effects") ? 0 : cancelMovementEffects();
    }

    /**
     * Ends every push the body is under — see {@link #cancelMovementEffectsFrom}. A client refuses it between its
     * ticks, as {@link #clearLayeredMoves} does.
     *
     * @return how many were ended
     */
    public int cancelMovementEffects() {
        if (refusedOutsideTheSimulation("cancelMovementEffects")) {
            return 0;
        }
        int ended = state.layered.size();
        clearLayeredMoves();
        return ended;
    }

    /**
     * Asks the request stream to carry a montage's travel: the predicting owner's way of queueing a
     * {@link MontageRootMotionMove} so the server queues it when it simulates the same request, not ticks later when
     * the montage's RPC arrives (see {@link MontageMoveIntentBlock} for the correction that skew produced). Taken by
     * the next {@link #gatherInput}, put on that tick's request, and honoured by {@link #solve} on both ends and on
     * every replay.
     *
     * <p>A START from here names no play, and a server refuses a START under no key; pass the play's prediction key
     * through the overload that takes one. A CANCEL needs none, unless it should win over a START of the same play
     * asked for before the same gather.
     *
     * @param op {@link MontageMoveIntentBlock#START} or {@link MontageMoveIntentBlock#CANCEL}
     * @return false when this mover has no request stream to ride (not the predicting copy, or nothing on its tree
     *         produces input); the caller then queues the move itself, as an authority does
     */
    public boolean requestMontageMove(int op, String montageRef, float startPosition, float playRate) {
        return requestMontageMove(op, montageRef, startPosition, playRate, 0f);
    }

    /**
     * The same, with the blend-out a CANCEL should let the travel fade over — see
     * {@link MontageMoveIntentBlock#fadeOut}.
     */
    public boolean requestMontageMove(int op, String montageRef, float startPosition, float playRate, float fadeOut) {
        return requestMontageMove(op, montageRef, startPosition, playRate, fadeOut, 0);
    }

    /**
     * The same, naming the play a START belongs to by its prediction key. The server checks the START against its
     * own play under that key and accepts nothing the play does not bear out ({@link MontageClaims}); a START under
     * no key is refused. A CANCEL's key says which play was cut: one for the play a START this tick re-anchors
     * overrides that START, and any other CANCEL gives way to it.
     */
    public boolean requestMontageMove(
            int op, String montageRef, float startPosition, float playRate, float fadeOut, int predictionKey) {
        return requestMontageMove(
                op, montageRef, startPosition, playRate, fadeOut, predictionKey, RootMotionMix.DEFAULT);
    }

    /**
     * The same, for a play that says how its travel mixes in — see {@link RootMotionMix}. A CANCEL
     * ignores it.
     */
    public boolean requestMontageMove(
            int op,
            String montageRef,
            float startPosition,
            float playRate,
            float fadeOut,
            int predictionKey,
            RootMotionMix mix) {
        if (role != MovementRole.AUTONOMOUS || producers().isEmpty()) {
            return false;
        }
        if (op == MontageMoveIntentBlock.CANCEL) {
            // A START asked for this tick wins whichever order they arrive in: a montage cut short by its cancel
            // window can report its end after the montage that cut it started, and a CANCEL then would wipe the new
            // travel. START already means "replace whatever is running", so dropping the CANCEL loses nothing.
            // Unless the CANCEL is for the very play the START starts or re-anchors (same reference, same key: a
            // section jump then a stop before one gather). Dropped then, the re-anchored travel carried the body
            // back through the blend-out under walking keys. Together they mean a START cut at once: nothing of a
            // montage's carries the body, what the START would have replaced included, so the CANCEL names none.
            if (montageRequested && montageRequest.isStart()) {
                if (predictionKey == 0
                        || predictionKey != montageRequest.predictionKey
                        || !montageRef.equals(montageRequest.montageRef)) {
                    return true;
                }
                montageRequest.cancel("", fadeOut);
            } else {
                montageRequest.cancel(montageRef, fadeOut);
            }
        } else {
            montageRequest.start(montageRef, startPosition, playRate, predictionKey, mix);
        }
        montageRequested = true;
        return true;
    }

    /** What {@link #requestMontageMove} was last asked, until a gather takes it. */
    private final MontageMoveIntentBlock montageRequest = new MontageMoveIntentBlock();

    private boolean montageRequested;

    /**
     * Queues an instant movement effect — Unreal's {@code QueueInstantMovementEffect}, the thing to reach for instead
     * of the {@code addImpulse} neither engine has. Takes effect once, on the next tick this mover simulates.
     *
     * <p>On this copy only; each end queues its own. Unreal's is not networked either (only its Chaos mover networks
     * them). A server runs what its own code queued and never one a client asked for: nothing on a request could
     * carry one. A predicting owner's effect is its prediction, put on the input of its next frame
     * ({@link MoveInput#localEffects}) so a replay applies it again; the server agrees only if its own code queued
     * the same effect for the same frame. One the server decides alone reaches the owner as a correction, or on the
     * same frame with {@link #scheduleInstantEffectAsAuthority}.
     *
     * <p>A proxy answers false and queues nothing: it is drawn from the server's frames, so an effect applied there
     * would be overwritten by the next one.
     *
     * @return whether it was queued
     */
    public boolean queueInstantEffect(InstantMoveEffect effect) {
        if (effect == null) {
            return false;
        }
        if (inPreSimulation) {
            // queued from a pre-simulation hook: this tick's, on every copy that runs it — see
            // onPreSimulationTick
            return preSimulationEffects.add(effect);
        }
        if (role == MovementRole.SIMULATED) {
            return false;
        }
        if (role == MovementRole.AUTONOMOUS && !producers().isEmpty()) {
            return ownEffects.add(effect);
        }
        return pendingInstantEffects.add(effect);
    }

    // ---- scheduled for a later frame ----

    /**
     * Schedules an instant effect for the current frame plus {@link #eventSchedulingMinDelay} — Unreal's
     * {@code ScheduleInstantMovementEffect}.
     *
     * <p>On this copy only, as {@link #queueInstantEffect} and as Unreal's: a client's schedule is its own prediction
     * and a server never runs it. The frame is this copy's (a predicting owner's request numbers, which a server
     * running that owner's requests numbers the same way), so two ends whose own code schedules the same effect for
     * the same frame run it together. For something the server decides alone and the owner should run on the same
     * frame, use {@link #scheduleInstantEffectAsAuthority}.
     *
     * @return false for a proxy, which does not simulate, and when the queue is full
     */
    public boolean scheduleInstantEffect(InstantMoveEffect effect) {
        return effect != null && schedule(effect, null, false);
    }

    /**
     * Schedules a layered move the same way — Unreal's {@code ScheduleLayeredMove}. On this copy only; see
     * {@link #scheduleInstantEffect}.
     */
    public boolean scheduleLayeredMove(LayeredMove move) {
        return move != null && schedule(null, move, false);
    }

    /**
     * Schedules an instant effect the server decided on for the same frame on the server and on the client driving
     * the body — Unreal's {@code Schedule Instant Movement Effect (Authority)} ("far enough in the future for all
     * endpoints to apply it on the same physics frame (no correction)"): a knockback, a launch pad, a teleport.
     *
     * <p>Scheduled here as {@link #scheduleInstantEffect} would, and sent to the driving client, which schedules it
     * for the same frame. {@link #eventSchedulingMinDelay} ahead, it hears of it in time; one that arrives late is
     * put in place by a replay, still without a correction. The cost is the delay, which Unreal says to hide with an
     * anticipation animation. Server to client only.
     *
     * <p>A client that also schedules the same effect itself runs it twice: one end owns an event, and this is for
     * the server's.
     *
     * <p>Not the same frame on a watching client: a proxy does not share a clock with the server, it is shown the
     * server's state as it arrives. Unreal's Chaos mover can put a proxy on the same frame; ours cannot.
     *
     * @return false anywhere but on the authority, and when the queue is full
     */
    public boolean scheduleInstantEffectAsAuthority(InstantMoveEffect effect) {
        return effect != null && schedule(effect, null, true);
    }

    /**
     * Schedules a layered move the server decided on the same way — Unreal's {@code Schedule Layered Move
     * (Authority)}. See {@link #scheduleInstantEffectAsAuthority}.
     */
    public boolean scheduleLayeredMoveAsAuthority(LayeredMove move) {
        return move != null && schedule(null, move, true);
    }

    private boolean schedule(@Nullable InstantMoveEffect effect, @Nullable LayeredMove move, boolean asAuthority) {
        if (role == MovementRole.SIMULATED || (asAuthority && role != MovementRole.AUTHORITY)) {
            return false;
        }
        int delay = schedulingDelayFrames();
        // two numberings that never meet in a client's queue: what a copy schedules for itself counts down from -1,
        // what an authority sends counts up from 1
        long origin = asAuthority ? nextAuthorityOrigin++ : nextLocalOrigin--;
        if (lastSimFrame == NO_FRAME_YET) {
            // no frame to count from yet: pinned by the first one. Nobody can be told which frame that is, so a
            // client driving this body learns of it by the ordinary correction
            return effect != null
                    ? scheduled.scheduleAfter(origin, delay, effect)
                    : scheduled.scheduleAfter(origin, delay, move);
        }
        // Unreal's GetScheduledNetworkTime: the current frame — the last one run — plus the delay
        int frame = lastSimFrame + delay;
        boolean added =
                effect != null ? scheduled.schedule(origin, frame, effect) : scheduled.schedule(origin, frame, move);
        MoveNetwork.Driver driver =
                added && asAuthority && prediction != null ? MoveNetwork.driverOf(hostEntity()) : null;
        if (driver != null) {
            MoveNetwork.sendScheduled(driver, origin, frame, effect, move);
        }
        return added;
    }

    /**
     * How far ahead a scheduled effect or move is put, in seconds — Unreal's
     * {@code GetEventSchedulingMinDelaySeconds} (0.3 by default): "should be greater than the RTT". Shorter and the
     * owner hears of it too late and puts it in place by a replay; longer and it waits longer.
     *
     * <p>On the mover, not the backend where Unreal keeps it: our backends are shared by every mover, and Unreal
     * tunes it per actor anyway ({@code NetworkPhysicsSettingsComponent}).
     */
    @Configurable(name = "es.movement.event_scheduling_min_delay", tips = "es.movement.event_scheduling_min_delay.tips")
    @ConfigNumber(range = {0, 5})
    protected float eventSchedulingMinDelay = 0.3f;

    public float eventSchedulingMinDelay() {
        return eventSchedulingMinDelay;
    }

    public void setEventSchedulingMinDelay(float seconds) {
        this.eventSchedulingMinDelay = Math.max(0f, seconds);
    }

    /**
     * The delay in frames, rounded up so it is never shorter than asked, and at least one: the next frame is the
     * soonest ({@link #queueInstantEffect}).
     */
    private int schedulingDelayFrames() {
        return Math.max(1, (int) Math.ceil(eventSchedulingMinDelay * 20f - 1e-4f));
    }

    /** What is scheduled for a later frame. */
    private final ScheduledMovementQueue scheduled = new ScheduledMovementQueue();
    /** Origins for what this copy schedules for itself — negative, so they never meet an authority's. */
    private long nextLocalOrigin = -1L;
    /** Origins for what this copy schedules as the authority and sends — positive. */
    private long nextAuthorityOrigin = 1L;
    /**
     * The frame the shove felt in a silence of the driver's went on, or {@link #NO_FRAME_YET}, and the frame the body stood
     * on through that silence — see {@link #scheduleForTheDriver}.
     */
    private int silentShoveFrame = NO_FRAME_YET;

    private int silentShoveOn;
    /** Reused lists for what comes due on a frame. */
    private final List<InstantMoveEffect> dueEffects = new ArrayList<>(2);

    private final List<LayeredMove> dueMoves = new ArrayList<>(2);

    /**
     * Puts in what comes due on the tick, before the instant effects: Unreal's order, where a sub-step flushes its
     * queued moves and then applies its instant effects.
     */
    private void runScheduled(MoveInput input) {
        dueEffects.clear();
        dueMoves.clear();
        if (scheduled.isEmpty()) {
            return;
        }
        scheduled.due(input.tick, env.resimulating, dueEffects, dueMoves);
        for (int i = 0; i < dueMoves.size(); i++) {
            state.layered.add(dueMoves.get(i));
        }
        if (!dueMoves.isEmpty()) {
            markStateDirty();
        }
    }

    /** Scheduled by a server for this client's own frames, and not yet put in the queue. */
    private final ConcurrentLinkedQueue<ReceivedSchedule> receivedScheduled = new ConcurrentLinkedQueue<>();

    private record ReceivedSchedule(long origin, int frame, Object item) {}

    /**
     * Called from the network: the server scheduled {@code item} for this body's frame {@code frame}. Put in place on
     * this mover's next predicted tick, not here — see {@link #receiveCorrection}.
     */
    public void receiveScheduled(long origin, int frame, Object item) {
        if (item instanceof InstantMoveEffect || item instanceof LayeredMove) {
            receivedScheduled.add(new ReceivedSchedule(origin, frame, item));
        }
    }

    /**
     * Schedules what the server sent and, for anything whose frame this copy already ran, replays from the earliest
     * such frame so it happens where it belongs. A pending correction does that instead: it rewinds anyway, and its
     * state already has whatever the server ran before the move it names.
     */
    private void applyReceivedScheduled() {
        int earliestLate = Integer.MAX_VALUE;
        ReceivedSchedule received;
        while ((received = receivedScheduled.poll()) != null) {
            boolean added = received.item() instanceof InstantMoveEffect effect
                    ? scheduled.schedule(received.origin(), received.frame(), effect)
                    : scheduled.schedule(received.origin(), received.frame(), (LayeredMove) received.item());
            if (added && lastSimFrame != NO_FRAME_YET && received.frame() <= lastSimFrame) {
                earliestLate = Math.min(earliestLate, received.frame());
            }
        }
        if (earliestLate == Integer.MAX_VALUE || pendingCorrection != null) {
            return;
        }
        Entity entity = hostEntity();
        if (entity == null || !(backend instanceof ReplayBackend replay)) {
            return;
        }
        if (target instanceof PhysicsBodyTarget physical) {
            // its frames are run again with the physics, from the tick the late one went into (doc 61 §3.9)
            long from = replay.physicsTickOf(earliestLate);
            if (from != Long.MIN_VALUE) {
                physical.physics().rewind().requestResimulation(from);
                scheduledReplays++;
            }
            return;
        }
        double wasX = entity.getX();
        double wasY = entity.getY();
        double wasZ = entity.getZ();
        // aged out of the ring: nothing to replay onto, so it runs late on the next frame and the server's
        // correction settles the difference
        if (replay.replayFrom(this, entity, earliestLate)) {
            noteVisualDisplacement(entity, wasX, wasY, wasZ);
            scheduledReplays++;
            scheduledReplayDistance += Math.sqrt((entity.getX() - wasX) * (entity.getX() - wasX)
                    + (entity.getY() - wasY) * (entity.getY() - wasY)
                    + (entity.getZ() - wasZ) * (entity.getZ() - wasZ));
        }
    }

    // ---- gravity and up (doc 43) ----

    /**
     * Overrides this body's gravity, or goes back to the world's — Unreal's {@code SetGravityOverride}; a script calls
     * {@link #setGravityOverrideFrom}. Up follows gravity unless it is overridden too.
     *
     * <p>Takes hold on this copy's next tick (Unreal's at once: its gravity is not simulation state, ours is, see
     * {@code GravityOverrides}), and on this copy only: a body another machine simulates refuses it.
     *
     * @param overrideGravity     true to use Gravity Acceleration, false to go back to the world's
     * @param gravityAcceleration blocks per second squared, the way the body falls
     * @return false for a copy that does not simulate its own movement
     * @implNote Through an instant effect ({@code SetGravityEffect}). A server turning a body a client predicts
     * reaches that client as a correction; {@link #scheduleInstantEffectAsAuthority scheduling} the effect as the
     * authority spares it one.
     */
    public boolean setGravityOverride(boolean overrideGravity, Vector3fc gravityAcceleration) {
        var effect = SetGravityEffect.cleared();
        effect.override = overrideGravity;
        effect.gravity.set(gravityAcceleration);
        return queueInstantEffect(effect);
    }

    /**
     * Overrides this body's gravity, or goes back to the world's. Up follows gravity unless it is overridden too.
     *
     * <p>It takes hold on this copy's next tick, and on this copy only: a body another machine simulates refuses it.
     * Not in answer to a hit this end does not decide, which would turn the body twice; hits are the server's, as the
     * instant-effect nodes treat them.
     *
     * @param overrideGravity     true to use Gravity Acceleration, false to go back to the world's
     * @param gravityAcceleration blocks per second squared, the way the body falls
     * @return false for a copy that does not simulate its own movement, and in answer to another end's hit
     * @implNote Unreal's {@code SetGravityOverride}, which takes hold at once, because its gravity is not simulation
     * state and ours is.
     */
    @ScriptCallable(name = "setGravityOverride")
    public boolean setGravityOverrideFrom(
            boolean overrideGravity,
            @ScriptPin(defaultValue = "0, 0, 0") Vector3fc gravityAcceleration,
            ScriptContext run) {
        return !run.answersAHitDecidedElsewhere() && setGravityOverride(overrideGravity, gravityAcceleration);
    }

    /**
     * Overrides which way is up for this body, or goes back to the up gravity implies — the same way as Set Gravity
     * Override: on this copy, from its next tick. Only up changes, not gravity: gravity still pulls toward the world's
     * down and the body feels only the part of it along its own down, so up turned sideways with gravity left alone
     * leaves the body floating. To stand on a wall, use Set Gravity Override; up follows it.
     *
     * @param overrideUpDirection true to use Up Direction, false to go back to the up gravity implies
     * @param upDirection         which way is up; its length does not matter
     * @return false for a copy that does not simulate its own movement, and in answer to another end's hit
     * @implNote Unreal's {@code SetUpDirectionOverride}.
     */
    @ScriptCallable(name = "setUpDirectionOverride")
    public boolean setUpDirectionOverrideFrom(
            boolean overrideUpDirection,
            @ScriptPin(defaultValue = "0, 1, 0") Vector3fc upDirection,
            ScriptContext run) {
        return !run.answersAHitDecidedElsewhere() && setUpDirectionOverride(overrideUpDirection, upDirection);
    }

    /** {@link #setUpDirectionOverrideFrom}, for Java: no run to answer. */
    public boolean setUpDirectionOverride(boolean overrideUpDirection, Vector3fc upDirection) {
        var effect = SetUpDirectionEffect.cleared();
        effect.override = overrideUpDirection;
        effect.up.set(upDirection);
        return queueInstantEffect(effect);
    }

    /**
     * What this body falls under, blocks per second squared — Unreal's {@code GetGravityAcceleration}: the override,
     * zero included, or the world's pull straight down.
     */
    public Vector3f gravityAcceleration(Vector3f dest) {
        return state.gravity.gravityAcceleration(env.gravity, dest);
    }

    /**
     * What this body falls under, blocks per second squared: the override, zero included, or the world's pull
     * straight down.
     *
     * @implNote Unreal's {@code GetGravityAcceleration}. With exec pins, as Unreal's is
     * ({@code BlueprintPure = false}).
     */
    @ScriptCallable(threadSafe = true)
    public Vector3f getGravityAcceleration() {
        return gravityAcceleration(new Vector3f());
    }

    /** Which way is up for this body — Unreal's {@code GetUpDirection}. Never zero. */
    public Vector3f upDirection(Vector3f dest) {
        return state.gravity.upDirection(dest);
    }

    /**
     * Which way is up for this body; one block long, never zero (a call with no mover to ask answers zero).
     *
     * @implNote Unreal's {@code GetUpDirection}, which answers zero on None too. With exec pins, as Unreal's is
     * ({@code BlueprintPure = false}).
     */
    @ScriptCallable(threadSafe = true)
    public Vector3f getUpDirection() {
        return upDirection(new Vector3f());
    }

    /**
     * The rotation taking the world's up onto this body's — Unreal's {@code GetWorldToGravityTransform}, worked out
     * from the up every time (Unreal's cache of it goes stale; see {@code MovementUtils.worldToGravity}).
     */
    public Quaternionf worldToGravity(Quaternionf dest) {
        return MovementUtils.worldToGravity(upDirection(new Vector3f()), dest);
    }

    /** The inverse — Unreal's {@code GetGravityToWorldTransform}. */
    public Quaternionf gravityToWorld(Quaternionf dest) {
        return worldToGravity(dest).conjugate();
    }

    /**
     * How many times this copy replayed to put a late scheduled effect in place. Diagnostics, as
     * {@link #correctionsApplied} is: a late arrival handled well has no other symptom.
     */
    public int scheduledReplays() {
        return scheduledReplays;
    }

    /** How far those replays moved the body, in total — {@link #correctionDistance}'s for them. */
    public double scheduledReplayDistance() {
        return scheduledReplayDistance;
    }

    private int scheduledReplays;
    private double scheduledReplayDistance;

    /**
     * Queues a movement modifier — Unreal's {@code QueueMovementModifier}. Active from the start of the next tick for
     * its duration.
     *
     * <p>Not kept against a frame, unlike {@link #queueInstantEffect}: an instant effect is an event on one tick, a
     * modifier is state ({@link MoveState#modifiers}), which replicates and rolls back, so a predicting client
     * replays with it because it was in the snapshot. So it is the authority's call; a client's own would be removed
     * by the next correction, and the server decides who is slowed. A client refuses one queued between its ticks, as
     * {@link #queueLayeredMove} does.
     *
     * @return the handle to cancel it with, or {@link MovementModifier#NO_HANDLE} if it was refused: no room, one of the
     *         same kind and tags already on the body (Unreal's one of a kind, which stays as it is), or on a client
     */
    public int queueModifier(MovementModifier modifier) {
        if (refusedOutsideTheSimulation("queueModifier")) {
            return MovementModifier.NO_HANDLE;
        }
        int handle = state.modifiers.queue(modifier);
        if (handle != MovementModifier.NO_HANDLE) {
            markStateDirty();
        }
        return handle;
    }

    /**
     * Changes the terms this body moves under, for a while. A layered move proposes motion and an instant effect
     * writes state once; this scales, caps or gates the numbers the movement mode is about to use, for as long as it
     * lasts. A slow written as a layered move fights the mode instead of scaling it; one written as an instant effect
     * lasts a tick.
     *
     * <p>The kind is picked on the node, searched, and its own settings are the pins, so a kind another mod registers
     * is reachable too.
     *
     * <p>The server's call: it decides who is slowed, and a client's own would be removed by the next correction. A
     * client's run does nothing and says so once in the log; a body on a client — one a prefab spawned on that client
     * steers — is refused, and said once.
     *
     * @implNote Unreal's {@code QueueMovementModifier}, the third of Mover's channels. Server-only is stricter than
     * Unreal's, where any end may queue one. The pins are the kind's {@code @ScriptProperty} fields
     * ({@code KindExpansion}).
     *
     * @param movementModifier the kind and its settings
     * @param duration         seconds; negative lasts until something cancels it, zero applies for exactly one tick
     * @return the handle to cancel it with; none when no kind was picked, on a client, or when one of the same kind
     *         and tags is already on the body, which stays as it is
     */
    @ScriptCallable(name = "queueMovementModifier")
    public int queueMovementModifierFrom(
            @Nullable MovementModifier movementModifier,
            @ScriptPin(defaultValue = "-1") float duration,
            ScriptContext run) {
        if (refusedInAClientRun(run, "Queue Movement Modifier")) {
            return MovementModifier.NO_HANDLE;
        }
        if (movementModifier == null) {
            WarnOnce.warn(
                    "queue-modifier-kind",
                    "Queue Movement Modifier has no kind picked, or names one nothing "
                            + "here registered, so it did nothing.");
            return MovementModifier.NO_HANDLE;
        }
        if (refusedOnAClient(hostEntity(), "Queue Movement Modifier")) {
            return MovementModifier.NO_HANDLE;
        }
        movementModifier.duration = duration;
        return queueModifier(movementModifier);
    }

    /**
     * Whether {@code run} is a client's, said once. Not {@code ScriptSide.AUTHORITY_ONLY}, which skips a client's
     * call without a word: wired off an Input Action entry, which only the client runs, the move was queued nowhere
     * and nothing said why.
     */
    private static boolean refusedInAClientRun(ScriptContext run, String what) {
        if (run.isServer()) {
            return false;
        }
        WarnOnce.warn(
                "movement-node-client-run:" + what,
                "{} ran in a script on a client and did nothing there: it is the server's to do, and the body "
                        + "hears of it from the server. A run only the client has, such as an Input Action entry's, "
                        + "never reaches the server - send the request there first with Call Server RPC.",
                what);
        return true;
    }

    /**
     * Whether a layered move or a modifier would be queued or ended here as one copy's guess, said once: both live in
     * the replicated state, and what a client queued or ended between its ticks is a guess the server never made, which
     * the next correction (on a watched body, the next frame it is shown) undoes. From inside the simulation it follows
     * from the state and the input on every copy that runs it, the server's included.
     */
    private boolean refusedOutsideTheSimulation(String what) {
        Entity body = simulating ? null : hostEntity();
        if (body == null || !body.level().isClientSide()) {
            return false;
        }
        WarnOnce.warn(
                "movement-java-client:" + what,
                "MovementComponent.{} was called on a client, outside the body's simulation, and did nothing: "
                        + "the moves and modifiers a body is under are the server's, and a client's own change to them "
                        + "would be undone by the next correction. Call it on the server, or from a pre-simulation hook "
                        + "to predict it.",
                what);
        return true;
    }

    /**
     * Whether {@code body} is a client's, said once: a layered move or a modifier lives in the replicated movement
     * state, and one a client queued on its own is removed by the next correction.
     */
    private static boolean refusedOnAClient(@Nullable Entity body, String what) {
        if (body == null || !body.level().isClientSide()) {
            return false;
        }
        WarnOnce.warn(
                "movement-node-client:" + what,
                "{} ran on a client and did nothing: what it queues is the "
                        + "server's, and the next correction would remove one a client queued on its own.",
                what);
        return true;
    }

    /**
     * Runs a layered move on a body: a movement graph somebody drew, carrying its own mix mode, priority, duration and
     * finish velocity, or one of the built-in moves; the parameters it declares are the pins.
     *
     * <p>It works on a body with no mover of its own too: a vanilla pig is lent one for the length of the move and has
     * it taken away afterwards. That is what lets a knock-up hang on anything, which vanilla's own movement, pulling the
     * body down every tick, cannot do.
     *
     * <p>The server's call: a move a predicting client started on its own is a guess the server never made, and the
     * next correction is right to remove it. A client's run does nothing and says so once in the log; a body on a
     * client — one a prefab spawned on that client steers — is refused, and said once. Queueing a move that will do
     * nothing is not free either — the body is ours for its duration, its AI and vanilla's knockback suspended — so
     * branch before it rather than queue a silent one.
     *
     * @param run          the run
     * @param body         who to move; unwired, the body the hit this run answers struck, else the script's own
     * @param move         the move, and what its parameters carry
     * @param gameplayTags the tags the move gives the body while it runs — what Cancel Features With Tag ends it by
     * @return whether it started: false on a body nothing can drive, on a client, or for a move this side cannot make
     * @implNote Unreal's {@code Queue Layered Move}, which any end may queue; server-only here is stricter. Unreal's
     * Blueprint move has no tags, so there a move a script queued could never be cancelled by one. The lent mover is
     * {@link TemporaryMovers}'s; vanilla's {@code aiStep} subtracts gravity every tick with no seam to suspend it.
     * The tags are {@code LayeredMove.gameplayTags}.
     */
    @ScriptCallable(keywords = {"knock up", "launch", "dash", "root motion"})
    public static boolean queueLayeredMove(
            ScriptContext run,
            @Nullable Entity body,
            @Nullable LayeredMoveClass move,
            @Nullable GameplayTagContainer gameplayTags) {
        if (refusedInAClientRun(run, "Queue Layered Move")) {
            return false;
        }
        if (move == null) {
            WarnOnce.warn("queue-layered-move-none", "Queue Layered Move has no move picked, so it did nothing.");
            return false;
        }
        Entity moved = body != null ? body : ScriptTargets.bodyOf(run);
        if (moved == null || refusedOnAClient(moved, "Queue Layered Move")) {
            return false;
        }
        LayeredMove made = move.create(moved);
        if (made == null) {
            return false;
        }
        if (gameplayTags != null) {
            made.gameplayTags.addAll(gameplayTags);
        }
        boolean started = TemporaryMovers.start(moved, made);
        if (!started) {
            WarnOnce.warn(
                    "movement-node-no-mover:Queue Layered Move",
                    "Queue Layered Move did nothing to {}: it " + "has no EntityStudio mover and cannot be lent one.",
                    moved.getType().getDescriptionId());
        }
        return started;
    }

    /**
     * Ends the modifier with this handle. The server's call, as queueing one is: it decides who is slowed, and a
     * client's own cancel would be undone by the next correction. A client's run does nothing and says so once in the
     * log.
     *
     * @param modifierHandle what Queue Movement Modifier handed back — on this side: a handle is the machine's that
     *                       made it
     * @return whether one was running or queued; false when it had already ended, which is no mistake
     * @implNote Unreal's {@code CancelModifierFromHandle}.
     */
    @ScriptCallable(name = "cancelModifierFromHandle")
    public boolean cancelModifierFromHandle(int modifierHandle, ScriptContext run) {
        return !refusedInAClientRun(run, "Cancel Modifier From Handle") && cancelModifier(modifierHandle);
    }

    /**
     * Ends the modifier with this handle — see {@link #cancelModifierFromHandle}. A client refuses it between its
     * ticks, as {@link #queueModifier} does.
     */
    public boolean cancelModifier(int modifierHandle) {
        if (refusedOutsideTheSimulation("cancelModifier")) {
            return false;
        }
        boolean cancelled = state.modifiers.cancel(modifierHandle);
        if (cancelled) {
            markStateDirty();
        }
        return cancelled;
    }

    /** Ends every modifier of {@code type}, running or queued. The server's call, as {@link #cancelModifier} is. */
    public boolean cancelModifiers(MovementModifierType<?> type) {
        if (refusedOutsideTheSimulation("cancelModifiers")) {
            return false;
        }
        boolean cancelled = state.modifiers.cancel(type);
        if (cancelled) {
            markStateDirty();
        }
        return cancelled;
    }

    /**
     * Whether the modifier with this handle is running or waiting to. False once it has ended or been cancelled,
     * which is how a caller holding a handle learns its slow wore off.
     *
     * @param modifierHandle what Queue Movement Modifier handed back
     * @implNote Unreal's {@code IsModifierActiveOrQueued}.
     */
    @ScriptCallable(pure = true)
    public boolean isModifierActiveOrQueued(int modifierHandle) {
        return state.modifiers.find(modifierHandle) != null;
    }

    /**
     * A copy of the modifier with this handle, active or queued — Unreal's {@code FindMovementModifier}.
     *
     * <p>A copy, as Unreal's Blueprint form returns. Its C++ form hands back a {@code const} pointer, which Java cannot
     * say; a live object written from outside the simulation is a change no snapshot recorded and no correction can
     * undo. To change a running modifier, cancel it and queue another.
     *
     * @return null when there is none by that handle on this mover
     */
    @Nullable
    public MovementModifier findMovementModifier(int handle) {
        MovementModifier found = state.modifiers.find(handle);
        return found == null ? null : found.copy();
    }

    /**
     * A copy of the first modifier that is a {@code kind}, subclasses included, active before queued — Unreal's
     * {@code FindMovementModifierByType}.
     */
    @Nullable
    public <T extends MovementModifier> T findMovementModifierByType(Class<T> kind) {
        T found = state.modifiers.find(kind);
        return found == null ? null : kind.cast(found.copy());
    }

    /**
     * A copy of the first running layered move that is a {@code kind} — Unreal's {@code FindActiveLayeredMoveByType},
     * which does not look in the queue either. A copy for the reason {@link #findMovementModifier} gives.
     */
    @Nullable
    public <T extends LayeredMove> T findActiveLayeredMoveByType(Class<T> kind) {
        T found = state.layered.findActive(kind);
        return found == null ? null : kind.cast(found.copy());
    }

    /**
     * What a modifier's hooks may reach: this mover's state, and whether the tick is a replay
     * ({@link MoveEnv#resimulating}), asked before doing anything the world would notice twice.
     */
    private MovementModifier.Context modifierContext() {
        if (modifierContext == null) {
            modifierContext = new MovementModifier.Context() {
                @Override
                public MoveState state() {
                    return state;
                }

                @Override
                public boolean resimulating() {
                    return env.resimulating;
                }
            };
        }
        return modifierContext;
    }

    @Nullable
    private MovementModifier.Context modifierContext;

    /**
     * Asks this body to enter a movement mode on its next tick — Unreal's {@code QueueNextMode}.
     *
     * <p>A request, not a lock: the transition rules still run afterwards and may disagree. Queues a
     * {@code ChangeModeEffect}: the instant effect channel is where Unreal says mode changes belong, and it gets
     * prediction and rollback for free.
     *
     * @param reenter run {@code onExit}/{@code onEnter} even if the body is already in that mode
     * @return whether it was queued — false on a proxy, which does not simulate its own movement
     */
    public boolean queueNextMode(String modeId, boolean reenter) {
        return queueInstantEffect(ChangeModeEffect.to(modeId).reentering(reenter));
    }

    public boolean queueNextMode(String modeId) {
        return queueNextMode(modeId, false);
    }

    /**
     * Puts this body in a movement mode on its next tick. A montage that rises is played between two of these:
     * flying before it starts, falling after it ends. A mode entered this way is the game's decision, so flight
     * entered by it stays without creative permission until something asks for another.
     *
     * <p>A request, not a lock: the mode's rules still run afterwards — a body sent to falling while standing on the
     * ground is back in walking a tick later. On whichever end runs it: the server's is the server's, the predicting
     * owner's its prediction, and a copy that does not simulate its body answers no. Not in answer to a hit this end
     * does not decide, which would change the mode twice.
     *
     * @param run             the run
     * @param desiredModeName the mode
     * @param shouldReenter   enter it again even when the body is in it, running its enter again
     * @return whether it was queued
     * @implNote Unreal's {@code QueueNextMode}; the rising montage and running on whichever end are as in Unreal.
     */
    @ScriptCallable(name = "queueNextMode", keywords = "queue next movement mode")
    public boolean queueNextModeFrom(
            ScriptContext run, @ScriptPin(kind = "movement_mode") String desiredModeName, boolean shouldReenter) {
        return desiredModeName != null
                && !desiredModeName.isEmpty()
                && !run.answersAHitDecidedElsewhere()
                && queueNextMode(desiredModeName, shouldReenter);
    }

    /**
     * Writes this body's state once, on its next tick: a teleport, a jump impulse, a velocity, a mode, gravity, up, a
     * sprint, or a kind another mod registers. The kind is picked on the node, searched, and its settings are the
     * pins.
     *
     * <p>There is no separate Add Impulse: an impulse is a velocity queued here, because it has to ride a channel
     * that replays, or the owner predicting it and the server are corrected every time.
     *
     * <p>On whichever end runs it, as {@code Queue Next Mode} is: the server's is the server's, the predicting owner's
     * its prediction, and a copy that does not simulate its body answers no. Not in answer to a hit this end does not
     * decide, which would apply it twice.
     *
     * @param run                   the run
     * @param instantMovementEffect the kind and its settings
     * @return whether it was queued — false with no kind picked, or one nothing here registered
     * @implNote Unreal's {@code Queue Instant Movement Effect}, the second of Mover's channels; Mover has no Add
     * Impulse either.
     */
    @ScriptCallable(
            keywords = {
                "teleport",
                "jump impulse",
                "apply velocity",
                "add impulse",
                "launch character",
                "instant effect"
            })
    public boolean queueInstantMovementEffect(ScriptContext run, @Nullable InstantMoveEffect instantMovementEffect) {
        return pickedEffect(instantMovementEffect, "Queue Instant Movement Effect")
                && !run.answersAHitDecidedElsewhere()
                && queueInstantEffect(instantMovementEffect);
    }

    /**
     * Writes this body's state once, a few frames from now: far enough ahead (Event Scheduling Min Delay) that two
     * ends whose own scripts schedule the same effect run it on the same frame. On this copy only, as Queue Instant
     * Movement Effect is.
     *
     * @param run                   the run
     * @param instantMovementEffect the kind and its settings
     * @return whether it was scheduled — false with no kind picked, for a copy that does not simulate, and when the
     *         queue is full
     * @implNote Unreal's {@code Schedule Instant Movement Effect}.
     */
    @ScriptCallable(keywords = {"teleport", "jump impulse", "apply velocity", "instant effect", "same frame"})
    public boolean scheduleInstantMovementEffect(ScriptContext run, @Nullable InstantMoveEffect instantMovementEffect) {
        return pickedEffect(instantMovementEffect, "Schedule Instant Movement Effect")
                && !run.answersAHitDecidedElsewhere()
                && scheduleInstantEffect(instantMovementEffect);
    }

    /**
     * Writes this body's state once, on the same frame on the server and on the client driving it: a knockback, a
     * launch pad, a teleport the server decided on, without correcting the client predicting the body. The cost is
     * the delay, which an anticipation animation hides. A client's run does nothing and says so once in the log.
     *
     * @param instantMovementEffect the kind and its settings
     * @return whether it was scheduled — false with no kind picked, on a client and when the queue is full
     * @implNote Unreal's {@code Schedule Instant Movement Effect (Authority)}.
     */
    @ScriptCallable(keywords = {"knockback", "launch pad", "teleport", "instant effect", "same frame"})
    public boolean scheduleInstantMovementEffectAsAuthority(
            ScriptContext run, @Nullable InstantMoveEffect instantMovementEffect) {
        return !refusedInAClientRun(run, "Schedule Instant Movement Effect (Authority)")
                && pickedEffect(instantMovementEffect, "Schedule Instant Movement Effect (Authority)")
                && scheduleInstantEffectAsAuthority(instantMovementEffect);
    }

    /** Whether the node picked a kind this side has — said once when it did not. */
    private static boolean pickedEffect(@Nullable InstantMoveEffect effect, String what) {
        if (effect == null) {
            WarnOnce.warn(
                    "instant-effect-kind:" + what,
                    "{} has no kind picked, or names one nothing here " + "registered, so it did nothing.",
                    what);
            return false;
        }
        return true;
    }

    /**
     * What a predicting owner queued for itself, until {@link #consumeInput} puts it on the input of its next frame,
     * where {@code ReplayBackend} records it with the frame.
     */
    private final InstantEffectQueue ownEffects = new InstantEffectQueue();
    /**
     * Every other copy's queue, drained by the next {@link #solve} whatever it simulates: on a server, the next
     * request a client sent, or the body's own tick when nobody drives it.
     */
    private final InstantEffectQueue pendingInstantEffects = new InstantEffectQueue();

    /**
     * Applies whatever this tick carries, before the solver runs.
     *
     * <p>Queued effects come from one of two sources, never both: the input's {@link MoveInput#localEffects} on a
     * predicting owner, which a replay of the frame brings back, and {@link #pendingInstantEffects} everywhere else,
     * which nothing replays.
     *
     * <p>Unreal re-reads the mode after applying, since an effect may have changed it; here {@code MoveSolver.step}
     * reads {@code state.modeId} at the top of its own loop, after this.
     *
     * @return whether an effect put the body in a mode — Unreal's {@code bModeSetFromInstantEffect}, which a layered
     *         move's preferred mode then does not overrule
     */
    private boolean applyInstantEffects(MoveInput input, MoveExecutor executor) {
        boolean any = !input.localEffects.isEmpty();
        boolean suggested = !input.suggestedMovementMode.isEmpty();
        if (!any
                && pendingInstantEffects.isEmpty()
                && preSimulationEffects.isEmpty()
                && !suggested
                && dueEffects.isEmpty()) {
            return false;
        }
        InstantMoveEffect.Context context = instantContext(executor);
        if (suggested
                && MoveSolver.wouldLeave(input.suggestedMovementMode, state, input, env, context.settings(), modes())) {
            // not taken at all: its own rules would send the body straight back, and entering anyway runs an onEnter
            // the body was never allowed — see MoveSolver.wouldLeave
            suggested = false;
        }
        if (suggested) {
            // The request's suggested mode first, on its own: Unreal's OnPreSimulationAdvance queues it before the
            // tick, not re-entering, outside ApplyInstantEffects, so it is not bModeSetFromInstantEffect and a layered
            // move's preferred mode may still overrule it. An effect's own mode change queued after it wins, as the
            // later of two QueueNextMode calls does. The effect queueNextMode rides, so a mode the body lacks is
            // ignored.
            String before = state.modeId;
            boolean wasRequested = state.modeRequested;
            suggestedMode.modeId = input.suggestedMovementMode;
            // A client's suggestion is not a request: the effect marks the mode requested, which a suggestion must
            // never make it (MoveState.modeRequested keeps it out of flight). One it entered is not requested; one it
            // only repeated stays as the body had it.
            state.modeRequested = suggestedMode.apply(state, context) ? false : wasRequested;
            MoveSolver.enterModeAfterWrite(state, modes(), before, false, env, input.tick);
        }
        // remembered so the hooks can be fired below: an effect changes the mode by writing state.modeId, which skips
        // onExit/onEnter — see MoveSolver.enterModeAfterWrite
        String wasMode = state.modeId;
        if (any) {
            // a copy is applied and the input's queue left alone: the input is recorded and replayed, and consuming
            // it here would make the replay of a corrected tick one in which the effect never happened
            scratchInstantEffects.copyFrom(input.localEffects);
            scratchInstantEffects.applyAll(state, context);
        }
        if (!pendingInstantEffects.isEmpty()) {
            pendingInstantEffects.applyAll(state, context);
        }
        // then what this tick's pre-simulation hooks queued (the jump among them), after what was queued before the
        // tick, as they come later in Unreal's one queue
        if (!preSimulationEffects.isEmpty()) {
            preSimulationEffects.applyAll(state, context);
        }
        // and what was scheduled for this frame, after what was queued for it (each a copy, so a replay of this
        // frame applies it afresh — see ScheduledMovementQueue.due)
        for (int i = 0; i < dueEffects.size(); i++) {
            dueEffects.get(i).apply(state, context);
        }
        // a re-entry is asked for explicitly because the before/after comparison cannot see it
        boolean modeSet = reenterModeRequested || !wasMode.equals(state.modeId);
        MoveSolver.enterModeAfterWrite(state, modes(), wasMode, reenterModeRequested, env, input.tick);
        reenterModeRequested = false;
        markStateDirty();
        return modeSet;
    }

    /** Set by {@code InstantMoveEffect.Context.reenterMode} for the duration of one apply pass. */
    private boolean reenterModeRequested;

    /** Set by {@code InstantMoveEffect.Context.teleportTo}: this tick's instant effects moved the body. */
    private boolean teleported;
    /** How many times a teleport effect has moved the body — what a Rigid Body node tells a jump by (doc 56 §18) */
    private int teleports;

    /** How many times an instant effect has teleported the body on this side, ever: a change is a jump. */
    public int teleports() {
        return teleports;
    }

    /**
     * Put somewhere else by the editor (doc 63): the Game view's gizmo moving or turning a body in a simulation, as
     * Unreal's editor moves an actor in a session: there, facing so, and still, at once. What a
     * {@link com.lowdragmc.entitystudio.core.movement.instant.TeleportEffect} with a facing does, but on this copy
     * without waiting for a tick (a frozen world has none) and exactly where told. A proxy shows it until the server's
     * next frame. The pitch is the state's, as the facing is; a controller's look, where set, still has the last word.
     */
    public void placeNow(double x, double y, double z, float yaw, float pitch) {
        Entity entity = hostEntity();
        if (entity == null) {
            return;
        }
        if (target != null) {
            target.teleportTo(x, y, z);
        } else {
            entity.setPos(x, y, z);
        }
        // the state's facing, which the drawing reads and the next tick writes back over the body's
        state.yaw = yaw;
        renderYawO = yaw;
        state.pitch = pitch;
        renderPitchO = pitch;
        if (!hasBegunPlay()) {
            pitchStandingBy = pitch;
        }
        state.velocity.set(0f, 0f, 0f);
        // on nothing, as a teleport leaves it: what it stood on would carry it on the next tick
        env.blackboard.invalidate(CommonBlackboard.LAST_FLOOR_RESULT);
        state.setMovementBase(null);
        env.baseCarry.zero();
        env.baseVelocity.zero();
        env.baseCarryYaw = 0f;
        // a jump, to a Rigid Body node, as a teleport effect's is
        teleports++;
        syncLocationFromWorld();
        applyOrientation();
    }

    /**
     * Put somewhere by the server outside the simulation — vanilla's {@code ServerGamePacketListenerImpl.teleport}, what
     * a command, a pearl and a bed put a player through ({@code ServerTeleportMixin}).
     *
     * <p>Stopped along every axis not given relative to where it was: vanilla's own client keeps only those
     * ({@code ClientPacketListener.handleMovePlayer}), and the mover's velocity carried on past the spot it was put on
     * (a body teleported just after a glide slid five blocks on and stopped there). On nothing, as a teleport leaves a
     * body. A client predicting it is told to run its frames since from here ({@link MoveCorrection#teleport}): a
     * reset, not a correction, since nothing it could have known was wrong.
     *
     * <p>The place is one for a body the world's way up. A turned one that would stick in something from there is put as
     * near to where an upright one would stand as it fits: hanging down from the floor it was sent to, it was pushed out
     * of a thin one's underside or side, and fell.
     */
    public void teleportedByTheServer(boolean keepX, boolean keepY, boolean keepZ) {
        Entity entity = hostEntity();
        if (entity == null) {
            return;
        }
        Vector3f up = state.up(new Vector3f());
        if (target != null && !MovementUtils.isWorldUp(up)) {
            target.fitAfterTurn(MovementUtils.WORLD_UP, up);
        }
        state.velocity.set(keepX ? state.velocity.x : 0f, keepY ? state.velocity.y : 0f, keepZ ? state.velocity.z : 0f);
        env.blackboard.invalidate(CommonBlackboard.LAST_FLOOR_RESULT);
        state.setMovementBase(null);
        syncLocationFromWorld();
        teleports++;
        markStateDirty();
        MoveNetwork.sendTeleported(this, entity);
    }

    private final InstantEffectQueue scratchInstantEffects = new InstantEffectQueue();

    /** Reused for the request's suggested mode — see {@link #applyInstantEffects}. */
    private final ChangeModeEffect suggestedMode = new ChangeModeEffect();

    /** The narrow view an effect gets of the world — see {@link InstantMoveEffect.Context}. */
    private InstantMoveEffect.Context instantContext(MoveExecutor executor) {
        if (instantContext == null || instantContextFor != executor) {
            instantContextFor = executor;
            IMovementTarget aimed = executor instanceof IMovementTarget targeted ? targeted : null;
            instantContext = new InstantMoveEffect.Context() {
                @Override
                public boolean teleportTo(double x, double y, double z) {
                    if (aimed == null || !aimed.teleportResolved(x, y, z, state.up(new Vector3f()))) {
                        return false;
                    }
                    // the floor it was standing on is somewhere else now; Unreal's teleport effects forget it too
                    env.blackboard.invalidate(CommonBlackboard.LAST_FLOOR_RESULT);
                    teleported = true;
                    teleports++;
                    return true;
                }

                @Override
                public void teleported(boolean succeeded, Vector3dc from, float fromYaw, Vector3dc to, float toYaw) {
                    MulticastDelegate<MoverEvents.Teleport> told =
                            succeeded ? teleportSucceededDelegate : teleportFailedDelegate;
                    if (!told.isEmpty()) {
                        keepForRound(
                                told,
                                new MoverEvents.Teleport(
                                        MovementComponent.this, new Vector3d(from), fromYaw, new Vector3d(to), toYaw));
                    }
                }

                @Override
                public void fitAfterTurn(Vector3fc was) {
                    if (aimed != null && aimed.fitAfterTurn(was, state.up(new Vector3f()))) {
                        // where the solver starts from, as after a teleport
                        teleported = true;
                    }
                }

                @Override
                public void reenterMode() {
                    reenterModeRequested = true;
                }

                @Override
                public boolean hasMode(String modeId) {
                    return modes().get(modeId) != null;
                }

                @Override
                public MoveEnv env() {
                    return env;
                }

                @Override
                public SharedSettings settings() {
                    return preSimulationSettings();
                }
            };
        }
        return instantContext;
    }

    @Nullable
    private MoveExecutor instantContextFor;

    @Nullable
    private InstantMoveEffect.Context instantContext;

    /**
     * Honours the request's {@link MontageMoveIntentBlock}, before the step that will run the move.
     *
     * <p>Here because it is where every way of simulating a tick converges: the owner's predicted tick, the server's
     * simulation of the owner's request and the owner's re-run of a corrected tick all arrive with the request that
     * tick carried, so all three queue the same move on the same tick. A START replaces the running montage move
     * (cancelling first, so a replay does not stack a second copy on the restored one); a CANCEL ends it.
     */
    private void applyMontageRequest(MoveInput input) {
        MontageMoveIntentBlock request = input.peekIntentBlock(MontageMoveIntentBlock.TYPE);
        if (request == null || request.isEmpty()) {
            return;
        }
        // behind the switch, not merely formatted behind it: resolving the host and stream for a logger nobody
        // turned on would cost every montage decision of every mover
        if (MoveDebug.logCorrections) {
            Entity host = hostEntity();
            ServerPrediction stream = peekPrediction();
            // the seq of the input being simulated, on both ends, so the lines match each other and the uplink's:
            // the server has it on its queue, a predicting client on the input (ReplayBackend stamps input.tick with
            // the seq the uplink sends, on replayed frames too). The most recently gathered seq is a different tick,
            // and no tick at all during a replay.
            MoveDebug.montageEvent(
                    host != null && host.level().isClientSide ? "client ran" : "server ran",
                    stream != null ? stream.lastAppliedSeq() : input.tick,
                    request.op,
                    request.montageRef,
                    request.startPosition);
        }
        // on a server running a client's request, held to the server's own play of the montage first (which montage,
        // how fast, from where: MontageClaims). Never on a replay: a server does not replay, and a client runs its
        // own word.
        float rate = request.playRate;
        RootMotionMix mix = request.mix();
        if (prediction != null && !env.resimulating) {
            if (request.isStart()) {
                rate = montageClaims().admit(request, this::serverPlay);
                if (Float.isNaN(rate)) {
                    // refused: nothing the server plays bears it out, and nothing is ended by it
                    warnRefusedTravel(
                            request.montageRef,
                            request.predictionKey,
                            montageClaims().refusal());
                    return;
                }
                mix = montageClaims().admittedMix();
            } else {
                montageClaims().forget(request.montageRef);
            }
        }
        // a START replaces whatever is running, so it cancels by kind; a CANCEL ends only the montage it names
        // (MontageMoveIntentBlock.cancel(String)), so an exit arriving after the next montage started does not take
        // the newcomer's travel
        boolean changed = request.isStart()
                ? startMontageTravel(request.montageRef, request.startPosition, rate, mix)
                : cancelTravelOf(request.montageRef, request.fadeOut);
        if (changed) {
            markStateDirty();
        }
    }

    /**
     * Replaces whatever montage travel is running with {@code ref}'s, from {@code position} at {@code rate}, mixed in
     * as {@code mix} says.
     */
    private boolean startMontageTravel(String ref, float position, float rate, RootMotionMix mix) {
        boolean changed = state.layered.cancel(MontageRootMotionMove.TYPE);
        var montage = env.assets == null ? null : env.assets.montage(ref);
        if (montage == null) {
            // once, not once a request: the reference is a client's to name, a new one every tick if it likes
            WarnOnce.warn(
                    "montage-travel-unresolved",
                    "montage '{}' was asked to move a body this side cannot resolve "
                            + "it for; its travel is dropped — said for the first such montage only",
                    ref);
            return changed;
        }
        var tree = tree();
        return state.layered.add(MontageRootMotionMove.of(
                        ref, position, rate, montage, tree == null ? 1f : tree.modelToBlocks(), mix))
                | changed;
    }

    /** The server's check on the montage travel a client asks for — see {@link MontageClaims}. */
    private MontageClaims montageClaims() {
        if (montageClaims == null) {
            montageClaims = new MontageClaims();
        }
        return montageClaims;
    }

    @Nullable
    private MontageClaims montageClaims;

    /** Once a server tick, after the client's requests have run: holds a claimed travel to account. */
    private void reviewMontageClaims() {
        if (montageClaims == null) {
            return;
        }
        MontageClaims.Action action = montageClaims.review(this::serverPlay, this::carriesTravelOf);
        if (action == null) {
            return;
        }
        if (action.takeBack()) {
            warnRefusedTravel(action.ref(), action.key(), action.reason());
        }
        boolean changed = action.takeBack()
                ? cancelTravelOf(action.ref())
                : startMontageTravel(
                        action.ref(),
                        travelledAt(action.ref(), action.rate(), action.position()),
                        action.rate(),
                        action.mix());
        if (changed) {
            markStateDirty();
        }
    }

    /**
     * Where the body's travel of {@code ref} has got to, had it gone at {@code rate} from its start: what a re-anchor
     * goes on from, on the travel's own clock ({@code MontageClaims.review} says why). Read off the move, which counts
     * every frame it ran, where the claims count server ticks; {@code otherwise} when the body carries none.
     */
    private float travelledAt(String ref, float rate, float otherwise) {
        var moves = state.layered.moves();
        for (int i = 0; i < moves.size(); i++) {
            if (moves.get(i) instanceof MontageRootMotionMove montage && ref.equals(montage.montageRef)) {
                return montage.startPosition + montage.elapsed * rate;
            }
        }
        return otherwise;
    }

    /**
     * Says why a client's montage travel was not run, once per reason, naming the first montage it happened to.
     * Otherwise all anybody sees is the body pulled back; the usual cause is a script that never hands the server its
     * play's key.
     *
     * <p>Not once per montage: the reference is the client's to name, anew every tick if it likes, and a key made of
     * it would grow a set that never empties.
     */
    private static void warnRefusedTravel(String ref, int key, @Nullable MontageClaims.Refusal reason) {
        if (reason == null) {
            return;
        }
        String said = "montage-travel:" + reason;
        switch (reason) {
            case NO_KEY ->
                WarnOnce.warn(
                        said,
                        "montage '{}' did not move the body on the server: its request "
                                + "carried no prediction key, so there is no play to hold the travel to. Play Montage on "
                                + "the owning client makes one; travel requested from Java has to pass it",
                        ref);
            case UNPROVEN ->
                WarnOnce.warn(
                        said,
                        "montage '{}' did not move the body on the server: its play had "
                                + "not reached the server, and since an earlier travel on this body came to nothing the "
                                + "server runs none on the client's word until one is borne out on arrival",
                        ref);
            case NOT_PLAYED ->
                WarnOnce.warn(
                        said,
                        "montage '{}' travel was taken back on the server: nothing "
                                + "there played it under prediction key {} within {} ticks. A predicted montage has to be "
                                + "played on the server too, under the same key — Play Montage's key into the Server RPC, "
                                + "and the RPC's value into the server's Play Montage prediction key — or its RPC reached "
                                + "the server that long after the request",
                        ref,
                        key,
                        MontageClaims.GRACE_TICKS);
            case OUTLIVED ->
                WarnOnce.warn(
                        said,
                        "montage '{}' travel was taken back on the server: the "
                                + "server's play of it ended and the owner's cancel did not follow within {} ticks",
                        ref,
                        MontageClaims.END_GRACE_TICKS);
        }
    }

    /** This end's own play of {@code ref} under a prediction key, as {@link MontageClaims} holds a claim to it. */
    @Nullable
    private MontageClaims.Play serverPlay(int key, String ref) {
        var player = montagePlayer();
        var play = player == null ? null : player.instanceByPredictionKey(key, ref);
        return play == null
                ? null
                : new MontageClaims.Play(play.assetRef(), play.position(), play.playRate(), play.rootMotionMix());
    }

    /** Whether the body carries {@code ref}'s travel. */
    private boolean carriesTravelOf(String ref) {
        var moves = state.layered.moves();
        for (int i = 0; i < moves.size(); i++) {
            if (moves.get(i) instanceof MontageRootMotionMove montage && ref.equals(montage.montageRef)) {
                return true;
            }
        }
        return false;
    }

    /**
     * How the montage travel clients asked this server mover for fared: borne out by the server's own play, refused
     * outright, and taken back after running. Diagnostics; an honest client's is only ever the first.
     */
    public int montageClaimsConfirmed() {
        return montageClaims == null ? 0 : montageClaims.confirmed();
    }

    public int montageClaimsRejected() {
        return montageClaims == null ? 0 : montageClaims.rejected();
    }

    public int montageClaimsCancelled() {
        return montageClaims == null ? 0 : montageClaims.cancelled();
    }

    /**
     * Ends a named montage's travel here and now, for a caller that could not get its exit onto the request stream:
     * the fallback behind {@link #requestMontageMove}. Needed because {@code MontageRootMotionMove} does not watch the
     * mesh and ends only on an exit that names a tick, so a dropped exit is travel nothing takes back until the asset
     * runs out (say, an owner that stopped being the predicting copy mid-play).
     */
    public boolean cancelMontageTravel(String montageRef) {
        if (!cancelTravelOf(montageRef)) {
            return false;
        }
        markStateDirty();
        return true;
    }

    /**
     * Ends the montage travel {@code ref} names, or all of it when {@code ref} is empty. By reference, not identity:
     * the two ends build their own move objects from the same request, so the name is the only thing both agree on,
     * and it is enough to tell a dodge's travel from an attack's.
     */
    private boolean cancelTravelOf(String ref) {
        return cancelTravelOf(ref, 0f);
    }

    /**
     * The same, letting the travel fade over {@code fade} seconds rather than stopping dead (see
     * {@link MontageRootMotionMove#fadeFrom}); zero stops it dead.
     */
    private boolean cancelTravelOf(String ref, float fade) {
        if (fade > 0f) {
            boolean faded = false;
            var running = state.layered.moves();
            for (int i = 0; i < running.size(); i++) {
                if (running.get(i) instanceof MontageRootMotionMove montage
                        && (ref == null || ref.isEmpty() || ref.equals(montage.montageRef))) {
                    montage.cutAfter(fade);
                    faded = true;
                }
            }
            return faded;
        }
        if (ref == null || ref.isEmpty()) {
            return state.layered.cancel(MontageRootMotionMove.TYPE);
        }
        // one pass over one list: moves() returns a copy whenever anything is queued or cancelled, so cancelling while
        // walking it does not disturb the walk and every match is seen once
        boolean removed = false;
        var moves = state.layered.moves();
        for (int i = moves.size() - 1; i >= 0; i--) {
            if (moves.get(i) instanceof MontageRootMotionMove montage && ref.equals(montage.montageRef)) {
                removed |= state.layered.cancel(moves.get(i));
            }
        }
        return removed;
    }

    public void stopMovementImmediately() {
        state.stop();
    }

    /**
     * {@inheritDoc}
     *
     * <p>Along the body's ground, across its up (doc 43): the world's horizontal while its up is the world's. A body
     * running along a wall is running, not falling.
     */
    @Override
    public float horizontalSpeed() {
        if (!state.gravity.hasUp() && !state.gravity.hasGravity()) {
            return state.horizontalSpeed();
        }
        float along = state.velocity.dot(state.up(new Vector3f()));
        return (float) Math.sqrt(Math.max(0f, state.velocity.lengthSquared() - along * along));
    }

    /** {@inheritDoc} Along the body's up (doc 43). */
    @Override
    public float verticalSpeed() {
        if (!state.gravity.hasUp() && !state.gravity.hasGravity()) {
            return state.velocity.y;
        }
        return state.velocity.dot(state.up(new Vector3f()));
    }

    @Override
    public String modeId() {
        return state.modeId;
    }

    @Override
    public float yaw() {
        return state.yaw;
    }

    @Override
    public float pitch() {
        return state.pitch;
    }

    @Override
    public float roll() {
        return state.roll;
    }

    @Override
    public Quaternionf orientation(Quaternionf dest) {
        return state.orientation(dest);
    }

    /**
     * Last tick's orientation, so a frame between two ticks is drawn part way through the turn: vanilla's
     * {@code yBodyRotO}, which has only the yaw. Captured at the top of {@link #tickMovement} before the backend runs,
     * when {@code LivingEntity.tick} captures its own.
     */
    private float renderYawO;

    private float renderPitchO;
    private float renderRollO;

    /**
     * {@inheritDoc}
     *
     * <p>The angles are measured against the body's up (doc 43), so the drawn body is the angles turned by their
     * frame — {@link #renderGravityFrame}, which eases a change of up rather than cutting to it.
     */
    @Override
    public Quaternionf renderOrientation(float partialTicks, Quaternionf dest) {
        renderLocalOrientation(partialTicks, dest);
        float time = drawClock - 1 + partialTicks;
        if (!drawnFrame.isPlaced()) {
            // never ticked (an editor preview, or before the first tick): nothing to ease, the state's own frame
            return state.gravity.hasUp() || state.gravity.hasGravity()
                    ? dest.premul(state.worldToGravity(new Quaternionf()))
                    : dest;
        }
        if (drawnFrame.isWorldFrame(time)) {
            return dest;
        }
        return dest.premul(drawnFrame.evaluate(time, new Quaternionf()));
    }

    /**
     * {@inheritDoc}
     *
     * <p>Last tick's angles to this tick's, as {@code yBodyRotO} to {@code yBodyRot}.
     */
    @Override
    public Quaternionf renderLocalOrientation(float partialTicks, Quaternionf dest) {
        return Orientation.toQuaternion(
                Mth.rotLerp(partialTicks, renderYawO, state.yaw),
                Mth.rotLerp(partialTicks, renderPitchO, state.pitch),
                Mth.rotLerp(partialTicks, renderRollO, state.roll),
                dest);
    }

    /**
     * {@inheritDoc}
     *
     * <p>On a server the blend is one tick long whatever {@link #upBlendTime} says, so at {@code partialTicks = 1} this
     * is exactly the simulation's frame: where a collider or an attack is on the server must not depend on how long a
     * client takes to draw a flip. On a client everything placed from the drawn body (a bone, an effect's anchor, a
     * dangling chain) goes with the drawing.
     */
    @Override
    public Quaternionf renderGravityFrame(float partialTicks, Quaternionf dest) {
        if (!drawnFrame.isPlaced()) {
            return state.worldToGravity(dest);
        }
        return drawnFrame.evaluate(drawClock - 1 + partialTicks, dest);
    }

    @Override
    public boolean isDrawnUpright(float partialTicks) {
        if (!drawnFrame.isPlaced()) {
            return !state.gravity.hasUp() && !state.gravity.hasGravity();
        }
        return drawnFrame.isWorldFrame(drawClock - 1 + partialTicks);
    }

    // ---- the frame the body is drawn in (doc 43, R9.6) ----

    /**
     * How long a change of up takes to draw, seconds, for a quarter turn or more; a smaller turn takes its share, and
     * never less than one tick. Drawing only: the simulation turned the body on the tick the change landed. Not in
     * Unreal, which does not ease a change of up; the half second is what Minecraft's gravity mods settled on
     * (GravityChanger's {@code rotationTime}).
     */
    @Configurable(name = "es.movement.up_blend_time", tips = "es.movement.up_blend_time.tips")
    @ConfigNumber(range = {0, 5})
    protected float upBlendTime = 0.5f;

    public float upBlendTime() {
        return upBlendTime;
    }

    public void setUpBlendTime(float seconds) {
        this.upBlendTime = Math.max(0f, seconds);
    }

    /** Where the drawing of this body's frame is — see {@link DrawnFrame}. Not state. */
    private final DrawnFrame drawnFrame = new DrawnFrame();
    /** Ticks this mover has run, on this side — {@link #drawnFrame}'s clock. */
    private int drawClock;

    /**
     * Catches the drawing up with the frame the tick left the body in, and tells the entity which frame it stands in
     * ({@link #publishFrame}).
     *
     * <p>A body turned with its up keeps its angles but for a twist about the new up ({@code MoveState.turningWithUp}).
     * The angles it is drawn from ({@link #renderYawO}, vanilla's {@code yBodyRotO}) were captured before the turn, so
     * they take the same twist here, or the body would spin through it on the way to the next tick.
     */
    private void followDrawnFrame(Entity entity) {
        Vector3f up = state.up(new Vector3f());
        boolean turned = !drawnFrame.isPlaced() || !up.equals(drawnFrame.up());
        if (turned) {
            float twist = MovementUtils.twistDegrees(drawnFrame.up(), up, renderYawO);
            float blendTicks = entity.level().isClientSide ? upBlendTime * 20f : 1f;
            if (drawnFrame.follow(up, drawClock, twist, blendTicks) && twist != 0f) {
                renderYawO = Mth.wrapDegrees(renderYawO + twist);
                if (ownsTarget && entity instanceof LivingEntity living) {
                    living.yBodyRotO += twist;
                }
            }
        }
        publishFrame(entity);
        if (turned && ownsTarget) {
            // the box stands along the up (EntityMixin.makeBoundingBox) and is only remade when the body is put
            // somewhere, so put it where it is
            entity.setPos(entity.getX(), entity.getY(), entity.getZ());
        }
    }

    /**
     * Tells the entity it stands in a frame of its own, for vanilla code that asks the entity rather than the mover:
     * where its eyes are, which way it looks, how to draw it ({@code IESEntity.esBodyFrame}). Only a mover that writes
     * this body's angles ({@link #applyOrientation}) says so, and it keeps saying so until the drawing is upright
     * again, which is after the simulation is.
     */
    private void publishFrame(Entity entity) {
        IESEntity body = IESEntity.of(entity);
        // upright for the whole of the window about to be drawn — which starts a tick back
        boolean mine = ownsTarget && !drawnFrame.isWorldFrame(drawClock - 1);
        if (mine) {
            if (body.esBodyFrame() != this) {
                body.esSetBodyFrame(this);
            }
        } else if (body.esBodyFrame() == this) {
            body.esSetBodyFrame(null);
        }
    }

    /**
     * Nothing may go on believing a body is turned by a mover that has stopped: a detached prefab would leave its
     * player drawn on the wall for good.
     */
    @Override
    public void onDisable() {
        super.onDisable();
        tellWatchers(false);
        BasedRiders.untrack(this);
        basedToldKind = BaseRef.NO_KIND;
        forgetUntoldBasedMovement();
        forgetWhatWasComing();
        Entity entity = hostEntity();
        if (entity != null && IESEntity.of(entity).esBodyFrame() == this) {
            IESEntity.of(entity).esSetBodyFrame(null);
        }
        if (target instanceof PhysicsBodyTarget physical) {
            endPhysics(physical);
            // the entity's own again, as it was before the body was made
            target = new EntityMovementTarget(physical.entity());
        }
    }

    /** Drops what was to push the body on a frame still to come, as Unreal's {@code UMovementComponent::Deactivate} does. */
    private void forgetWhatWasComing() {
        haveWrittenVelocity = false;
        ownEffects.clear();
        pendingInstantEffects.clear();
        scheduled.clear();
        receivedScheduled.clear();
        silentShoveFrame = NO_FRAME_YET;
    }

    @Override
    public void onEnable() {
        super.onEnable();
        tellWatchers(true);
    }

    /**
     * Tells the running {@link MoverWatcher}s on this body — every tree on its entity, and its own tree, which a tree
     * not yet on an entity is all of — that this mover started or stopped.
     */
    private void tellWatchers(boolean started) {
        ESObject self = owner();
        if (self == null) {
            return;
        }
        List<MoverWatcher> watchers = new ArrayList<>(1);
        self.root().getComponentsInChildren(MoverWatcher.class, watchers);
        PrefabInstance tree = self.tree();
        ESEntityRuntime entity = tree == null ? null : tree.entity();
        if (entity != null) {
            for (MoverWatcher other : entity.findAll(MoverWatcher.class, new ArrayList<>(1))) {
                if (!watchers.contains(other)) {
                    watchers.add(other);
                }
            }
        }
        for (MoverWatcher watcher : watchers) {
            if (watcher instanceof ESComponent component && !component.isActive()) {
                continue;
            }
            watcher.moversChanged(started ? null : this);
        }
    }

    @Override
    public float renderYaw(float partialTicks) {
        return Mth.rotLerp(partialTicks, renderYawO, state.yaw);
    }

    /**
     * The authored ceiling: what an animation divides its play rate by, so a slowed body's legs go slower rather than
     * keep their pace over less ground. What it moves at is {@link #modifiedMaxSpeed}.
     */
    @Override
    public float maxSpeed() {
        return maxSpeed(settings);
    }

    /**
     * The current mode's ceiling under the settings as the running modifiers leave them — a slow, a haste, a body's
     * {@code es:move_speed}. What navigation moves the body at: Unreal's {@code GetMaxSpeedForNavMovement} reads the
     * shared settings its modifiers change in place. Server thread: the settings it derives into are shared.
     */
    public float modifiedMaxSpeed() {
        return maxSpeed(preSimulationSettings());
    }

    private float maxSpeed(SharedSettings under) {
        var mode = modes().get(state.modeId);
        if (mode != null) {
            return mode.maxSpeed(state, under);
        }
        var character = under.characterMovement();
        return character == null ? 0f : character.maxSpeed;
    }

    /**
     * What this mover tells navigation it does — Unreal's {@code GetMaxSpeedForNavMovement}, plus the rest a voxel
     * world plans with ({@link MovementForNavigation}). Here only {@link #modifiedMaxSpeed}; a mover that knows how it
     * walks, jumps, swims, climbs or flies overrides this. Server thread: it may read the world, as sampling does.
     */
    public MovementForNavigation movementForNavigation() {
        return MovementForNavigation.onlyMoving(modifiedMaxSpeed());
    }

    // ---- intent (Unreal's AddInputVector / ConsumeInputVector) ----

    /**
     * Adds to this tick's intent. World space, not normalised: half a stick is half speed, and the solver clamps the
     * total to 1 so two systems each pushing fully cannot make double speed.
     *
     * <p>Accumulated, not assigned, and cleared on consumption, so several systems can push in one tick without
     * knowing about each other, as Unreal's accumulator allows.
     */
    public void addInputVector(float x, float y, float z) {
        // Unreal gates this call and only this one on the move-input lock (APawn::AddMovementInput:
        // "if (bForce || !IsMoveInputIgnored())"). Flags, orientation and intent blocks are not movement input and
        // are not gated; see ControllerComponent.setIgnoreMoveInput.
        // No bForce: there a forced push goes through this funnel, here a conveyor, wind or knockback is a layered
        // move that never reaches it, so the parameter would only have had a test to call it.
        if (!isMoveInputIgnored()) {
            pendingInput.add(x, y, z);
        }
    }

    public void addInputVector(Vector3fc worldVector) {
        addInputVector(worldVector.x(), worldVector.y(), worldVector.z());
    }

    /**
     * Asks for a velocity this tick rather than a direction, world space, blocks per second — Unreal's
     * {@code SetVelocityInput}; see {@link MoveInputType#VELOCITY}.
     *
     * <p>Assigned, not accumulated: a velocity is the whole answer, and two summed would be one nobody asked for. It
     * replaces any directional push for the tick, and zero means "stop", not "nothing". Gated by the move-input lock
     * like {@link #addInputVector}.
     */
    @Override
    public void setVelocityInput(Vector3fc velocity) {
        if (!isMoveInputIgnored()) {
            pendingVelocityInput.set(velocity);
            pendingIsVelocity = true;
        }
    }

    /**
     * Asks for this body to be put into a movement mode on the tick this input is simulated — Unreal's
     * {@code SuggestedMovementMode} on a request. Empty clears it. From code rather than a producer,
     * {@link #queueNextMode} is the same thing on the instant-effect channel.
     */
    @Override
    public void setSuggestedMovementMode(String modeId) {
        pendingSuggestedMode = modeId == null ? "" : modeId;
    }

    /** The base yaw the request was just turned into world space against, for {@link MoveInput#baseYawApplied}. */
    @Override
    public void baseRelativeApplied(float baseYaw) {
        pendingBaseYawApplied = baseYaw;
    }

    /**
     * Re-reads a base-relative request against the base as it is turned now; Unreal converts at simulation time
     * ({@code GetMoveInput_WorldSpace}). A replay re-runs ticks whose request was turned into world space a round trip
     * ago, and bases are not rewound, so on a turning deck the recorded push would point where the deck pointed then.
     * Live, nothing changes. The recorded input is left re-read, so a second replay of the tick starts from this one.
     */
    private void turnRequestWithBase(MoveInput input) {
        if (Float.isNaN(input.baseYawApplied)) {
            return;
        }
        CharacterIntentBlock asked = input.peekIntentBlock(CharacterIntentBlock.TYPE);
        if (asked == null || !asked.usingMovementBase) {
            return;
        }
        float found = movementBaseYaw(asked.movementBaseKind, asked.movementBaseKey, asked.movementBasePart);
        float now = Float.isNaN(found) ? 0f : found;
        float then = input.baseYawApplied;
        if (now == then) {
            return;
        }
        Vector3f up = upDirection(turnUp);
        Vector3f turned = requestScratch;
        if (input.moveInputType == MoveInputType.VELOCITY) {
            MovementUtils.rotateYaw(MovementUtils.worldToLocal(up, input.intent), now - then);
            MovementUtils.localToWorld(up, input.intent);
        } else if (!asked.isIdle()) {
            // only the request's own push: anything else pushing this tick (a current, a script) was world space
            MovementUtils.rotateYaw(asked.worldPush(turned), then);
            input.intent.sub(MovementUtils.localToWorld(up, turned));
            MovementUtils.rotateYaw(asked.worldPush(turned), now);
            input.intent.add(MovementUtils.localToWorld(up, turned));
        }
        MovementUtils.rotateYaw(MovementUtils.worldToLocal(up, input.orientationIntent), now - then);
        MovementUtils.localToWorld(up, input.orientationIntent);
        input.baseYawApplied = now;
    }

    private final Vector3f requestScratch = new Vector3f();

    /**
     * How far the movement base so named is turned about this body's up, or {@code NaN} when it cannot be found: what
     * a base-relative request is turned into world space against. The body's own base when it is the one named, else
     * the lookup a decoded state's base goes through.
     */
    @Override
    public float movementBaseYaw(int baseKind, long baseKey, int basePart) {
        Entity host = hostEntity();
        if (host == null || baseKind == BaseRef.NO_KIND) {
            return Float.NaN;
        }
        MovementBase base = state.liveMovementBase();
        if (base == null || base.kind() != baseKind || base.key() != baseKey || base.part() != basePart) {
            base = MovementBaseKinds.resolve(host.level(), baseKind, baseKey, basePart);
        }
        if (base == null || !base.isValidBase()) {
            return Float.NaN;
        }
        base.pose(basePosition, baseRotation);
        return MovementUtils.twistYawDegrees(
                baseRotation.x, baseRotation.y, baseRotation.z, baseRotation.w, upDirection(baseUp));
    }

    private final Vector3d basePosition = new Vector3d();
    private final Vector3d baseVelocity = new Vector3d();
    private final Quaterniond baseRotation = new Quaterniond();
    private final Quaterniond baseWasRotation = new Quaterniond();
    private final Vector3f baseUp = new Vector3f();

    /**
     * Whether this body's controller refuses movement input — Unreal's {@code APawn::IsMoveInputIgnored}, term for
     * term. No controller means not ignored: an unpossessed pawn is not a locked one, and a prefab without a
     * controller has to keep walking.
     */
    public boolean isMoveInputIgnored() {
        ControllerComponent controller = controller();
        return controller != null && controller.isMoveInputIgnored();
    }

    /**
     * The controller steering this body, or null — Unreal's {@code GetController}.
     *
     * <p>Not cached, unlike {@link #producers()}, which builds a list. This allocates nothing and the walk prunes on
     * {@code hasComponentsInSubtree}; a cache keyed on the structure epoch would miss a controller switched off or
     * back on, leaving a body locked or unlocked with no outward sign.
     */
    @Nullable
    public ControllerComponent controller() {
        return ControllerComponent.of(ControllerComponent.searchRoot(tree(), owner()));
    }

    // ---- move windows: what a montage's windows hold the body's requests to (doc 57) ----

    /**
     * Which of this body's request fields are held back: jump, crouch, walk, or any field another mod's block declared
     * lockable. An Input Lock Window takes and gives back its own; Java may too, for any span. Applied to every request
     * this body's producers gather, a player's and an AI's alike; see {@link MoveInputLocks} for where it bites.
     */
    public MoveInputLocks inputLocks() {
        return inputLocks;
    }

    /**
     * Holds the body's turning to {@code override} until {@link #popTurnOverride} gives it back. Overrides stack and
     * the last pushed is in force: a window inside another rules for its span, then the outer one's comes back.
     * Applied as requests are gathered, like {@link #inputLocks()}.
     */
    public void pushTurnOverride(TurnOverride override) {
        turnOverrides.add(Objects.requireNonNull(override, "override"));
    }

    /** Gives back {@code override} — the push of that very object, wherever it is in the stack. */
    public void popTurnOverride(TurnOverride override) {
        for (int i = turnOverrides.size() - 1; i >= 0; i--) {
            if (turnOverrides.get(i) == override) {
                turnOverrides.remove(i);
                return;
            }
        }
    }

    /** The turn override in force, or null — the last one pushed. */
    @Nullable
    public TurnOverride turnOverride() {
        return turnOverrides.isEmpty() ? null : turnOverrides.get(turnOverrides.size() - 1);
    }

    /** Something a request to move ends — see {@link #endOnMove}. */
    public interface EndOnMove {

        /** Whether it is still there to end; one that is not is forgotten. */
        boolean live();

        /** Ends it — the request this tick asked to move. */
        void end();
    }

    /**
     * Ends {@code ending} the first tick this body is asked to move: walking out of the tail of a swing, an Input Lock
     * Window's "move ends it after". Asked as requests are gathered, after the locks, so a body whose walk is still
     * held is not asked to move. Forgotten once no longer {@linkplain EndOnMove#live() live}.
     */
    public void endOnMove(EndOnMove ending) {
        endOnMove.removeIf(e -> !e.live());
        endOnMove.add(Objects.requireNonNull(ending, "ending"));
    }

    private void applyMoveWindows() {
        // the facing first, from the request as the producers made it: "the keys steer the swing, but may not walk"
        // is a turn window following the push inside a lock on it, and the lock has to take the push out after
        TurnOverride turn = turnOverride();
        // only on a gather somebody steers: writing the facing mints a request, and a body nobody drives would then
        // apply empty ones (gatherAndApply says why that is not harmless)
        if (turn != null && turn.overrides() && intentBuilder.touched()) {
            CharacterIntentBlock asked = intentBuilder.peekCharacter();
            float baseYaw = 0f;
            if (asked != null && asked.usingMovementBase) {
                float found = movementBaseYaw(asked.movementBaseKind, asked.movementBaseKey, asked.movementBasePart);
                baseYaw = Float.isNaN(found) ? 0f : found;
            }
            turn.applyTo(
                    intentBuilder,
                    turn.facesWarpTarget() ? towardWarpTarget(turn.warpTarget()) : null,
                    baseYaw,
                    turnScratch);
            List<InputProducerComponent> found = producers();
            for (int i = 0; i < found.size(); i++) {
                found.get(i).onOrientationOverridden();
            }
        }
        if (!inputLocks.isEmpty()) {
            inputLocks.clearLockedIn(intentBuilder);
        }
        // after the locks: a body whose walk is still held is not asked to move
        if (!endOnMove.isEmpty()) {
            CharacterIntentBlock asked = intentBuilder.peekCharacter();
            boolean moving = asked != null
                    && (asked.moveInputType == MoveInputType.VELOCITY
                            ? asked.velocity.lengthSquared() > 1e-6f
                            : !asked.isIdle());
            for (int i = endOnMove.size() - 1; i >= 0; i--) {
                if (i >= endOnMove.size()) {
                    continue; // what an end did shortened the list
                }
                EndOnMove ending = endOnMove.get(i);
                if (!ending.live()) {
                    endOnMove.remove(i);
                } else if (moving) {
                    endOnMove.remove(i);
                    ending.end();
                }
            }
        }
    }

    /**
     * A tick nobody steered on a body this copy simulates for itself (an AI standing still with nothing to look at):
     * no request is applied and the last one's blocks are held ({@link #receiveIntentBlocks}). The turn override is
     * kept in step anyway: put in while one is in force, so a Locked window holds the body against its turn generator,
     * and taken out once none is, so a window that closed on such a tick stops holding it. A predicting client's held
     * blocks are the server's business as much as its own, and are left alone.
     */
    private void holdTurnOverride() {
        TurnOverride turn = turnOverride();
        if (turn == null || !turn.overrides()) {
            pendingIntent.remove(TurnOverrideIntentBlock.TYPE);
            return;
        }
        turn.writeHow(pendingIntent.block(TurnOverrideIntentBlock.TYPE));
    }

    /**
     * Where the warp target of that name is from the body, in the body's frame, or null when it has none: as this
     * client resolved it for this tick's request, or, on a body this copy steers itself, as the last tick's sample did.
     */
    @Nullable
    private Vector3f towardWarpTarget(String name) {
        Entity host = hostEntity();
        if (host == null) {
            return null;
        }
        var snapshot = intentBuilder.peek(MotionWarpingIntentBlock.TYPE);
        var target = (snapshot != null ? snapshot.targets : env.warpTargets).find(name);
        if (target == null || !target.isResolved()) {
            return null;
        }
        Vector3f toward = turnTarget.set((float) (target.x() - host.getX()), (float) (target.y() - host.getY()), (float)
                (target.z() - host.getZ()));
        Vector3f up = upDirection(turnUp);
        if (!MovementUtils.isWorldUp(up)) {
            MovementUtils.worldToLocal(up, toward);
        }
        return toward;
    }

    private final MoveInputLocks inputLocks = new MoveInputLocks();
    private final List<TurnOverride> turnOverrides = new ArrayList<>(2);
    private final List<EndOnMove> endOnMove = new ArrayList<>(1);
    private final Vector3f turnScratch = new Vector3f();
    private final Vector3f bookkeepingUp = new Vector3f();
    private final Vector3f turnTarget = new Vector3f();
    private final Vector3f turnUp = new Vector3f();

    public void setIntentFlag(int flag, boolean on) {
        pendingFlags = MoveFlags.with(pendingFlags, flag, on);
    }

    /**
     * Assigns every intent flag at once, as a gathered request does. Wholesale because the producers are the statement
     * of what is held this tick; with named per-flag calls, a flag beyond them could be authored, sent and recorded
     * and never reach the solver.
     *
     * <p>{@code commandedFlags} is unaffected: {@code gatherAndApply} ORs it back in afterwards, so {@code /es hold}
     * still works on a mover that also has producers.
     */
    @Override
    public void setIntentFlags(int flags) {
        pendingFlags = flags;
    }

    /**
     * Takes the blocks off a gathered request, to be handed to the solver at {@link #consumeInput}. Held rather than
     * written into {@code pending}, like the rest of the intent: {@link #consumeInput} clears that object at the start
     * of the tick it builds, which would wipe a block written earlier.
     */
    @Override
    public void receiveIntentBlocks(MoveIntent intent) {
        pendingIntent.copyFrom(intent);
    }

    /**
     * The blocks of the last request applied to this mover, held between ticks like {@link #pendingFlags}, not an
     * edge: a mover whose producers went quiet keeps asking for what it was last asked, which is what gives
     * {@code gatherAndApply}'s "nobody is steering" branch its meaning.
     */
    private final MoveIntent pendingIntent = new MoveIntent(0);

    /**
     * Where the controller is looking, separate from where the body faces: aim offsets and turn-in-place are built on
     * the difference, and a mover that turns its whole body to look can express neither.
     */
    public void setControlRotation(float yaw, float pitch) {
        controlYaw = yaw;
        controlPitch = pitch;
        controlRotationSet = true;
    }

    /**
     * Which way whatever steers wants the body to face this tick: a world-space direction, zero for "keep facing
     * where it faces" — Unreal's {@code OrientationIntent}; see {@code MoveInput.orientationIntent}.
     *
     * <p>Nothing turns the body unless something calls this. A mover pushed with {@link #addInputVector} alone walks
     * without turning, as in Unreal: facing the way you walk is a producer's decision ({@code PlayerInputComponent}'s
     * orientation settings), not a property of walking.
     *
     * <p>Cleared on consumption like the rest of the intent; latched, the last driver's facing would be the answer
     * for ever.
     */
    @Override
    public void setOrientationIntent(Vector3fc direction) {
        pendingOrientation.set(direction);
    }

    /**
     * Where the controller is looking, or the body's own facing while nothing steers. An unsteered mover is looking
     * where it faces, so an aim offset computed from {@code controlYaw - actorYaw} is zero. The raw field would read
     * 0° until a controller sets it, twisting the upper body of an entity facing south by 180°.
     */
    @Override
    public float controlYaw() {
        return controlRotationSet ? controlYaw : bodyYaw();
    }

    @Override
    public float controlPitch() {
        return controlRotationSet ? controlPitch : bodyPitch();
    }

    /** Whether anything has actually steered this — as opposed to the body's facing standing in. */
    public boolean hasControlRotation() {
        return controlRotationSet;
    }

    /**
     * Forgets who was steering, so the body's own facing is the answer again. Called when a driver leaves; without
     * it the latch is write-once, and the body's upper body stays twisted toward the last driver's look long after
     * they let go.
     */
    public void clearControlRotation() {
        controlRotationSet = false;
        controlYaw = 0f;
        controlPitch = 0f;
    }

    /**
     * The body's own facing: the state's, not the target's {@code yaw()}, which on a living entity is the head and
     * would put an unsteered mover's aim offset at however far the head was turned.
     */
    private float bodyYaw() {
        return state.yaw;
    }

    private float bodyPitch() {
        return state.pitch;
    }

    // The input locks are on ControllerComponent, where Unreal keeps them (AController); a UMoverComponent has no
    // such API. What is left here is the question a pawn asks its controller: isMoveInputIgnored(), above.

    /**
     * Takes the accumulated intent and clears it — Unreal's {@code ConsumeInputVector}. Exactly once per tick, from
     * the simulation, so several systems' pushes add up to one decision instead of the last writer winning.
     */
    protected MoveInput consumeInput() {
        MoveInput input = pending;
        input.clear();
        // A lock taken after something pushed this tick still lets that push through: one tick of walking, the same
        // window Unreal has (it gates AddMovementInput and nothing downstream). One gate, where the engine puts it.
        if (pendingIsVelocity) {
            // one kind of move input per tick, as Unreal's request carries one: the velocity is the whole answer, so
            // a directional push alongside it is not added in
            input.intent.set(pendingVelocityInput);
            input.moveInputType = MoveInputType.VELOCITY;
        } else {
            input.intent.set(pendingInput);
        }
        input.suggestedMovementMode = pendingSuggestedMode;
        input.baseYawApplied = pendingBaseYawApplied;
        pendingBaseYawApplied = Float.NaN;
        input.flags = pendingFlags;
        input.controlYaw = controlYaw();
        input.controlPitch = controlPitch();
        // and whether that is a controller's look or the body's facing standing in. The solver cannot tell from the
        // number, and the difference decides whether the body-to-look leash applies. See MoveFlags.LOOK.
        input.set(MoveFlags.LOOK, controlRotationSet);
        input.orientationIntent.set(pendingOrientation);
        // not optional: clear() leaves the block slots holding last tick's objects for reuse, and this assigns every
        // one of them; skipped, the solver would read the previous tick's blocks
        input.copyIntentBlocksFrom(pendingIntent);
        // ...and a montage request is spent on the tick it reaches. The held blocks are right for the character block
        // and wrong for this event: a driver standing still after its START left the builder untouched, so the START
        // ran again every tick, restarting its travel, while the server ran it once. A server running a silent driver's
        // last request (ServerPrediction, after its silence limit) did the same, so the reset is on this common path.
        MontageMoveIntentBlock spent = pendingIntent.peek(MontageMoveIntentBlock.TYPE);
        if (spent != null) {
            spent.reset();
        }
        // and what a predicting owner queued for itself, on this frame's input and never its request — see
        // MoveInput.localEffects
        input.localEffects.drainFrom(ownEffects);

        pendingInput.zero();
        pendingOrientation.zero();
        pendingVelocityInput.zero();
        pendingIsVelocity = false;
        pendingSuggestedMode = "";
        // flags are held state, not edges: the solver turns "jump is down" into "jump was pressed", and clearing
        // them here would make a key held across a tick boundary read as a new press
        return input;
    }

    /**
     * Puts this mover back to {@code snapshot}, for a backend about to replay from {@code newPendingFrame}.
     *
     * <p>Modifiers are answered first, as Unreal's {@code RollbackModifiers}: one the restore brought in is started,
     * one it took away is ended, and a survivor keeps its handle. Then everything watching is told
     * ({@link #notifySimulationRollback}).
     */
    void rollBackTo(MoveSnapshot snapshot, Entity entity, int newPendingFrame) {
        rollBackTo(snapshot, entity, newPendingFrame, true);
    }

    /**
     * The same for a later frame of a run already put back: a physics re-run reaching a frame the server's state was
     * put into. Nothing watching is told again — one correction, however many of its frames start from the server.
     */
    void rollBackAgainTo(MoveSnapshot snapshot, Entity entity, int newPendingFrame) {
        rollBackTo(snapshot, entity, newPendingFrame, false);
    }

    private void rollBackTo(MoveSnapshot snapshot, Entity entity, int newPendingFrame, boolean announce) {
        // what had started and not yet been told it ended, as the state being thrown away had it
        state.modifiers.startedInto(startedBeforeRollback);
        int thrownAway = lastSimFrame;
        snapshot.restore(this, entity);
        leftAt(entity); // put here on purpose: not "moved by something else" to the next tick
        state.modifiers.rolledBack(startedBeforeRollback, modifierContext());
        startedBeforeRollback.clear();
        notifySimulationRollback(newPendingFrame, announce);
        noteRollbackForScripts(newPendingFrame, thrownAway);
    }

    /**
     * Keeps the rollback for the next settled round ({@link MoverEvents#ON_SIMULATION_ROLLBACK}): told once however
     * many times the round rolled back — a physics rerun rolls back on several frames of one run — as from the
     * earliest frame replayed to the latest thrown away.
     */
    private void noteRollbackForScripts(int firstReplayed, int thrownAway) {
        if (rollbackDelegate.isEmpty()) {
            return;
        }
        if (rollbackPending) {
            rollbackFirstReplayed = Math.min(rollbackFirstReplayed, firstReplayed);
            rollbackExpunged = Math.max(rollbackExpunged, thrownAway);
        } else {
            rollbackPending = true;
            rollbackFirstReplayed = firstReplayed;
            rollbackExpunged = thrownAway;
        }
    }

    private transient boolean rollbackPending;
    private transient int rollbackFirstReplayed;
    private transient int rollbackExpunged;

    private final List<MovementModifier> startedBeforeRollback = new ArrayList<>(2);

    /**
     * The simulation was corrected: tell everything that was watching. Once per correction however many ticks are
     * re-run, since a watcher only has to resynchronise once.
     *
     * <p>Clears the blackboard, winds the rollback blackboard back, then, when this mover is on a prefab tree, tells
     * every component on it, from the tree's root down — Unreal's {@code OnPostSimulationRollback} broadcast. From the
     * root, not from the mover's own object: what watched the body (an animation component on the root while the mover
     * sits on a child) is anywhere on the tree.
     *
     * <p>Not {@link #onSimulationRollback()}, which this class inherits from {@link ESComponent} and leaves a no-op:
     * that one means "you watched a mover that got corrected", this one "you are the mover, announce it". One name
     * made the subtree walk call back into the mover that started it.
     */
    void notifySimulationRollback(int newPendingFrame) {
        notifySimulationRollback(newPendingFrame, true);
    }

    /**
     * @param announce false for a later frame of the same run ({@link #rollBackAgainTo}): the boards and the mode
     *     follow the state put back, and the watchers were told at the run's start
     */
    private void notifySimulationRollback(int newPendingFrame, boolean announce) {
        if (announce) {
            rollbackEpoch++;
        }
        // the next round of tag events may be the correction's doing — see MoverEventContext
        rolledBackSinceDispatch = true;
        // what the pieces left each other describes a timeline just thrown away; Unreal invalidates its board here too
        env.blackboard.invalidate(MoverBlackboard.InvalidationReason.ROLLBACK);
        // ...and winds the rollback board back to the frame about to be run again, in Unreal's order
        env.rollbackBlackboard.beginRollback(newPendingFrame);
        // ...inside which the state machine enters the mode the restore put the body in, when that is not the one it
        // was in: out of one, into the other, recorded on the frame run again and announced (Unreal's
        // OnSimulationRollback)
        simulating = true;
        try {
            activateMode(newPendingFrame);
        } finally {
            simulating = false;
        }
        env.rollbackBlackboard.endRollback();
        if (announce && owner() != null) {
            owner().root().rollbackSubtree();
        }
    }

    /**
     * This mover's rollback blackboard as the rest of the world reads it — Unreal's
     * {@code GetRollbackBlackboardExternal}. Outside a simulation frame it answers with the last finished frame's
     * values; see {@link com.lowdragmc.entitystudio.core.movement.RollbackBlackboard}.
     */
    public final RollbackBlackboard rollbackBlackboard() {
        return env.rollbackBlackboard;
    }

    /**
     * How many times this mover has been corrected. A counter rather than a callback: comparing it to a remembered
     * value lets a per-frame reader detect a correction it was not present for, as
     * {@code AnimationBlueprintComponent.timelineEpoch} does.
     */
    @Override
    public int rollbackEpoch() {
        return rollbackEpoch;
    }

    // ---- the tick ----

    /**
     * Pull the input, then simulate. Once per tick, from the tree pump.
     *
     * <p>Pulling is Mover's shape ({@code UMoverComponent} gathers from its {@code InputProducers} inside its own
     * tick): if producers pushed, "read the keys" and "simulate them" would run in whatever order two components
     * tick, document order on a prefab tree, and backwards costs a tick of latency nothing reports.
     *
     * <p>Branches on the role, as Unreal's {@code UCharacterMovementComponent::TickComponent} routes a locally
     * controlled character, a remotely driven one and a proxy differently: how many times this runs, and driven by
     * what, is a fact about whose copy this is.
     *
     * <p>{@code deltaSeconds} is ignored on purpose: a solver a client replays must take the same step every time, so
     * it is fixed at {@code MoveInput.dt = 1/20}. So a mover must never be given a
     * {@link com.lowdragmc.entitystudio.runtime.prefab.ESComponent#setTickInterval(int) tick interval}: skipped ticks
     * would be silently deleted from the simulation, not slowed.
     */
    @Override
    public void updateTick(float deltaSeconds) {
        // settles which mode a fresh mover is in before anything publishes it: "undecided" is not for a client
        modes();
        if (owner() == null) {
            return;
        }
        Entity host = hostEntity();
        if (host != null && !host.level().isClientSide) {
            followTheSteeringPlayer(host);
        }
        if (host != null && givesWayToItsVehicle(host)) {
            tickRiding();
            return;
        }
        switch (role) {
            case AUTONOMOUS -> tickPredicted();
            // a proxy is told where its body is; producers on it would describe a decision somebody else made, and
            // SimulatedBackend would throw the result away. One run here runs on what the server relays (PhysicsProxy)
            case SIMULATED -> {
                resimulatePhysicsIfAsked();
                tickMovement();
            }
            case AUTHORITY -> {
                if (prediction != null) {
                    // whoever holds the controls decides how many times this mover runs: a burst of client messages
                    // is simulated once each, or the ends disagree on how many ticks happened. Local producers stay
                    // out of it — see WalkForwardComponent.
                    prediction.tick(this);
                    // the montage travel those requests run, held to the server's own play of it (MontageClaims),
                    // before the comparison so a correction carries a take-back
                    reviewMontageClaims();
                    // and compared straight after, while the move just applied is still the newest thing both ends
                    // know; a tick later the client has moved on
                    MoveNetwork.correctIfNeeded(this, hostEntity());
                    // a physics character's state goes every frame instead (doc 61 §3.9.4), once the level has taken
                    // the frame's steps (AfterTheSteps)
                    declareMovedWithoutAFrame();
                } else {
                    gatherAndApply();
                    tickMovement();
                }
            }
        }
    }

    // ---- riding (doc 80 §4.1.2) ----

    /**
     * Whether this mover's body rides something — a car, a boat, a horse — and this is the mover driving it. Such a
     * body does not move itself: what it rides places it ({@code Entity.positionRider}), so this mover gives way, as
     * Unreal Mover's {@code UNullMovementMode} gives way to whatever carries a body.
     */
    private boolean givesWayToItsVehicle(Entity host) {
        return host.isPassenger() && tree() != null && tree().controlsHost() && amTheDrivingMover(host);
    }

    /**
     * A riding tick, the same on every copy and both sides, so nothing about it needs telling: no simulation, no
     * request, no correction. The state is read off what it rides ({@link #takeTheRidingPose}), and the stream of
     * requests the body's client was sending is left as it is: getting off starts a new one ({@code ESClientInput}
     * hands the role back, and a fresh {@link ReplayBackend} is a new session).
     *
     * <p>What the rider does through their own body's keys while riding is theirs to act on (an ability, a shot), not a
     * move: what the producers gathered and the pushes made are taken and dropped, so the first tick after they get
     * off does not run them.
     */
    private void tickRiding() {
        gatherInput();
        consumeInput();
        ridingThisTick = true;
        try {
            tickMovement();
        } finally {
            ridingThisTick = false;
        }
    }

    /** Set across {@link #tickRiding}'s call into {@link #tickMovement}, which then rides rather than moves. */
    private boolean ridingThisTick;

    /**
     * A riding body's state, read off what it rides: still, on no base, and turned as the vehicle's
     * {@link Rideable#riderRotation} says — so a prefab on the rider leans with what it rides, which on the client
     * steering the vehicle is predicted a round trip ahead of anything the server could say. In the frame the body
     * stands in (a rider takes its vehicle's, {@code IESEntity.esBodyFrame}). On something with no such answer, the way
     * vanilla turned the body.
     */
    private void takeTheRidingPose(Entity entity) {
        state.velocity.zero();
        state.angularVelocityDegrees.zero();
        if (state.hasMovementBase()) {
            state.setMovementBase(null);
        }
        Entity vehicle = entity.getVehicle();
        Rideable rideable = vehicle == null ? null : Rideable.of(vehicle);
        Quaternionf facing = rideable == null ? null : rideable.riderRotation(vehicle, entity);
        if (facing == null) {
            state.yaw = IESEntity.hostBodyYaw(entity);
            state.pitch = 0f;
            state.roll = 0f;
            return;
        }
        MovementView frame = IESEntity.of(entity).esBodyFrame();
        if (frame != null) {
            // a copy: the vehicle may hand back one it keeps
            facing = new Quaternionf(facing)
                    .premul(frame.renderGravityFrame(1f, new Quaternionf()).conjugate());
        }
        Vector3f turn = Orientation.yawPitchRollOf(facing, new Vector3f());
        state.yaw = turn.x;
        state.pitch = turn.y;
        state.roll = turn.z;
    }

    /**
     * The entity id of the player steering this body from their client as last seen, {@code -1} for nobody — see
     * {@link #followTheSteeringPlayer}.
     */
    private int steeringPlayer = STEERER_UNSEEN;

    private static final int STEERER_UNSEEN = Integer.MIN_VALUE;

    /**
     * Server side: a vehicle whose driver changed (one got in, got out, died, or took another's place) lets go of the
     * requests of the one before — Unreal's Unpossess. It goes back to its own producers until the next driver's first
     * request makes a stream again ({@code MoveNetwork.input}): a car nobody drives coasts on no input. A player's own
     * body is always steered by that player, so this never fires for one.
     */
    private void followTheSteeringPlayer(Entity host) {
        Player steering = ESEntityRuntime.controllingPlayer(host);
        int now = steering == null ? -1 : steering.getId();
        if (now == steeringPlayer) {
            return;
        }
        boolean seen = steeringPlayer != STEERER_UNSEEN;
        steeringPlayer = now;
        if (seen) {
            letGoOfTheClient();
        }
    }

    /** The driving client's stream, dropped: frames are counted by the server's own ticks again. */
    private void letGoOfTheClient() {
        if (prediction == null) {
            return;
        }
        prediction = null;
        silentShoveFrame = NO_FRAME_YET;
        restartFrames();
        // what the last request asked is asked no more
        consumeInput();
    }

    /**
     * A tick in which no request of the driving client was due runs no frame, and so declares nothing, while the body
     * may have been moved by something else since (a teleport, a command; the client then holds still until the world
     * around it arrives, so several such ticks follow). The sync reads the location off the world as it sends, so the
     * move is said here: undeclared, it reached watchers only when the sync's audit came round, and was logged as a
     * missing {@code markStateDirty()}.
     */
    private void declareMovedWithoutAFrame() {
        double x = state.relativeX();
        double y = state.relativeY();
        double z = state.relativeZ();
        syncLocationFromWorld();
        if (state.relativeX() != x || state.relativeY() != y || state.relativeZ() != z) {
            markStateDirty();
        }
    }

    /**
     * A copy that computes its own position: gather, apply, simulate, then tell the server. In that order because the
     * sequence number a correction will name is minted by {@link ReplayBackend} as it records the frame; a client
     * numbering its own requests would agree with the server only by luck.
     */
    private void tickPredicted() {
        takeTheServersWord();
        resimulatePhysicsIfAsked();
        if (rolledBackSinceDispatch) {
            // what the rollback changed is a round of its own, marked so: the tick about to run is news, and a jump
            // pressed on the tick a correction lands is not a taken-back one
            dispatchSettled(false);
        }
        MoveIntent intent = gatherAndApply();
        tickMovement();
        Entity entity = hostEntity();
        if (entity == null || !entity.level().isClientSide) {
            return; // a test holding an autonomous mover with no connection behind it
        }
        ReplayBackend replay = backend instanceof ReplayBackend replaying ? replaying : null;
        int seq = replay == null ? -1 : replay.latestTick();
        if (seq < 0 || intent == null) {
            // nothing recorded, or nothing on this tree produces input: no request to send. A predicting copy with no
            // producer is one nobody drives, which the server's silence timeout handles.
            return;
        }
        if (uplink == null) {
            uplink = new MoveUplink();
        }
        uplink.send(replay.session(), intent.withSeq(seq), entity, this);
    }

    /**
     * What the server said of this predicted copy since its last frame, taken in. A body in the physics takes it before
     * any entity ticks ({@link PhysicsPrediction#beforeTheEntitiesTick}): another's body run here may tick first, and
     * the run of the physics this asks for must start from the server's states and come before any frame of the tick.
     */
    void takeTheServersWord() {
        dropCorrectionAlreadyAgreedWith();
        applyReceivedScheduled(); // before the correction, whose replay may be the one that places it
        applyPendingCorrection();
        takeFrameStates();
    }

    /** Made on the first predicted tick, because only a predicting client ever has one. */
    @Nullable
    private MoveUplink uplink;

    /**
     * A correction that has arrived and not been applied yet. Held rather than applied where it lands, as Unreal's
     * {@code ClientAdjustPosition} only sets {@code bUpdatePosition} and rolls back on the next movement tick: a
     * correction is a teleport plus a replay, and doing that from a packet handler moves an entity when nothing in
     * the tick expects it.
     *
     * <p>Newest wins: two corrections in one tick describe the same divergence, and the newer has accounted for the
     * older's moment.
     */
    @Nullable
    private volatile MoveCorrection pendingCorrection;

    /** Called from the network. Applied on this mover's next predicted tick, not here. */
    public void receiveCorrection(MoveCorrection correction) {
        pendingCorrection = correction;
    }

    /**
     * A physics character's state after one of its frames as the server ran it (doc 61), from the network; taken on
     * this mover's next predicted tick for the frames run again.
     */
    public void receiveFrameState(MoveCorrection state) {
        receivedFrameStates.add(state);
        while (receivedFrameStates.size() > ReplayBackend.DEFAULT_HISTORY) {
            receivedFrameStates.poll();
        }
    }

    private final ConcurrentLinkedQueue<MoveCorrection> receivedFrameStates = new ConcurrentLinkedQueue<>();
    /** Reused: a frame state decoded on its way into the frame it is the start of. */
    private final MoveSnapshot frameStateSnapshot = new MoveSnapshot();

    /** The server's frame states put into the frames they start: what a run of the physics again starts those from. */
    private void takeFrameStates() {
        MoveCorrection state;
        Entity entity = hostEntity();
        while ((state = receivedFrameStates.poll()) != null) {
            if (entity != null
                    && backend instanceof ReplayBackend replay
                    && target instanceof PhysicsBodyTarget physical
                    && state.into(frameStateSnapshot, this, entity)) {
                replay.serverStateAfter(physical, state.seq(), frameStateSnapshot);
            }
        }
    }

    /** Reused: a correction hands the backend a snapshot and there is one at a time. */
    private final MoveSnapshot correctionSnapshot = new MoveSnapshot();
    /** Reused: where this copy stands now, when a correction names the newest frame. */
    private final MoveSnapshot ownSnapshot = new MoveSnapshot();

    /**
     * Drops a correction for a frame this copy already ended where the server did — Unreal's client-side
     * {@code ShouldReconcile}, which rolls back only when the predicted and authoritative states differ. Compared on
     * what the server compares: place, mode and modifiers ({@link ServerPrediction#correctionFor}).
     *
     * <p>The server judges the claim the client sent, which can be older than this copy's history: a shove the server
     * put on a frame already run arrives late and is replayed into place ({@link #applyReceivedScheduled}), so the
     * correction names where this copy already is, and taking it would move nothing yet still roll back. Checked
     * before a late arrival is placed: a correction that stands places it itself, one dropped here leaves it to the
     * replay.
     */
    private void dropCorrectionAlreadyAgreedWith() {
        MoveCorrection correction = pendingCorrection;
        Entity entity = hostEntity();
        if (correction == null
                || correction.teleport() // the place may agree and the velocity not: a teleport stops the body
                || entity == null
                || !(backend instanceof ReplayBackend replay)
                || target instanceof PhysicsBodyTarget) {
            return; // a physics character's is the server's state for a frame, kept as its frame states are
        }
        MoveState own;
        if (correction.seq() == replay.latestTick()) {
            ownSnapshot.capture(this, entity);
            own = ownSnapshot.state();
        } else {
            MoveSnapshot next = replay.snapshotAt(correction.seq() + 1);
            if (next == null) {
                return;
            }
            own = next.state();
        }
        if (!correction.into(correctionSnapshot, this, entity)
                || !endedAlike(MoveEnd.of(own), MoveEnd.of(correctionSnapshot.state()))) {
            return;
        }
        pendingCorrection = null;
        // what the server ran by then is in this copy's frame as well
        scheduled.ranThrough(correction.seq());
    }

    /**
     * Whether where the client ended a move and where the server ended it are the same — Unreal's
     * {@code FMoverSyncState::ShouldReconcile}. Asked by the server of the client's claim, to decide whether to send a
     * correction, and by the client of a correction before it takes it: one answer for both, so a mover that compares
     * more of its own overrides this alone and both ends compare the same.
     *
     * <p>By default the position (within {@link MoveCorrection#POSITION_TOLERANCE}), the mode and which modifiers are
     * on the body. The last two do not show in the position until they have moved it wrongly, or ever for a modifier
     * that only slows a turn, so the client would predict a body the server is not running. A body whose heading can be
     * off while it is still in the right place (a car) adds its yaw.
     *
     * <p>Not asked for a body moved in the physics: its state goes to its client every frame and the client runs its
     * frames again where its body is off (doc 61).
     */
    protected boolean endedAlike(MoveEnd client, MoveEnd server) {
        return client.mode().equals(server.mode())
                && client.modifiers() == server.modifiers()
                && client.distanceSquared(server)
                        <= MoveCorrection.POSITION_TOLERANCE * MoveCorrection.POSITION_TOLERANCE;
    }

    /**
     * Puts this copy back where the server says it was, and re-runs everything since. The visual offset is measured
     * across restore and replay together, so the drawing catches up with the net error, not the intermediate jump
     * backwards the replay undoes.
     */
    private void applyPendingCorrection() {
        MoveCorrection correction = pendingCorrection;
        if (correction == null) {
            return;
        }
        pendingCorrection = null;
        Entity entity = hostEntity();
        if (entity == null || !(backend instanceof ReplayBackend replay)) {
            return;
        }
        double wasX = entity.getX();
        double wasY = entity.getY();
        double wasZ = entity.getZ();
        if (!correction.into(correctionSnapshot, this, entity)) {
            // written against a shape this side does not share: nothing safe to roll back to. Already logged by
            // MoveStateCodec; this copy keeps predicting
            return;
        }
        // what the server ran by the move it names is in its state — see ScheduledMovementQueue.ranThrough
        scheduled.ranThrough(correction.seq());
        if (target instanceof PhysicsBodyTarget physical) {
            // put in where the physics runs again from, before this frame (doc 61)
            long from = replay.correctPhysicsAfter(this, entity, physical, correction.seq(), correctionSnapshot);
            if (from != Long.MIN_VALUE) {
                physical.physics().rewind().requestResimulation(from);
            }
            correctionsApplied++;
            MoveDebug.clientCorrected(correction.seq(), 0, entity, this);
            return;
        }
        if (!replay.correctAfter(this, entity, correction.seq(), correctionSnapshot)) {
            // the move it names aged out of the ring, so there is nothing to replay onto. The state is still newer
            // than anything here, so it is taken, but every input since is lost (the cost of a stalled connection)
            rollBackTo(correctionSnapshot, entity, correction.seq() + 1);
            EntityStudio.LOGGER.debug("correction for move {} arrived after its history expired", correction.seq());
        }
        // on the base where this client has it now, before the offset is measured: with nothing to replay (the
        // correction names the newest move, as on a LAN it mostly does) the restore left the body where the server
        // saw the base, and the drawing would jump back by the ends' disagreement about the base and creep forward
        based.resolveIn(entity.level());
        state.resolveMovementBase(based);
        carryToBase(entity);
        leftAt(entity);
        noteVisualDisplacement(entity, wasX, wasY, wasZ);
        if (correction.teleport()) {
            // the server put it there: nothing this copy got wrong, so not counted as a correction
            teleports++;
            return;
        }
        correctionsApplied++;
        double jumped = Math.sqrt((entity.getX() - wasX) * (entity.getX() - wasX)
                + (entity.getY() - wasY) * (entity.getY() - wasY)
                + (entity.getZ() - wasZ) * (entity.getZ() - wasZ));
        correctionDistance += jumped;
        correctionRise += entity.getY() - wasY;
        MoveDebug.clientCorrected(correction.seq(), jumped, entity, this);
    }

    /**
     * How many corrections this copy has taken, and how far they moved it in total. Diagnostics: a correction every
     * few ticks is a stuttering body, one that never lands is a body the world cannot touch, and neither throws, logs
     * or fails a test.
     */
    public int correctionsApplied() {
        return correctionsApplied;
    }

    public double correctionDistance() {
        return correctionDistance;
    }

    /** Signed, so "the server keeps pulling it up" and "…down" are different readings. */
    public double correctionRise() {
        return correctionRise;
    }

    private int correctionsApplied;
    private double correctionDistance;
    private double correctionRise;

    /**
     * Asks every producer on this mover's own tree what it wants, in tree order. The builder is seeded with the body's
     * facing so "forward" means forward.
     */
    @Nullable
    protected MoveIntent gatherInput() {
        List<InputProducerComponent> found = producers();
        if (found.isEmpty()) {
            // nothing to ask, so nothing built: this is every mover nobody steers, and a request would mint a record
            // per mover per tick. Null is also the honest answer when there are no producers.
            return null;
        }
        intentBuilder.reset(state.yaw, state.pitch);
        for (int i = 0; i < found.size(); i++) {
            found.get(i).produceInput(nextSeq, intentBuilder);
        }
        if (montageRequested) {
            // once, on this request: the block is an event, and a request without it means "no change"
            intentBuilder.block(MontageMoveIntentBlock.TYPE).copyFrom(montageRequest);
            montageRequest.reset();
            montageRequested = false;
        }
        if (role == MovementRole.AUTONOMOUS) {
            // the warp targets as this client sees the world, for its own run of the tick, its replays and the
            // server's run alike — Unreal's FMoverMotionWarpingInputs
            snapshotWarpTargets();
        }
        // The move-input lock, applied after the producers rather than instead of them, unlike Unreal's single funnel
        // (APawn::AddMovementInput): ours are components with their own bookkeeping, and a skipped producer would not
        // clear its frame cache, so its held push would arrive the tick the lock came off. Everything else a producer
        // writes still counts: "cannot walk" is not "cannot look, jump or be steered by a script".
        // This decides what goes on the wire, so it is not redundant with the gate in addInputVector: the server
        // replays the request with no lock of its own, and a client that locked itself but asked to walk would be
        // corrected every tick.
        // Written into the block, not through move(), which adds. peekCharacter is null on an untouched builder, so
        // an all-zero request is not minted to clear a jump something set by hand.
        CharacterIntentBlock asked = intentBuilder.peekCharacter();
        if (asked != null && isMoveInputIgnored()) {
            asked.forward = 0f;
            asked.strafe = 0f;
            // a velocity is move input too, and has to be taken off the wire for the same reason
            asked.moveInputType = MoveInputType.DIRECTIONAL_INTENT;
            asked.velocity.zero();
        }
        // and what a montage's windows hold the body to, for the same two reasons: after every producer, and so it is
        // what goes on the wire
        applyMoveWindows();
        // No orientation policy here: facing the travel or the camera is a producer's decision (Unreal's
        // AMoverExamplesCharacter::ProduceInput), so it lives in PlayerInputComponent.
        return intentBuilder.build(nextSeq++);
    }

    /**
     * Gathers, and pushes the result in only when something asked for it.
     *
     * <p>"Nobody steers this" and "somebody steers it and asked for nothing" are both zeros in a built request.
     * Applying the zeros is not harmless: {@link MoveIntent#applyTo} is absolute, setting and clearing each flag and
     * latching a control rotation. On a mover with no producers that wipes intent pushed in by hand (a command, a
     * test, a flag) and reports the mover steered, computing aim offsets against a control yaw of zero.
     *
     * <p>The request is still returned and numbered when untouched: a predicting client must keep sending, since
     * silence upstream tells the server the driver has gone.
     */
    @Nullable
    private MoveIntent gatherAndApply() {
        MoveIntent intent = gatherInput();
        if (intent != null && intentBuilder.touched()) {
            intent.applyTo(this);
        } else if (intent != null && prediction == null && role != MovementRole.AUTONOMOUS) {
            holdTurnOverride();
        }
        // after, and OR-ed: see commandedFlags. A producer is authoritative for the bits it considered, and these are
        // deliberately not among them.
        pendingFlags |= commandedFlags;
        return intent;
    }

    /** Reused across ticks. */
    private final MoveIntentBuilder intentBuilder = new MoveIntentBuilder();

    /**
     * The number the next gather is stamped with, for producers that want to know. Not the number a correction
     * names: {@link ReplayBackend} mints that and {@link #tickPredicted} restamps the request with it before sending.
     * This gives a producer something monotonic without its own counter, and a server-side gather (an AI) one at all.
     */
    private int nextSeq;

    /**
     * Producers at or below this mover's object (nested prefabs included): the inverse of how a producer finds its
     * mover ({@code getComponentInParent}).
     *
     * <p>Cached because it runs every tick on every driven mover and walks objects. Invalidated by
     * {@code structureEpoch}, which every attach, detach and reparent bumps, a producer added to a running tree
     * included.
     */
    private List<InputProducerComponent> producers() {
        ESObject root = owner();
        if (root == null) {
            return List.of();
        }
        int epoch = root.structureEpoch();
        if (epoch != producersEpoch) {
            List<InputProducerComponent> found =
                    root.getComponentsInChildren(InputProducerComponent.class, new ArrayList<>());
            producers = found.isEmpty() ? List.of() : found;
            producersEpoch = epoch;
        }
        return producers;
    }

    private List<InputProducerComponent> producers = List.of();
    private int producersEpoch = -1;

    /**
     * The physics backend's target while it is on, this mover moves the body and the body rides nothing: on the
     * server, and on the client predicting it, which runs its frames again when the physics does (doc 61). The
     * entity's otherwise. Swapped in place: the same body, so ownership and facing stand.
     */
    private void choosePhysicsTarget(Entity entity) {
        boolean predicting = role == MovementRole.AUTONOMOUS;
        boolean wanted = isPhysicsBackend()
                && ownsTarget
                && !entity.isPassenger()
                && (predicting || !entity.level().isClientSide || runsHere());
        if (target instanceof PhysicsBodyTarget physical) {
            if (wanted && physical.isFor(entity)) {
                runBeside(physical, predicting);
                return;
            }
            endPhysics(physical);
            target = new EntityMovementTarget(entity);
        } else if (wanted && target instanceof EntityMovementTarget) {
            PhysicsBodyTarget physical = createPhysicsTarget(entity);
            if (physical != null) {
                target = physical;
                runBeside(physical, predicting);
            }
        }
    }

    /**
     * What runs beside a body in the physics on this side: what follows the steps (both sides); on the client steering
     * it, the prediction of it; on the server, the frame states sent to that client and what each frame ran on, relayed
     * to the clients running it too ({@link MoveRelay}).
     */
    private void runBeside(PhysicsBodyTarget physical, boolean predicting) {
        if (afterTheSteps == null || afterTheSteps.physics != physical.physics()) {
            closeAfterTheSteps();
            afterTheSteps = new AfterTheSteps(physical.physics());
        }
        if (ranOn == null && !physical.physics().level().isClientSide) {
            ranOn = new MoveInput();
        }
        if (predicting) {
            if (physicsPrediction == null || !physicsPrediction.isFor(physical)) {
                predictWith(physical);
            }
            return;
        }
        if (physicsPrediction != null) {
            physicsPrediction.close();
            physicsPrediction = null;
        }
    }

    private void closeAfterTheSteps() {
        if (afterTheSteps != null) {
            afterTheSteps.close();
            afterTheSteps = null;
        }
        ranOn = null;
        ranThisTick = false;
    }

    /** What follows the level's steps while the body is in the physics. */
    @Nullable
    private AfterTheSteps afterTheSteps;

    /** On the server, the input this tick's frame ran on ({@link #solve}), for {@link MoveRelay}; null elsewhere. */
    @Nullable
    private MoveInput ranOn;

    private boolean ranThisTick;

    /**
     * After the level's physics has taken a frame's steps: the entity put where they left the body (doc 61 §3.15), and
     * on the server the frame's state sent to the client steering it (doc 80 §11.7), which the steps change too — a
     * car's wheels and engine run in them.
     *
     * @implNote Unreal writes bodies back to their components right after the physics ({@code OnSyncBodies}), and its
     *     networked physics sends a frame's state once it is stepped ({@code FNetworkPhysicsComponent}).
     */
    private final class AfterTheSteps implements LevelPhysics.TickListener {
        private final LevelPhysics physics;

        AfterTheSteps(LevelPhysics physics) {
            this.physics = physics;
            physics.addTickListener(this);
        }

        @Override
        public void afterSteps(LevelPhysics physics) {
            Entity entity = hostEntity();
            // a run again before these steps (none of the tick's frames ran it) is followed here, not drawn across
            resimulationPending = false;
            try {
                followTheBody(entity, true);
            } catch (RuntimeException e) {
                // a listener that throws is dropped for good, and the frame states below with it
                WarnOnce.warn(
                        "physics-follow:" + e.getClass().getName(),
                        e,
                        "putting {} where its body is after the physics steps threw",
                        entity);
            }
            if (entity != null && !entity.level().isClientSide) {
                try {
                    // nothing to send on a tick that ran no frame of the client's (ServerPrediction.frameStateFor)
                    MoveNetwork.sendFrameState(MovementComponent.this, entity);
                    if (target instanceof PhysicsBodyTarget physical && physical.isFor(entity)) {
                        MoveRelay.ran(MovementComponent.this, entity, physical, ranThisTick ? ranOn : null);
                    }
                } catch (RuntimeException e) {
                    WarnOnce.warn(
                            "physics-frame-state:" + e.getClass().getName(),
                            e,
                            "sending what {}'s frame ran and left after the physics steps threw",
                            entity);
                } finally {
                    ranThisTick = false;
                }
            }
        }

        void close() {
            physics.removeTickListener(this);
        }
    }

    /**
     * The entity and the state where the body is now. The entity's velocity is kept: {@link #absorbExternalPush} takes a
     * change to it since the frame's end for a push, and the steps' own change is none.
     *
     * @param betweenTicks after the steps, out of the entity's tick ({@link MovedBetweenTicks}); not a run again inside it
     */
    private void followTheBody(@Nullable Entity entity, boolean betweenTicks) {
        if (entity != null && target instanceof PhysicsBodyTarget physical && physical.isFor(entity)) {
            Vec3 velocity = entity.getDeltaMovement();
            if (betweenTicks) {
                MovedBetweenTicks.begin(entity);
            }
            physical.followBody(state);
            entity.setDeltaMovement(velocity);
            syncLocationFromWorld();
            if (betweenTicks) {
                // after the state has the new place too: what seats its passengers may read either
                MovedBetweenTicks.end(entity);
                // written after this tick's sync, and the next tick may run no frame to declare it (a driving client
                // held while the world round it arrives)
                markStateDirty();
            }
        }
    }

    /**
     * The body this mover moves on the physics backend, made when the backend is switched on and the body is this
     * mover's to move; null to stay off it for now (no physics in this level, a box too small), asked again next tick.
     * A character's capsule by default: a mover whose body is something else (a car, free to turn over) gives its own,
     * named {@link #physicsBodyName}.
     */
    @Nullable
    protected PhysicsBodyTarget createPhysicsTarget(Entity entity) {
        return PhysicsMovementTarget.create(entity);
    }

    /**
     * What the body {@link #createPhysicsTarget} makes is named. With its entity's tag, how a client tells that body
     * from the others synced to it: its own is predicted, another's mover's is only followed (doc 61 §3.9), the rest are
     * simulated round it. So a mover that names its body otherwise says so here, on every side, whether or not it made
     * one there.
     *
     * <p>{@code RigidBodyComponent.BODY_NAME} names its tree's root rigid body its body: a car whose body is its
     * prefab's colliders. That body then leaves the entity to this mover, and its target takes it rather than make one
     * ({@code RigidBodyComponent.takeForMover}, doc 80 §11.11).
     */
    public String physicsBodyName() {
        return PhysicsMovementTarget.BODY_NAME;
    }

    /** The copy predicting a physics character's body, on its client; null otherwise. */
    @Nullable
    private PhysicsPrediction physicsPrediction;

    private void predictWith(PhysicsBodyTarget physical) {
        if (physicsPrediction != null) {
            physicsPrediction.close();
        }
        physicsPrediction = new PhysicsPrediction(this, physical);
    }

    /**
     * Another's physics mover as the server relays it to this client, which may run it here (doc 61 §3.16); client
     * only, made at the first word of it.
     */
    @Nullable
    private PhysicsProxy physicsProxy;

    PhysicsProxy physicsProxy() {
        if (physicsProxy == null) {
            physicsProxy = new PhysicsProxy(this);
        }
        return physicsProxy;
    }

    @Nullable
    PhysicsProxy peekPhysicsProxy() {
        return physicsProxy;
    }

    /**
     * Whether this client's copy of another's mover on the physics backend runs it here, in this client's timeline,
     * rather than draws the server's frames of it (doc 61 §3.16).
     */
    public boolean runsHere() {
        return physicsProxy != null && physicsProxy.isRunning();
    }

    /**
     * How many of others' states relayed to this client's own body as unchanged since the last were taken
     * ({@link MoveRelay}): tests', and the debugger's.
     */
    public int relayedStatesTakenUnchanged() {
        return physicsPrediction == null ? 0 : physicsPrediction.unchangedStatesHeard();
    }

    /**
     * Runs this copy of another's mover here from now on: a body of its own in the physics, made as the server's is,
     * standing in for the synced one. Between ticks, from the prediction of this client's own body.
     */
    void startRunningHere() {
        Entity entity = hostEntity();
        if (runsHere() || physicsProxy == null || entity == null || !(target instanceof EntityMovementTarget)) {
            return;
        }
        PhysicsBodyTarget physical = createPhysicsTarget(entity);
        if (physical == null) {
            return;
        }
        // drawn on from where it is, wherever the start puts it
        noteResimulationStart(entity);
        target = physical;
        physicsProxy.start(physical);
        setBackend(physicsProxy);
        runBeside(physical, false);
    }

    /** Draws the server's frames of it again ({@link #startRunningHere}). */
    void stopRunningHere() {
        if (runsHere() && target instanceof PhysicsBodyTarget physical) {
            endPhysics(physical);
            target = new EntityMovementTarget(physical.entity());
        }
    }

    /** Back on the server's frames from running here: the next frame drawn is smoothed into from where it ran to. */
    private boolean leftRunningHere;

    /** A physics target done with: the client's prediction of it ended, the entity let go of, its bodies gone. */
    private void endPhysics(PhysicsBodyTarget physical) {
        if (physicsPrediction != null) {
            physicsPrediction.close();
            physicsPrediction = null;
        }
        if (physicsProxy != null && physicsProxy.running() == physical) {
            // the synced body back before this one goes
            physicsProxy.stop();
            leftRunningHere = true;
            if (backend == physicsProxy) {
                setBackend(SimulatedBackend.INSTANCE);
            }
        }
        closeAfterTheSteps();
        if (physical.isFor(physical.entity())) {
            physical.letGo();
        }
        physical.destroy();
    }

    /** The body as the last steps left it, the shoves since in it: what a physics character's frame starts from. */
    void pullPhysics(PhysicsBodyTarget physical) {
        var character = settings.characterMovement();
        physical.pull(state, character == null || !character.ignoreBaseRotation);
    }

    @Nullable
    ReplayBackend replayBackend() {
        return backend instanceof ReplayBackend replay ? replay : null;
    }

    /**
     * Runs again now whatever of the physics is still asked for — the server's word is run before the entities tick
     * ({@link PhysicsPrediction#beforeTheEntitiesTick}) — before this frame, which starts where that run ends; then this
     * body follows where its run, whoever ran it, left it. The drawing is measured across it, as a correction's is, from
     * where {@link #noteResimulationStart} found it.
     */
    private void resimulatePhysicsIfAsked() {
        Entity entity = hostEntity();
        if (entity == null
                || !(target instanceof PhysicsBodyTarget physical)
                || physicsPrediction == null && !runsHere()) {
            return;
        }
        physical.physics().rewind().resimulateIfAsked();
        if (resimulationPending) {
            resimulationPending = false;
            // where the run left the body, as the steps it ran again would have: the drawing then measures the same
            // moment either side of it, not that moment against the last frame's start
            followTheBody(entity, false);
            noteVisualDisplacement(entity, resimFromX, resimFromY, resimFromZ);
            MovedBetweenTicks.readAsBefore(entity, resimReadX, resimReadY, resimReadZ);
        }
    }

    /**
     * A run of the physics again is putting this body's frames back: where it was drawn and how far it was read to have
     * come, before the first. Once a run, whoever's frame ran it.
     */
    void noteResimulationStart(Entity entity) {
        if (resimulationPending) {
            return;
        }
        resimulationPending = true;
        resimFromX = entity.getX();
        resimFromY = entity.getY();
        resimFromZ = entity.getZ();
        resimReadX = resimFromX - entity.xo;
        resimReadY = resimFromY - entity.yo;
        resimReadZ = resimFromZ - entity.zo;
    }

    private boolean resimulationPending;
    private double resimFromX, resimFromY, resimFromZ;
    private double resimReadX, resimReadY, resimReadZ;

    /**
     * Set up before anything that begins with it reads it: the body found, the facing and the location taken from it
     * and the starting mode chosen, so a script's Begin Play, which follows the components', reads a mover that is
     * there. Unreal's {@code UMoverComponent} finds its updated component as it initialises, and takes its transform
     * and starting mode in its own {@code BeginPlay}, both before the actor's.
     */
    @Override
    public void onBeginPlay() {
        super.onBeginPlay();
        Entity entity = hostEntity();
        if (entity != null) {
            if (target == null || foundStandingBy) {
                findTarget(entity); // again after standing by: the body may have been turned since
            }
            foundStandingBy = false;
            pitchStandingBy = 0f;
            syncLocationFromWorld();
        }
        modes();
    }

    /** Its target was found by {@link #standInLevel}, its play not begun since. */
    private boolean foundStandingBy;

    /**
     * In the level before its body's first tick (doc 97), and again each time the body is found moved: whoever asks
     * where it is and what it faces is answered. Nothing once it has begun play.
     */
    public final void standInLevel() {
        Entity entity = hostEntity();
        if (entity == null || hasBegunPlay()) {
            return;
        }
        if (target == null || foundStandingBy) {
            findTarget(entity);
            foundStandingBy = true;
        }
        syncLocationFromWorld();
    }

    /**
     * The entity the tree runs on, found rather than given. Whether it may write to it or only read it comes from how
     * the prefab was attached: a mount without {@code ESMountFlags.CONTROL} changes nothing about the host, so wings on
     * a pig observe the pig while the prefab that is the boss drives it.
     */
    private void findTarget(Entity entity) {
        setTarget(new EntityMovementTarget(entity), tree() != null && tree().controlsHost());
        ownershipFollowsMount = true;
        state.pitch = pitchStandingBy;
        renderPitchO = pitchStandingBy;
    }

    /**
     * The pitch {@link #placeNow} gave it before its play began, which {@link #setTarget} does not read off the body as
     * it does the facing: a living body's is where its head looks.
     */
    private float pitchStandingBy;

    /** Simulate one tick. Called by whichever thing owns this mover, exactly once per tick. */
    public void tickMovement() {
        Entity entity = hostEntity();
        if (entity == null) {
            return; // nothing to move: an editor preview, or a tree with no host
        }
        if (target == null) {
            findTarget(entity); // a mover ticked by hand, nothing having put its tree into play
        } else if (ownershipFollowsMount) {
            refreshOwnership(entity);
        }
        choosePhysicsTarget(entity);
        adoptProxyRoleIfNotOurs(entity);
        settleInterpolating(entity);
        // here as well as inside solve(): a proxy's backend never calls solve, and its state still has to say where
        // the body is
        syncLocationFromWorld();
        // last tick's orientation, so the drawing sweeps to this tick's rather than snapping: vanilla's yBodyRotO
        // covers only the yaw, and a body that banks needs all three
        renderYawO = state.yaw;
        renderPitchO = state.pitch;
        renderRollO = state.roll;
        drawClock++;
        if (rolledBackSinceDispatch) {
            // a correction since the last round is a round of its own, as tickPredicted has it, on every copy: what
            // the tick about to run changes is not the correction's doing
            dispatchSettled(false);
        }
        if (ridingThisTick) {
            // a follow from before it got on is no move of the ride's, nor of the next walk off it
            MovedBetweenTicks.takeMoved(entity);
            takeTheRidingPose(entity);
            markStateDirty();
            dispatchSettled(true);
            return;
        }
        if (role == MovementRole.AUTONOMOUS && MovementHolds.isHeld(entity)) {
            // the world around it has not arrived: held still, nothing predicted or asked — a body in the physics too
            if (target instanceof PhysicsBodyTarget physical) {
                physical.holdStill();
            }
            return;
        }
        // the body followed after the steps since is there already: that move is this tick's, what else moved it is not
        Vec3 followed = MovedBetweenTicks.takeMoved(entity);
        double wasX = entity.getX() - followed.x;
        double wasY = entity.getY() - followed.y;
        double wasZ = entity.getZ() - followed.z;
        absorbExternalPush(entity);
        if (target instanceof PhysicsBodyTarget physical) {
            pullPhysics(physical); // doc 61
        }
        backend.tick(this, entity);
        noteTravel(entity);
        frameOverride = NO_FRAME_YET; // this tick's, taken or not — never the next one's
        rememberOurOwnVelocity(entity);
        applyOrientation();
        boolean simulated = ownsTarget && role != MovementRole.SIMULATED && !interpolating;
        if (simulated) {
            noteBaseChange();
        }
        if (supportsBasedMovement && state.hasMovementBase() && (isInterpolating() || simulated)) {
            BasedRiders.track(this, entity.level());
        }
        followDrawnFrame(entity);
        // the warp windows' script events, now that the tick is solved: they are raised inside the layered move loop,
        // and a handler that plays a montage edits the list that loop walks (see WarpEvents). After the backend, so a
        // replay's many solves raise one round of events; the backend mutes them while it replays.
        if (warpEvents != null) {
            warpEvents.drain();
        }
        if (ownsTarget) {
            ServerPlayerBookkeeping.afterMoved(entity, wasX, wasY, wasZ, state.up(bookkeepingUp));
            clearFallDistanceIfTheModeSaysSo(entity);
            settleStance(entity);
            publishVanillaFlags(entity);
            strideVanillaLimbs(entity);
        }
        if (pulsedFlags != 0) {
            // a one-shot press has now been simulated; nothing else will take it back
            commandedFlags &= ~pulsedFlags;
            setIntentFlag(pulsedFlags, false);
            pulsedFlags = 0;
        }
        // the solver may have changed anything in the state and knows nothing of components, so this says "look at
        // me" and the schema works out what moved, rather than a hand-written comparison of the replicated fields
        markStateDirty();
        // the tick's tag changes and the rest, once, last, as Unreal's FinalizeFrame applies the frame first: a
        // listener reads the settled stance and flags, and a jump it pulses is next tick's rather than cleared a
        // moment ago
        dispatchSettled(true);
    }

    /**
     * The limb swing vanilla draws a driven body's legs from ({@code walkAnimation}), stepped by how far the body came
     * this tick: {@code LivingEntity.calculateEntityAnimation}, run after the move. Vanilla's own calls come earlier in
     * the entity's tick and read a stride of nothing, so {@code LivingEntityMixin} skips them for a driven body.
     *
     * <p>The stride is measured across the body's up (doc 43): a body walking up a wall has come no way along the
     * world's horizontal. A flying animal counts its climb too, as in vanilla.
     *
     * <p>On a base, the stride is the body's own across it: its velocity, which leaves the base out. How far it came
     * holds the base's travel whenever the base moved before the body's tick, and a body standing on a sailing boat
     * walked in place.
     */
    private void strideVanillaLimbs(Entity entity) {
        if (!(entity instanceof LivingEntity living) || DrivenEntities.drivingMover(entity) != this) {
            return;
        }
        Vector3f came = getMovementBase() != null
                ? velocity(new Vector3f()).div(20f) // per second → per tick
                : new Vector3f((float) (entity.getX() - entity.xo), (float) (entity.getY() - entity.yo), (float)
                        (entity.getZ() - entity.zo));
        MovementUtils.worldToLocal(upDirection(new Vector3f()), came);
        float stride =
                entity instanceof FlyingAnimal ? came.length() : (float) Math.sqrt(came.x * came.x + came.z * came.z);
        ((LivingEntityInvoker) living).entitystudio$updateWalkAnimation(stride);
    }

    /**
     * Whether the world may shove this body: fireworks, explosions, currents, other entities.
     *
     * <p>On by default, so an unconfigured mover behaves like a Minecraft entity. Off is for a body that is not a
     * physical object in the world's sense: a lift, a cutscene rig, a boss that decides where it stands. A switch, not
     * a scale: "how much" already has an owner in vanilla ({@code KNOCKBACK_RESISTANCE},
     * {@code EXPLOSION_KNOCKBACK_RESISTANCE}, applied before the push reaches us).
     */
    @Configurable(name = "es.movement.pushed_by_the_world", tips = "es.movement.pushed_by_the_world.tips")
    protected boolean pushedByTheWorld = true;

    /** Whether the world may shove this body — see {@link #pushedByTheWorld}. */
    public boolean isPushedByTheWorld() {
        return pushedByTheWorld;
    }

    public void setPushedByTheWorld(boolean pushed) {
        this.pushedByTheWorld = pushed;
    }

    /**
     * Whether the body is carried again after the level has ticked — Unreal's {@code bSupportsKinematicBasedMovement},
     * on by default as there. Off, a base that moves after the body's tick (a rigid body, a later-ticking entity)
     * leaves the body a tick behind and On Based Movement Applied is never raised; the carry at the start of each tick
     * still happens. Off suits a crowd of bodies that never stand on anything that moves.
     */
    @Configurable(name = "es.movement.supports_based_movement", tips = "es.movement.supports_based_movement.tips")
    protected boolean supportsBasedMovement = true;

    public boolean isSupportsBasedMovement() {
        return supportsBasedMovement;
    }

    public void setSupportsBasedMovement(boolean supports) {
        this.supportsBasedMovement = supports;
    }

    /**
     * What the body is to the level's rigid bodies ({@link RigidBodyInteraction}): walls to it, as to Unreal's Mover
     * (the default); pushed by its body's shape, as a vanilla entity is; or itself a rigid body — the physics backend,
     * Unreal's ChaosMover (doc 61), driven by its modes through a {@link PhysicsBodyTarget}, its client predicting
     * it and running its frames again with the physics where the server disagrees ({@link PhysicsPrediction}).
     */
    @Configurable(name = "es.movement.rigid_bodies", tips = "es.movement.rigid_bodies.tips")
    protected RigidBodyInteraction rigidBodies = RigidBodyInteraction.WALLS;

    public RigidBodyInteraction getRigidBodies() {
        return rigidBodies;
    }

    public void setRigidBodies(RigidBodyInteraction interaction) {
        this.rigidBodies = interaction == null ? RigidBodyInteraction.WALLS : interaction;
    }

    /** Whether the physics backend is chosen: the body a rigid body the physics moves. */
    public boolean isPhysicsBackend() {
        return rigidBodies == RigidBodyInteraction.PHYSICS;
    }

    /** Whether the body is a rigid body the physics moves now: the backend on, and not kept off it (riding). */
    public boolean movesInThePhysics() {
        return target instanceof PhysicsBodyTarget;
    }

    /** This tick's steps leave the body where it is: nothing of its driver's ran ({@link ServerPrediction}). */
    void holdBodyStill() {
        if (target instanceof PhysicsBodyTarget physical) {
            physical.holdStill();
        }
    }

    /**
     * What {@code deltaMovement} held when this mover last finished with it, blocks per tick. Not state: a record of
     * what we wrote, to tell our writes from everybody else's; restored by a rollback it would describe a tick that no
     * longer happened.
     */
    private final Vector3f ourLastVelocity = new Vector3f();

    private boolean haveWrittenVelocity;

    /**
     * Below this a difference is noise, not a shove. Blocks per tick. {@code LivingEntity.aiStep} zeroes any component
     * of {@code deltaMovement} under 0.003, a difference we did not make of at most 0.003√3 ≈ 0.0052, so this sits just
     * above it. The gentlest real push, a water current, is about 0.014.
     */
    private static final float PUSH_EPSILON = 0.006f;

    /**
     * Anything that wrote {@code deltaMovement} since our last tick was pushing this body.
     *
     * <p>{@code EntityMovementTarget.sweep} assigns {@code deltaMovement} from the mover's velocity every tick, so a
     * shove written from outside would be overwritten before it displaced anything. That is every push in the game:
     * {@code LivingEntity.knockback}, a firework boosting an elytra, {@code Explosion}, {@code Entity.push}, fluid
     * currents, bubble columns, and every block that bounces or grabs.
     *
     * <p>The difference is the push whether the source assigned or added: an added {@code Z} leaves {@code Z}; an
     * assigned {@code X} over our {@code Y} leaves {@code X − Y}, which added to our velocity of {@code Y × 20} gives
     * {@code X × 20}, as asked.
     *
     * <p>It becomes a layered move, not velocity: a replayed tick is reproduced from a snapshot, a {@code MoveInput}
     * and the world, and a velocity written from the side is in none of them. Additive and one tick long, as a push is
     * an event, not a force over time.
     *
     * <p>Whose shove it is follows one rule, by where it is written (doc 54). What is written inside the body's own
     * move (the blocks it stands in and lands on, a bubble column, a slime block, a mod's block) is part of the frame:
     * {@code EntityMixin} hands it over where vanilla writes it ({@link #absorbWorldPush}), every copy that runs the
     * solver takes it, and a replay takes it again. Everything written between two of the body's ticks (another body
     * walking into it, a blow, a blast, a rocket, a current from {@code baseTick}, a trident, a mod's push) is outside
     * its simulation; so, on the steering client, is the server's own velocity echoed back on every hurt
     * ({@code ServerEntity.sendChanges}'s {@code hurtMarked} branch). Only the server has the world as it is, so:
     *
     * <ul>
     *   <li>The server takes it. For a body a client drives ({@link #isDrivenByAClient}) it goes on the soonest frame
     *       that client has not run and the client is told (Unreal's {@code Schedule Layered Move (Authority)}, see
     *       {@link #scheduleForTheDriver}), so both ends run it on the same frame uncorrected. Any other body takes it
     *       next tick.
     *   <li>The steering client ({@link MovementRole#AUTONOMOUS}) takes none. It draws every other body late
     *       ({@code ProxyTimeline}), so a shove worked out from where it saw a boss is one the server did not make;
     *       before this rule that was most of a boss fight's corrections. What it could have worked out itself (a
     *       current, its own riptide) reaches it three frames later, on the same frame as the server: the price of one
     *       rule for everything vanilla and mods write, chosen by the user over exceptions (doc 54). A shove that has
     *       to land at once belongs in the simulation, as a mode or layered move, as gliding and levitation do.
     *   <li>A proxy runs no solver ({@link #mayAbsorbPushes}): it is drawn from the server's frames, which write its
     *       {@code deltaMovement} every tick, and would read each as a push.
     *   <li>A mover merely watching a host (wings on a pig) must not decide the pig was shoved. No check of its own is
     *       needed: {@link #adoptProxyRoleIfNotOurs}, just before the call site, already demoted any mover that does
     *       not own its target.
     * </ul>
     *
     * <p>Both simpler rules failed. Taking none on the client made bubble columns, the same block running the same
     * vanilla method on both ends, sink the client while the server rose. Taking all of it was wrong because
     * {@code Entity.push} runs on the client from its late copy of the other body, and the hurt echo reaches the
     * client's player. Exempting the current on the steering client lost it on replay: it was put on the body between
     * frames, which nothing a replay re-runs carries.
     *
     * <p>One obligation remains: every vanilla write to {@code deltaMovement} we reimplemented must be suppressed, or
     * the server takes it for a shove. That is what {@code PlayerMixin} and {@code LocalPlayerMixin} are for.
     */
    private void absorbExternalPush(Entity entity) {
        if (!mayAbsorbPushes()) {
            haveWrittenVelocity = false; // whatever it holds now is not ours to compare against
            return;
        }
        if (!haveWrittenVelocity) {
            return; // no baseline yet: the first tick would read the body's whole existing motion
        }
        Vec3 now = entity.getDeltaMovement();
        /*
         * A velocity that was cleared or damped is not a shove. Vanilla's own per-tick handling zeroes or scales down
         * what we wrote, even walking on flat ground, and read as a shove that difference became a layered move
         * cancelling the walk: a body at about half speed, oscillating out of phase on both ends and corrected several
         * times a second. A shove leaves motion behind; "everything we asked for is gone" is somebody's bookkeeping.
         */
        if (isOurOwnVelocityDecaying(now)) {
            return;
        }
        float dx = (float) now.x - ourLastVelocity.x;
        float dy = (float) now.y - ourLastVelocity.y;
        float dz = (float) now.z - ourLastVelocity.z;
        if (dx * dx + dy * dy + dz * dz < PUSH_EPSILON * PUSH_EPSILON) {
            return;
        }
        if (role == MovementRole.AUTONOMOUS) {
            // the server's to decide, and it puts it on one of this copy's frames — see above
            MoveDebug.push(
                    this,
                    "left to the server",
                    ourLastVelocity.x,
                    ourLastVelocity.y,
                    ourLastVelocity.z,
                    (float) now.x,
                    (float) now.y,
                    (float) now.z);
            return;
        }
        if (target instanceof PhysicsBodyTarget physical) {
            // a body in the physics is shoved as one (doc 61): into its velocity, which its drive then meets
            MoveDebug.push(
                    this,
                    "into the body",
                    ourLastVelocity.x,
                    ourLastVelocity.y,
                    ourLastVelocity.z,
                    (float) now.x,
                    (float) now.y,
                    (float) now.z);
            physical.push(dx * 20f, dy * 20f, dz * 20f);
            return;
        }
        // per tick out there, per second in here
        var push =
                LinearVelocityMove.push(new Vector3f(dx * 20f, dy * 20f, dz * 20f), 0f, MoveMixMode.ADDITIVE_VELOCITY);
        int frame = scheduleForTheDriver(push);
        MoveDebug.push(
                this,
                frame == NO_FRAME_YET ? "taken" : "put on frame " + frame,
                ourLastVelocity.x,
                ourLastVelocity.y,
                ourLastVelocity.z,
                (float) now.x,
                (float) now.y,
                (float) now.z);
        if (frame == NO_FRAME_YET) {
            addLayeredMove(push);
        }
    }

    /**
     * Puts a shove the server decided on onto the soonest frame the client steering this body has not run, and tells
     * that client — Unreal's {@code Schedule Layered Move (Authority)}: both ends run it on that frame, so the client
     * is not corrected for a shove it could not have seen coming.
     *
     * <p>Which frame is ours, not Unreal's. Unreal puts an authority's event a fixed
     * {@code EventSchedulingMinDelaySeconds} ahead (0.3 by default) because its proxies resimulate on the same frames
     * and every client's round trip must fit. Ours are drawn from the server's frames and simulate nothing, so only the
     * steering client has to be in time, and its own round trip is the wait: about as late as vanilla's knockback
     * packet, bounded as {@link #soonestFrameItsDriverHasNotRun} says. A script's scheduling still waits
     * {@link #eventSchedulingMinDelay}.
     *
     * <p>A client gone quiet is still the one steering. This copy runs the body only on its frames and stands on the
     * last while it is silent ({@link ServerPrediction#tick}), so the shove waits with everything else scheduled
     * there. Taken at once instead, it moved only this copy, and the client was corrected when it spoke again. On
     * resuming the client reads what came before it runs a tick, so the shove is on time.
     *
     * <p>One shove a silence. Standing still, the body is felt from rest every tick (a body pushing into it pushes
     * again, a second blow knocks back from nothing), and all of it would land summed on one frame, a launch nobody
     * dealt. The first is kept, as a stalled vanilla client takes only the last velocity it was sent.
     *
     * @return the frame, or {@link #NO_FRAME_YET} when there is nobody to agree with (no client driving it, no frame
     *         run yet, or a full queue); the shove is then this copy's alone, next tick
     */
    private int scheduleForTheDriver(LayeredMove push) {
        MoveNetwork.Driver driver = isDrivenByAClient() ? MoveNetwork.driverOf(hostEntity()) : null;
        if (driver == null || lastSimFrame == NO_FRAME_YET) {
            return NO_FRAME_YET;
        }
        // a silence is known by the frame the body stands on through it
        boolean silent = prediction.isStopped();
        if (silent && silentShoveFrame != NO_FRAME_YET && silentShoveOn == prediction.lastAppliedSeq()) {
            return silentShoveFrame;
        }
        int frame = soonestFrameItsDriverHasNotRun(driver.player());
        long origin = nextAuthorityOrigin++;
        if (!scheduled.schedule(origin, frame, push)) {
            return NO_FRAME_YET;
        }
        MoveNetwork.sendScheduled(driver, origin, frame, null, push);
        silentShoveFrame = silent ? frame : NO_FRAME_YET;
        silentShoveOn = prediction.lastAppliedSeq();
        return frame;
    }

    /**
     * The soonest of this body's frames the client steering it can still run on time if told now.
     *
     * <p>Counted from the newest request it sent, the frame it had run when it last spoke: it runs one frame per tick
     * this takes to reach it (a round trip, the request having been sent half of one ago), and since it reads this
     * only at the start of a tick it may run one more first. Plus three frames (two left a big knockback replayed a
     * frame late now and then). Never sooner than the next frame this copy runs. One that arrives late anyway is put in
     * place by a replay ({@link #applyReceivedScheduled}), still not a correction.
     *
     * <p>Never more than twice as late as Unreal would put it: {@link #eventSchedulingMinDelay} past the newest client
     * frame this copy holds — those taken to run this tick, plus up to that delay's worth of the waiting requests
     * ({@link ServerPrediction#backlog}), moves that arrived rather than numbers that were said. Both inputs above are the client's to say (the round trip is its keep-alive
     * answer, the newest request whatever number it sent), so without this a client claiming a request far ahead,
     * answering the keep-alive late or sending its buffer early would have every blow put where it never arrives.
     *
     * <p>The bound counts past the waiting requests, not from the frame this copy last ran: those requests (and the
     * ones this tick took off the queue) are frames the client already ran, and counted from the frame run the bound
     * fell on frames the client was past, so every blow landed late.
     */
    private int soonestFrameItsDriverHasNotRun(ServerPlayer driver) {
        int heard = prediction.newestHeard();
        int from = heard == ServerPrediction.NONE_HEARD ? lastSimFrame : Math.max(lastSimFrame, heard);
        int roundTrip = (int) Math.ceil(Math.max(0, driver.connection.latency()) / 50.0);
        long held = (long) Math.max(lastSimFrame, prediction.lastAppliedSeq())
                + Math.min(prediction.backlog(), schedulingDelayFrames());
        return (int) Math.min((long) from + roundTrip + 3, held + schedulingDelayFrames());
    }

    /**
     * A shove the body's own move met, handed over by {@code EntityMixin} where vanilla writes it inside
     * {@code Entity.move}, the one place it can be told apart: what the blocks it stands in do
     * ({@code checkInsideBlocks}), what the block it lands on does ({@code EntityMovementTarget.landOn}) and what the
     * block it stands on does, once a frame ({@code EntityMovementTarget.stepOnTheFloor}). The same channel as
     * {@link #absorbExternalPush}, an additive one-tick layered move, for the same reason.
     *
     * <p>Taken by every copy that simulates, the steering client included: it is met during the frame's own move, so
     * the same frame meets it on both ends and again on a replay. Everything written between ticks is the server's
     * ({@link #absorbExternalPush}). Counted as this body's own velocity from here on, so the next tick's difference
     * does not read it as a second, foreign shove (which matters for a move vanilla makes between ticks itself, a
     * riptide's lift).
     *
     * <p>Gated the same way: {@link #pushedByTheWorld} is the author's switch, and a copy that does not run the solver
     * is told the answer.
     *
     * @param push the difference the world made, per tick, in world space
     */
    public void absorbWorldPush(Vec3 push) {
        if (!mayAbsorbPushes()) {
            return;
        }
        // ours from here: the next tick's difference is everything else that wrote since
        ourLastVelocity.add((float) push.x, (float) push.y, (float) push.z);
        if (push.lengthSqr() < PUSH_EPSILON * PUSH_EPSILON) {
            return;
        }
        addLayeredMove(LinearVelocityMove.push(
                new Vector3f((float) push.x * 20f, (float) push.y * 20f, (float) push.z * 20f),
                0f,
                MoveMixMode.ADDITIVE_VELOCITY));
    }

    /**
     * Whether this copy may turn a write it did not make into a layered move. One method for both absorbers: they see
     * different moments (between ticks, inside {@code Entity.move}) but ask one question, and answering it differently
     * would absorb a bubble column while refusing a firework.
     */
    private boolean mayAbsorbPushes() {
        return pushedByTheWorld && role.simulates();
    }

    /**
     * Whether what we see is our own velocity being damped rather than a shove; without this
     * {@link #absorbExternalPush} cancels the walk (see the comment there).
     *
     * <p>The test is geometric: vanilla's per-tick handling (friction, drag, soul sand) only scales our velocity down
     * along the direction it already had, while a shove (a firework, an explosion, a current, another entity) changes
     * the direction or makes it bigger. None can be written as {@code k × ours} with {@code k} in 0..1.
     *
     * <p>The tolerance is on the perpendicular part, not the length. A shove straight along the direction of travel
     * looks most like damping, so it is judged by {@code k} alone: anything faster, or backwards, is a shove.
     */
    private boolean isOurOwnVelocityDecaying(Vec3 now) {
        // vertical and horizontal are judged separately: as one 3-D vector, gravity speeding a falling body along its
        // own direction reads as a shove, so a knock-up had its fall absorbed and its rise not, and the arc stuttered
        float ourY = ourLastVelocity.y;
        // vanilla's gravity, as the per-tick step it writes into deltaMovement (blocks/s² → /tick²)
        float gravityStep = env.gravity / 400f + PUSH_EPSILON;
        if (Math.abs((float) now.y - ourY) > gravityStep) {
            return false; // more vertical change than falling can account for: somebody shoved
        }
        float ourX = ourLastVelocity.x;
        float ourZ = ourLastVelocity.z;
        float lengthSq = ourX * ourX + ourZ * ourZ;
        if (lengthSq < 1e-10f) {
            // we were going nowhere horizontally, so any horizontal motion arrived from outside
            return (float) (now.x * now.x + now.z * now.z) < PUSH_EPSILON * PUSH_EPSILON;
        }
        // k is how much of our own horizontal velocity survives; friction only ever shrinks it
        float k = (float) (now.x * ourX + now.z * ourZ) / lengthSq;
        if (k < 0f || k > 1f) {
            return false; // reversed or sped up: nothing vanilla's own drag can do
        }
        float perpX = (float) now.x - k * ourX;
        float perpZ = (float) now.z - k * ourZ;
        return perpX * perpX + perpZ * perpZ < PUSH_EPSILON * PUSH_EPSILON;
    }

    /**
     * A backend has just replayed this mover outside {@link #tickMovement}: a correction, or a scheduled effect for a
     * frame already run. The body's velocity is now the replay's, this mover's own simulation, so it is what the next
     * tick compares against; otherwise {@link #absorbExternalPush} would apply the replay's difference again as a
     * shove the server never made.
     */
    void afterReplay(Entity entity) {
        rememberOurOwnVelocity(entity);
    }

    /** The other half of {@link #absorbExternalPush}: what we leave is what we compare against. */
    private void rememberOurOwnVelocity(Entity entity) {
        Vec3 left = entity.getDeltaMovement();
        ourLastVelocity.set((float) left.x, (float) left.y, (float) left.z);
        haveWrittenVelocity = true;
    }

    /**
     * The half of {@link MovementMode#clearsFallDistance} that may touch the world. Fall distance is the entity's,
     * written by {@code Entity.move} (the piece of vanilla this project keeps), so a mode states the property and this
     * reads it once after the simulation. Vanilla does it in three unrelated places (climbing, flight, elytra).
     * Without it, sliding down thirty blocks of ladder is thirty blocks of fall damage at the bottom.
     *
     * <p>Only for a body this mover owns: a prefab watching a pig must not decide the pig's fall damage. Idempotent,
     * so safe under replay.
     */
    private void clearFallDistanceIfTheModeSaysSo(Entity entity) {
        MovementMode mode = modes().get(state.modeId);
        if (mode != null && mode.clearsFallDistance(state)) {
            entity.resetFallDistance();
        }
    }

    /**
     * A mover that does not decide where its body is, is a proxy, whatever it thought it was.
     * {@link MovementRole#AUTHORITY} is the default, right for most movers (on a server, owning what they move). It is
     * wrong in two ways that mean the same thing:
     *
     * <ul>
     *   <li>On a client: the position is the server's, and the full solver would fight the interpolation applying it.
     *   <li>Not owning its target (see {@link #setTarget(IMovementTarget, boolean)}): on the server two authorities
     *       would push one body.
     * </ul>
     *
     * <p>Both mean "this copy reports, it does not decide", which {@link MovementRole#SIMULATED} says, and its backend
     * reads a body instead of moving one. Here rather than at each construction site because there are several, and
     * the prefab-tree one has nobody to assign it anything. ({@code StudioBody} answers
     * {@link MovementRole#unclaimed} for a body with no mover yet.)
     */
    private void adoptProxyRoleIfNotOurs(Entity entity) {
        if (role == MovementRole.AUTHORITY && (entity.level().isClientSide || !ownsTarget)) {
            setRole(MovementRole.SIMULATED);
            setBackend(SimulatedBackend.INSTANCE);
            warnIfVelocityIsNotBroadcast(entity);
        }
    }

    /**
     * Vanilla withholds the velocity of some entity types, and a mover watching one reads zero.
     * {@code EntityType.defaultTrackDeltasSupplier()} excludes {@code PLAYER}, {@code WITHER}, {@code BAT}, both item
     * frames, {@code PAINTING}, {@code LEASH_KNOT}, {@code END_CRYSTAL} and {@code LLAMA_SPIT}. A mover that only
     * watches its host ({@code SimulatedBackend.observe}) reads {@code getDeltaMovement}, which for those is nothing,
     * so the animation graph blends an idle over a moving body. A mover that drives its body is told its velocity on
     * its own channel.
     *
     * <p>{@code ESPlayerVelocity} turns the player's broadcast on; the other eight are left alone, so this warns once
     * for a wither or a bat, since zero looks exactly like standing still.
     */
    private void warnIfVelocityIsNotBroadcast(Entity entity) {
        if (!entity.level().isClientSide || ownsTarget || entity.getType().trackDeltas()) {
            return;
        }
        EntityStudio.LOGGER.warn(
                "[es] a mover is watching a {} — vanilla "
                        + "does not broadcast that type's velocity, so this copy will read zero and "
                        + "anything blending on speed will see it standing still",
                BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType()));
    }

    /**
     * Settles whether this copy draws its body from the server's frames ({@link #interpolating}): a proxy of a body
     * this mover drives, which is a client's copy of a body somebody else moves, since a server's proxy only watches
     * its host ({@link #refreshOwnership}). Once a tick, before anything reads the state.
     *
     * <p>What was said before it started is in {@link #state} (the snapshot of a mover whose control just went to
     * somebody else, or one just handed its body), and the next difference applies on top of it, so {@link #received}
     * starts there. Nothing is filed under a frame until the server says something, so the body is not drawn at a
     * frame it was never at.
     *
     * <p>With where the body stands, taken from the entity first. A fresh state is at the origin until the first tick
     * reads the world, and the server sends a location only when it changes: a tree built late or on this side alone
     * (a reload) was told only differences, the first of which filed the origin, and the body was drawn there, in an
     * unloaded chunk where nothing ticks it again.
     */
    private void settleInterpolating(Entity entity) {
        boolean now = role == MovementRole.SIMULATED && ownsTarget;
        if (now == interpolating) {
            return;
        }
        interpolating = now;
        replicated.clear();
        if (now) {
            state.setLocationWorld(entity.getX(), entity.getY(), entity.getZ());
            received.copyFrom(state);
        }
    }

    /**
     * Draws a client's copy of a body somebody else moves as the server had it at this tick's frame of the timeline
     * ({@code ProxyTimeline}) — Unreal's interpolated simulated proxy, which Mover recommends for every body this
     * client does not steer ("Characters controlled by other players are typically poor candidates for forward
     * prediction").
     *
     * <p>Nothing is guessed: state, position and velocity are all the frame the server said them at. The timeline
     * holds when it runs out of frames rather than extrapolating, and between ticks the drawing lerps from frame to
     * frame as for anything vanilla draws. A body put more than {@link #TELEPORT_BLOCKS} away is drawn there, not slid.
     */
    void presentReplicated(Entity entity) {
        ProxyTimeline timeline = ESLevelRuntime.timelineOf(entity.level());
        MoveState told = timeline == null ? null : replicated.at(timeline.frame());
        if (told == null) {
            return; // nothing said yet: where the spawn put it
        }
        double fromX = entity.getX();
        double fromY = entity.getY();
        double fromZ = entity.getZ();
        drawnAngularVelocityFrom.set(state.angularVelocityDegrees);
        MovementBase held = state.liveMovementBase();
        state.copyFrom(told);
        if (state.hasMovementBase()) {
            // on the base as this client draws it, not where the server saw it: they are a round trip and an
            // interpolation apart, and a rider placed by the server's capture slides about on the deck it is drawn on,
            // as Unreal's does (doc 58). A base this client cannot find leaves it where the server's capture puts it
            if (held != null && state.isOnMovementBase(held) && held.isValidBase()) {
                state.rebindMovementBase(held);
            } else {
                based.resolveIn(entity.level());
                state.resolveMovementBase(based);
            }
            state.catchUpWithMovementBase(); // in the air off it too: drawn off the deck as this client has it
        }
        if (entity.isPassenger()) {
            // a passenger is where its vehicle seats it, and vanilla's interpolation draws the vehicle, not this
            // timeline: the frame's position would put the rider ahead of the seat. The state is the frame's all the
            // same
            state.setLocationWorld(fromX, fromY, fromZ);
            return;
        }
        double x = state.locationX();
        double y = state.locationY();
        double z = state.locationZ();
        entity.setPos(x, y, z);
        entity.setDeltaMovement(state.velocity.x / 20.0, state.velocity.y / 20.0, state.velocity.z / 20.0);
        double dx = x - fromX;
        double dy = y - fromY;
        double dz = z - fromZ;
        if (leftRunningHere) {
            // back a round trip from where it was run to (doc 61 §3.16): drawn catching up as from a correction
            leftRunningHere = false;
            noteVisualDisplacement(entity, fromX, fromY, fromZ);
        } else if (dx * dx + dy * dy + dz * dz > TELEPORT_BLOCKS * TELEPORT_BLOCKS) {
            entity.setOldPosAndRot();
            renderYawO = state.yaw;
            renderPitchO = state.pitch;
            renderRollO = state.roll;
            drawnAngularVelocityFrom.set(state.angularVelocityDegrees);
        }
    }

    /**
     * What this copy was told is the last there is, and nobody moves the body any more: it stands there, not still on
     * its way as it was then. For a body seen from afar whose chunk is gone.
     */
    public void standWhereTold() {
        MoveState told = replicated.at(replicated.newestFrame());
        for (MoveState each : told == null ? new MoveState[] {state} : new MoveState[] {told, received, state}) {
            each.velocity.zero();
            each.angularVelocityDegrees.zero();
        }
    }

    /**
     * Unreal's {@code TeleportThreshold} for an interpolated body, 500 cm: two frames further apart than this are a
     * teleport, drawn at the second rather than lerped across.
     */
    static final double TELEPORT_BLOCKS = 5.0;

    /** The newest frame the server has said anything about this body at, or {@code Long.MIN_VALUE}. Tests and the debugger. */
    public long newestReplicatedFrame() {
        return replicated.newestFrame();
    }

    /**
     * Whether this copy draws its body from the server's frames — see {@link #presentReplicated}. Not while it runs it
     * here ({@link #runsHere}), when what the server says still goes on the timeline, for when it stops.
     */
    public boolean isInterpolating() {
        return interpolating && !runsHere();
    }

    // ---- where a watched body is looking (client only) ----
    //
    // Vanilla's look angles, which vanilla sends and nothing of ours does: eased over the steps the packet asks for,
    // as LivingEntity.lerpTo does. The body itself is drawn from the server's frames (presentReplicated).

    private float lerpYRot;
    private float lerpXRot;
    private int lerpSteps;

    // ---- the drawn body catching up with the simulated one (client only) ----
    //
    // On the mover, not on an entity class: it exists because the mover's and the server's answers differ, and it is
    // spent by the mover's clock.

    /** How far behind its own simulation the drawn body is, and shrinking. */
    private double offsetX, offsetY, offsetZ;

    private double prevOffsetX, prevOffsetY, prevOffsetZ;

    /** Fraction of the offset that survives a tick. 0.7 spends about 90% of it in seven ticks. */
    private static final double OFFSET_DECAY = 0.7;
    /** Beyond this a correction is a teleport, and pretending otherwise is a body sliding across a room. */
    private static final double MAX_OFFSET = 2.0;

    /**
     * Says whose copy this is and installs the driver that role implies. {@link #setRole} is just the fact (a test may
     * want a replay backend on an authoritative mover); this is the pairing gameplay wants, with a fresh
     * {@link ReplayBackend} each time a copy becomes autonomous: a correction naming a move from the previous session
     * would restore a state from a different session.
     */
    public void assumeRole(MovementRole role) {
        if (this.role == role) {
            return;
        }
        // its body here is a stand-in for the server's, which the new role does without
        stopRunningHere();
        if (this.role == MovementRole.AUTONOMOUS) {
            // it refused broadcasts while it predicted, and a change-driven channel will not repeat what it skipped
            requestFullState();
            // and drop anything in flight about the session that ended: it names moves in the old numbering, and a
            // fresh ReplayBackend starts again at zero
            pendingCorrection = null;
            receivedFrameStates.clear();
            if (uplink != null) {
                uplink.forget();
            }
            // and what it had queued for a frame of its own prediction it will not now run
            ownEffects.clear();
            // and what was scheduled for this session's frames: the server's are the server's to run now, and this
            // copy's own, kept, would run in the next session at frames that mean something else there
            receivedScheduled.clear();
            scheduled.clear();
            // and the latched control rotation, or the ex-driver's last look stays the aim for good (the facing
            // memory is PlayerInputComponent's to forget when its body stops being steered)
            clearControlRotation();
        }
        setRole(role);
        if (role == MovementRole.AUTONOMOUS) {
            // the look a watcher was easing toward is a round trip old and this copy now steers; left armed, it would
            // turn the head back toward it
            lerpSteps = 0;
        }
        setBackend(
                switch (role) {
                    case AUTHORITY -> StandaloneBackend.INSTANCE;
                    case AUTONOMOUS -> new ReplayBackend();
                    case SIMULATED -> SimulatedBackend.INSTANCE;
                });
    }

    /**
     * What vanilla's position packet is still good for here: where the body is looking.
     *
     * <p>Nobody takes its position. A steering copy computed its own, and the server's is a round trip behind with no
     * sequence (corrections arrive on their own channel). A watching copy draws from the server's frames
     * ({@link #presentReplicated}); vanilla's packet leaves before the entity ticks, every second or third tick, so it
     * is a frame older than the rest and cannot go on the timeline beside it.
     *
     * <p>Nothing of ours carries the look angles, so a watching copy eases toward vanilla's over the packet's steps,
     * as {@code LivingEntity.lerpTo} does.
     */
    public void absorbReplicatedPosition(
            Entity entity, double x, double y, double z, float yRot, float xRot, int steps) {
        if (role == MovementRole.AUTONOMOUS) {
            return;
        }
        lerpYRot = yRot;
        lerpXRot = xRot;
        lerpSteps = Math.max(1, steps);
    }

    /** One step toward the look vanilla's packet asked for — see {@link #absorbReplicatedPosition}. */
    public void clientLerpStep(Entity entity) {
        if (lerpSteps <= 0) {
            return;
        }
        entity.setYRot(entity.getYRot() + Mth.wrapDegrees(lerpYRot - entity.getYRot()) / lerpSteps);
        entity.setXRot(entity.getXRot() + (lerpXRot - entity.getXRot()) / lerpSteps);
        lerpSteps--;
    }

    /** Spends a little of the outstanding offset. Once per client tick. */
    public void decayVisualOffset() {
        prevOffsetX = offsetX;
        prevOffsetY = offsetY;
        prevOffsetZ = offsetZ;
        offsetX *= OFFSET_DECAY;
        offsetY *= OFFSET_DECAY;
        offsetZ *= OFFSET_DECAY;
    }

    /**
     * Records that something moved this body without it moving itself, so the drawing lags and catches up rather than
     * jumping. As Unreal's {@code SmoothClientPosition_UpdateVisuals}, the drawing moves and the simulated body stays
     * where the correction put it; smoothing the simulation instead walks a character through walls it was corrected
     * out of.
     *
     * @param fromX where it was standing a moment ago, before the correction
     */
    public void noteVisualDisplacement(Entity entity, double fromX, double fromY, double fromZ) {
        // measured against the drawing's old position, not the one put back for the tick's reads
        MovedBetweenTicks.drawnFrom(entity);
        double dx = offsetX + (fromX - entity.getX());
        double dy = offsetY + (fromY - entity.getY());
        double dz = offsetZ + (fromZ - entity.getZ());
        if (dx * dx + dy * dy + dz * dz > MAX_OFFSET * MAX_OFFSET) {
            // too far to be a correction (a teleport, a respawn, a dimension change): smoothing it would slide the
            // body across the ground between
            offsetX = offsetY = offsetZ = 0;
            prevOffsetX = prevOffsetY = prevOffsetZ = 0;
            return;
        }
        offsetX = dx;
        offsetY = dy;
        offsetZ = dz;
        // the offset the frame lerps from moves too: the drawn body is lerp(p, old, now) + lerp(p, prevOffset,
        // offset), and the old position is about to become this one. Without this, a correction taken between ticks
        // (most frames at a high frame rate) moved the drawn body by (1 − p)·(here − old) in one frame, even when the
        // correction itself was nothing
        prevOffsetX += entity.xo - entity.getX();
        prevOffsetY += entity.yo - entity.getY();
        prevOffsetZ += entity.zo - entity.getZ();
        // and stop the renderer interpolating across the move: it would travel the jump and also carry the offset
        // that hides it, about twice the error. Vanilla's Entity.moveTo pairs every discontinuous move with this.
        entity.setOldPosAndRot();
    }

    /**
     * Turns the outstanding offset with the base the body stands on: it is a displacement on the deck, and left as it
     * pointed it would slide the body across the deck as it turns. Unreal turns its smoothing state with the base too.
     */
    private void rotateVisualOffset(Quaterniond turn) {
        if (offsetX == 0 && offsetY == 0 && offsetZ == 0 && prevOffsetX == 0 && prevOffsetY == 0 && prevOffsetZ == 0) {
            return;
        }
        Vector3d turned = turn.transform(offsetX, offsetY, offsetZ, basePosition);
        offsetX = turned.x;
        offsetY = turned.y;
        offsetZ = turned.z;
        turn.transform(prevOffsetX, prevOffsetY, prevOffsetZ, turned);
        prevOffsetX = turned.x;
        prevOffsetY = turned.y;
        prevOffsetZ = turned.z;
    }

    /** What to add to the drawn position this frame. Zero unless a correction just happened. */
    public Vec3 visualOffset(float partialTicks) {
        if (offsetX == 0 && offsetY == 0 && offsetZ == 0 && prevOffsetX == 0 && prevOffsetY == 0 && prevOffsetZ == 0) {
            return Vec3.ZERO;
        }
        return new Vec3(
                Mth.lerp(partialTicks, prevOffsetX, offsetX),
                Mth.lerp(partialTicks, prevOffsetY, offsetY),
                Mth.lerp(partialTicks, prevOffsetZ, offsetZ));
    }

    // ---- the pieces a backend composes ----
    //
    // Package-visible: they are the inside of a tick, and their order is a backend's business. Split because replay
    // hands back a recorded input instead of taking a fresh one, and runs the pair many times for one real tick.

    /**
     * Reads the world into this tick's {@link MoveEnv}.
     *
     * @param resimulating whether this is a tick being re-run rather than lived through — see
     *                     {@link MoveEnv#resimulating}
     */
    void sampleEnv(Entity entity, boolean resimulating) {
        MoveEnvSampler.sample(entity, env, settings, state.up(new Vector3f()));
        env.assets = montageAssets();
        env.montages = montagePlayer();
        env.moveGraphs = moveGraphAssets();
        env.entities = entityLocator;
        env.stanceRoom = stanceRoom;
        env.resimulating = resimulating;
        sampleWarping(entity);
    }

    // ---- motion warping (doc 34): what the montage move warps toward, read before each solve ----

    /** What the warp asks of user code, as events a script hears; made when first asked for. */
    @Nullable
    private transient WarpEvents warpEvents;

    /** This mover's warp events — see {@link com.lowdragmc.entitystudio.runtime.warp.WarpEvents}. */
    public WarpEvents warpEvents() {
        if (warpEvents == null) {
            warpEvents = new WarpEvents();
        }
        return warpEvents;
    }

    @Nullable
    private transient WorldEntityLocator warpLocator;

    @Nullable
    private transient Level warpLocatorOf;
    /** True for the length of a replay, so a script does not hear a warp begin twice. */
    transient boolean replaying;

    /** The two components {@link #sampleWarping} reads off the entity; see {@link #refreshWarpSources}. */
    @Nullable
    private transient MotionWarpingComponent warpComponent;

    @Nullable
    private transient AnimationBlueprintComponent warpBlueprint;

    @Nullable
    private transient ESEntityRuntime warpSourcesOf;

    private transient int warpSourcesEpoch = Integer.MIN_VALUE;

    /**
     * Finds the two components the warp samples from, and keeps the answer until the entity's shape changes
     * ({@code ESEntityRuntime.shapeEpoch()}).
     *
     * <p>The entity's shape, not this mover's tree's as for {@link #bodyShape()} and {@link #producers()}: these are
     * entity-level lookups across every mount (the controlling one first), so a second prefab with a warping component
     * changes the answer without touching this tree. Cached because the walk ran every tick and again per replayed
     * tick, and one correction replays the whole history.
     *
     * <p>Only a positive answer is remembered, and only while it is still running. The shape epoch does not move when
     * a component is switched off or on, which a script can do ({@code Set Component Enabled}). An {@code isActive()}
     * read per tick catches the switch-off (and a tree replaced by one of the same shape); re-walking while the answer
     * is absent catches the switch-on.
     *
     * <p>More than one warping component on an entity is an authoring mistake {@code find} resolves silently, so it
     * is counted whenever the shape changes, not only when the answer does (the extra one usually loses). Not covered:
     * a second component switched on later, or a mount's {@code CONTROL} flag flipped; both need the mistake to exist,
     * which this warns about as soon as it is visible.
     */
    private void refreshWarpSources(@Nullable ESEntityRuntime runtime) {
        int epoch = runtime == null ? Integer.MIN_VALUE : runtime.shapeEpoch();
        boolean shapeChanged = runtime != warpSourcesOf || epoch != warpSourcesEpoch;
        warpSourcesOf = runtime;
        warpSourcesEpoch = epoch;
        // refreshed independently: a body with a blueprint and no warping component should not re-walk for the
        // blueprint every tick because of the one it has not got
        if (shapeChanged || !stillRunning(warpBlueprint)) {
            warpBlueprint = runtime == null ? null : runtime.find(AnimationBlueprintComponent.class);
        }
        if (shapeChanged || !stillRunning(warpComponent)) {
            warpComponent = runtime == null ? null : runtime.find(MotionWarpingComponent.class);
            if (shapeChanged && warpComponent != null) {
                warnIfSeveralWarpComponents(runtime);
            }
        }
    }

    /** A remembered component is worth keeping only while it is the one {@code find} would return. */
    private static boolean stillRunning(@Nullable ESComponent component) {
        return component != null && component.isActive();
    }

    private static void warnIfSeveralWarpComponents(ESEntityRuntime runtime) {
        var all = runtime.findAll(MotionWarpingComponent.class, new ArrayList<>());
        if (all.size() < 2) {
            return;
        }
        // keyed on where they sit, not the entity: the same mistake in one prefab is one message however many bodies
        // wear it
        StringBuilder where = new StringBuilder();
        for (var candidate : all) {
            where.append(where.isEmpty() ? "" : ", ")
                    .append(candidate.owner() == null ? "?" : candidate.owner().name());
        }
        WarnOnce.warn(
                warpComponentsKey(where.toString()),
                "a body carries {} motion warping components ({}); its movement uses the one on the "
                        + "controlling mount and the others are never read",
                all.size(),
                where);
    }

    /** The {@code WarnOnce} key that says a body carries several warping components — for a test. */
    public static String warpComponentsKey(String owners) {
        return "warp-components:" + owners;
    }

    /** The warp targets the last sample handed the solver — for a test to see the sampling happened. */
    public WarpTargetSet stateEnvWarpTargetsForTest() {
        return env.warpTargets;
    }

    /**
     * The warping component the last sample paired this mover with, the one it reads. Remembered, not found again
     * each tick ({@link #refreshWarpSources}), so a debugger must ask this: a fresh find can name another (one switched
     * back on after the memo moved past it).
     */
    @Nullable
    public MotionWarpingComponent warpSource() {
        return warpComponent;
    }

    /**
     * The body's warp targets resolved for this tick, and the skeleton and scripts a window may need. Unreal reads all
     * three off the actor when its adapter is called; here they are sampled with the rest of the world so the solver
     * reads nothing live.
     */
    private void sampleWarping(Entity entity) {
        var runtime = ESEntityRuntime.of(entity);
        refreshWarpSources(runtime);
        var warping = warpComponent;
        var events = warpEvents();
        events.muted = replaying;
        env.rootMotionScripts = events;
        env.warpListener = events;
        var blueprint = warpBlueprint;
        env.skeleton = blueprint == null ? null : blueprint.montageSkeleton();
        // not judged twice in one tick: a snapshot taken for this tick's request already judged the switch-off
        // conditions, and a replay never does (resolveInto says why)
        boolean judge = !replaying && !warpSnapshotTaken;
        warpSnapshotTaken = false;
        if (warping == null) {
            env.warpTargets.removeAll();
        } else {
            warping.resolveInto(env.warpTargets, env.position, state.yaw, warpLocator(entity), events, judge);
        }
    }

    private WorldEntityLocator warpLocator(Entity entity) {
        if (warpLocator == null || warpLocatorOf != entity.level()) {
            warpLocator = new WorldEntityLocator(entity.level());
            warpLocatorOf = entity.level();
        }
        return warpLocator;
    }

    /**
     * The warp targets as this client sees the world, into this tick's request, as Unreal's backend does when it
     * produces a locally controlled body's input; why the request carries them is
     * {@link com.lowdragmc.entitystudio.core.warp.MotionWarpingIntentBlock}'s to say. Resolved from where the body
     * stands at the start of the tick, like the sample about to be taken, with the switch-off conditions judged here
     * rather than there. A body with no warping component puts nothing on the request.
     */
    private void snapshotWarpTargets() {
        Entity entity = hostEntity();
        if (entity == null) {
            return;
        }
        refreshWarpSources(ESEntityRuntime.of(entity));
        var warping = warpComponent;
        if (warping == null) {
            return;
        }
        var block = intentBuilder.block(MotionWarpingIntentBlock.TYPE);
        warpOwner.set(entity.getX(), entity.getY(), entity.getZ());
        var events = warpEvents();
        events.muted = false; // the live tick, whatever a correction replayed just before it
        warping.resolveInto(block.targets, warpOwner, state.yaw, warpLocator(entity), events, true);
        // the frame the bodies those targets follow were drawn at — what the server measures them against
        var timeline = ESLevelRuntime.timelineOf(entity.level());
        block.viewFrame = timeline == null || timeline.frame() == ProxyTimeline.NONE
                ? MotionWarpingIntentBlock.NO_FRAME
                : timeline.frame();
        warpSnapshotTaken = true;
    }

    /** Where the body stands for {@link #snapshotWarpTargets}; reused. */
    private final Vector3d warpOwner = new Vector3d();

    /** Set by {@link #snapshotWarpTargets}, spent by the sample that follows it — see {@link #sampleWarping}. */
    private transient boolean warpSnapshotTaken;

    /**
     * The tick's warp targets are the ones its request carries, when it carries any
     * ({@link com.lowdragmc.entitystudio.core.warp.MotionWarpingIntentBlock}): on the steering client and its replays
     * the ones it resolved; on the server running its requests the client's, as
     * {@link com.lowdragmc.entitystudio.core.warp.MotionWarpingIntentBlock#hold} takes them. That holds each to this
     * side's own of the same name by as far as the followed body went since the frame the client drew it at, to the
     * followed body when this side has none, and to where this side's body would let go of it ({@code Judge.letsGo},
     * the switch-off conditions; a place nothing here can let go of is not taken).
     *
     * <p>Stricter than Unreal, which takes the client's targets as they come: otherwise a client could warp its body
     * toward any point it liked.
     */
    private void takeWarpTargets(MoveInput input) {
        var asked = input.peekIntentBlock(MotionWarpingIntentBlock.TYPE);
        if (asked == null) {
            return; // nobody steering resolved any: the sample's own stand
        }
        if (prediction == null) {
            env.warpTargets.copyFrom(asked.targets);
            return;
        }
        Entity host = hostEntity();
        if (host == null) {
            return;
        }
        long now = host.level().getGameTime();
        // how far behind the client drew the bodies it followed: the frame it drew them at, to the tick being run,
        // and one more for where in that frame it drew them — its timeline's own furthest when it had none
        int behind = asked.viewFrame == MotionWarpingIntentBlock.NO_FRAME
                ? ProxyTimeline.MAX_FRAMES + 1
                : (int) Math.max(1, Math.min(TRAVEL_TICKS, now - asked.viewFrame + 1));
        MotionWarpingIntentBlock.hold(
                asked.targets,
                env.warpTargets,
                new MotionWarpingIntentBlock.Judge() {
                    @Override
                    public double margin(int entityId) {
                        Entity followed = entityId <= 0 ? null : host.level().getEntity(entityId);
                        return WARP_TOLERANCE_BLOCKS + (followed == null ? 0.0 : travelOver(followed, behind));
                    }

                    @Override
                    public boolean locate(int entityId, double[] at) {
                        Entity followed = host.level().getEntity(entityId);
                        if (followed == null) {
                            return false;
                        }
                        at[0] = followed.getX();
                        at[1] = followed.getY();
                        at[2] = followed.getZ();
                        return true;
                    }

                    @Override
                    public boolean letsGo(WarpTarget target) {
                        var warping = warpComponent;
                        return warping != null
                                && warping.switchOffConditions()
                                        .wouldCancel(target, env.position, state.yaw, warpLocator(host));
                    }

                    @Override
                    public boolean bounds(String name) {
                        var warping = warpComponent;
                        return warping != null && warping.switchOffConditions().canLetGo(name);
                    }
                },
                heldTargets);
        if (MoveDebug.logCorrections && !heldTargets.equals(asked.targets)) {
            EntityStudio.LOGGER.info(
                    "[es][server] warp targets at frame {} held to ours: " + "theirs {} ours {} took {}",
                    input.tick,
                    asked.targets,
                    env.warpTargets,
                    heldTargets);
        }
        env.warpTargets.copyFrom(heldTargets);
    }

    /** Reused by {@link #takeWarpTargets}. */
    private final WarpTargetSet heldTargets = new WarpTargetSet();

    /**
     * How far {@code entity} went in its last {@code ticks} game ticks, blocks: the furthest a copy drawn that many
     * ticks behind can have it from where it is now. Its driving mover's own count ({@link #travelOverLastTicks}), or
     * vanilla's motion that many times over without one.
     *
     * <p>The way it went, not its speed now: a body that dashed and stopped is still as far from where a watcher draws
     * it as the dash took it.
     */
    public static double travelOver(Entity entity, int ticks) {
        MovementComponent mover = ESEntityRuntime.drivingMover(entity);
        return mover != null
                ? mover.travelOverLastTicks(entity.level().getGameTime(), ticks)
                : entity.getDeltaMovement().length() * ticks;
    }

    /**
     * How far this mover's body went in each of the last {@link #TRAVEL_TICKS} game ticks, a ring by game time.
     * Everything that moved it, counted from where its last tick left it: its own moves (however many a server runs
     * for its client in one tick), a teleport or a shove between ticks.
     */
    private final float[] travelByTick = new float[TRAVEL_TICKS];
    /** The game tick the newest slot of {@link #travelByTick} is for; {@code Long.MIN_VALUE} before any. */
    private long travelTick = Long.MIN_VALUE;

    private double travelFromX;
    private double travelFromY;
    private double travelFromZ;

    /** A second of ticks — further behind than any client draws a body. */
    static final int TRAVEL_TICKS = 20;

    private void noteTravel(Entity entity) {
        long now = entity.level().getGameTime();
        double travelled = 0;
        if (travelTick != Long.MIN_VALUE) {
            double dx = entity.getX() - travelFromX;
            double dy = entity.getY() - travelFromY;
            double dz = entity.getZ() - travelFromZ;
            travelled = Math.sqrt(dx * dx + dy * dy + dz * dz);
        }
        travelFromX = entity.getX();
        travelFromY = entity.getY();
        travelFromZ = entity.getZ();
        if (now != travelTick) {
            // the ticks in between moved nothing that was counted
            long empty = travelTick == Long.MIN_VALUE ? TRAVEL_TICKS : Math.min(TRAVEL_TICKS, now - travelTick);
            for (long n = 0; n < empty; n++) {
                travelByTick[(int) Math.floorMod(now - n, (long) TRAVEL_TICKS)] = 0f;
            }
            travelTick = now;
        }
        travelByTick[(int) Math.floorMod(now, (long) TRAVEL_TICKS)] += (float) travelled;
    }

    /** How far the body went over the {@code ticks} game ticks up to {@code now} (at most {@link #TRAVEL_TICKS}), blocks. */
    public double travelOverLastTicks(long now, int ticks) {
        if (travelTick == Long.MIN_VALUE) {
            return 0;
        }
        double sum = 0;
        for (int n = 0; n < Math.min(ticks, TRAVEL_TICKS); n++) {
            long tick = now - n;
            if (tick <= travelTick && tick > travelTick - TRAVEL_TICKS) {
                sum += travelByTick[(int) Math.floorMod(tick, (long) TRAVEL_TICKS)];
            }
        }
        return sum;
    }

    /** How far a client's warp target may be from the server's own with nothing moving, blocks — {@code AttackRules.reportTolerance}'s default. */
    static final double WARP_TOLERANCE_BLOCKS = 1.0;

    /** {@link MoveEnv#entities}: the host's level, asked by id. */
    private final EntityLocator entityLocator = (id, dest) -> {
        Entity host = hostEntity();
        Entity found = host == null ? null : ESLevelRuntime.bodyOf(host.level(), id);
        if (found == null) {
            return false;
        }
        dest.set(found.getX(), found.getY(), found.getZ());
        return true;
    };

    /**
     * The montages of the animation this mover's own tree plays, or null where it plays none — Unreal's
     * {@code MoverComp->GetPrimaryVisualComponent()}.
     *
     * <p>A montage's travel does not poll this: a client advances montages on the frame and a server on the tick, so
     * the two copies would answer differently. The simulation owns that clock; see {@code MoveEnv.montages} and
     * {@code MontageRootMotionMove}.
     *
     * <p>This tree's, not the entity's: a sword mounted beside the character plays its own montages. Within the tree
     * the first blueprint in document order answers (the root's first). Searched from the tree's root, unlike
     * {@link #bodyShape()}: a body shape belongs to the object carrying the mover, while the blueprint is the tree's
     * and usually above it.
     *
     * <p>Cached by the root it was found under and that root's structure epoch: an epoch is unique only within one
     * object, so the number alone could keep a previous tree's blueprint across a re-adoption.
     */
    @Nullable
    private MontagePlayer montagePlayer() {
        var tree = owner() == null ? null : owner().tree();
        ESObject root = tree == null ? null : tree.root();
        if (root == null) {
            return null;
        }
        int epoch = root.structureEpoch();
        if (root != blueprintOf || epoch != blueprintEpoch) {
            blueprint = root.getComponentInChildren(AnimationBlueprintComponent.class);
            blueprintOf = root;
            blueprintEpoch = epoch;
        }
        var found = blueprint;
        return found == null || !found.isActive() ? null : found.montages();
    }

    @Nullable
    private transient AnimationBlueprintComponent blueprint;

    @Nullable
    private transient ESObject blueprintOf;

    private transient int blueprintEpoch = -1;

    @Nullable
    private MontageAssets montageAssets() {
        var tree = owner() == null ? null : owner().tree();
        ESAssets library = tree == null ? null : tree.assets();
        return library == null ? null : library.montages();
    }

    /**
     * Where an authored layered move finds its graph: this tree's library, adapted. Cached on the library's identity,
     * not rebuilt per tick.
     */
    @Nullable
    private MoveGraphAssets moveGraphAssets() {
        var tree = owner() == null ? null : owner().tree();
        ESAssets library = tree == null ? null : tree.assets();
        if (library == null) {
            return null;
        }
        if (library != moveGraphAssetsOf) {
            moveGraphAssetsOf = library;
            moveGraphAssets = new MoveGraphAssets() {
                @Override
                public CompiledMoveGraph graph(String ref) {
                    return library.get(ESAssetKinds.COMPILED_MOVE_GRAPH, ref);
                }

                @Override
                public Object source(String ref) {
                    return library.get(ESAssetKinds.MOVE_GRAPH, ref);
                }
            };
        }
        return moveGraphAssets;
    }

    /**
     * The movement graph {@code ref} names, compiled, from this body's own library — where its mover runs an authored
     * move from ({@link #moveGraphAssets}); null when its library has none, or it has no library.
     */
    @Nullable
    public CompiledMoveGraph compiledMoveGraph(@Nullable String ref) {
        var assets = moveGraphAssets();
        return assets == null || ref == null ? null : assets.graph(ref);
    }

    @Nullable
    private ESAssets moveGraphAssetsOf;

    @Nullable
    private MoveGraphAssets moveGraphAssets;

    /** Whether anything is layered over this body's movement right now. */
    public boolean hasLayeredMoves() {
        return state.layered.size() > 0;
    }

    /**
     * Runs the solver once against whatever was last sampled. The solver's one way out is a {@link MoveExecutor} and
     * it touches nothing else; the facing it computes is put on the body by {@link #applyOrientation}, once per tick
     * after the backend.
     */
    void solve(MoveInput input, MoveExecutor executor) {
        if (ranOn != null) {
            // before the solver, which may write into it
            ranOn.copyFrom(input);
            ranThisTick = true;
        }
        // one frame of the rollback blackboard around all of it, as Unreal bookends its simulation tick with
        // BeginSimulationFrame/EndSimulationFrame: values are stamped with their frame, and the rest of the world reads
        // last frame's until this one has finished
        env.rollbackBlackboard.beginSimulationFrame(input.tick);
        lastSimFrame = input.tick;
        // a frame over ground not yet arrived runs nothing (solveFrame): told neither before nor after
        boolean runs = env.groundLoaded;
        simulating = true;
        try {
            solveFrame(input, executor);
        } finally {
            simulating = false;
            env.rollbackBlackboard.endSimulationFrame();
        }
        if (runs && !postSimulationDelegate.isEmpty()) {
            postSimulationDelegate.broadcast(
                    new MoverEvents.SimulationTick(this, input.tick, input.dt, env.resimulating));
        }
    }

    /**
     * Whether this copy is inside its simulation: a frame being solved, or a rollback entering the mode it restored —
     * see {@link #refusedOutsideTheSimulation}.
     */
    private transient boolean simulating;

    /**
     * The frame this mover last simulated, which a schedule counts from as Unreal's counts from its current frame. The
     * numbering is the backend's: a predicting owner's request numbers, the same on a server running that owner's
     * requests, and game ticks for everything else.
     */
    private int lastSimFrame = NO_FRAME_YET;

    private static final int NO_FRAME_YET = Integer.MIN_VALUE;

    /**
     * The next tick this mover simulates is frame {@code frame}: the request a server is running for the client
     * driving this body, so both ends number that tick the same and a scheduled effect lands on it on both. Taken
     * once, by {@link StandaloneBackend}.
     */
    void simulateAsFrame(int frame) {
        frameOverride = frame;
    }

    /** The frame {@link #simulateAsFrame} named, once, or {@code fallback}. */
    int takeFrame(int fallback) {
        int frame = frameOverride;
        frameOverride = NO_FRAME_YET;
        return frame == NO_FRAME_YET ? fallback : frame;
    }

    private int frameOverride = NO_FRAME_YET;

    /**
     * The frame numbering starts again (a new backend, or a server starting to run a client's requests, numbered by
     * the client), and so does everything kept against the old numbers.
     */
    private void restartFrames() {
        scheduled.restart(lastSimFrame == NO_FRAME_YET ? 0 : lastSimFrame + 1);
        lastSimFrame = NO_FRAME_YET;
        frameOverride = NO_FRAME_YET;
        env.rollbackBlackboard.restart();
    }

    /**
     * The jump key's edge, once a tick before anything reads it ({@link MoveInput#jumpJustPressed}). Against the
     * state, so a replay works the same edge out again.
     */
    private void observeJumpKey(MoveInput input) {
        CharacterMoveBlock legs = state.peek(CharacterMoveBlock.TYPE);
        if (legs == null) {
            input.jumpJustPressed = false;
            return;
        }
        input.jumpJustPressed = MovementUtils.jumpPressed(input, legs);
        legs.jumpWasHeld = input.has(MoveFlags.JUMP);
    }

    /**
     * Just before the simulation runs a tick — Unreal's {@code OnPreSimulationTick}, where its character mover jumps
     * and its example pawn queues a double jump.
     *
     * <p>What is queued from here is this tick's, on every copy that runs the tick: an instant effect is applied
     * before the modes are asked, and a layered move starts in this tick's solve. Queued anywhere else, both wait for
     * the next tick and a predicting owner's are its own alone.
     *
     * <p>So it runs inside the simulation: on the server running the owner's request, on the predicting owner, and
     * again on every replay. What it decides has to follow from the state and the input, as a mode's does; anything
     * else happens once per replay.
     */
    protected void onPreSimulationTick(MoveInput input) {}

    /** Something outside the mover's own class that wants {@link #onPreSimulationTick} too. */
    @FunctionalInterface
    public interface PreSimulationListener {
        void onPreSimulationTick(MovementComponent mover, MoveInput input);
    }

    /** Binds to {@link #onPreSimulationTick} — Unreal's {@code OnPreSimulationTick} is a multicast delegate. */
    public Subscription addPreSimulationListener(PreSimulationListener listener) {
        Objects.requireNonNull(listener, "listener");
        if (!preSimulationListeners.contains(listener)) {
            preSimulationListeners.add(listener);
        }
        return () -> removePreSimulationListener(listener);
    }

    public void removePreSimulationListener(PreSimulationListener listener) {
        preSimulationListeners.remove(listener);
    }

    /**
     * The mode has just changed — Unreal's {@code OnMovementModeChanged}, broadcast as its state machine advances,
     * after the new mode's {@code Activate}.
     *
     * <p>Inside the simulation, as Unreal's is, so it runs again on every replay. What it decides has to follow from
     * the state, as for {@link #onPreSimulationTick}: queueing a layered move is right; anything the world would
     * notice twice asks {@code env.resimulating} first.
     */
    protected void onMovementModeChanged(String previous, String next) {}

    /** Something outside the mover's own class that wants {@link #onMovementModeChanged} too. */
    @FunctionalInterface
    public interface MovementModeChangedListener {
        void onMovementModeChanged(MovementComponent mover, String previous, String next);
    }

    /** Binds to {@link #onMovementModeChanged} — Unreal's is a multicast delegate. */
    public Subscription addMovementModeChangedListener(MovementModeChangedListener listener) {
        Objects.requireNonNull(listener, "listener");
        if (!modeChangedListeners.contains(listener)) {
            modeChangedListeners.add(listener);
        }
        return () -> removeMovementModeChangedListener(listener);
    }

    public void removeMovementModeChangedListener(MovementModeChangedListener listener) {
        modeChangedListeners.remove(listener);
    }

    private final List<MovementModeChangedListener> modeChangedListeners = new ArrayList<>(1);

    /**
     * Over a copy, calling each listener still bound when its turn comes, as Unreal's native multicast delegate: a
     * listener that unbinds itself as it hears (a task that waited for this change) does not make the next one miss
     * it, and one added during the broadcast hears the next change, not this one. Mover's delegate is a dynamic one,
     * which still calls an entry another took off mid-broadcast; this skips it.
     */
    private void movementModeChanged(String previous, String next) {
        onMovementModeChanged(previous, next);
        if (modeChangedListeners.isEmpty()) {
            return;
        }
        for (MovementModeChangedListener listener : List.copyOf(modeChangedListeners)) {
            if (modeChangedListeners.contains(listener)) {
                listener.onMovementModeChanged(this, previous, next);
            }
        }
    }

    // ---- gameplay tags: Unreal's UMoverComponent tag API ----

    /**
     * Every tag the body holds: what its mode, its running modifiers and layered moves and its stance
     * give it, and the ones added from outside. A new container, the caller's to keep.
     *
     * @implNote Unreal's {@code GetGameplayTags}. The simulation's are collected by {@link StateTags}.
     */
    @ScriptCallable(pure = true)
    public GameplayTagContainer getGameplayTags() {
        modes();
        GameplayTagContainer tags = new GameplayTagContainer();
        env.tags.collect(state, tags);
        tags.addAll(externalTags);
        return tags;
    }

    /**
     * Whether the body holds a tag. What "is it in the air" is asked with.
     *
     * @param tagToFind  the tag
     * @param exactMatch that very tag, rather than it or a tag under it
     * @implNote Unreal's {@code HasGameplayTag}.
     */
    @ScriptCallable(pure = true, threadSafe = true, keywords = "has tag")
    public boolean hasGameplayTag(GameplayTag tagToFind, boolean exactMatch) {
        return hasGameplayTagInState(state, tagToFind, exactMatch);
    }

    /**
     * Whether {@code state} holds {@code tag}, with this mover's modes and its external tags —
     * Unreal's {@code HasGameplayTagInState}. For asking about a state that is not the current one: a
     * snapshot, a prediction.
     */
    public boolean hasGameplayTagInState(MoveState state, GameplayTag tag, boolean exact) {
        modes();
        return env.tags.has(state, tag, exact);
    }

    /**
     * Gives the body a tag from outside the simulation: a loose tag, held until Remove Gameplay Tag takes it off,
     * which every question about the body's tags counts.
     *
     * <p>This copy's alone — not sent to anyone, not rolled back, not saved, not counted (added twice, it goes on one
     * removal). So the landing does not read it: to stop one, queue a modifier carrying
     * {@code mover.disable_landing}. Two things do read it — the jump and root motion's vertical — so on a body a
     * player predicts, add those on both copies.
     *
     * @param tagToAdd the tag
     * @implNote Unreal's {@code AddGameplayTag}, down to what it does not do, and to the two things that read it.
     * Kept away from what the simulation reads: {@link MoverTags#DISABLE_LANDING} counts only from the
     * state, as ChaosMover's does. The jump reads it in {@code canActorJump}, before the tick; one added on a predicted
     * body is a disagreement the server corrects unless every simulating copy adds it, and a replay re-runs the past
     * with the tags as they are now.
     */
    @ScriptCallable(keywords = "add tag")
    public void addGameplayTag(GameplayTag tagToAdd) {
        if (tagToAdd == null || tagToAdd.isNone() || externalTags.hasTagExact(tagToAdd)) {
            return;
        }
        externalTags.add(tagToAdd);
        // Unreal skips the announcement when the simulation already gives the body the tag: as far as a listener can
        // tell, nothing changed
        if (!dispatchedTags.hasTagExact(tagToAdd)) {
            announceTag(tagToAdd, true, externalEvent(), true);
        }
    }

    /**
     * Add Gameplay Tag for each of a set.
     *
     * @param tagsToAdd the tags
     * @implNote Unreal's {@code AddGameplayTags}.
     */
    @ScriptCallable(keywords = "add tags")
    public void addGameplayTags(GameplayTagContainer tagsToAdd) {
        // a copy, as removal takes one: a listener told of the first may change the set handed in
        for (GameplayTag tag : List.copyOf(tagsToAdd.explicit())) {
            addGameplayTag(tag);
        }
    }

    /**
     * Takes off a tag Add Gameplay Tag put on. Not one the body's mode, stance, modifiers or moves give it: those are
     * the simulation's.
     *
     * @param tagToRemove the tag
     * @implNote Unreal's {@code RemoveGameplayTag}.
     */
    @ScriptCallable(keywords = "remove tag")
    public void removeGameplayTag(GameplayTag tagToRemove) {
        if (tagToRemove == null || !externalTags.remove(tagToRemove)) {
            return;
        }
        if (!dispatchedTags.hasTagExact(tagToRemove)) {
            announceTag(tagToRemove, false, externalEvent(), true);
        }
    }

    /**
     * Remove Gameplay Tag for each of a set.
     *
     * @param tagsToRemove the tags
     * @implNote Unreal's {@code RemoveGameplayTags}.
     */
    @ScriptCallable(keywords = "remove tags")
    public void removeGameplayTags(GameplayTagContainer tagsToRemove) {
        for (GameplayTag tag : List.copyOf(tagsToRemove.explicit())) {
            removeGameplayTag(tag);
        }
    }

    /**
     * Ends every layered move and modifier carrying a tag — what a cleanse is: the thing that removes a debuff is
     * usually not the thing that applied it, and every slow that wants to be clearable says so by being tagged. A
     * queued one never starts, a running one ends the way any end does. Never the mode.
     *
     * <p>On the copy it runs on: on a body a player predicts it holds when both copies do it — a script that runs on
     * both does — and a copy that does not simulate its own movement refuses.
     *
     * @param tagToCancel       the tag
     * @param requireExactMatch that very tag, rather than it or a tag under it
     * @return whether anything carried it
     * @implNote Unreal's {@code CancelFeaturesWithTag}, which also runs on the copy it is called on. The result is
     * ours; Unreal's hands back nothing.
     */
    @ScriptCallable
    public boolean cancelFeaturesWithTag(GameplayTag tagToCancel, boolean requireExactMatch) {
        if (role == MovementRole.SIMULATED || tagToCancel == null || tagToCancel.isNone()) {
            return false;
        }
        boolean any = state.modifiers.cancelByTag(tagToCancel, requireExactMatch);
        any |= state.layered.cancelByTag(tagToCancel, requireExactMatch);
        any |= scheduled.cancelMovesWithTag(tagToCancel, requireExactMatch);
        if (any) {
            markStateDirty();
        }
        return any;
    }

    /**
     * Whether a layered move or modifier, running, queued or scheduled, carries a tag.
     *
     * @param tagToFind         the tag
     * @param requireExactMatch that very tag, rather than it or a tag under it
     * @implNote Unreal's {@code HasFeaturesWithTag} as its header describes it. Unreal's implementation looks at the
     * queues alone, so a feature already running is not found there; this finds both.
     */
    @ScriptCallable(pure = true)
    public boolean hasFeaturesWithTag(GameplayTag tagToFind, boolean requireExactMatch) {
        return state.modifiers.hasTag(tagToFind, requireExactMatch)
                || state.layered.hasTag(tagToFind, requireExactMatch)
                || scheduled.hasMoveWithTag(tagToFind, requireExactMatch);
    }

    /**
     * Told when the body starts or stops holding a tag — Unreal's {@code OnGameplayTagAdded} /
     * {@code OnGameplayTagRemoved}; implement either or both.
     *
     * <p>The simulation's changes come in one round after each tick this copy runs, once it has settled (Unreal's
     * {@code FinalizeFrame}), so a replay's many solves are one round, and a tag that came and went inside one tick
     * was never held as far as anybody outside can tell. Removals first, then additions, as there. A tag also held
     * from outside is not announced by the simulation, since it was held all along. A server running a player's
     * requests runs a tick, so a round, per request. Tags added and removed from outside are announced at once.
     */
    public interface GameplayTagListener {
        default void onGameplayTagAdded(
                MovementComponent mover, GameplayTag tag, MoverEventContext context, boolean external) {}

        default void onGameplayTagRemoved(
                MovementComponent mover, GameplayTag tag, MoverEventContext context, boolean external) {}
    }

    /**
     * When and why — Unreal's {@code FMoverEventContext}.
     *
     * @param frame            the simulation frame this copy last ran — {@code Integer.MIN_VALUE} on a
     *                         copy that runs none, a proxy, or none yet
     * @param causedByRollback this copy was rewound and replayed since the last round (a correction, or a replay
     *                         fitting in something that arrived late), so the change may be a prediction taken back
     *                         rather than anything new. Only that round: the tick after the replay is news. Unreal's
     *                         non-Chaos backends never set it; this does. Not set on a proxy, whose state is simply
     *                         replaced by what arrives
     */
    public record MoverEventContext(int frame, boolean causedByRollback) {}

    // ---- the mover's events as a script hears them (ESEvent) ----

    /** One tag arriving or going, as {@link #ON_GAMEPLAY_TAG_ADDED} and {@link #ON_GAMEPLAY_TAG_REMOVED} hand it over. */
    public record GameplayTagChange(GameplayTag tag, boolean external, boolean causedByRollback) {}

    /**
     * The mover driving the body the script rides, which its unwired tag nodes talk about and which may be on another
     * mount. Looked for again when the entity's mounts change, when it starts or stops riding, and when the one it had
     * stops running.
     */
    static final ESEvent.Locator<MovementComponent> DRIVING_MOVER = new ESEvent.Locator<>() {
        @Override
        public void locate(ESObject listener, String objectName, List<MovementComponent> into) {
            MovementComponent mover = drivingMoverOf(listener);
            if (mover != null) {
                into.add(mover);
            }
        }

        @Override
        public Object memo(ESObject listener) {
            MovementComponent mover = drivingMoverOf(listener);
            Entity host = listener.tree() == null ? null : listener.tree().host();
            return Arrays.asList(
                    ESEventLocators.treeMemo(listener),
                    host != null && host.isPassenger(),
                    mover,
                    mover != null && mover.isActive());
        }

        @Override
        public Component describe() {
            return Component.translatable("es.event.locator.driving_mover");
        }
    };

    @Nullable
    private static MovementComponent drivingMoverOf(ESObject listener) {
        Entity host = listener.tree() == null ? null : listener.tree().host();
        return host == null ? null : DrivenEntities.drivingMover(host);
    }

    /**
     * The body started holding a tag — Unreal's {@code OnGameplayTagAdded} on the mover: landing is
     * {@code mover.is_on_ground} arriving. Told after each tick this copy runs (a correction's replay in a round of
     * its own) and at once for a tag added from outside; see {@link GameplayTagListener}. The filter hears the tag or
     * any child of it.
     */
    public static final ESEvent<MovementComponent, GameplayTagChange> ON_GAMEPLAY_TAG_ADDED =
            tagEvent("es:mover/gameplay_tag_added", "es.event.mover.gameplay_tag_added", true);

    /** The body stopped holding a tag — Unreal's {@code OnGameplayTagRemoved} on the mover. */
    public static final ESEvent<MovementComponent, GameplayTagChange> ON_GAMEPLAY_TAG_REMOVED =
            tagEvent("es:mover/gameplay_tag_removed", "es.event.mover.gameplay_tag_removed", false);

    private static ESEvent<MovementComponent, GameplayTagChange> tagEvent(String id, String label, boolean added) {
        return ESEvent.builder(id, label, MovementComponent.class, GameplayTagChange.class)
                .docs(added ? "kg.node.es_on_mover_tag_added" : "kg.node.es_on_mover_tag_removed")
                .category("es.event.category.movement")
                .providedBy("es.event.provider.mover")
                .subscriber((mover, listener) -> {
                    GameplayTagListener adapted = new GameplayTagListener() {
                        @Override
                        public void onGameplayTagAdded(
                                MovementComponent m, GameplayTag tag, MoverEventContext context, boolean external) {
                            if (added) {
                                listener.accept(new GameplayTagChange(tag, external, context.causedByRollback()));
                            }
                        }

                        @Override
                        public void onGameplayTagRemoved(
                                MovementComponent m, GameplayTag tag, MoverEventContext context, boolean external) {
                            if (!added) {
                                listener.accept(new GameplayTagChange(tag, external, context.causedByRollback()));
                            }
                        }
                    };
                    return mover.addGameplayTagListener(adapted);
                })
                .locator(DRIVING_MOVER)
                .filter("tag", "es.node.option.tag_filter", EsTagTypeHandles.TAG, (filter, change) -> {
                    GameplayTag wanted = GameplayTag.tryOf(filter);
                    return wanted != null && change.tag().matches(wanted);
                })
                .param("tag", EsTagTypeHandles.TAG, "es.event.param.tag", change -> change.tag()
                        .name())
                .param("external", Boolean.class, "es.event.param.external", GameplayTagChange::external)
                .param(
                        "causedByRollback",
                        Boolean.class,
                        "es.event.param.caused_by_rollback",
                        GameplayTagChange::causedByRollback)
                .build();
    }

    /**
     * The body was stopped by something — Unreal's {@code HandleImpact} / {@code OnHandleImpact}, as an event: a
     * thud, dust, a stagger, a wall-jump, a charge that breaks what it ran into. Movement already recovers from the
     * collision; this is for reacting to it. Heard by the scripts on the mover's own prefab.
     *
     * <p>Standing on the floor is not an impact: while the body begins a tick grounded, only what was taken
     * horizontally counts. The tick it lands on is not grounded yet, so a landing fires and says so on
     * {@code landing}.
     *
     * <p>Raised by the machine that simulated the tick (always the server, and the client predicting its own body),
     * never during a correction's replay ({@link #announceImpact}), so a graph gates on authority only for what is the
     * server's to do.
     */
    public static final ESEvent<MovementComponent, MovementImpact> ON_MOVEMENT_IMPACT = ESEvent.builder(
                    "es:mover/movement_impact",
                    "es.event.mover.movement_impact",
                    MovementComponent.class,
                    MovementImpact.class)
            .docs("kg.node.es_on_movement_impact")
            .category("es.event.category.movement")
            .providedBy("es.event.provider.mover")
            .side(ESEvent.Side.SIMULATING)
            .delegate(mover -> mover.impactDelegate)
            .locator(ESEventLocators.inTree(MovementComponent.class))
            .param("self", Entity.class, "es.event.param.self", MovementImpact::entity)
            .param("normal", Vector3f.class, "es.event.param.normal", impact -> new Vector3f(impact.normal()))
            .param("lostSpeed", Float.class, "es.event.param.lost_speed", MovementImpact::lostSpeed)
            .param("landing", Boolean.class, "es.event.param.landing", MovementImpact::landing)
            .param("mode", String.class, "es.event.param.mode", MovementImpact::modeId)
            .param("attempted", Vector3f.class, "es.event.param.attempted", impact -> new Vector3f(impact.attempted()))
            .param("achieved", Vector3f.class, "es.event.param.achieved", impact -> new Vector3f(impact.achieved()))
            .build();

    private final transient MulticastDelegate<MovementImpact> impactDelegate = new MulticastDelegate<>();

    /** Hears this mover's impacts — {@link #ON_MOVEMENT_IMPACT}, from Java. */
    public Subscription onMovementImpact(Consumer<MovementImpact> listener) {
        return impactDelegate.add(listener);
    }

    /**
     * What the body's base did to it, as {@link #ON_BASED_MOVEMENT_APPLIED} hands it over.
     *
     * @param translation how far the base carried the body, blocks, world space
     * @param turn        how far it turned the body's facing, degrees of yaw, positive turning right
     * @param deltaTime   the seconds of simulation since it was last told: a frame's length, two on a server that ran
     *                    two of a client's frames in one tick; the last frame's on a change of base
     */
    public record BasedMovementApplied(Vector3fc translation, float turn, float deltaTime) {}

    /**
     * The body's base carried it — Unreal's {@code OnBasedMovementApplied}: after each level tick in which the body
     * simulated on a carrying base, once the base has moved, with how far the base moved and turned the body since
     * last time. Stepping off one base, onto another or off altogether is told once with nothing in it. For keeping
     * something in step with what the body rides: a camera that turns with the ship, a held aim that should not slide.
     *
     * <p>Raised where the body is simulated, as Unreal's is: the server, and the client predicting its own body; never
     * during a correction's replay, and never with Supports Based Movement off. The carry at the start of a tick is
     * told as asked: a wall that stopped part of it is not taken off, unlike Unreal's.
     */
    public static final ESEvent<MovementComponent, BasedMovementApplied> ON_BASED_MOVEMENT_APPLIED = ESEvent.builder(
                    "es:mover/based_movement_applied",
                    "es.event.mover.based_movement_applied",
                    MovementComponent.class,
                    BasedMovementApplied.class)
            .docs("es.event.mover.based_movement_applied")
            .category("es.event.category.movement")
            .providedBy("es.event.provider.mover")
            .side(ESEvent.Side.SIMULATING)
            .delegate(mover -> mover.basedMovementDelegate)
            .locator(ESEventLocators.inTree(MovementComponent.class))
            .param(
                    "translation",
                    Vector3f.class,
                    "es.event.param.translation",
                    applied -> new Vector3f(applied.translation()))
            .param("turn", Float.class, "es.event.param.turn", BasedMovementApplied::turn)
            .param("deltaTime", Float.class, "es.event.param.delta_time", BasedMovementApplied::deltaTime)
            .build();

    private final transient MulticastDelegate<BasedMovementApplied> basedMovementDelegate = new MulticastDelegate<>();

    /** Hears what this body's base does to it — {@link #ON_BASED_MOVEMENT_APPLIED}, from Java. */
    public Subscription onBasedMovementApplied(Consumer<BasedMovementApplied> listener) {
        return basedMovementDelegate.add(listener);
    }

    public Subscription addGameplayTagListener(GameplayTagListener listener) {
        Objects.requireNonNull(listener, "listener");
        if (!tagListeners.contains(listener)) {
            if (tagListeners.isEmpty()) {
                // what is held now is the baseline, not news
                dispatchedTags.clear();
                modes();
                env.tags.collect(state, dispatchedTags);
            }
            tagListeners.add(listener);
        }
        return () -> removeGameplayTagListener(listener);
    }

    public void removeGameplayTagListener(GameplayTagListener listener) {
        tagListeners.remove(listener);
    }

    /**
     * What the listeners have been told the body holds — the simulation's tags as last dispatched, and the outside
     * ones. Where a listener that mirrors the tags starts from: the next change it hears is a change from exactly this,
     * whereas {@link #getGameplayTags} may already hold what the tick about to be dispatched will announce.
     */
    public void announcedGameplayTags(GameplayTagContainer into) {
        into.addAll(dispatchedTags);
        into.addAll(externalTags);
    }

    private final List<GameplayTagListener> tagListeners = new ArrayList<>(1);
    /** Unreal's {@code ExternalGameplayTags}. */
    private final GameplayTagContainer externalTags = new GameplayTagContainer();
    /** What the simulation gave the body when the listeners were last told — Unreal's {@code InternalGameplayTags}. */
    private final GameplayTagContainer dispatchedTags = new GameplayTagContainer();

    private final GameplayTagContainer collectingTags = new GameplayTagContainer();
    private boolean rolledBackSinceDispatch;

    {
        env.tags.external(externalTags);
    }

    private MoverEventContext externalEvent() {
        return new MoverEventContext(lastSimFrame, false);
    }

    // ---- the settled round (MoverEvents, doc 90 §7) ----

    final transient MulticastDelegate<MoverEvents.SimulationTick> preSimulationDelegate = new MulticastDelegate<>();
    final transient MulticastDelegate<MoverEvents.SimulationTick> postSimulationDelegate = new MulticastDelegate<>();
    final transient MulticastDelegate<MoverEvents.ModeChanged> modeChangedDelegate = new MulticastDelegate<>();
    final transient MulticastDelegate<MoverEvents.Rollback> rollbackDelegate = new MulticastDelegate<>();
    final transient MulticastDelegate<MoverEvents.Teleport> teleportSucceededDelegate = new MulticastDelegate<>();
    final transient MulticastDelegate<MoverEvents.Teleport> teleportFailedDelegate = new MulticastDelegate<>();
    final transient MulticastDelegate<MoverEvents.TransitionTriggered> transitionDelegate = new MulticastDelegate<>();
    final transient MulticastDelegate<MoverEvents.Finalized> finalizeDelegate = new MulticastDelegate<>();

    /** What happened inside the simulation, kept for the round: told there in the order it happened. */
    private record Edge<T>(MulticastDelegate<T> to, T payload) {
        void tell() {
            to.broadcast(payload);
        }
    }

    /** Null until something is kept: most movers are never listened to this way. */
    @Nullable
    private transient List<Edge<?>> edges;

    /** The mode the listeners of {@link MoverEvents#ON_MOVEMENT_MODE_CHANGED} were last told of; empty for none yet. */
    private transient String dispatchedMode = "";

    /**
     * Keeps something the simulation did for the round, unless this is a replay: a correction's ticks were told when
     * they first ran. Raised inside the solver's loops, where a handler that queues a move would edit the list being
     * walked (see {@code WarpEvents}), so never told there.
     */
    private <T> void keepForRound(MulticastDelegate<T> to, T payload) {
        if (replaying || to.isEmpty()) {
            return;
        }
        if (edges == null) {
            edges = new ArrayList<>(2);
        }
        edges.add(new Edge<>(to, payload));
    }

    private void transitionTriggered(MoveTransition transition, String from, String to) {
        if (!transitionDelegate.isEmpty()) {
            keepForRound(transitionDelegate, new MoverEvents.TransitionTriggered(this, transition.id(), from, to));
        }
    }

    /**
     * Everything the tick settled, told once its tick has — Unreal's {@code FinalizeFrame} and the simulation events it
     * dispatches: a rollback, what happened inside the simulation in its order (teleports, transitions), the mode, the
     * tags, then the frame finished with. Nothing is worked out for a mover nobody listens to.
     *
     * @param finalized whether a tick has run, rather than a correction's own round before it
     */
    private void dispatchSettled(boolean finalized) {
        boolean rolledBack = rolledBackSinceDispatch;
        if (rollbackPending) {
            rollbackPending = false;
            rollbackDelegate.broadcast(new MoverEvents.Rollback(this, rollbackFirstReplayed, rollbackExpunged));
        }
        List<Edge<?>> kept = edges;
        if (kept != null && !kept.isEmpty()) {
            // taken first: what a listener does may keep more, for the next round
            edges = null;
            for (Edge<?> edge : kept) {
                edge.tell();
            }
        }
        dispatchModeChange(rolledBack);
        dispatchTagChanges();
        // read by both above; the tags' own clearing is skipped when nobody listens to them
        rolledBackSinceDispatch = false;
        if (finalized && !finalizeDelegate.isEmpty()) {
            finalizeDelegate.broadcast(new MoverEvents.Finalized(this));
        }
    }

    private void dispatchModeChange(boolean rolledBack) {
        if (modeChangedDelegate.isEmpty()) {
            return;
        }
        String now = state.modeId == null ? "" : state.modeId;
        String was = dispatchedMode;
        if (now.equals(was)) {
            return;
        }
        dispatchedMode = now;
        // the first mode a body is given is where it starts, not a change
        if (!was.isEmpty()) {
            modeChangedDelegate.broadcast(new MoverEvents.ModeChanged(this, was, now, rolledBack));
        }
    }

    /** {@link MoverEvents#ON_PRE_SIMULATION_TICK} from Java. */
    public Subscription onPreSimulation(Consumer<? super MoverEvents.SimulationTick> listener) {
        return preSimulationDelegate.add(listener);
    }

    /** {@link MoverEvents#ON_POST_SIMULATION_TICK} from Java. */
    public Subscription onPostSimulation(Consumer<? super MoverEvents.SimulationTick> listener) {
        return postSimulationDelegate.add(listener);
    }

    /** {@link MoverEvents#ON_MOVEMENT_MODE_CHANGED} from Java: changes from the mode the body is in now. */
    public Subscription onModeChanged(Consumer<? super MoverEvents.ModeChanged> listener) {
        if (modeChangedDelegate.isEmpty()) {
            dispatchedMode = state.modeId == null ? "" : state.modeId;
        }
        return modeChangedDelegate.add(listener);
    }

    /** {@link MoverEvents#ON_SIMULATION_ROLLBACK} from Java. */
    public Subscription onRollback(Consumer<? super MoverEvents.Rollback> listener) {
        return rollbackDelegate.add(listener);
    }

    /** {@link MoverEvents#ON_TELEPORT_SUCCEEDED} from Java. */
    public Subscription onTeleportSucceeded(Consumer<? super MoverEvents.Teleport> listener) {
        return teleportSucceededDelegate.add(listener);
    }

    /** {@link MoverEvents#ON_TELEPORT_FAILED} from Java. */
    public Subscription onTeleportFailed(Consumer<? super MoverEvents.Teleport> listener) {
        return teleportFailedDelegate.add(listener);
    }

    /** {@link MoverEvents#ON_TRANSITION_TRIGGERED} from Java. */
    public Subscription onTransitionTriggered(Consumer<? super MoverEvents.TransitionTriggered> listener) {
        return transitionDelegate.add(listener);
    }

    /** {@link MoverEvents#ON_POST_FINALIZE} from Java. */
    public Subscription onPostFinalize(Consumer<? super MoverEvents.Finalized> listener) {
        return finalizeDelegate.add(listener);
    }

    /**
     * Tells the listeners what the tick changed ({@link GameplayTagListener}); nothing is worked out for a mover nobody
     * listens to. {@link #tickMovement} calls it once its tick has settled.
     */
    void dispatchTagChanges() {
        if (tagListeners.isEmpty()) {
            return;
        }
        collectingTags.clear();
        env.tags.collect(state, collectingTags);
        boolean rolledBack = rolledBackSinceDispatch;
        rolledBackSinceDispatch = false;
        if (collectingTags.equals(dispatchedTags)) {
            return;
        }
        // Unreal's order: the body's set is replaced before anybody is told, so a listener that adds or removes a tag
        // from outside is judged against what the body holds now. Otherwise one taking a tag off as the simulation
        // stopped giving it was never heard, and one putting it on was heard twice.
        List<GameplayTag> previous = List.copyOf(dispatchedTags.explicit());
        dispatchedTags.set(collectingTags);
        List<GameplayTag> now = List.copyOf(dispatchedTags.explicit());
        MoverEventContext context = new MoverEventContext(lastSimFrame, rolledBack);
        for (GameplayTag tag : previous) {
            if (!dispatchedTags.hasTagExact(tag) && !externalTags.hasTagExact(tag)) {
                announceTag(tag, false, context, false);
            }
        }
        for (GameplayTag tag : now) {
            if (!previous.contains(tag) && !externalTags.hasTagExact(tag)) {
                announceTag(tag, true, context, false);
            }
        }
    }

    private void announceTag(GameplayTag tag, boolean added, MoverEventContext context, boolean external) {
        // over a copy: a listener that takes itself off (a script switching itself off on landing) would shift the list
        // under the loop, and the one after it would not hear
        for (GameplayTagListener listener : List.copyOf(tagListeners)) {
            if (added) {
                listener.onGameplayTagAdded(this, tag, context, external);
            } else {
                listener.onGameplayTagRemoved(this, tag, context, external);
            }
        }
    }

    private final List<PreSimulationListener> preSimulationListeners = new ArrayList<>(1);

    private void preSimulationTick(MoveInput input) {
        inPreSimulation = true;
        try {
            onPreSimulationTick(input);
            for (int i = 0; i < preSimulationListeners.size(); i++) {
                preSimulationListeners.get(i).onPreSimulationTick(this, input);
            }
            if (!preSimulationDelegate.isEmpty()) {
                preSimulationDelegate.broadcast(
                        new MoverEvents.SimulationTick(this, input.tick, input.dt, env.resimulating));
            }
        } finally {
            inPreSimulation = false;
        }
    }

    /** Whether a pre-simulation hook is running — what routes {@link #queueInstantEffect} into this tick. */
    private transient boolean inPreSimulation;

    /**
     * The shared settings as the modifiers already running leave them, for a pre-simulation hook. The tick works out
     * its own only after the instant effects, among which is any the hook queued ({@link #solveFrame}), so a modifier
     * starting this tick is not in this yet. From the state alone, so a replay gets the same answer.
     */
    protected SharedSettings preSimulationSettings() {
        if (state.modifiers.activeCount() == 0) {
            return settings;
        }
        state.modifiers.deriveSettings(settings, preSimulationSettings, state);
        return preSimulationSettings;
    }

    private final SharedSettings preSimulationSettings = new SharedSettings();

    /** What the pre-simulation hooks queued, applied this tick after everything queued before it. */
    private final InstantEffectQueue preSimulationEffects = new InstantEffectQueue();

    /**
     * What the block the body landed on this frame left of its velocity along its up, blocks per tick, in the body's
     * frame ({@code EntityMovementTarget.landOn}); NaN when it landed on nothing this frame.
     */
    private float landedAlongUp = Float.NaN;

    private final Vector3f steppingVelocity = new Vector3f();

    /** A landing during this frame's move, with what the block left along the body's up — see {@link #landedAlongUp}. */
    void noteLanding(float alongUpPerTick) {
        landedAlongUp = alongUpPerTick;
    }

    private void solveFrame(MoveInput input, MoveExecutor executor) {
        if (!env.groundLoaded) {
            // the world under it has not arrived (MoveEnv.groundLoaded): nothing runs, on every copy by its own world,
            // a replay's included, so the body is not simulated into the empty world
            if (executor instanceof PhysicsBodyTarget physical) {
                physical.holdStill();
            }
            return;
        }
        landedAlongUp = Float.NaN;
        turnRequestWithBase(input);
        takeWarpTargets(input);
        // as Unreal's state machine does at the top of a tick, enter the mode the state names when it is not the one
        // this copy is in (at first, none), so a fresh body's starting mode is entered, recorded and announced
        activateMode(input.tick);
        applyMontageRequest(input);
        runScheduled(input);
        observeJumpKey(input);
        preSimulationTick(input);
        // peek, not block: a mover with no legs is entitled to have allocated none, and the creating call would give
        // every mover legs
        CharacterMoveBlock legs = state.peek(CharacterMoveBlock.TYPE);
        // what the platform did, before the instant effects: Unreal's based movement runs ahead of the simulation
        // tick, and a jump off a platform is handed the platform's velocity (JumpImpulseEffect), worked out here
        adoptWorldTransform(legs, preSimulationSettings(), input.dt);
        teleported = false;
        // before the solver, Unreal's order too: an effect may force the mode and the transition rules run inside
        // the step, so applying afterwards would run a whole tick in the mode the caller was replacing
        scratch.modeSetByInstantEffect = applyInstantEffects(input, executor);
        if (teleported) {
            // somewhere else now, and on nothing, as Unreal's teleport leaves the body with no base. The solver starts
            // from where it landed.
            syncLocationFromWorld();
            state.setMovementBase(null);
            env.baseCarry.zero();
            env.baseVelocity.zero();
            env.baseCarryYaw = 0f;
        }
        // after the instant effects, since an effect may have forced a mode and a remap modifier may redirect the mode
        // the tick runs in; before the step, since a tick's settings must not change part-way through
        SharedSettings effective = MoveSolver.deriveSettings(state, input.dt, settings, scratch, modifierContext());
        scratch.modifierContext = modifierContext(); // so the hooks can tell a replay
        scratch.mixer = movementMixer();
        scratch.processGeneratedMovement = processGeneratedMovement;
        MoveSolver.step(
                state,
                input,
                env,
                effective,
                modes(),
                impacts.begin(executor, state, input.dt, legs != null && legs.grounded),
                scratch);
        MoveDebug.traced(this, input);
        announceImpact();
        // the world is the authority on where the body ended up (the state tracked it through every sweep): the state
        // about to be published, perhaps as a correction, is exactly the entity's position, not a sum of sweeps
        syncLocationFromWorld();
        if (executor instanceof EntityMovementTarget looks) {
            // once a frame, with the frame's velocity, where vanilla does it once a tick inside Entity.move
            Vector3f moving = steppingVelocity.set(state.velocity);
            if (!Float.isNaN(landedAlongUp)) {
                // vanilla steps on the floor after the landing has had its say, with what the block made of the fall
                // (a slime block's bounce, which spares the walk its damping); here the mode stopped the fall and the
                // bounce comes as a push next frame, so the step is shown it instead
                moving.fma(landedAlongUp * 20f - moving.dot(env.up), env.up); // per tick → per second
            }
            looks.stepOnTheFloor(moving, env.up);
        }
        if (executor instanceof PhysicsBodyTarget physical) {
            // the frame's end drives the body (doc 61)
            physical.drive(state, isGroundedMode(state.modeId));
        }
        settleMovementBase(legs);
        // the facing is not put on the body here (a replay would do it per replayed tick, a proxy never): once, after
        // the backend, in applyOrientation(). Every change inside the tick entered its own mode as it went
        activeMode = state.modeId;
    }

    /**
     * The mode whose {@code onEnter} last ran on this copy — Unreal's {@code CurrentModeName}, the state machine's,
     * not the state's. Null until the first tick enters one.
     */
    @Nullable
    private String activeMode;

    /**
     * Enters the mode the state names if it is not the one this copy is in: at the top of a tick, and inside a
     * rollback that restored another ({@link #notifySimulationRollback}).
     */
    private void activateMode(int tick) {
        ModeTable table = modes(); // which fills a state that names no mode with the starting one
        if (state.modeId.equals(activeMode)) {
            return;
        }
        MoveSolver.enterModeAfterWrite(
                state, table, activeMode == null ? MovementModes.NONE : activeMode, false, env, tick);
        activeMode = state.modeId;
    }

    /**
     * Tells the state where the body actually is. Cheap and idempotent; called wherever the world may have moved the
     * body without the simulation: at the top of a tick and after it. Between the two the executor tracks it, being
     * the only thing that knows what a sweep achieved rather than what it was asked.
     */
    private void syncLocationFromWorld() {
        Entity entity = hostEntity();
        if (entity != null) {
            state.setLocationWorld(entity.getX(), entity.getY(), entity.getZ());
        }
    }

    /**
     * Puts the state in step with the world and works out what the platform under the body did to it — Unreal's
     * {@code UBasedMovementUtils::ApplyMovementBaseChange}, which its based movement runs ahead of the simulation tick.
     *
     * <p>The order matters:
     * <ol>
     *   <li>the location is taken from the entity first, so the base-relative offset the carry is computed from is
     *       exact, not a tick old;
     *   <li>the base's transform is re-captured, which moves where {@code locationX()} says the body is by one tick of
     *       the platform's travel, rotation included;
     *   <li>that difference becomes {@link MoveEnv#baseCarry} and the location is put back: the solver sweeps the
     *       carry, and a pre-carried state would have the tracker apply it again when the sweep reports.
     * </ol>
     *
     * <p>The base is the one the last tick ended on ({@link #settleMovementBase}); nothing is looked for here.
     *
     * <p>A replay carries too, against the base where it is now, since bases are not rewound (as in Unreal's
     * reconcile): the first replayed tick catches the body up with all the travel since the restored state, and the
     * rest carry nothing. The body would then leave the base with the last speed lived through, the replay having no
     * travel of its own to measure.
     *
     * @param dt the tick's length, which the carry is spread over for {@link MoveEnv#baseVelocity}
     */
    private void adoptWorldTransform(@Nullable CharacterMoveBlock legs, SharedSettings effective, float dt) {
        env.baseCarry.zero();
        env.baseVelocity.zero();
        env.baseCarryYaw = 0f;
        if (!env.resimulating) {
            carriedInTick.zero();
            turnedInTick = 0f;
            lastLiveDt = dt;
            liveFrameUntold = true;
        }
        Entity entity = hostEntity();
        if (entity == null) {
            return;
        }
        state.setLocationWorld(entity.getX(), entity.getY(), entity.getZ());
        if (!env.resimulating && leftAtLevel != null && entity.level() != leftAtLevel) {
            state.setMovementBase(null); // into another level: a key names a base only in its own
        }
        // after a correction or a load the state names a base and holds no object behind it
        based.resolveIn(entity.level());
        state.resolveMovementBase(based);
        if (!env.resimulating && state.hasMovementBase() && movedSinceLeft(entity)) {
            // moved by something else since its base was settled: on what it stands on now, not on what it left
            settleMovementBase(legs);
            if (state.hasMovementBase() && !state.isCarriedByBase()) {
                state.setMovementBase(null); // put in the air, not jumped off: nothing to be measured against
            }
        }
        MovementBase base = state.liveMovementBase();
        double wasX = state.locationX();
        double wasY = state.locationY();
        double wasZ = state.locationZ();
        state.capturedBaseRotation(baseWasRotation);
        if (base == null || !state.updateCurrentMovementBase() || !state.isCarriedByBase()) {
            // on nothing, let go of a base gone since, or in the air off one (followed, not carried): the body where
            // it stood
            return;
        }
        env.baseCarry.set((float) (state.locationX() - wasX), (float) (state.locationY() - wasY), (float)
                (state.locationZ() - wasZ));
        // the turn since the last capture, Δ = now · was⁻¹: the facing takes as much of it as turns about the body's
        // up, and the drawn body's lag behind the simulated one is a displacement on the deck that turns with it
        state.capturedBaseRotation(baseRotation).mul(baseWasRotation.conjugate());
        var character = effective.characterMovement();
        if (character == null || !character.ignoreBaseRotation) {
            env.baseCarryYaw = MovementUtils.twistYawDegrees(
                    baseRotation.x, baseRotation.y, baseRotation.z, baseRotation.w, upDirection(baseUp));
        }
        if (!env.resimulating) {
            rotateVisualOffset(baseRotation);
            noteCarryInTick(env.baseCarry, env.baseCarryYaw, dt);
        }
        if (base.velocityAt(state.locationX(), state.locationY(), state.locationZ(), baseVelocity)) {
            env.baseVelocity.set((float) baseVelocity.x, (float) baseVelocity.y, (float) baseVelocity.z);
        } else if (env.resimulating) {
            env.baseVelocity.set(liveBaseVelocity);
        } else if (dt > 1e-6f) {
            // a kind that cannot tell: this frame's carry, which is the base's speed only when it moved before the
            // body's tick; every kind that can say should
            env.baseVelocity.set(env.baseCarry).div(dt);
        }
        if (!env.resimulating) {
            liveBaseVelocity.set(env.baseVelocity);
        }
        float carried = env.baseCarry.lengthSquared();
        if (carried == 0f) {
            return; // a still base, every tick: the body is where it was
        }
        if (carried <= TOO_SMALL_TO_SWEEP) {
            // put rather than swept: Entity.move would drop it and the body would slide off a creeping base
            env.baseCarry.zero();
            entity.setPos(state.locationX(), state.locationY(), state.locationZ());
            return;
        }
        state.setLocationWorld(wasX, wasY, wasZ);
    }

    /**
     * What the body ends the tick standing on — Unreal's {@code CaptureFinalState}: found after the move, along the
     * body's own down, so a lift going down faster than a body falls is still under it (it carried the body down
     * first), and a body on a wall stands on what is on the wall.
     *
     * <p>Still on the same base, the body is not re-measured against it (Unreal's guard against creep); on another, or
     * off, it is, with the world location kept.
     */
    private void settleMovementBase(@Nullable CharacterMoveBlock legs) {
        Entity entity = hostEntity();
        if (entity == null) {
            return;
        }
        if (target instanceof PhysicsBodyTarget) {
            // the joints carry it: what it stands on moves it in the physics, not as a base of this mover's (doc 61)
            state.setMovementBase(null);
            leftAt(entity);
            return;
        }
        MovementBase held = state.liveMovementBase();
        boolean grounded = legs != null && legs.grounded;
        boolean sweptHere = target instanceof EntityMovementTarget swept && swept.sweptHere();
        MovementBase standing = based.find(entity, grounded, upDirection(baseUp), sweptHere, held);
        if (standing != null && state.isOnMovementBase(standing)) {
            if (standing != held) {
                state.rebindMovementBase(standing);
            }
            if (!state.isCarriedByBase()) {
                state.setMovementBase(standing); // down on the deck it jumped off: carried by it again
            }
        } else if (standing == null && !grounded && held != null && stillOffItsDeck()) {
            // off it into the air (a jump, a step off its edge): still measured against it, not carried (MoveState's
            // carriedByBase says why)
            state.leaveMovementBase();
        } else {
            state.setMovementBase(standing);
        }
        leftAt(entity);
    }

    /**
     * Whether a body in the air off its base is still only that (a jump, a fall off its edge) rather than gone off on
     * its own: swimming, flying, gliding, or further than {@link #OFF_THE_DECK} from where it left the deck. Gone, it
     * is measured in the world again: the ends' small disagreement about how the deck is turned grows with distance
     * from it, and in the world there is none. Read off the state, so both ends let go on the same frame.
     */
    private boolean stillOffItsDeck() {
        if (!MovementModes.FALLING.equals(state.modeId)) {
            return false;
        }
        return state.distanceFromWhereItLeftSquared() <= OFF_THE_DECK * OFF_THE_DECK;
    }

    /** How far from where it left the deck a body in the air off it is still measured against it, blocks. */
    private static final double OFF_THE_DECK = 16.0;

    /** Where this body says it is on its base — carried by it or left into the air — for the server to compare there. */
    public MoveBatch.BaseClaim baseClaim() {
        return state.hasMovementBase()
                ? new MoveBatch.BaseClaim(
                        state.movementBaseKind(),
                        state.movementBaseKey(),
                        state.movementBasePart(),
                        state.relativeX(),
                        state.relativeY(),
                        state.relativeZ())
                : MoveBatch.BaseClaim.NONE;
    }

    /**
     * Carries the body once more after the level has ticked — Unreal's based movement tick after its base's (for a
     * simulated base, after physics). What moved the base after this body's tick (a rigid body stepped once the
     * entities have moved, an entity that ticks later) moves the body now, so the two are drawn together rather than
     * the body a tick behind. Run for every body on a base by {@link BasedRiders}; a base that moved before the body's
     * tick already carried it, and this finds nothing to do.
     *
     * <p>The same carry as the tick's own: swept, the body sliding along the base where something stops it, the facing
     * turned by the base's turn about the body's up. A watched body is only put back on its base where this client
     * draws it now ({@link #presentReplicated}'s rule).
     *
     * @return whether the body is still a rider worth keeping on the list
     */
    boolean carryAfterTick() {
        Entity entity = hostEntity();
        if (entity == null || entity.isRemoved() || target == null || !supportsBasedMovement) {
            return false;
        }
        if (leftAtLevel == null || entity.level() == leftAtLevel) {
            based.resolveIn(entity.level());
            state.resolveMovementBase(based); // the same base made again since (a replica rebuilt) is still it
        }
        MovementBase base = state.liveMovementBase();
        if (base == null) {
            return false;
        }
        if (isInterpolating()) {
            // a watched body is drawn, not simulated: put back on the base where this client has it now
            if (!state.catchUpWithMovementBase()) {
                return false;
            }
            entity.setPos(state.locationX(), state.locationY(), state.locationZ());
            return true;
        }
        if (!ownsTarget || role == MovementRole.SIMULATED) {
            return false;
        }
        carriedAfterTick.zero();
        turnedAfterTick = 0f;
        if (!state.isCarriedByBase()) {
            return true; // in the air off it: not carried, and its next tick says where it came down
        }
        boolean on = true;
        // moved by something else since its base was settled (a teleport after its tick): carrying it now would swing
        // it about the base from wherever it was put. Its next tick asks what it stands on first
        if (!movedSinceLeft(entity)) {
            double wasX = entity.getX();
            double wasY = entity.getY();
            double wasZ = entity.getZ();
            float wasYaw = state.yaw;
            on = carryToBase(entity);
            leftAt(entity);
            carriedAfterTick.set(
                    (float) (entity.getX() - wasX), (float) (entity.getY() - wasY), (float) (entity.getZ() - wasZ));
            turnedAfterTick = MovementUtils.wrapDegrees(state.yaw - wasYaw);
            basedUntold.add(carriedAfterTick);
            basedTurnUntold += turnedAfterTick;
        }
        tellBasedMovement();
        return on;
    }

    // ---- what the bases did: On Based Movement Applied, and the debugger ----

    /** What the base carried and turned the body by at the start of its last live frame (path A), for the debugger. */
    final Vector3f carriedInTick = new Vector3f();

    float turnedInTick;
    /** The same for the last carry after the level's tick (path B). */
    final Vector3f carriedAfterTick = new Vector3f();

    float turnedAfterTick;
    /** What On Based Movement Applied has yet to tell — carried and turned since it last did, over how long. */
    private final Vector3f basedUntold = new Vector3f();

    private float basedTurnUntold;
    private float basedSecondsUntold;
    /** The last live frame's length — Unreal's {@code GetLastTimeStep}. */
    private float lastLiveDt;
    /**
     * Whether a live frame has run since the last telling — Unreal tells once its server frame has moved on. A server
     * that runs none of a client's frames in a tick tells nothing that tick.
     */
    private boolean liveFrameUntold;
    /** The base it has been telling about — Unreal's tick dependency on it. */
    private int basedToldKind = BaseRef.NO_KIND;

    private long basedToldKey;
    private int basedToldPart = BaseRef.NO_PART;

    /** A live frame's carry at its start, for the event and the debugger: as asked, not less what a wall stopped. */
    private void noteCarryInTick(Vector3fc carry, float turn, float dt) {
        carriedInTick.set(carry);
        turnedInTick = turn;
        if (supportsBasedMovement) {
            basedUntold.add(carry);
            basedTurnUntold += turn;
            basedSecondsUntold += dt;
        }
    }

    /** After the level's tick, when a live frame has run since the last telling: what the base has done since. */
    private void tellBasedMovement() {
        if (!liveFrameUntold) {
            return;
        }
        liveFrameUntold = false;
        if (!basedMovementDelegate.isEmpty()) {
            basedMovementDelegate.broadcast(
                    new BasedMovementApplied(new Vector3f(basedUntold), basedTurnUntold, basedSecondsUntold));
        }
        forgetUntoldBasedMovement();
    }

    /**
     * After a tick this copy simulated: off the base it was telling about (onto another, or off any), the event is told
     * nothing, once, and what it had not told yet is dropped (Unreal's {@code UpdateBasedMovementScheduling}). Onto
     * one, the frame it got on is the first it tells about. With Supports Based Movement off nothing is kept, as Unreal
     * schedules nothing then.
     */
    private void noteBaseChange() {
        if (!supportsBasedMovement) {
            basedToldKind = BaseRef.NO_KIND;
            forgetUntoldBasedMovement();
            return;
        }
        boolean carried = state.isCarriedByBase();
        int kind = carried ? state.movementBaseKind() : BaseRef.NO_KIND;
        long key = carried ? state.movementBaseKey() : 0L;
        int part = carried ? state.movementBasePart() : BaseRef.NO_PART;
        if (kind == basedToldKind && key == basedToldKey && part == basedToldPart) {
            return;
        }
        boolean wasOnOne = basedToldKind != BaseRef.NO_KIND;
        basedToldKind = kind;
        basedToldKey = key;
        basedToldPart = part;
        if (wasOnOne) {
            forgetUntoldBasedMovement();
            if (!basedMovementDelegate.isEmpty()) {
                basedMovementDelegate.broadcast(new BasedMovementApplied(new Vector3f(), 0f, lastLiveDt));
            }
        }
        // from none, what is untold can only be this base's — the frame Supports Based Movement was turned on in
        if (kind != BaseRef.NO_KIND && basedSecondsUntold == 0f) {
            basedSecondsUntold = lastLiveDt;
        }
    }

    private void forgetUntoldBasedMovement() {
        basedUntold.zero();
        basedTurnUntold = 0f;
        basedSecondsUntold = 0f;
    }

    /**
     * The carry outside a tick, after the level's ({@link #carryAfterTick}) and after a correction
     * ({@link #applyPendingCorrection}): the base's travel since its last capture, swept, the body sliding along the
     * base where something stops it, and the facing turned by the base's turn about the body's up.
     *
     * @return whether the body is still on a base
     */
    private boolean carryToBase(Entity entity) {
        if (target == null || !state.isCarriedByBase()) {
            return state.hasMovementBase();
        }
        state.setLocationWorld(entity.getX(), entity.getY(), entity.getZ());
        double wasX = state.locationX();
        double wasY = state.locationY();
        double wasZ = state.locationZ();
        state.capturedBaseRotation(baseWasRotation);
        if (state.liveMovementBase() == null || !state.updateCurrentMovementBase()) {
            markStateDirty();
            return false;
        }
        float dx = (float) (state.locationX() - wasX);
        float dy = (float) (state.locationY() - wasY);
        float dz = (float) (state.locationZ() - wasZ);
        state.capturedBaseRotation(baseRotation).mul(baseWasRotation.conjugate());
        rotateVisualOffset(baseRotation);
        var character = preSimulationSettings().characterMovement();
        float turn = character != null && character.ignoreBaseRotation
                ? 0f
                : MovementUtils.twistYawDegrees(
                        baseRotation.x, baseRotation.y, baseRotation.z, baseRotation.w, upDirection(baseUp));
        if (dx == 0f && dy == 0f && dz == 0f && turn == 0f) {
            return true;
        }
        carryAfterTickScratch.set(dx, dy, dz);
        if (carryAfterTickScratch.lengthSquared() <= TOO_SMALL_TO_SWEEP) {
            entity.setPos(state.locationX(), state.locationY(), state.locationZ());
        } else {
            state.setLocationWorld(wasX, wasY, wasZ);
            // the sweep writes the carry into deltaMovement; left there, the next tick reads it as a shove
            // (absorbExternalPush) and moves the body a second time
            Vec3 velocity = entity.getDeltaMovement();
            target.sweepCarry(
                    carryAfterTickScratch, upDirection(baseUp), state.liveMovementBase(), carryAfterTickSweep);
            entity.setDeltaMovement(velocity);
            // where the sweep got it, on the base: a body stopped short has slid along the deck rather than being
            // pulled back through what stopped it next tick
            state.setLocationWorld(entity.getX(), entity.getY(), entity.getZ());
        }
        if (turn != 0f) {
            state.yaw = MovementUtils.wrapDegrees(state.yaw + turn);
            applyOrientation();
        }
        markStateDirty();
        return true;
    }

    /**
     * {@code Entity.move} drops a move whose squared length is this or less (about 3e-4 of a block), so a carry this
     * small is put rather than swept; swept, a creeping base (a rigid body settling, a rider near a slow turn's pivot)
     * would leave its rider behind a sliver at a time.
     */
    private static final float TOO_SMALL_TO_SWEEP = 1e-7f;

    /**
     * Where the body was left by the last thing that settled its base (the end of its tick, the carry after the
     * level's). Somewhere else at the next tick means something else moved it (a teleport, a piston), and what it
     * stands on is asked again before anything carries it. In another level the old base is let go first: a key names
     * a base only in its own level.
     */
    private double leftAtX = Double.NaN;

    private double leftAtY;
    private double leftAtZ;

    @Nullable
    private Level leftAtLevel;

    private void leftAt(Entity entity) {
        leftAtX = entity.getX();
        leftAtY = entity.getY();
        leftAtZ = entity.getZ();
        leftAtLevel = entity.level();
    }

    private boolean movedSinceLeft(Entity entity) {
        return entity.getX() != leftAtX
                || entity.getY() != leftAtY
                || entity.getZ() != leftAtZ
                || entity.level() != leftAtLevel;
    }

    private final Vector3f carryAfterTickScratch = new Vector3f();
    private final MoveExecutor.SweepResult carryAfterTickSweep = new MoveExecutor.SweepResult();

    /**
     * Where this body is heading if nothing changes — Unreal's {@code UMoverComponent::GetPredictedTrajectory}.
     *
     * <p>Runs the real solver forward on a copy of this mover's state against an executor that touches no world, so
     * every mode, layered move, transition and modifier is honoured, being the same objects. {@link MovePredictor}
     * says what a prediction cannot know (walls, the world changing, new input, a modifier ending).
     *
     * <p>The samples are offsets from where the body is now, not world positions: far from spawn a float cannot hold
     * a world position.
     *
     * <p>The returned trajectory belongs to this mover and is refilled by the next call: read it before asking again,
     * do not keep it.
     *
     * @param dt      seconds per step; this mover's own tick length is the faithful choice
     * @param samples how many steps, capped at {@link MoveTrajectory#MAX_SAMPLES}
     */
    public MoveTrajectory predictTrajectory(float dt, int samples) {
        int wanted = Math.max(1, Math.min(samples, MoveTrajectory.MAX_SAMPLES));
        // built on first use and kept, grown and never shrunk: a mover that never predicts pays nothing, one that
        // predicts every frame allocates once
        if (trajectory == null || trajectory.capacity() < wanted) {
            trajectory = new MoveTrajectory(wanted);
            predictScratch = new MovePredictor.Scratch();
        }
        // mixed and processed as the tick would be, or a custom mixer's body predicts as a default one
        predictScratch.simulateWith(movementMixer(), processGeneratedMovement);
        MovePredictor.predict(state, pending, env, settings, modes(), dt, wanted, predictScratch, trajectory);
        return trajectory;
    }

    /**
     * Where a prediction leaves the body — what Predict Movement hands over.
     *
     * @param offset   where the body will be, relative to where it is now — add the body's location for a point
     * @param velocity how fast it will be going, in the level
     * @param mode     the movement mode it will be in — a walking body may be falling by then
     * @param grounded whether that mode is one where the body is on the ground
     */
    @ScriptStruct
    @ScriptClass(category = "es_movement")
    public record PredictedMovement(
            @ScriptProperty Vector3f offset,
            @ScriptProperty Vector3f velocity,
            @ScriptProperty String mode,
            @ScriptProperty boolean grounded) {}

    /**
     * Where this body is heading, if nothing changes: the real movement run forward on a copy, every mode, layered
     * move, transition rule and modifier honoured because they are the same objects. An AI asking whether it is about
     * to walk off a ledge, a camera leading the body, an animation starting a stop before the body stops.
     *
     * <p>It hands back an offset, not a place: a world position is the number a float is worst at. A prediction cannot
     * see walls, cannot see the world change, and assumes the same input is held the whole way — read the mode rather
     * than assume a walking body is still walking at the end of it.
     *
     * @param seconds how far ahead, in seconds
     * @param samples how many steps to get there — fewer is not just cheaper but different, since acceleration and
     *                mode changes are decided per step; one a tick, twenty a second, is what the real run does
     * @return where it ends up; nothing moved when it looks no time ahead
     * @implNote Unreal's {@code GetPredictedTrajectory}, read at its end.
     */
    @ScriptCallable(keywords = {"predicted trajectory", "future trajectory"})
    public PredictedMovement predictMovement(
            @ScriptPin(defaultValue = "0.5") float seconds, @ScriptPin(defaultValue = "10") int samples) {
        float ahead = Math.max(0f, seconds);
        int steps = Math.max(1, samples);
        Vector3f offset = new Vector3f();
        Vector3f velocity = new Vector3f();
        if (ahead <= 0f) {
            return new PredictedMovement(offset, velocity, "", false);
        }
        MoveTrajectory trajectory = predictTrajectory(ahead / steps, steps);
        trajectory.offsetAt(ahead, offset);
        if (trajectory.count() == 0) {
            return new PredictedMovement(offset, velocity, "", false);
        }
        int last = trajectory.count() - 1;
        velocity.set(trajectory.velocityAt(last));
        String mode = trajectory.modeAt(last);
        return new PredictedMovement(offset, velocity, mode, isGroundedMode(mode));
    }

    /** Whether a mode id this mover knows is one where the body is on the ground — it carries the tag. */
    public boolean isGroundedMode(String modeId) {
        MovementMode mode = modes().get(modeId);
        return mode != null && mode.hasGameplayTag(MoverTags.IS_ON_GROUND, true);
    }

    @Nullable
    private MoveTrajectory trajectory;

    @Nullable
    private MovePredictor.Scratch predictScratch;

    /**
     * Tells the tree the body was stopped by something — Unreal's {@code UMoverComponent::HandleImpact}.
     *
     * <p>Not while resimulating: a correction re-runs every tick since, and a client that already thudded into a wall
     * would thud again per replayed tick. {@link MoveEnv#resimulating} tells a lived tick from a re-run one, as a
     * layered move uses it to avoid re-firing its start.
     *
     * <p>So impacts are raised where the body is simulated: always the server, and the client predicting its own. A
     * proxy never solves and never reports one; it is told where a body is, not working it out.
     */
    private void announceImpact() {
        if (env.resimulating || !impacts.hasImpact() || impactDelegate.isEmpty()) {
            return;
        }
        impactDelegate.broadcast(impacts.impact().on(hostEntity()));
    }

    /**
     * Puts the simulated orientation onto the body, once per tick, whatever drove it. Not inside {@link #solve}
     * because not every role solves (a proxy is told its orientation, a replay solves many times for one real tick);
     * every role ends its tick with {@link MoveState} holding the answer and the world not yet.
     *
     * <p>The body and the look are two angles. With something steering they are Unreal's Pawn and Controller
     * rotations: the body runs where the stick points, the head looks where the camera does, and the difference is
     * an aim offset. Minecraft keeps both ({@code yBodyRot} beside {@code yRot}), so this maps onto vanilla and keeps
     * {@code yRot} meaning what every vanilla system reads (ray casts, aggro, {@code getLookAngle}, the camera). With
     * nothing steering both get the one answer.
     *
     * <p>It must not turn a host it does not own (a mount without {@code CONTROL} changes nothing about the host, and
     * a pig turned by its AI and by decorative wings is two authorities), and must not overwrite a look that arrived
     * from the network: a proxy is told where its subject looks by vanilla's rotation packet, and writing over it
     * would delete the aim offset on every copy but the player's own.
     */
    private void applyOrientation() {
        if (target == null || !ownsTarget) {
            return;
        }
        target.setBodyOrientation(state.yaw, state.pitch, state.roll);
        if (role == MovementRole.SIMULATED) {
            return;
        }
        if (controlRotationSet) {
            target.setLookRotation(controlYaw, controlPitch);
        } else {
            target.setLookRotation(state.yaw, state.pitch);
        }
    }

    /**
     * The entity being moved: the tree's host ({@code PrefabInstance} knows what it runs in, on both sides, since the
     * server holds trees too).
     *
     * <p>The target is consulted first because one can be given directly (a test hands a tree-less mover an entity, and
     * a reassigned target should be what moves). On a tree the two agree: {@link #onBeginPlay} fills the target from
     * this context.
     */
    @Override
    @Nullable
    public Entity hostEntity() {
        if (target instanceof EntityMovementTarget entityTarget) {
            return entityTarget.entity();
        }
        if (target instanceof PhysicsBodyTarget physical) {
            return physical.entity();
        }
        return super.hostEntity();
    }

    // ---- the body's stance, and the shape it wears (doc 28 §4) ----

    /**
     * What the modes want the body to be doing with itself this tick. The base mover has no legs and asks only to
     * stand; {@code CharacterMovementComponent} reads its answer off the state its modes wrote.
     */
    protected Stance requestedStance() {
        return Stance.STANDING;
    }

    /**
     * The pose and box the body is actually in — the request, unless growing into it had no room. Null until the first
     * {@link #settleStance}. Not replicated: both sides derive it from the same replicated state against the same world;
     * a ceiling exactly at the boundary may differ for a tick.
     */
    @Nullable
    private transient BodyShapes.Settled settled;

    private final Predicate<GameplayTag> heldBySimulation = tag -> env.tags.heldBySimulation(state, tag, false);

    @Override
    public Stance stance() {
        return settled == null ? Stance.STANDING : settled.stance();
    }

    /**
     * Null before the first tick, when the body should keep whatever box it already had: a mount under a low ceiling
     * must not spend a tick inside it in the standing box.
     */
    @Nullable
    public BodyShapes.Settled settled() {
        return settled;
    }

    /** Settles again as if for the first time, asking for room: a shape switched on must not size the body unasked. */
    public void forgetSettled() {
        settled = null;
    }

    /** What the legs ask before they stand up, inside the simulation — see {@link StanceRoom}. */
    private final StanceRoom stanceRoom = this::fitStance;

    private static final Stance[] BELOW_STANDING = {Stance.CROUCHING, Stance.PRONE};
    private static final Stance[] BELOW_CROUCHING = {Stance.PRONE};

    /**
     * {@link StanceRoom#fit}: each stance's box is the body shape's row the simulation's tags would pick with the legs
     * in it, or vanilla's box for its pose with no shape, against the blocks and entities where the body is now. Asks the
     * world only when there is a smaller stance to fall back on, so a body whose boxes are all one size (a pig with no
     * shape) never looks.
     */
    private Stance fitStance(MoveState state, Stance wanted) {
        Stance[] below =
                wanted == Stance.STANDING ? BELOW_STANDING : wanted == Stance.CROUCHING ? BELOW_CROUCHING : null;
        Entity entity = below == null ? null : hostEntity();
        if (entity == null || entity.noPhysics) {
            return wanted;
        }
        EntityDimensions want = stanceBox(entity, state, wanted);
        boolean smallerOne = false;
        for (Stance stance : below) {
            smallerOne |= smaller(stanceBox(entity, state, stance), want);
        }
        if (!smallerOne || room(entity, want)) {
            return wanted;
        }
        for (Stance stance : below) {
            EntityDimensions box = stanceBox(entity, state, stance);
            if (smaller(box, want) && room(entity, box)) {
                return stance;
            }
        }
        return wanted;
    }

    /** The box the body would wear in {@code stance}, scaled: its shape's row, or vanilla's for the pose. */
    private EntityDimensions stanceBox(Entity entity, MoveState state, Stance stance) {
        BodyShapeComponent shape = bodyShape();
        if (shape == null || !shape.isActive()) {
            return entity.getDimensions(BodyShapes.poseOf(stance));
        }
        // the solver has bound its table to the tags: asked from inside the step
        TaggedShape row = shape.rowFor(tag -> env.tags.heldInStance(state, stance, tag, false));
        float scale = entity instanceof LivingEntity living ? living.getScale() : 1f;
        return shape.dimensionsOf(row).scale(scale);
    }

    private static boolean smaller(EntityDimensions box, EntityDimensions than) {
        return box.width() <= than.width() + 1e-4f
                && box.height() <= than.height() + 1e-4f
                && (box.width() < than.width() - 1e-4f || box.height() < than.height() - 1e-4f);
    }

    /** Vanilla's {@code canPlayerFitWithinBlocksAndEntitiesWhen}, for a box already scaled. */
    private static boolean room(Entity entity, EntityDimensions box) {
        return ShipObstacles.noCollision(
                entity, box.makeBoundingBox(entity.position()).deflate(1.0E-7));
    }

    /**
     * Decides this tick's pose and box and refreshes the entity when the box changed. Runs after the simulation on the
     * copy that owns the body. With no shape on the tree the pose is simply what was asked.
     */
    private void settleStance(Entity entity) {
        BodyShapeComponent shape = bodyShape();
        Stance wanted = requestedStance();
        TaggedShape row = null;
        if (shape != null && shape.isActive()) {
            // simulation tags only, never one added from outside: both sides must reach the box from the same state
            modes();
            row = shape.rowFor(heldBySimulation);
        }
        BodyShapes.Settled was = settled;
        if (was == null || was.stance() != wanted || was.row() != row) {
            BodyShapes.Settled asked = new BodyShapes.Settled(wanted, row);
            settled = shape == null || !shape.isActive()
                    ? asked
                    : BodyShapes.settle(asked, was, shape, dims -> BodyShapes.fits(entity, dims));
        }
        BodyShapes.applyIfChanged(entity);
        BodyShapes.applyStepHeight(entity, shape);
    }

    /**
     * Tells vanilla what this body is doing, for the systems that read its own flags: the mirror of
     * {@code MoveEnvSampler}, writing the simulation's answer out to the bits vanilla keeps on the entity.
     *
     * <p>These bits are set from the keyboard, outside {@code travel}, so suppressing the integrator never touched them
     * (doc 28). A driven dragon whose mover has no crouch still crouched when its rider held shift, and
     * {@code Player.maybeBackOffFromEdge} reads {@code isShiftKeyDown()} inside {@code Entity.move}, so it would not
     * walk off a ledge either.
     *
     * <p>Re-asserted, not suppressed, this project's rule for vanilla state it owns: vanilla's writes still happen and
     * are overwritten, so whatever vanilla does besides setting the bit (the sneak packet, its bookkeeping) carries on.
     */
    private void publishVanillaFlags(Entity entity) {
        if (!(entity instanceof LivingEntity living)) {
            return;
        }
        Stance stance = stance();
        // shift: what Entity.move's edge protection, the nametag and the scaffolding read
        living.setShiftKeyDown(stance == Stance.CROUCHING);
        living.setSwimming(stance == Stance.SWIMMING);
        if (this instanceof CharacterMovementView legs) {
            living.setSprinting(legs.isSprinting());
        }
        var legs = state.peek(CharacterMoveBlock.TYPE);
        // fall flying: the pose, the elytra's sound and the durability vanilla's updateFallFlying spends read it. Both
        // mixins stop vanilla deciding it (LocalPlayerMixin, LivingEntityMixin)
        ((EntityInvoker) living).entitystudio$setSharedFlag(7, legs != null && legs.gliding);
        if (entity instanceof Player player) {
            // written every tick from our state, which in practice switches vanilla's toggle off: LocalPlayer.aiStep's
            // double tap and clear-on-landing both write this field and are overwritten here. The mixin stops the
            // toggle from being sent; this makes the value right on both sides.
            player.getAbilities().flying = legs != null && legs.flying && player.getAbilities().mayfly;
        }
    }

    /**
     * The {@code body_shape} on this mover's tree, or null: how much room the body takes up, which {@link BodyShapes}
     * resolves against the stance.
     *
     * <p>Cached by structure epoch like {@link #producers()}, and not filtered by {@code isActive}: switching a
     * component off changes no structure, so the filter would go stale. Callers ask {@code isActive()} when they use
     * it.
     */
    @Nullable
    public BodyShapeComponent bodyShape() {
        ESObject root = owner();
        if (root == null) {
            return null;
        }
        int epoch = root.structureEpoch();
        if (epoch != bodyShapeEpoch) {
            bodyShape = root.getComponentInChildren(BodyShapeComponent.class);
            bodyShapeEpoch = epoch;
        }
        return bodyShape;
    }

    @Nullable
    private transient BodyShapeComponent bodyShape;

    private transient int bodyShapeEpoch = -1;

    // ---- inspector and NBT for the modes ----

    /**
     * Adds a group per settings bundle, per mode, and one holding a group per transition, under this component's own
     * rows. They hang off {@link #modes()}, not fields, so the annotation parser cannot find them; the alternative was
     * declaring each mode's numbers a second time on the component.
     */
    @Override
    public void buildConfigurator(ConfiguratorGroup father) {
        super.buildConfigurator(father); // this component's own @Configurable rows
        EsMovementTypeHandles.pickModes(father, this, this);
        ModeTable table = modes();
        // a group per settings bundle, before the modes since several share them; only what the modes declared, so a
        // mover with no swim has no swimming group
        for (MovementSettings bundle : settingsByReader()) {
            addGroup(father, Component.translatable(bundle.displayName()), bundle, false);
        }
        for (MovementMode mode : table.all()) {
            addGroup(father, named(MovementModes.labelKey(mode.id()), mode.id()), mode, false);
        }
        // the rules in one folded group after the modes, each folded too: a character puts a rule on every mode it may
        // interrupt, each with flags an author rarely touches, and open they ran a screen past the modes
        ConfiguratorGroup rules = new ConfiguratorGroup("es.movement.transitions", true);
        for (MovementMode mode : table.all()) {
            // titled by both, since the same rule may be on more than one mode
            for (MoveTransition transition : table.transitionsOf(mode.id())) {
                addGroup(
                        rules,
                        Component.translatable(
                                "es.movement.transition_on_mode",
                                named(MovementModes.labelKey(mode.id()), mode.id()),
                                named(MoveTransition.labelKey(transition.id()), transition.id())),
                        transition,
                        true);
            }
        }
        for (MoveTransition transition : table.transitions()) {
            addGroup(rules, named(MoveTransition.labelKey(transition.id()), transition.id()), transition, true);
        }
        if (!rules.getConfigurators().isEmpty()) {
            father.addConfigurators(rules);
        }
    }

    /**
     * The settings bundles in the order the Inspector lists them: the component's own first, then each as the first
     * mode that reads it comes in the mode table, then what only a rule reads — so Stance sits by the walk it scales,
     * not at its place in the alphabet.
     */
    List<MovementSettings> settingsByReader() {
        ModeTable table = modes();
        List<MovementSettings> ordered = new ArrayList<>();
        addBundles(ordered, sharedSettingsClasses());
        for (MovementMode mode : table.all()) {
            addBundles(ordered, mode.sharedSettingsClasses());
        }
        for (MoveTransition transition : table.allTransitions()) {
            addBundles(ordered, transition.sharedSettingsClasses());
        }
        // and anything else the mover carries, so nothing it has goes missing from the Inspector
        for (MovementSettings bundle : settings.all()) {
            if (!containsSame(ordered, bundle)) {
                ordered.add(bundle);
            }
        }
        return ordered;
    }

    private void addBundles(List<MovementSettings> into, List<MovementSettingsType<?>> types) {
        for (MovementSettingsType<?> type : types) {
            MovementSettings bundle = settings.get(type.root());
            if (bundle != null && !containsSame(into, bundle)) {
                into.add(bundle);
            }
        }
    }

    /** By identity: a bundle's own equals may compare its numbers. */
    private static boolean containsSame(List<MovementSettings> list, MovementSettings bundle) {
        for (MovementSettings each : list) {
            if (each == bundle) {
                return true;
            }
        }
        return false;
    }

    /** A mode's or a rule's name, or its id for one another mod left unnamed. */
    private static Component named(String key, String id) {
        return LocalizationUtils.exist(key) ? Component.translatable(key) : Component.literal(id);
    }

    /**
     * A named, collapsible box — omitted entirely when the thing has nothing to tune. A row naming a mode offers this
     * mover's.
     */
    private void addGroup(ConfiguratorGroup father, Component title, Object annotated, boolean folded) {
        ConfiguratorGroup group = new ConfiguratorGroup("", folded);
        group.setLabel(title);
        ConfiguratorParser.createConfigurators(group, annotated);
        EsMovementTypeHandles.pickModes(group, annotated, this);
        if (annotated instanceof WalkingMode walking) {
            TurnGeneratorRows.add(group, walking);
        }
        if (!group.getConfigurators().isEmpty()) {
            father.addConfigurators(group);
        }
    }

    /**
     * The settings', modes' and transitions' authored numbers, each under its own id.
     *
     * <p>By id, never by position: registration order can differ between installations once a mod adds a mode, and
     * positions would silently give one mode another's numbers.
     *
     * <p>Modes and transitions in separate maps, not one flat one: nothing stops a mode and a transition sharing an
     * id, and flattened, the collision would silently load a transition's numbers into a mode.
     */
    @NotNull
    @Override
    public Tag serializeAdditionalNBT(HolderLookup.@NotNull Provider provider) {
        ModeTable table = modes();
        CompoundTag root = new CompoundTag();
        CompoundTag settingTags = new CompoundTag();
        for (MovementSettings bundle : settings.all()) {
            put(settingTags, bundle.type().root().id(), bundle, provider);
        }
        root.put(SETTINGS_KEY, settingTags);
        CompoundTag modeTags = new CompoundTag();
        for (MovementMode mode : table.all()) {
            put(modeTags, mode.id(), mode, provider);
        }
        CompoundTag transitionTags = new CompoundTag();
        for (MoveTransition transition : table.transitions()) {
            put(transitionTags, transition.id(), transition, provider);
        }
        CompoundTag modeTransitionTags = new CompoundTag();
        for (MovementMode mode : table.all()) {
            CompoundTag own = new CompoundTag();
            for (MoveTransition transition : table.transitionsOf(mode.id())) {
                put(own, transition.id(), transition, provider);
            }
            modeTransitionTags.put(mode.id(), own);
        }
        // every map written even when empty, so a nested prefab's override of one entry is not an override of the
        // whole map
        root.put(MODES_KEY, modeTags);
        root.put(TRANSITIONS_KEY, transitionTags);
        root.put(MODE_TRANSITIONS_KEY, modeTransitionTags);
        return root;
    }

    @Override
    public void deserializeAdditionalNBT(Tag tag, HolderLookup.@NotNull Provider provider) {
        if (!(tag instanceof CompoundTag root)) {
            return;
        }
        ModeTable table = modes();
        CompoundTag settingTags = root.getCompound(SETTINGS_KEY);
        for (MovementSettings bundle : settings.all()) {
            read(settingTags, bundle.type().root().id(), bundle, provider);
        }
        CompoundTag modeTags = root.getCompound(MODES_KEY);
        for (MovementMode mode : table.all()) {
            read(modeTags, mode.id(), mode, provider);
        }
        CompoundTag transitionTags = root.getCompound(TRANSITIONS_KEY);
        for (MoveTransition transition : table.transitions()) {
            read(transitionTags, transition.id(), transition, provider);
        }
        CompoundTag modeTransitionTags = root.getCompound(MODE_TRANSITIONS_KEY);
        for (MovementMode mode : table.all()) {
            CompoundTag own = modeTransitionTags.getCompound(mode.id());
            for (MoveTransition transition : table.transitionsOf(mode.id())) {
                read(own, transition.id(), transition, provider);
            }
        }
    }

    private static void put(CompoundTag into, String id, Object annotated, HolderLookup.Provider provider) {
        CompoundTag one = PersistedParser.serializeNBT(annotated, provider);
        if (!one.isEmpty()) {
            into.put(id, one);
        }
    }

    private static void read(CompoundTag from, String id, Object annotated, HolderLookup.Provider provider) {
        // absent means "written before this thing had that number", which must leave its default standing
        if (from.get(id) instanceof CompoundTag one) {
            PersistedParser.deserializeNBT(one, annotated, provider);
        }
    }
}
