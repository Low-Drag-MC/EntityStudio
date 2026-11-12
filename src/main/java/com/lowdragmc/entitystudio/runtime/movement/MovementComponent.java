package com.lowdragmc.entitystudio.runtime.movement;

import com.lowdragmc.entitystudio.core.movement.BaseRef;
import com.lowdragmc.entitystudio.core.movement.CharacterIntentBlock;
import com.lowdragmc.entitystudio.core.movement.CharacterMoveBlock;
import com.lowdragmc.entitystudio.core.movement.ModeTable;
import com.lowdragmc.entitystudio.core.movement.MontageMoveIntentBlock;
import com.lowdragmc.entitystudio.core.movement.MoveEnv;
import com.lowdragmc.entitystudio.core.movement.MoveExecutor;
import com.lowdragmc.entitystudio.core.movement.MoveFlags;
import com.lowdragmc.entitystudio.core.movement.MoveInput;
import com.lowdragmc.entitystudio.core.movement.MoveInputLocks;
import com.lowdragmc.entitystudio.core.movement.MoveInputType;
import com.lowdragmc.entitystudio.core.movement.MoveIntent;
import com.lowdragmc.entitystudio.core.movement.MoveIntentBlockType;
import com.lowdragmc.entitystudio.core.movement.MoveIntentBuilder;
import com.lowdragmc.entitystudio.core.movement.MovePredictor;
import com.lowdragmc.entitystudio.core.movement.MoveSolver;
import com.lowdragmc.entitystudio.core.movement.MoveState;
import com.lowdragmc.entitystudio.core.movement.MoveStateBlockType;
import com.lowdragmc.entitystudio.core.movement.MoveTrajectory;
import com.lowdragmc.entitystudio.core.movement.MoveTransition;
import com.lowdragmc.entitystudio.core.movement.MovementBase;
import com.lowdragmc.entitystudio.core.movement.MovementForNavigation;
import com.lowdragmc.entitystudio.core.movement.MovementMode;
import com.lowdragmc.entitystudio.core.movement.MovementSettings;
import com.lowdragmc.entitystudio.core.movement.MovementSettingsType;
import com.lowdragmc.entitystudio.core.movement.MovementUtils;
import com.lowdragmc.entitystudio.core.movement.MoverTags;
import com.lowdragmc.entitystudio.core.movement.Orientation;
import com.lowdragmc.entitystudio.core.movement.SharedSettings;
import com.lowdragmc.entitystudio.core.movement.Stance;
import com.lowdragmc.entitystudio.core.movement.StateTags;
import com.lowdragmc.entitystudio.core.movement.instant.ChangeModeEffect;
import com.lowdragmc.entitystudio.core.movement.instant.InstantEffectQueue;
import com.lowdragmc.entitystudio.core.movement.instant.InstantMoveEffect;
import com.lowdragmc.entitystudio.core.movement.layered.LayeredMove;
import com.lowdragmc.entitystudio.core.movement.layered.MontageRootMotionMove;
import com.lowdragmc.entitystudio.core.movement.layered.RootMotionMix;
import com.lowdragmc.entitystudio.core.movement.modifier.MovementModifier;
import com.lowdragmc.entitystudio.core.movement.settings.PlanarConstraintSettings;
import com.lowdragmc.entitystudio.core.movement.turn.TurnOverride;
import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.script.ScriptPin;
import com.lowdragmc.entitystudio.core.script.ScriptProperty;
import com.lowdragmc.entitystudio.core.script.ScriptSide;
import com.lowdragmc.entitystudio.core.script.ScriptStruct;
import com.lowdragmc.entitystudio.core.state.ESStateField;
import com.lowdragmc.entitystudio.core.state.ESStateSchema;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.core.util.MulticastDelegate;
import com.lowdragmc.entitystudio.core.util.Subscription;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.runtime.body.BodyShapeComponent;
import com.lowdragmc.entitystudio.runtime.body.BodyShapes;
import com.lowdragmc.entitystudio.runtime.control.ControllerComponent;
import com.lowdragmc.entitystudio.runtime.control.InputProducerComponent;
import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
import com.lowdragmc.entitystudio.runtime.event.ESEvent;
import com.lowdragmc.entitystudio.runtime.event.ESEventLocators;
import com.lowdragmc.entitystudio.runtime.movement.base.MovementBaseKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.script.EsTagTypeHandles;
import com.lowdragmc.entitystudio.runtime.script.ScriptContext;
import com.lowdragmc.entitystudio.runtime.script.ScriptTargets;
import com.lowdragmc.lowdraglib2.configurator.ConfiguratorParser;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.utils.PersistedParser;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.joml.Vector3fc;

/**
 * <b>The mover.</b> Velocity, the thing it moves, the modes it can be in, and the intent something
 * steers it with.
 *
 * <p>Unreal Mover 2.0's {@code UMoverComponent}, and like it there is <b>one</b> of these rather
 * than a chain. This used to be three levels — a base with velocity, a "pawn" level that added the
 * intent accumulator, and a character level with the mode table — which is old Unreal's
 * {@code UMovementComponent → UPawnMovementComponent → UCharacterMovementComponent}. Mover collapsed
 * that on purpose and so have we: "is anything steering this" is a fact about a given tick, not
 * about a class, and expressing it with inheritance meant a projectile that later wanted to be
 * driven had to change type. A flying sword simply never has intent pushed into it, and pays
 * nothing for the accumulator being here — it is one zeroed vector.
 *
 * <p>What subclasses are still for is <b>which modes exist</b> ({@link #buildModes}) and the
 * queries that follow from having them — which is exactly what Mover's one subclass,
 * {@code UCharacterMoverComponent}, is for.
 *
 * <p>Runs on the <b>tick</b>, never the frame. Movement has to be deterministic and replayable, and
 * an entity that is off screen has to keep moving.
 *
 * <p>Its script functions (doc 47) are {@code UMoverComponent}'s Blueprint ones, aimed at a body the way every
 * movement node aims — the mover driving the entity wired in, else the one the hit being answered struck, else the
 * script's own body.
 */
@ScriptClass(category = "es_movement")
public abstract class MovementComponent extends ESComponent implements MovementView, MoveIntent.MoveTarget {

    /** Where a mode's authored numbers live inside {@code _additional}. */
    public static final String MODES_KEY = "modes";
    /** Where a transition's authored numbers live inside {@code _additional}. */
    public static final String TRANSITIONS_KEY = "transitions";
    /**
     * Where a mode's <b>own</b> transitions' numbers live — by mode id, then by transition id. Kept
     * apart from the global ones because the same rule may be on two modes and on the table, each
     * with numbers of its own.
     */
    public static final String MODE_TRANSITIONS_KEY = "mode_transitions";
    /**
     * Where a shared settings bundle's authored numbers live inside {@code _additional}.
     *
     * <p>⚠️ Keyed by the settings type's id and never by position, for the reason the modes are:
     * registration order differs between installations once a third mod adds a bundle, and a
     * positional encoding would silently give one bundle another's numbers.
     *
     * <p>⚠️⚠️ And by the <b>root</b> type's id — the slot — not by the class that happens to fill it.
     * A prefab saved while its mover carried the plain character bundle has to load into a mover
     * that now carries a subclass of it, and the other way round: keyed by the class, either change
     * would drop every number the author had set, with nothing to say so.
     */
    public static final String SETTINGS_KEY = "settings";

    /**
     * <b>The bundles of authored numbers this mover carries</b> — Unreal's
     * {@code UMoverComponent::SharedSettings} ({@code MoverComponent.h:915}).
     *
     * <p>Not a field of its own to edit: which bundles exist is decided by the modes and
     * transitions {@link #buildModes} put on the table, each declaring what it reads, plus
     * {@link #sharedSettingsClasses()} for what belongs to the body rather than to any one way of
     * moving. {@link #refreshSharedSettings()} materialises the union, which is Unreal's method of
     * the same name ({@code MoverComponent.h:815-816}).
     */
    protected final SharedSettings settings = new SharedSettings();

    protected final MoveState state = new MoveState();
    protected final MoveSolver.Scratch scratch = new MoveSolver.Scratch();
    protected final MoveEnv env = new MoveEnv();

    {
        env.modeChanged = this::movementModeChanged;
    }

    /**
     * What the world was like around the body at its last move — the speed factors under it, the fluid, the ground.
     * Read only: the mover samples it afresh every move, and what is read between two of them is the last one's.
     */
    public MoveEnv sampledEnv() {
        return env;
    }

    /**
     * Wraps this tick's executor so that a sweep the world refused becomes something a script can
     * answer — see {@link ImpactRecorder}. One per mover, re-armed each tick, so a body that never
     * hits anything allocates nothing.
     */
    private final ImpactRecorder impacts = new ImpactRecorder();

    /**
     * What this body is standing on, when that is something that moves — see {@link BasedMovement}.
     * Also this mover's {@link com.lowdragmc.entitystudio.core.movement.MovementBaseResolver}, which
     * is how a state that arrived over the wire re-finds the platform it names.
     */
    private final BasedMovement based = new BasedMovement();

    /** The base's speed at the last tick lived through — what a replay leaves with, from a base that cannot say. */
    private final Vector3f liveBaseVelocity = new Vector3f();
    /** The level's riders this mover is listed among for {@link #carryAfterTick}, or null. */
    @Nullable
    BasedRiders listedIn;

    /**
     * This tick's input, handed to the solver.
     *
     * <p>Separate from {@link MoveSolver.Scratch#slice}, which the solver narrows to whatever part
     * of the tick a mode is simulating. Sharing one buffer worked but meant the input was rewritten
     * underneath whoever assembled it.
     */
    protected final MoveInput pending = new MoveInput();

    @Nullable
    private ModeTable modes;

    @Nullable
    protected IMovementTarget target;

    /**
     * How this mover's ticks are driven — see {@link MoveBackend}.
     *
     * <p>Authoritative by default, which is what everything is until something says otherwise: a
     * server entity, an entity nobody is driving, and a client's copy of somebody else's character
     * are all in that position.
     */
    private MoveBackend backend = StandaloneBackend.INSTANCE;

    /**
     * Whose copy this is — see {@link MovementRole}.
     *
     * <p>Held separately from the backend rather than derived from it: the role is a fact about the
     * connection and the backend is a choice about how to honour it, and a test that wants a replay
     * backend on an authoritative mover should be able to say so.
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
     * Everything the server has said about this body so far — what its next difference applies on
     * top of. Only for a copy that {@linkplain #interpolating draws the server's frames}; see
     * {@link #replicationTarget}.
     */
    private final MoveState received = new MoveState();

    /** What {@link #received} was at each frame the server said something — see {@link ProxyStateBuffer}. */
    private final ProxyStateBuffer replicated = new ProxyStateBuffer();

    /**
     * Whether this copy draws its body as the server had it at a frame of the timeline — a client's
     * copy of a body this mover drives and somebody else moves. Settled at the top of each tick
     * ({@link #settleInterpolating}).
     */
    private boolean interpolating;

    /** Whether the target is this mover's to move — see {@link #setTarget(IMovementTarget, boolean)}. */
    private boolean ownsTarget;

    /**
     * Whether {@link #ownsTarget} is the mount's answer to keep up to date, or somebody else's to
     * leave alone.
     *
     * <p>True only for the target this mover <b>found for itself</b> — a prefab tree that happens to
     * be running on an entity, where the mount's {@code ESMountFlags.CONTROL} is the authority and
     * can change under it. An explicit {@link #setTarget} is a caller saying "this is yours" about
     * something that may not be a mounted host at all, and a mount flag must not overrule it: doing
     * so silently demoted every mover a test or a mod had handed a target to, because a detached
     * context answers "no" to everything.
     */
    private boolean ownershipFollowsMount;

    /**
     * The input the solver last ran on. <b>Read only.</b>
     *
     * <p>The other half of {@link #state()}, and the answer to "what was this mover actually asked
     * for" — which before this existed could only be inferred from what it did. That inference is
     * exactly wrong when the question is being asked <i>because</i> what it did was unexpected: a
     * body that is not moving may have been asked for nothing, or asked for something and had it
     * refused, and those are different faults with different fixes.
     *
     * <p>Live rather than a copy, because it is reused every tick and copying it for every debug
     * read would be an allocation on a path that exists to be cheap. A caller that keeps it keeps a
     * window onto next tick's input.
     */
    public MoveInput consumedInput() {
        return pending;
    }

    public MoveState state() {
        return state;
    }

    /**
     * This mover's authored numbers — Unreal's {@code FindSharedSettings}, one level up.
     *
     * <p>⚠️ Asks for the table first, because the table is what decides which bundles exist. A
     * caller that reached for a walk speed on a freshly constructed component would otherwise be
     * answered null, and "the settings are empty until something else happens to touch the modes"
     * is not a rule anybody would guess.
     */
    public SharedSettings settings() {
        modes();
        return settings;
    }

    /**
     * <b>Settings this mover carries because of what it <i>is</i>, not because of how it moves.</b>
     *
     * <p>Unreal gathers {@code SharedSettings} from modes and transitions only, and keeps the
     * planar constraint as a plain field on the component with a setter. We cannot: a setter
     * mutates the component, and a correction that rewinds past the call has nothing to put back.
     * So the constraint is a bundle like any other and this is where the component declares it —
     * which is also the seam a subclass extends to add its own.
     */
    protected List<MovementSettingsType<?>> sharedSettingsClasses() {
        return List.of(PlanarConstraintSettings.TYPE);
    }

    /**
     * <b>Materialises the union of what everything on this mover declared</b> — Unreal's
     * {@code RefreshSharedSettings}.
     *
     * <p>⚠️ It <b>clears first</b>, so every bundle comes back at its defaults — where Unreal's
     * keeps the bundles still declared and drops only the rest ({@code MoverComponent.cpp:1436}).
     * Harmless here because it runs once, as the table is built and before anything, a load
     * included, has written into a bundle; a second call would put every number back.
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
     * Gives this mover something to move, or something to <b>watch</b>.
     *
     * <p>The distinction exists because a mover does not always own the body it is attached to. A
     * {@code character_movement} component authored into a prefab and mounted on a pig gets the pig
     * as its host — that is deliberate, and it is how an animation graph on that prefab gets a real
     * velocity to blend on instead of differencing a position. What it must not do is <i>move</i>
     * the pig, because the pig is already being moved: by its own AI on the server and by vanilla's
     * interpolation on every client. Two things moving one body is not a bug that shows up as an
     * exception; it shows up as an entity travelling at twice the speed it is animating at.
     *
     * <p>Unreal does not have this problem because it cannot be expressed: a {@code UMoverComponent}
     * owns its {@code UpdatedComponent} and there is one of them. Mounting a prefab onto somebody
     * else's entity is a thing this project can do and Unreal cannot, so the rule has to be written
     * down instead of being structural.
     */
    public void setTarget(@Nullable IMovementTarget target, boolean owned) {
        if (this.target instanceof PhysicsMovementTarget physical && physical != target) {
            endPhysics(physical); // its body would go on walking at its last ask, for good
        }
        this.target = target;
        this.ownsTarget = owned && target != null;
        // said explicitly, so the mount does not get to change its mind about it
        this.ownershipFollowsMount = false;
        if (target != null) {
            // Seeded, not defaulted to zero. The facing is simulation state from here on, and a
            // mover installed on something already pointing somewhere would otherwise turn it to
            // due north on its first tick, having decided the body was facing 0 all along.
            //
            // From the BODY, not from the look: on a living entity those are two different angles
            // and the one being seeded here is the body's. Reading yaw() instead gave a mover its
            // host's head direction as a starting facing, which is wrong by however far the head
            // happened to be turned at the moment the prefab was attached.
            state.yaw = target.bodyYaw();
            state.pitch = 0f;
            state.roll = 0f;
            renderYawO = state.yaw;
            renderPitchO = state.pitch;
            renderRollO = state.roll;
        }
    }

    /**
     * Re-reads whether this mover may write to its host, because a mount's flags can change without
     * its prefab changing — and when they do, nothing rebuilds the tree.
     *
     * <p>⚠️ <b>The failure this exists to prevent is the worst one in this codebase.</b> Ownership
     * used to be read once and frozen at the first tick while {@code ESEntityRuntime.drivingMover}
     * read the mount's flags live. Clearing {@code CONTROL} therefore stopped {@code DrivenEntities}
     * suppressing vanilla movement while this mover went on owning the body — <b>two things moving
     * one entity</b>, which throws nothing, logs nothing, and presents as a body travelling at twice
     * the speed it animates at. Setting {@code CONTROL} did the mirror image: vanilla suppressed,
     * this mover observing, and the body frozen. Both were confirmed with a GameTest.
     *
     * <p>Separate from {@link #setTarget} rather than a call to it, because that also <b>seeds the
     * orientation</b> from the body — right once, and a snap back to the host's facing every tick if
     * it ran again.
     */
    private void refreshOwnership(Entity entity) {
        boolean may = tree() != null && tree().controlsHost();
        /*
         * ⚠️⚠️⚠️ <b>And only ONE of them may.</b> "This tree controls the host" is a question about
         * a mount, and a body can wear two prefabs that both answer yes — at which point two movers
         * both drove it and nothing refused. Measured: the second had no input producer, so it
         * solved with an empty intent and braked the body every tick while the first walked it;
         * each then read the other's write to the entity as an external shove and absorbed it. The
         * body walked at roughly half speed, the two ends disagreed, and the server corrected the
         * owner about seven times a second — every one of those a visible pull.
         *
         * {@code ESEntityRuntime.drivingMover} already names which one drives; it simply was not
         * consulted here. Asked only when the answer could be yes, so a mover on a decorative
         * mount — the common case — never pays for the search.
         */
        if (may) {
            may = amTheDrivingMover(entity);
        }
        if (may == ownsTarget) {
            return;
        }
        ownsTarget = may;
        // adoptProxyRoleIfNotOurs only ever demotes an authority to a proxy, so without this,
        // turning CONTROL back on would be a one-way door: the mover would be allowed to move the
        // body and still be running the backend that only reads one.
        if (may && role == MovementRole.SIMULATED && !entity.level().isClientSide) {
            assumeRole(MovementRole.AUTHORITY);
        }
    }

    /**
     * Whether this mover is the one {@code ESEntityRuntime} elects to drive {@code entity} — see
     * {@link #refreshOwnership}, which is the only caller and the reason it matters.
     *
     * <p>⚠️ Cached against the tree's {@code structureEpoch}, exactly as {@code producers()} is and
     * for the same reason: the answer is a walk over objects, this runs every tick on every mover
     * that controls its host, and the shape it depends on changes only when something is attached,
     * detached or reparented.
     */
    private boolean amTheDrivingMover(Entity entity) {
        ESObject root = owner();
        int epoch = root == null ? -1 : root.structureEpoch();
        if (epoch != drivingEpoch) {
            MovementComponent driving = com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime.drivingMover(entity);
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
     * Whether this mover has found anything to move or watch — see {@link MovementView#hasBody()}.
     *
     * <p>The target is what a mover has instead of a body of its own: it is handed one, or it finds
     * the entity its prefab tree is running on at its first tick. Neither happens in the editor, so
     * this is false there for the whole life of the preview — which is the answer a graph needs, and
     * the one it could not get before.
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
     * Swaps the driver. The mover itself does not change — that is the point of the seam.
     *
     * <p>A backend's accumulated history lives on the backend, so replacing one replaces the other:
     * a mover handed from prediction back to authority does not keep a ring it will never be asked
     * to replay, and does not need to be told to drop it.
     *
     * <p>⚠️ And everything kept against frame numbers goes with it — the rollback blackboard's history,
     * what is scheduled — because the numbering is the backend's: a fresh {@link ReplayBackend}
     * counts from zero where the one before counted game ticks. See {@link #restartFrames}.
     */
    public void setBackend(MoveBackend backend) {
        this.backend = Objects.requireNonNull(backend, "backend");
        restartFrames();
    }

    /**
     * <b>Which state blocks this kind of mover keeps.</b>
     *
     * <p>Derived from the modes it builds, so adding a mode brings its block with it and the two
     * cannot drift into the failure that shape exists to prevent: a mode reaching for a block it did
     * not declare keeps it in memory and never replicates it, which is a divergence with nothing to
     * see.
     *
     * <p><b>Override to say something else</b> — a mover that keeps state no mode of its own asks
     * for, or one that would rather list its blocks outright than derive them.
     *
     * <p>⚠️ <b>Override this rather than {@link #moveStateSchema()}, which is why that one is
     * final.</b> Returning a built schema would put the generation check and the id ordering into
     * every subclass, and both fail silently when got wrong: a schema cached in a {@code static
     * final} goes stale the moment another mod registers a block, and every correction after that
     * is dropped for a shape mismatch with the mover looking perfectly correct.
     */
    protected List<MoveStateBlockType<?>> stateBlocks() {
        List<MoveStateBlockType<?>> found = new ArrayList<>(2);
        // this mover's own table rather than a throwaway one: buildModes constructs a mode per
        // entry, and asking "which blocks" by building six of them and dropping them again was six
        // allocations for a question with a constant answer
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
     * <b>The shape of this kind of mover's state — computed once per class.</b>
     *
     * <p>⚠️ <b>Cached, and it has to be.</b> This is asked on the correction path, and it used to
     * walk the mode table and rebuild the block list on every call — so writing a correction
     * allocated a list per mode, a stream and a list, to arrive at an answer that cannot change for
     * the lifetime of the class.
     *
     * <p>Per <b>class</b>, keyed exactly as {@code ESComponent.stateSchema} is and for the same
     * reason: what a kind of mover keeps is a fact about the kind, and two instances of one class
     * that disagreed about their own shape would be two entities the same watcher decodes
     * differently.
     *
     * <p>The generation is part of the key because a block can register late — a third party's mode
     * class loading for the first time — and the id ordering that decides field positions changes
     * with it.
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
    private static final java.util.Map<Class<?>, CachedMoveSchema> MOVE_SCHEMAS =
            new java.util.concurrent.ConcurrentHashMap<>();

    /**
     * <b>What every mover tells a watching client, and what a rollback correction carries.</b>
     *
     * <p>One embed of {@link #moveStateSchema()}, which is the same shape the correction channel
     * writes — so a watcher and a replay are two masks over one description rather than two
     * descriptions that can drift. A correction gets {@link ESStateSchema#allMask()} because a
     * replay has to reproduce everything; a watcher gets the {@code NET} fields and the save the
     * {@code SAVE} ones.
     *
     * <p>⚠️ The embed's flags are ANDed into every field's, so they have to let {@code SAVE} through.
     * They were {@code NET} alone from 2026-08 to 10, and nothing a mover's state marks {@code SAVE}
     * — its orientation, layered moves, modifiers, gravity, a character's flying — was ever saved.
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
     * <b>Where a replicated state is read into</b>: for a copy that {@linkplain #interpolating draws
     * the server's frames}, what it has been told so far — filed under its frame once read
     * ({@link #onStateReceived}) and drawn when the timeline gets there; for everything else, the
     * state itself.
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
     * <b>A mover that is predicting its own movement does not take the broadcast.</b>
     *
     * <p>The broadcast describes the server as it was a round trip ago. This copy has already
     * simulated past that, and its corrections arrive on their own channel naming the move they
     * refer to — applying both means the movement mode is rolled back to a stale value while the
     * position stays predicted, which is a body mid-jump that reports itself as walking. Unreal
     * draws the same line: {@code FRepMovement} for a simulated proxy, {@code ClientAdjustPosition}
     * for an autonomous one.
     */
    @Override
    public boolean acceptsState() {
        return role != MovementRole.AUTONOMOUS;
    }

    /**
     * Settles which mode this mover is in before its state is read.
     *
     * <p>{@link MoveState#modeId} starts at {@code MovementModes.NONE} and is filled in from the
     * table the first time the table is consulted. A mover asked to publish before it has ever
     * ticked — a full snapshot to a player who arrived on the same tick the entity did — would
     * otherwise send "undecided", which is not a mode.
     *
     * <p>And where the body stands, for the same reason: the location is read from the world at the
     * top of a tick, so a mover asked before its first one would send the origin, and one asked after
     * something moved its body between ticks (a teleport, the chunk map pairing it with a new
     * watcher) would send where it was. A watcher draws its body from what it is told.
     */
    @Override
    protected void beforeStateWrite() {
        modes();
        syncLocationFromWorld();
    }

    /**
     * What a client has asked this mover to do and has not been simulated yet — server side, and
     * created only when something actually arrives.
     */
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
     * From this tick on, this body's frames are the driving client's request numbers — see
     * {@link #simulateAsFrame} — so whatever was kept against game ticks starts again. Called by
     * {@link ServerPrediction} on the server thread, on its first tick: {@link #prediction()} is
     * reached from the network thread, where nothing may touch the simulation.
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
     * Whether the owner's request stream is <b>live</b>: requests have arrived and have not gone
     * quiet. What decides whether a decision the owner makes about this body — a montage's travel,
     * see {@link #requestMontageMove} — will arrive in a request, or has to be made here. A body
     * whose owner has never sent a request (a montage played by a script's Begin Play, before the
     * owner's first tick) or has stopped sending gets its move queued by this copy; a request that
     * arrives after all replaces it, on the tick the request names.
     */
    public boolean isSteeredByRequests() {
        return prediction != null && !prediction.isStopped();
    }

    /**
     * Holds a flag down for exactly one simulated tick.
     *
     * <p>Intent is normally re-supplied every tick by whatever is steering, so a flag set and never
     * cleared is somebody's job left undone rather than a latch. There is no such supplier behind a
     * command, so {@code /es jump} used to set the jump flag and leave it set <b>for ever</b> — the
     * entity climbed until it left the water, while its own documentation said "a press and a
     * release".
     */
    public void pulseIntentFlag(int flag) {
        commandedFlags |= flag;
        pulsedFlags |= flag;
    }

    /** Flags to take back after the next simulated tick — see {@link #pulseIntentFlag}. */
    private int pulsedFlags;

    /**
     * <b>Flags something outside the input system is holding down.</b>
     *
     * <p>Kept apart from {@link #pendingFlags} because the gather <i>overwrites</i> that one:
     * {@link MoveIntent#applyTo} is absolute, setting and clearing every bit it knows, which is what
     * makes releasing a key mean something. A command's flag written into the same field therefore
     * survived exactly until the next tick's gather and then vanished — and only on movers with a
     * producer, so {@code /es jump} worked on an idle entity and silently did nothing on a walking
     * one. The one place it was already reachable stayed green by luck:
     * {@code WalkForwardComponent} returns without touching the builder at zero speed, so nothing
     * was gathered and nothing was cleared.
     *
     * <p>OR-ed on <b>after</b> the gather, so a producer cannot take it away and it cannot take a
     * producer's away either. A level rather than an edge — {@code /es flag sneak true} means "hold
     * it" — with {@link #pulseIntentFlag} as the one-tick form on top.
     *
     * <p>Not replicated and not saved: it is a debug and gameplay override, and a client predicting
     * its own movement is predicting its own input, not somebody's console.
     */
    private int commandedFlags;

    /** Holds a flag down until told otherwise, over whatever is steering. */
    public void commandIntentFlag(int flag, boolean on) {
        commandedFlags = MoveFlags.with(commandedFlags, flag, on);
    }

    // There is deliberately no stopBeingDriven(). It existed for possession's release, and with
    // that gone the queue's whole life is the tree's: a prefab taken off takes the mover with it.
    // A driver merely going quiet is NOT the same event and must not clear it — ServerPrediction
    // stops the body and waits, because a connection that dropped for a moment should not read as
    // letting go.

    /**
     * The modes this kind of mover can be in. Override, add, and hand the table back.
     *
     * <p><b>Declared at the level that knows nothing about floors or legs</b>, because having
     * several ways to move is orthogonal to being steered: a homing sword is armed, seeking or
     * returning, and nothing drives it. This used to be implemented on
     * {@link CharacterMovementComponent}, which meant anything wanting a mode machine had to inherit
     * a jump budget and a walk speed it would never read. That is the same mistake Unreal made by
     * welding its mode machine to {@code UCharacterMovementComponent} and {@code ACharacter}, and the
     * reason a floating boss there ends up routing around the component instead of using it.
     *
     * <p>Modes are constructed here, per mover, not taken from a shared singleton — that is what
     * lets a boss walk faster than the zombie beside it and what gives the inspector something to
     * edit. Calling {@code super} is the extension path: a dragon adds a glide to whatever a
     * character already had.
     */
    protected abstract ModeTable buildModes(ModeTable table);

    /**
     * <b>The modes this kind of mover is built with</b>, by id, in the order {@link #buildModes} put them —
     * from a table of its own, so asking does not build, register or start this mover. What a picker offers
     * as "the modes this mover has" (the movement-mode pin), which is a question about the class: a prefab
     * tunes a mode's numbers but not which modes there are. A mode added at run time
     * ({@link #addMovementMode}) is not here, as it is not known until it is added.
     */
    public final List<String> declaredModeIds() {
        List<String> ids = new ArrayList<>();
        buildModes(new ModeTable()).ids().forEach(ids::add);
        return List.copyOf(ids);
    }

    /**
     * <b>The input blocks this component itself reads</b>, outside any mode — a block of its own feature that a
     * pre-simulation hook reads, say. The character block need not be named: every mover reads it
     * ({@link #inputBlocksRead()}). See {@link MovementMode#inputBlocks()}; empty by default.
     */
    public List<MoveIntentBlockType<?>> inputBlocks() {
        return List.of();
    }

    /**
     * <b>Every input block this kind of mover reads</b>: the character block, which every mover hands to its
     * simulation ({@code gatherAndApply}, {@code MoveIntent.applyTo}); its own ({@link #inputBlocks()}); and those
     * of every mode {@link #buildModes} gives it. What an editor lists a mover's inputs by — ours, not Unreal's; see
     * {@link MovementMode#inputBlocks()}. A question about the class, asked of a table of its own: a mode added at
     * run time is in {@link #liveInputBlocksRead()} and not here.
     */
    public final Set<MoveIntentBlockType<?>> inputBlocksRead() {
        return readBy(buildModes(new ModeTable()));
    }

    /**
     * {@link #inputBlocksRead()} for this mover as it is now, with the modes {@link #addMovementMode} gave it —
     * what a script writing a block this body does not read is warned with.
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
     * <p>Final, because building it is also what decides where a fresh mover starts, and a subclass
     * that overrode this and forgot would leave the state pointing at {@link
     * com.lowdragmc.entitystudio.core.movement.MovementModes#NONE} — a mover that silently never
     * moves.
     *
     * <p>The starting mode is only filled in when nothing has decided yet. Doing it unconditionally
     * clobbered a mode that had already arrived from the server, because on the client the first
     * thing to ask for the table is usually the animation graph, some way after the state was
     * replicated.
     *
     * <p>And it is checked on <b>every</b> call, not once when the table is built. The state can go
     * back to undecided after that — a rollback restores a whole {@link MoveState}, verbatim, and
     * one captured before this mover had chosen carries {@code NONE}. A one-shot fill would leave
     * that restored mover pointing at no mode at all, which the solver treats as "stay where you
     * are": permanently still, with nothing thrown and nothing logged. The check is a string
     * {@code isEmpty} on a path that already does a map lookup.
     */
    protected final ModeTable modes() {
        if (modes == null) {
            modes = buildModes(new ModeTable());
            // ⚠️ Here and nowhere else: the table is what says which settings exist, so the two are
            // built in one step and cannot be out of step. Unreal calls RefreshSharedSettings from
            // the same places for the same reason.
            refreshSharedSettings();
            // and what a tag the state names means: this table's modes
            env.tags.bind(modes);
            // and every mode and rule told it is on a mover — Unreal's OnRegistered, which its
            // modes are handed as the state machine takes them, with the context they declare
            // their blackboard entries in
            for (String id : modes.ids()) {
                modes.get(id).onRegistered(id, env);
            }
            for (MoveTransition rule : modes.allTransitions()) {
                rule.onRegistered();
            }
        }
        if (state.modeId.isEmpty()) {
            // entered as Unreal enters it, queued (KinematicActorSimulation.cpp:39): the game's decision, so a body
            // that starts in flight stays there — flight's own rule takes out only a body that asked to fly
            state.modeId = startingMode(modes);
            state.modeRequested = true;
        }
        return modes;
    }

    /**
     * The movement mode a fresh body begins in, and stays in until something changes it — Unreal's Starting Movement
     * Mode. Empty, or a mode its mover does not have, for the mover's own.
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
     * <b>One of this mover's modes, by id, to read or to tune</b> — Unreal's
     * {@code UMoverComponent::FindMode_Mutable(FName MovementModeName)}
     * ({@code MoverComponent.h:634-635}), public there for the same reason (Blueprint reaches a mode
     * by class instead, through {@code FindMovementMode}, :637-638): a mode's authored numbers
     * belong to whoever built the body, and a walking mode's turn generator cannot be chosen by
     * anything that cannot reach the mode.
     *
     * <p>⚠️ {@link #modes} itself stays protected. The table is the mover's own bookkeeping — the
     * starting mode, the transitions, what a subclass added in {@code buildModes} — and a caller
     * editing it directly would skip what adding and removing owe: registering, installing the
     * settings a mode needs, moving a body out of a mode that is going. That is
     * {@link #addMovementMode} and {@link #removeMovementMode}, which are Unreal's shape too.
     *
     * @return the mode, or null when this mover has none by that id — which is not an error, only
     *         a mover whose {@code buildModes} does not include it
     */
    @Nullable
    public final MovementMode findMode(String modeId) {
        return modes().get(modeId);
    }

    /**
     * <b>Puts a mode on this running mover</b> — Unreal's {@code AddMovementModeFromObject}
     * ({@code MoverComponent.cpp:2005-2045}): a mode already under that id is removed first, and the
     * new one is registered, with the rules it brings.
     *
     * <p>⚠️ <b>On every copy that simulates</b>, as in Unreal — the server and a predicting client
     * both. A mode added on one end only is a mode the other end cannot run when the body is sent
     * into it: it finds no mode of that name and skips the tick, and the two ends disagree from
     * there on.
     *
     * <p>The settings bundles the mode and its rules declare are installed if missing and left alone
     * if present — a refresh from scratch would throw away every number already authored.
     *
     * <p>⚠️ Replacing the mode the body is <b>in</b> leaves the old one and enters the new one, under
     * the same id. Unreal swaps the object and nothing else, so the new mode runs its first tick
     * never having been activated — which a mode that sets itself up on entry does not survive.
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
        java.util.List<MoveTransition> alreadyRunning = table.allTransitions();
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
     * <b>Takes a mode off this running mover</b> — Unreal's {@code RemoveMovementMode}
     * ({@code MoverComponent.cpp:2047-2062}), which unregisters it.
     *
     * <p>⚠️ Removing the mode the body is <b>in</b> puts the body into the table's starting mode —
     * or, when that was the one removed, the first mode left — leaving the removed one properly on
     * the way out. Unreal leaves that case to whoever called it; here it would be a body in no mode,
     * which the solver skips every tick of: frozen, silently.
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
     * <b>This mover's blackboard</b> — Unreal's {@code GetSimBlackboard} /
     * {@code GetSimBlackboard_Mutable} ({@code MoverComponent.h:594-596}), one method here since
     * Java has no {@code const}. What the modes and moves left for each other; see
     * {@link com.lowdragmc.entitystudio.core.movement.MoverBlackboard} for what it is and is not.
     *
     * <p>Local to this copy of the mover and forgotten on every correction. A proxy, which does not
     * simulate, has an empty one.
     */
    public final com.lowdragmc.entitystudio.core.movement.MoverBlackboard simBlackboard() {
        return env.blackboard;
    }

    // ---- how proposals are combined, and the last say over them ----

    /**
     * <b>How this mover combines proposals</b> — Unreal's {@code UMoverComponent::MovementMixer}
     * ({@code MoverComponent.h:244-246}). Made by {@link #createMovementMixer} the first time it is
     * asked for, as Unreal makes a default one at {@code BeginPlay} when none was set.
     */
    public final com.lowdragmc.entitystudio.core.movement.MovementMixer movementMixer() {
        if (movementMixer == null) {
            movementMixer = createMovementMixer();
        }
        return movementMixer;
    }

    /**
     * Replaces how this mover combines proposals — Unreal's {@code MovementMixer} is
     * {@code BlueprintReadWrite}, "typically set at BeginPlay time".
     *
     * <p>⚠️ <b>On every copy that simulates</b>, as with {@link #addMovementMode}: a server and a
     * predicting client mixing the same moves by different rules arrive at different bodies, and
     * the correction that follows is the only symptom. A subclass that always wants its own mixer
     * overrides {@link #createMovementMixer} instead, which both ends run.
     */
    public void setMovementMixer(com.lowdragmc.entitystudio.core.movement.MovementMixer mixer) {
        this.movementMixer = Objects.requireNonNull(mixer, "mixer");
    }

    /**
     * The mixer this kind of mover starts with — Unreal's default, {@code UMovementMixer}. The Java
     * extension point: a subclass returns its own.
     */
    protected com.lowdragmc.entitystudio.core.movement.MovementMixer createMovementMixer() {
        return new com.lowdragmc.entitystudio.core.movement.MovementMixer();
    }

    @Nullable
    private transient com.lowdragmc.entitystudio.core.movement.MovementMixer movementMixer;

    /**
     * <b>Gives something the last say over each slice's proposal</b> — Unreal's
     * {@code BindProcessGeneratedMovement} ({@code MoverComponent.h:170-172}). One at a time, as
     * there: binding again replaces it.
     *
     * <p>⚠️ Runs inside the simulation — see {@link
     * com.lowdragmc.entitystudio.core.movement.ProcessGeneratedMovement} for what that asks of it —
     * and on every copy that simulates, like the mixer above.
     */
    public void bindProcessGeneratedMovement(
            com.lowdragmc.entitystudio.core.movement.ProcessGeneratedMovement process) {
        this.processGeneratedMovement = Objects.requireNonNull(process, "process");
    }

    /** Unreal's {@code UnbindProcessGeneratedMovement}. */
    public void unbindProcessGeneratedMovement() {
        this.processGeneratedMovement = null;
    }

    @Nullable
    private transient com.lowdragmc.entitystudio.core.movement.ProcessGeneratedMovement processGeneratedMovement;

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
        return com.lowdragmc.entitystudio.core.movement.MovementModes.NONE;
    }

    /**
     * Off the table and told so, with its rules — every rule that can no longer run, which is
     * {@link ModeTable#allTransitions()}'s definition of registered. A rule added for the id stays on
     * the table for the next mode under it, and is registered again when one arrives; a rule also
     * put on another mode still runs there, and is not told it has left.
     */
    private void unregister(ModeTable table, String modeId, MovementMode mode) {
        java.util.List<MoveTransition> itsRules = java.util.List.copyOf(table.transitionsOf(modeId));
        table.remove(modeId);
        java.util.List<MoveTransition> stillRunning = table.allTransitions();
        for (MoveTransition rule : itsRules) {
            if (!stillRunning.contains(rule)) {
                rule.onUnregistered();
            }
        }
        mode.onUnregistered(env);
    }

    /**
     * The same, cast — Unreal's typed {@code FindMode_Mutable<ModeT>}, and the form an author who
     * knows what they are tuning actually wants.
     *
     * @return the mode, or null when there is none by that id <b>or</b> it is not of that type. The
     *         two are one answer on purpose: a caller that wanted a {@code WalkingMode} and found
     *         something else has nothing to tune either way, and a class cast exception thrown from
     *         inside a prefab builder says less than a null the caller has to handle.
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
     * How fast the body is moving, blocks per second, world space — Unreal's {@code GetVelocity}. The movement's own
     * number, the one its modes and blueprints go by — not the entity's motion per tick, which for a driven body is
     * what is left of what the mover wrote.
     */
    @ScriptCallable(pure = true, threadSafe = true)
    public Vector3f getVelocity() {
        return velocity(new Vector3f());
    }

    /**
     * How fast the body moves through the world, blocks per second: Get Velocity plus Get Movement Base Velocity. A
     * shot leading a target on a moving deck aims by this. Get Velocity leaves the base out, as Unreal's does, because
     * the walk an animation plays is the body's own.
     */
    @ScriptCallable(
            pure = true,
            keywords = {"velocity with base", "absolute velocity", "platform"})
    public Vector3f getWorldVelocity() {
        return movementBaseVelocity(new Vector3f()).add(state.velocity);
    }

    // ---- what the body stands on (doc 58) ----

    /**
     * <b>What the body stands on and is carried by</b> — Unreal's {@code GetMovementBase}: a boat, a lift, a rigid
     * body's deck, a shulker. None on the ground and in the air. A body that jumped off a deck has none until it
     * lands, as in Unreal, even though it is still measured against the deck so the two ends agree where it is. The
     * Based Movement functions ask about it.
     */
    @Nullable
    @ScriptCallable(
            pure = true,
            keywords = {"platform", "standing on", "base", "floor"})
    public MovementBase getMovementBase() {
        return state.isCarriedByBase() ? state.liveMovementBase() : null;
    }

    /**
     * Which part of its base the body stands on — Unreal's {@code GetMovementBaseBoneName}. -1 for the whole of it, and
     * with no base; no kind of base has parts yet.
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
    @ScriptCallable(
            pure = true,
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

    private final org.joml.Vector3d baseVelocityRead = new org.joml.Vector3d();

    /**
     * Which way, and how hard, the body was last asked to move — Unreal's {@code GetLastInputVector}: world space, and
     * never longer than 1, so half a stick is half. What a walk starts on before the body has any speed, and stops on
     * while it still has plenty. Only the copy that simulates the body has one — the player's own, the server's; a
     * body watched from another client answers zero, as a simulated proxy's last input is zero in Unreal.
     *
     * For animation, which has to look the same on every client, read Get Movement Intent.
     */
    @ScriptCallable(
            pure = true,
            threadSafe = true,
            keywords = {"requested move", "input vector"})
    public Vector3f getLastInputVector() {
        return requestedMove(new Vector3f());
    }

    /**
     * Which way the body is trying to go — Unreal Mover's {@code GetMovementIntent}: world space, length 0 to 1, the
     * intent its movement mode settled on this tick. It is kept in the replicated state, so every client has it, a
     * body watched from another player's client included. That makes it the one an animation graph reads for "is
     * it trying to move": full while the body walks into a wall with no speed at all, zero while a platform or a
     * knockback carries it along with plenty.
     *
     * @implNote Unreal lerps it between states on a simulated proxy ({@code MoverDataModelTypes.cpp:340}); a
     * watcher here takes each tick's value as it comes.
     */
    @ScriptCallable(
            pure = true,
            threadSafe = true,
            keywords = {"movement intent", "move direction intent", "acceleration", "should move"})
    public Vector3f getMovementIntent() {
        return movementIntent(new Vector3f());
    }

    /** The movement mode the body is in — Unreal's {@code GetMovementModeName}; empty before it has one. */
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
            @ScriptPin(
                            kind = "movement_mode",
                            defaultValue = com.lowdragmc.entitystudio.core.movement.MovementModes.WALKING)
                    String mode) {
        String now = modeId();
        return now != null && now.equals(mode);
    }

    /**
     * How fast the body moves along its ground, blocks per second — the speed a walk or a run is picked by: Unreal's
     * {@code VSizeXY(Velocity)}, taken across the body's own up rather than the world's.
     */
    @ScriptCallable(
            pure = true,
            threadSafe = true,
            keywords = {"speed", "horizontal speed", "vsize xy"})
    public float getGroundSpeed() {
        return horizontalSpeed();
    }

    /**
     * The fastest the body's mode lets it go right now, blocks per second — Unreal's {@code GetMaxSpeed}: the mode's
     * own top speed, the walk's for a mode that sets none; zero for a mover with no character movement settings.
     */
    @ScriptCallable(pure = true, threadSafe = true)
    public float getMaxSpeed() {
        return maxSpeed();
    }

    /** Which way the body faces, degrees, Minecraft's yaw — Unreal's {@code GetActorRotation().Yaw}. */
    @ScriptCallable(
            pure = true,
            threadSafe = true,
            keywords = {"facing", "body yaw", "actor rotation"})
    public float getActorYaw() {
        return yaw();
    }

    /**
     * How far the body is tipped nose-up or down, degrees, <b>positive nose-down</b> — Minecraft's, the opposite of
     * Unreal's {@code GetActorRotation().Pitch}.
     */
    @ScriptCallable(pure = true, threadSafe = true, keywords = "actor rotation")
    public float getActorPitch() {
        return pitch();
    }

    /** How far the body is rolled, degrees, positive right side down — Unreal's {@code GetActorRotation().Roll}. */
    @ScriptCallable(pure = true, threadSafe = true, keywords = "actor rotation")
    public float getActorRoll() {
        return roll();
    }

    /**
     * How fast the body is turning, degrees per second, as (pitch, yaw, roll) — Unreal's
     * {@code GetAngularVelocityDegreesFromSyncState}: the turn the last tick did, not the one anything asked for. The yaw
     * is positive turning right, Minecraft's yaw growing; a body turning on the spot is one whose speed is nothing and
     * whose yaw rate is not.
     *
     * <p>⚠️ Three rates of the three angles, ours, rather than Unreal's world-space axis — for a body that stays upright
     * the yaw rate is the same number either way; a graph written from Unreal's reads the yaw at {@code .Y}, not
     * {@code .Z} (which is the roll here).
     *
     * <p>On a client's copy of a body somebody else moves, between two of the server's frames as it is drawn — the
     * last frame's rate to this one's — as Unreal's interpolated sync state is ({@code MoverDataModelTypes.cpp:342});
     * read as the frame's alone, a turn's rate stepped at each tick under a body drawn turning smoothly.
     */
    @ScriptCallable(
            pure = true,
            threadSafe = true,
            keywords = {"turn rate", "turning", "spin", "rotation speed"})
    public Vector3f getAngularVelocityDegrees() {
        if (interpolating) {
            return new Vector3f(drawnAngularVelocityFrom)
                    .lerp(
                            state.angularVelocityDegrees,
                            com.lowdragmc.entitystudio.runtime.prefab.FrameTime.partialTicks());
        }
        return new Vector3f(state.angularVelocityDegrees);
    }

    /** The rate the frame before the drawn one had — see {@link #getAngularVelocityDegrees}. */
    private final Vector3f drawnAngularVelocityFrom = new Vector3f();

    /**
     * Where the body is being told to look, yaw, degrees — the facing itself until anything steers it, so an aim
     * offset worked out from the two is zero on a body nobody aims: Unreal's {@code GetBaseAimRotation().Yaw}, which
     * is the controller's rotation when there is one and the actor's otherwise ({@code Pawn.cpp:1005-1018}).
     */
    @ScriptCallable(
            pure = true,
            threadSafe = true,
            keywords = {"aim", "look", "control rotation", "base aim rotation"})
    public float getControlYaw() {
        return controlYaw();
    }

    /**
     * Where the body is being told to look, pitch, degrees, <b>positive down</b> — Minecraft's, the opposite of
     * Unreal's {@code GetBaseAimRotation().Pitch}; the body's own pitch until anything steers it.
     */
    @ScriptCallable(
            pure = true,
            threadSafe = true,
            keywords = {"aim", "look", "control rotation", "base aim rotation"})
    public float getControlPitch() {
        return controlPitch();
    }

    /**
     * See {@link MovementView#requestedMove}. The push the last simulated tick was given —
     * {@code MoveInput.intent}, already in world space.
     *
     * <p>⚠️⚠️ <b>Clamped here, because {@code intent} is not.</b> It is an accumulator: the character
     * block clamps forward and strafe to ±1 <i>independently</i>, so holding W+D alone is already √2
     * long, and {@code addInputVector} adds world pushes on top of that ("the solver clamps the total
     * to 1", as it says). The solver's own clamp writes into its output and never back into this field,
     * so a graph reading it raw would be handed 1.41 for a pin documented as a stick deflection and
     * would blend a quarter of the way into a run while the body walked diagonally.
     *
     * <p>Clamped rather than normalised, and clamped to 1 rather than to anything else, because that is
     * what the engine this pin is modelled on does with the same vector:
     * {@code UCharacterMovementComponent::ScaleInputAcceleration} is
     * {@code GetMaxAcceleration() * InputAcceleration.GetClampedToMaxSize(1.f)}
     * ({@code CharacterMovementComponent.cpp:8136}). Half a stick still means half speed.
     */
    @Override
    public Vector3f requestedMove(Vector3f dest) {
        com.lowdragmc.entitystudio.core.movement.MovementUtils.clampIntent(pending.intent, dest);
        return dest;
    }

    /** See {@link MovementView#movementIntent} — {@link MoveState#moveDirectionIntent}, as it was replicated. */
    @Override
    public Vector3f movementIntent(Vector3f dest) {
        return dest.set(state.moveDirectionIntent);
    }

    public void setVelocity(float x, float y, float z) {
        state.velocity.set(x, y, z);
    }

    /**
     * <b>Starts a layered move</b> — a knockback, an explosion, a dash, a montage's root motion.
     *
     * <p>This replaced an {@code addImpulse(x, y, z)} that added straight to {@link MoveState#velocity},
     * and the difference is not stylistic: a replayed tick is reproduced from a snapshot, a
     * {@code MoveInput} and the world, and an impulse written into the velocity is in none of the
     * three. The first correction after a shove replayed the tick without it and the shove silently
     * never happened. A layered move lives in the state, so it is snapshotted, restored and re-run.
     * See {@link com.lowdragmc.entitystudio.core.movement.layered.LayeredMove}.
     *
     * <p><b>Server side, for anything gameplay cares about.</b> A move started only on a predicting
     * client is a guess the server never made, and the next correction will be right to remove it.
     * The server's own copy replicates and corrects, which is how a knockback reaches everyone.
     *
     * @return false when the group was full and the move was refused — see
     *         {@code LayeredMoveGroup.MAX_MOVES}
     */
    public boolean queueLayeredMove(com.lowdragmc.entitystudio.core.movement.layered.LayeredMove move) {
        boolean added = state.layered.add(move);
        if (added) {
            markStateDirty();
        }
        return added;
    }

    /** Ends every layered move of a kind. */
    public boolean cancelLayeredMoves(com.lowdragmc.entitystudio.core.movement.layered.LayeredMoveType<?> type) {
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
    public boolean cancelLayeredMove(@Nullable com.lowdragmc.entitystudio.core.movement.layered.LayeredMove move) {
        boolean removed = state.layered.cancel(move);
        if (removed) {
            markStateDirty();
        }
        return removed;
    }

    /**
     * <b>Ends every layered move at once</b> — "stop being moved by anything but yourself".
     *
     * <p>⚠️ A montage's own travel included, and that is the honest meaning rather than an oversight:
     * a parry that interrupts a knock-up is also interrupting whatever lunge was carrying the body,
     * and a cancel that quietly spared some kinds would be a cancel that does not cancel. Something
     * that wants to end one kind has {@link #cancelLayeredMoves}, and something that wants to end
     * the exact move it started has {@link #cancelLayeredMove}.
     */
    public boolean clearLayeredMoves() {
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
     * the server sends. Not in Unreal, where tagging is the only way.
     *
     * @return how many were ended
     */
    @ScriptCallable(side = ScriptSide.AUTHORITY_ONLY)
    public int cancelMovementEffects() {
        int ended = state.layered.size();
        clearLayeredMoves();
        return ended;
    }

    /**
     * <b>Asks the request stream to carry a montage's travel</b> — the predicting owner's way of
     * queueing a {@link MontageRootMotionMove}, so that the server queues the same move when it
     * simulates the same request, rather than k ticks later when the montage's own RPC arrives
     * (see {@link MontageMoveIntentBlock} for the correction that skew produced). Taken by the
     * next {@link #gatherInput}, put on that tick's request, and honoured by {@link #solve} on
     * both ends and on every replay of that tick.
     *
     * <p>⚠️ A START from here names no play, and a server refuses a START under no key — give it
     * the play's prediction key through the overload that takes one. A CANCEL needs none, unless
     * it should win over a START of the same play asked for before the same gather.
     *
     * @param op {@link MontageMoveIntentBlock#START} or {@link MontageMoveIntentBlock#CANCEL}
     * @return false when this mover has no request stream to ride — it is not the predicting
     *         copy, or nothing on its tree produces input — in which case the caller queues the
     *         move itself, the way an authority does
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
     * The same, naming the play a START belongs to — its prediction key, which is what the server
     * checks the START against: its own play under that key, and nothing the client says about it
     * that the play does not bear out (see {@link MontageClaims}). A START under no key is refused
     * there, as no predicted play has one. A CANCEL's key says which play was cut: one for the play a
     * START this tick re-anchors overrides that START, where any other CANCEL gives way to it.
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
            // ⚠️⚠️ A START asked for on this tick wins whichever order they arrive in. Last-writer
            // -wins assumed the only sequence was CANCEL then START; the reverse happens too, when
            // a montage cut short by its own cancel window reports its end after the montage that
            // cut it has started, and the CANCEL then wiped the new travel. START already means
            // "replace whatever is running", so dropping the CANCEL loses nothing.
            // ⚠️ Unless the CANCEL is for the very play the START starts or re-anchors — the same
            // reference under the same key: a section jump and then a stop before one gather, the
            // block lowered and walked out of. Dropped then, the re-anchored travel carried the body
            // back for the blend-out under walking keys (2026-10-03: 0.09 back, 0.2 s before the walk
            // took it). The two together say what a START cut at once says: nothing of a montage's
            // carries the body — what the START would have replaced included, so the CANCEL names none.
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
     * <b>Queues an instant movement effect</b> — Unreal's {@code QueueInstantMovementEffect}, and
     * the thing to reach for instead of the {@code addImpulse} neither engine has.
     *
     * <p>Takes effect on the <b>next</b> tick this mover simulates, once, and is then gone.
     *
     * <h2>⚠️⚠️⚠️ On this copy only — each end queues its own</h2>
     *
     * <p>Unreal's is not networked ({@code MoverComponent.h:396}: only its Chaos mover networks
     * them), and neither is this. A server runs the effects its own code queued and <b>never one a
     * client asked for</b>: there is nothing on a request that could carry one. A predicting owner's
     * effect is that owner's prediction — it goes on the input of its next frame
     * ({@link MoveInput#localEffects}), so a replay of that frame applies it again, and the server
     * agrees only if the server's own code queued the same effect for the same frame. One the server
     * decides on alone reaches the owner as a correction, or on the same frame with
     * {@link #scheduleInstantEffectAsAuthority}.
     *
     * <p>⚠️⚠️ A proxy answers <b>false</b> and queues nothing. It does not simulate its own
     * movement — it is drawn from the server's frames — so an effect applied there would be
     * overwritten by the next one.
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
     * <b>Schedules an instant effect for a few frames from now</b> — Unreal's
     * {@code ScheduleInstantMovementEffect} ({@code MoverComponent.h:395-402}): the current frame
     * plus {@link #eventSchedulingMinDelay}.
     *
     * <p>⚠️⚠️ <b>On this copy only</b>, as {@link #queueInstantEffect} is, and as Unreal's is
     * ("this will only become relevant … when Instant Movement Effects are automatically networked").
     * Each end schedules its own; a client's schedule is its own prediction and a server never runs
     * it. The frame is this copy's — a predicting owner's request numbers, which a server running
     * that owner's requests numbers the same way — so two ends whose own code schedules the same
     * effect for the same frame run it together.
     *
     * <p>What a server decides on alone, and wants the owner to run on the same frame rather than be
     * corrected into, is {@link #scheduleInstantEffectAsAuthority}.
     *
     * @return false for a proxy, which does not simulate, and when the queue is full
     */
    public boolean scheduleInstantEffect(InstantMoveEffect effect) {
        return effect != null && schedule(effect, null, false);
    }

    /**
     * <b>Schedules a layered move</b> the same way — Unreal's {@code ScheduleLayeredMove}
     * ({@code MoverComponent.h:314-334}). On this copy only; see {@link #scheduleInstantEffect}.
     */
    public boolean scheduleLayeredMove(com.lowdragmc.entitystudio.core.movement.layered.LayeredMove move) {
        return move != null && schedule(null, move, false);
    }

    /**
     * <b>Schedules an instant effect the server decided on, for the same frame on the server and on
     * the client driving the body</b> — Unreal's {@code Schedule Instant Movement Effect (Authority)}
     * ({@code ChaosMoverBlueprintLibrary.h:102-114}): "Server-only. Schedules an instant movement
     * effect as an authoritative sim action, far enough in the future for all endpoints to apply it
     * on the same physics frame (no correction)" — a knockback, a launch pad, a teleport.
     *
     * <p>Scheduled here as {@link #scheduleInstantEffect} would be, and sent to the driving client,
     * who schedules it for the same frame: {@link #eventSchedulingMinDelay} ahead, it hears of it
     * before it happens, and one that arrives late is put in its place by a replay — still without a
     * correction. The cost is the delay, which Unreal's documentation says to hide with an
     * anticipation animation. Server to client only: nothing travels the other way.
     *
     * <p>⚠️ A client that also schedules the same effect itself runs it twice — one of the two ends
     * owns an event, and this is for the one the server owns.
     *
     * <p>⚠️ Not the same frame on a watching client: a proxy does not simulate on a clock shared with
     * the server — it is shown the server's state as it arrives — so it sees the effect when the
     * state that has it does. Unreal's Chaos mover can put a proxy on the same frame; ours cannot.
     *
     * @return false anywhere but on the authority, and when the queue is full
     */
    public boolean scheduleInstantEffectAsAuthority(InstantMoveEffect effect) {
        return effect != null && schedule(effect, null, true);
    }

    /**
     * <b>Schedules a layered move the server decided on</b> the same way — Unreal's
     * {@code Schedule Layered Move (Authority)} ({@code ChaosMoverBlueprintLibrary.h:73-86}). See
     * {@link #scheduleInstantEffectAsAuthority}.
     */
    public boolean scheduleLayeredMoveAsAuthority(com.lowdragmc.entitystudio.core.movement.layered.LayeredMove move) {
        return move != null && schedule(null, move, true);
    }

    private boolean schedule(
            @Nullable InstantMoveEffect effect,
            @Nullable com.lowdragmc.entitystudio.core.movement.layered.LayeredMove move,
            boolean asAuthority) {
        if (role == MovementRole.SIMULATED || (asAuthority && role != MovementRole.AUTHORITY)) {
            return false;
        }
        int delay = schedulingDelayFrames();
        // ⚠️ Two numberings, so the two never meet in a client's queue: what a copy schedules for
        // itself counts down from -1, what an authority sends counts up from 1
        long origin = asAuthority ? nextAuthorityOrigin++ : nextLocalOrigin--;
        if (lastSimFrame == NO_FRAME_YET) {
            // no frame to count from yet: pinned by the first one. Nobody can be told which frame
            // that is, so a client driving this body learns of it by the ordinary correction
            return effect != null
                    ? scheduled.scheduleAfter(origin, delay, effect)
                    : scheduled.scheduleAfter(origin, delay, move);
        }
        // Unreal's GetScheduledNetworkTime: the current frame — the last one run — plus the delay
        int frame = lastSimFrame + delay;
        boolean added =
                effect != null ? scheduled.schedule(origin, frame, effect) : scheduled.schedule(origin, frame, move);
        if (added
                && asAuthority
                && prediction != null
                && hostEntity() instanceof net.minecraft.server.level.ServerPlayer driver) {
            MoveNetwork.sendScheduled(driver, origin, frame, effect, move);
        }
        return added;
    }

    /**
     * <b>How far ahead a scheduled effect or move is put</b>, in seconds — Unreal's
     * {@code GetEventSchedulingMinDelaySeconds} ({@code MoverBackendLiaison.h:38}, 0.3 by default):
     * "should be greater than the RTT to ensure the event will be executed on all end points at the
     * same frame". Shorter and the owner hears of it too late and puts it in place by a replay;
     * longer and it simply waits longer.
     *
     * <p>On the mover rather than the backend, where Unreal keeps it: our backends are shared by
     * every mover, and Unreal tunes it per actor all the same (its {@code NetworkPhysicsSettingsComponent}).
     */
    @Configurable(name = "es.movement.event_scheduling_min_delay", tips = "es.movement.event_scheduling_min_delay.tips")
    @com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber(range = {0, 5})
    protected float eventSchedulingMinDelay = 0.3f;

    public float eventSchedulingMinDelay() {
        return eventSchedulingMinDelay;
    }

    public void setEventSchedulingMinDelay(float seconds) {
        this.eventSchedulingMinDelay = Math.max(0f, seconds);
    }

    /**
     * The delay in frames — rounded up, so it is never shorter than asked for, and at least one: the
     * soonest anything can run is the next frame, which is what {@link #queueInstantEffect} is for.
     */
    private int schedulingDelayFrames() {
        return Math.max(1, (int) Math.ceil(eventSchedulingMinDelay * 20f - 1e-4f));
    }

    /** What is scheduled for a later frame. */
    private final com.lowdragmc.entitystudio.core.movement.ScheduledMovementQueue scheduled =
            new com.lowdragmc.entitystudio.core.movement.ScheduledMovementQueue();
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

    private final List<com.lowdragmc.entitystudio.core.movement.layered.LayeredMove> dueMoves = new ArrayList<>(2);

    /**
     * Puts in what comes due on the tick. Before the instant effects, which is Unreal's order: a
     * sub-step flushes its queued moves and then applies its instant effects
     * ({@code MovementModeStateMachine.cpp:264, 283}).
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
    private final java.util.concurrent.ConcurrentLinkedQueue<ReceivedSchedule> receivedScheduled =
            new java.util.concurrent.ConcurrentLinkedQueue<>();

    private record ReceivedSchedule(long origin, int frame, Object item) {}

    /**
     * Called from the network: the server scheduled {@code item} for this body's frame
     * {@code frame}. Put in place on this mover's next predicted tick, not here — see
     * {@link #receiveCorrection}.
     */
    public void receiveScheduled(long origin, int frame, Object item) {
        if (item instanceof InstantMoveEffect
                || item instanceof com.lowdragmc.entitystudio.core.movement.layered.LayeredMove) {
            receivedScheduled.add(new ReceivedSchedule(origin, frame, item));
        }
    }

    /**
     * Schedules what the server sent, and — for anything whose frame this copy has already run —
     * replays from the earliest such frame so it happens where it belongs. A correction waiting to
     * be applied does that instead: it rewinds anyway, and its state already has whatever the server
     * ran before the move it names.
     */
    private void applyReceivedScheduled() {
        int earliestLate = Integer.MAX_VALUE;
        ReceivedSchedule received;
        while ((received = receivedScheduled.poll()) != null) {
            boolean added = received.item() instanceof InstantMoveEffect effect
                    ? scheduled.schedule(received.origin(), received.frame(), effect)
                    : scheduled.schedule(
                            received.origin(),
                            received.frame(),
                            (com.lowdragmc.entitystudio.core.movement.layered.LayeredMove) received.item());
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
        if (target instanceof PhysicsMovementTarget physical) {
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
        // aged out of the ring: nothing to replay onto, and it runs on the next frame instead —
        // late, and the server's correction settles the difference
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
     * <b>Overrides this body's gravity</b>, or goes back to the world's — Unreal's
     * {@code SetGravityOverride} ({@code MoverComponent.h:430-431}); what a script calls is
     * {@link #setGravityOverrideFrom}. Up follows gravity unless it is overridden too.
     *
     * <p>It takes hold on this copy's next tick — Unreal's at once, because its gravity is not simulation state and
     * ours is (see {@code GravityOverrides}) — and on this copy only: a body another machine simulates refuses it.
     *
     * @param overrideGravity     true to use Gravity Acceleration, false to go back to the world's
     * @param gravityAcceleration blocks per second squared, the way the body falls
     * @return false for a copy that does not simulate its own movement
     * @implNote Through an instant effect ({@code SetGravityEffect}). A server that turns a body a client is
     * predicting reaches that client as a correction; {@link #scheduleInstantEffectAsAuthority scheduling} the same
     * effect as the authority instead is what spares it one.
     */
    public boolean setGravityOverride(boolean overrideGravity, Vector3fc gravityAcceleration) {
        var effect = com.lowdragmc.entitystudio.core.movement.instant.SetGravityEffect.cleared();
        effect.override = overrideGravity;
        effect.gravity.set(gravityAcceleration);
        return queueInstantEffect(effect);
    }

    /**
     * <b>Overrides this body's gravity</b>, or goes back to the world's — Unreal's {@code SetGravityOverride}
     * ({@code MoverComponent.h:430-431}). Up follows gravity unless it is overridden too.
     *
     * <p>It takes hold on this copy's next tick — Unreal's at once, because its gravity is not simulation state and
     * ours is — and on this copy only: a body another machine simulates refuses it. Not in answer to a hit this end
     * does not decide, which would turn the body twice; hits are the server's, as the instant-effect nodes treat them.
     *
     * @param overrideGravity     true to use Gravity Acceleration, false to go back to the world's
     * @param gravityAcceleration blocks per second squared, the way the body falls
     * @return false for a copy that does not simulate its own movement, and in answer to another end's hit
     */
    @ScriptCallable(name = "setGravityOverride")
    public boolean setGravityOverrideFrom(
            boolean overrideGravity,
            @ScriptPin(defaultValue = "0, 0, 0") Vector3fc gravityAcceleration,
            ScriptContext run) {
        return !run.answersAHitDecidedElsewhere() && setGravityOverride(overrideGravity, gravityAcceleration);
    }

    /**
     * <b>Overrides which way is up for this body</b>, or goes back to the up gravity implies —
     * Unreal's {@code SetUpDirectionOverride} ({@code MoverComponent.h:444-445}), the same way as
     * Set Gravity Override: on this copy, from its next tick.
     *
     * @param overrideUpDirection true to use Up Direction, false to go back to the up gravity implies
     * @param upDirection         which way is up; its length does not matter
     * @return false for a copy that does not simulate its own movement, and in answer to another end's hit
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
        var effect = com.lowdragmc.entitystudio.core.movement.instant.SetUpDirectionEffect.cleared();
        effect.override = overrideUpDirection;
        effect.up.set(upDirection);
        return queueInstantEffect(effect);
    }

    /**
     * <b>What this body falls under</b>, blocks per second squared — Unreal's
     * {@code GetGravityAcceleration}: the override, zero included, or the world's pull straight down.
     */
    public Vector3f gravityAcceleration(Vector3f dest) {
        return state.gravity.gravityAcceleration(env.gravity, dest);
    }

    /**
     * What this body falls under, blocks per second squared — Unreal's {@code GetGravityAcceleration}: the override,
     * zero included, or the world's pull straight down. With exec pins, as Unreal's is ({@code BlueprintPure = false}).
     */
    @ScriptCallable(threadSafe = true)
    public Vector3f getGravityAcceleration() {
        return gravityAcceleration(new Vector3f());
    }

    /** <b>Which way is up for this body</b> — Unreal's {@code GetUpDirection}. Never zero. */
    public Vector3f upDirection(Vector3f dest) {
        return state.gravity.upDirection(dest);
    }

    /**
     * Which way is up for this body — Unreal's {@code GetUpDirection}; one block long, never zero (a call with no
     * mover to ask answers zero, as Unreal's on None does). With exec pins, as Unreal's is ({@code BlueprintPure =
     * false}).
     */
    @ScriptCallable(threadSafe = true)
    public Vector3f getUpDirection() {
        return upDirection(new Vector3f());
    }

    /**
     * The rotation taking the world's up onto this body's — Unreal's
     * {@code GetWorldToGravityTransform}, worked out from the up every time (Unreal's cache of it
     * goes stale; see {@code MovementUtils.worldToGravity}).
     */
    public org.joml.Quaternionf worldToGravity(org.joml.Quaternionf dest) {
        return com.lowdragmc.entitystudio.core.movement.MovementUtils.worldToGravity(upDirection(new Vector3f()), dest);
    }

    /** The inverse — Unreal's {@code GetGravityToWorldTransform}. */
    public org.joml.Quaternionf gravityToWorld(org.joml.Quaternionf dest) {
        return worldToGravity(dest).conjugate();
    }

    /**
     * How many times this copy replayed to put a scheduled effect that arrived late in its place.
     * Diagnostics, as {@link #correctionsApplied} is: a late arrival handled well has no other
     * symptom — which is the point of it, and why a test cannot otherwise tell it happened.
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
     * <b>Queues a movement modifier</b> — Unreal's {@code QueueMovementModifier}. It becomes
     * active at the start of the next tick and lasts for its duration.
     *
     * <p>⚠️⚠️ Unlike {@link #queueInstantEffect} this is not kept against a frame, and the
     * difference is worth stating. An instant effect is an <i>event</i> on one tick, so which tick
     * it lands on is the whole question. A modifier is <i>state</i> — it lives in
     * {@link MoveState#modifiers}, which replicates and rolls back like anything else there — so the
     * server queues it, it arrives in the state, and a predicting client replays with it because it
     * was in the snapshot the replay started from.
     *
     * <p>So this is the authority's call to make. A client queueing one locally would have it
     * removed by the next correction, which is the honest behaviour: the server decides who is
     * slowed.
     *
     * @return the handle to cancel it with, or {@link MovementModifier#NO_HANDLE} if it was refused
     */
    public int queueModifier(MovementModifier modifier) {
        int handle = state.modifiers.queue(modifier);
        if (handle != MovementModifier.NO_HANDLE) {
            markStateDirty();
        }
        return handle;
    }

    /**
     * <b>Changes the terms this body moves under, for a while</b> — Unreal's {@code QueueMovementModifier}, the third of
     * Mover's channels. A layered move proposes motion and an instant effect writes state once; this scales, caps or
     * gates the numbers the movement mode is about to use, for as long as it lasts. A slow written as a layered move
     * fights the mode instead of scaling it; one written as an instant effect lasts a tick.
     *
     * <p>The kind is picked on the node, searched, and its own settings are the pins — its {@code @ScriptProperty} fields
     * ({@code KindExpansion}), so a kind somebody registers is reachable with no function written for it.
     *
     * <p>⚠️ The server's call, which is stricter than Unreal's (any end may queue one there): it decides who is slowed,
     * and a client's own would be removed by the next correction. A client's run skips it; a body on a client — one a
     * prefab spawned on that client steers — is refused, and said once.
     *
     * @param movementModifier the kind and its settings
     * @param duration         seconds; negative lasts until something cancels it, zero applies for exactly one tick
     * @return the handle to cancel it with; none when no kind was picked or on a client
     */
    @ScriptCallable(name = "queueMovementModifier", side = ScriptSide.AUTHORITY_ONLY)
    public int queueMovementModifierFrom(
            @Nullable MovementModifier movementModifier, @ScriptPin(defaultValue = "-1") float duration) {
        if (movementModifier == null) {
            WarnOnce.warn(
                    "queue-modifier-kind",
                    "[es] Queue Movement Modifier has no kind picked, or names one nothing "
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
     * Whether {@code body} is a client's, said once: a layered move or a modifier lives in the replicated movement
     * state, and one a client queued on its own is removed by the next correction.
     */
    private static boolean refusedOnAClient(@Nullable Entity body, String what) {
        if (body == null || !body.level().isClientSide()) {
            return false;
        }
        WarnOnce.warn(
                "movement-node-client:" + what,
                "[es] {} ran on a client and did nothing: what it queues is the "
                        + "server's, and the next correction would remove one a client queued on its own.",
                what);
        return true;
    }

    /**
     * <b>Runs a layered move on a body</b> — Unreal's {@code Queue Layered Move}: a movement graph somebody drew, carrying
     * its own mix mode, priority, duration and finish velocity, or one of Unreal's shipped moves; the parameters it
     * declares are the pins.
     *
     * <p>⚠️ On a body with no mover of its own too: a vanilla pig is lent one for the length of the move and has it taken
     * away afterwards ({@link TemporaryMovers}). That is what lets a knock-up hang on anything — vanilla's {@code aiStep}
     * subtracts gravity every tick with no seam to suspend it.
     *
     * <p>⚠️ The server's, which is stricter than Unreal's (any end may queue one there): a move a predicting client
     * started on its own is a guess the server never made, and the next correction is right to remove it. A client's run
     * skips it; a body on a client — one a prefab spawned on that client steers — is refused, and said once. Queueing a
     * move that will do nothing is not free either — the body is ours for its duration, its AI and vanilla's knockback
     * suspended — so branch before it rather than queue a silent one.
     *
     * @param run          the run
     * @param body         who to move; unwired, the body the hit this run answers struck, else the script's own
     * @param move         the move, and what its parameters carry
     * @param gameplayTags the tags the move gives the body while it runs — what Cancel Features With Tag ends it by. Ours:
     *                     Unreal's Blueprint move has none, so a move a script queued could never be cancelled by one
     *                     ({@code LayeredMove.gameplayTags})
     * @return whether it started: false on a body nothing can drive, on a client, or for a move this side cannot make
     */
    @ScriptCallable(
            side = ScriptSide.AUTHORITY_ONLY,
            keywords = {"knock up", "launch", "dash", "root motion"})
    public static boolean queueLayeredMove(
            ScriptContext run,
            @Nullable Entity body,
            @Nullable LayeredMoveClass move,
            @Nullable GameplayTagContainer gameplayTags) {
        if (move == null) {
            WarnOnce.warn("queue-layered-move-none", "[es] Queue Layered Move has no move picked, so it did nothing.");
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
                    "[es] Queue Layered Move did nothing to {}: it "
                            + "has no EntityStudio mover and cannot be lent one.",
                    moved.getType().getDescriptionId());
        }
        return started;
    }

    /**
     * Ends the modifier with this handle — Unreal's {@code CancelModifierFromHandle}. The server's call, as queueing
     * one is: it decides who is slowed, and a client's own cancel would be undone by the next correction.
     *
     * @param modifierHandle what Queue Movement Modifier handed back — on this side: a handle is the machine's that
     *                       made it
     * @return whether one was running or queued; false when it had already ended, which is no mistake
     */
    @ScriptCallable(name = "cancelModifierFromHandle", side = ScriptSide.AUTHORITY_ONLY)
    public boolean cancelModifier(int modifierHandle) {
        boolean cancelled = state.modifiers.cancel(modifierHandle);
        if (cancelled) {
            markStateDirty();
        }
        return cancelled;
    }

    /**
     * Whether the modifier with this handle is running or waiting to — Unreal's
     * {@code IsModifierActiveOrQueued}. False once it has ended or been cancelled, which is how a
     * caller holding a handle learns its slow wore off.
     *
     * @param modifierHandle what Queue Movement Modifier handed back
     */
    @ScriptCallable(pure = true)
    public boolean isModifierActiveOrQueued(int modifierHandle) {
        return state.modifiers.find(modifierHandle) != null;
    }

    /**
     * <b>A copy of</b> the modifier with this handle, active or queued — Unreal's
     * {@code FindMovementModifier}.
     *
     * <p>⚠️ A copy, as Unreal's Blueprint form is ("writing to the struct returned will not modify
     * the active struct"). Its C++ form hands back a {@code const} pointer, which Java cannot say; a
     * live object written from outside the simulation is a change no snapshot recorded and no
     * correction can undo. To change a running modifier, cancel it and queue another.
     *
     * @return null when there is none by that handle on this mover
     */
    @Nullable
    public MovementModifier findMovementModifier(int handle) {
        MovementModifier found = state.modifiers.find(handle);
        return found == null ? null : found.copy();
    }

    /**
     * A copy of the first modifier that is a {@code kind} — subclasses included, as Unreal's
     * {@code IsChildOf} — active before queued. Unreal's {@code FindMovementModifierByType}.
     */
    @Nullable
    public <T extends MovementModifier> T findMovementModifierByType(Class<T> kind) {
        T found = state.modifiers.find(kind);
        return found == null ? null : kind.cast(found.copy());
    }

    /**
     * A copy of the first <b>running</b> layered move that is a {@code kind} — Unreal's
     * {@code FindActiveLayeredMoveByType}, which does not look in the queue either. A copy for the
     * reason {@link #findMovementModifier} gives.
     */
    @Nullable
    public <T extends com.lowdragmc.entitystudio.core.movement.layered.LayeredMove> T findActiveLayeredMoveByType(
            Class<T> kind) {
        T found = state.layered.findActive(kind);
        return found == null ? null : kind.cast(found.copy());
    }

    /**
     * What a modifier's hooks may reach — this mover's state, and whether the tick is a replay
     * ({@link MoveEnv#resimulating}), which is what a hook asks before doing anything the world
     * would notice twice.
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
     * <b>Asks this body to enter a movement mode on its next tick</b> — Unreal's
     * {@code QueueNextMode}.
     *
     * <p>⚠️ A request, not a lock: the transition rules still run afterwards and may disagree. See
     * {@code ChangeModeEffect}, which is what this queues — changing the mode is on the instant
     * effect channel because that is where Unreal says it belongs ("Common uses would be for
     * Teleporting, changing Movement Modes directly, one time force application"), and because it
     * gets prediction and rollback for free by being there.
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
     * <b>Puts this body in a movement mode on its next tick</b> — Unreal's {@code QueueNextMode}
     * ({@code MoverComponent.h:413-414}). What a montage that rises is played in, as in Unreal: flying before it
     * starts, falling after it ends. A mode entered this way is the game's decision, so flight entered by it stays
     * without creative permission until something asks for another.
     *
     * <p>A request, not a lock: the mode's rules still run afterwards — a body sent to falling while standing on the
     * ground is back in walking a tick later. On whichever end runs it, as Unreal's: the server's is the server's, the
     * predicting owner's its prediction, and a copy that does not simulate its body answers no. Not in answer to a hit
     * this end does not decide, which would change the mode twice.
     *
     * @param run             the run
     * @param desiredModeName the mode
     * @param shouldReenter   enter it again even when the body is in it, running its enter again
     * @return whether it was queued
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
     * <b>Writes this body's state once, on its next tick</b> — Unreal's {@code Queue Instant Movement Effect}
     * ({@code MoverComponent.h:376-377}), the second of Mover's channels: a teleport, a jump impulse, a velocity — the
     * answer to "where is Add Impulse", which Mover has none of either, since an impulse has to ride a channel that
     * replays or the owner predicting it and the server are corrected every time — a mode, gravity, up, a sprint, or a
     * kind another mod registers. The kind is picked on the node, searched, and its settings are the pins.
     *
     * <p>On whichever end runs it, as {@code Queue Next Mode} is: the server's is the server's, the predicting owner's
     * its prediction, and a copy that does not simulate its body answers no. Not in answer to a hit this end does not
     * decide, which would apply it twice.
     *
     * @param run                   the run
     * @param instantMovementEffect the kind and its settings
     * @return whether it was queued — false with no kind picked, or one nothing here registered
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
     * <b>Writes this body's state once, a few frames from now</b> — Unreal's {@code Schedule Instant Movement Effect}
     * ({@code MoverComponent.h:386-387}): far enough ahead (Event Scheduling Min Delay) that two ends whose own scripts
     * schedule the same effect run it on the same frame. On this copy only, as Queue Instant Movement Effect is.
     *
     * @param run                   the run
     * @param instantMovementEffect the kind and its settings
     * @return whether it was scheduled — false with no kind picked, for a copy that does not simulate, and when the
     *         queue is full
     */
    @ScriptCallable(keywords = {"teleport", "jump impulse", "apply velocity", "instant effect", "same frame"})
    public boolean scheduleInstantMovementEffect(ScriptContext run, @Nullable InstantMoveEffect instantMovementEffect) {
        return pickedEffect(instantMovementEffect, "Schedule Instant Movement Effect")
                && !run.answersAHitDecidedElsewhere()
                && scheduleInstantEffect(instantMovementEffect);
    }

    /**
     * <b>Writes this body's state once, on the same frame on the server and on the client driving it</b> — Unreal's
     * {@code Schedule Instant Movement Effect (Authority)} ({@code ChaosMoverBlueprintLibrary.h:102-114}): a knockback,
     * a launch pad, a teleport the server decided on, without correcting the client predicting the body. The cost is
     * the delay, which an anticipation animation hides.
     *
     * @param instantMovementEffect the kind and its settings
     * @return whether it was scheduled — false with no kind picked and when the queue is full
     */
    @ScriptCallable(
            side = ScriptSide.AUTHORITY_ONLY,
            keywords = {"knockback", "launch pad", "teleport", "instant effect", "same frame"})
    public boolean scheduleInstantMovementEffectAsAuthority(@Nullable InstantMoveEffect instantMovementEffect) {
        return pickedEffect(instantMovementEffect, "Schedule Instant Movement Effect (Authority)")
                && scheduleInstantEffectAsAuthority(instantMovementEffect);
    }

    /** Whether the node picked a kind this side has — said once when it did not. */
    private static boolean pickedEffect(@Nullable InstantMoveEffect effect, String what) {
        if (effect == null) {
            WarnOnce.warn(
                    "instant-effect-kind:" + what,
                    "[es] {} has no kind picked, or names one nothing here " + "registered, so it did nothing.",
                    what);
            return false;
        }
        return true;
    }

    /**
     * What a predicting owner queued for itself, until {@link #consumeInput} puts it on the input of
     * its next frame — where {@code ReplayBackend} records it with the frame.
     */
    private final InstantEffectQueue ownEffects = new InstantEffectQueue();
    /**
     * Every other copy's queue, drained by the next {@link #solve} whatever it simulates — on a server,
     * the next request a client sent, or the body's own tick when nobody drives it.
     */
    private final InstantEffectQueue pendingInstantEffects = new InstantEffectQueue();

    /**
     * Applies whatever this tick is carrying, before the solver runs.
     *
     * <p>⚠️⚠️⚠️ Two sources, and a mover only ever has one of them: the input's
     * {@link MoveInput#localEffects} on a predicting owner, which a replay of the frame brings back,
     * and {@link #pendingInstantEffects} everywhere else, which nothing replays.
     *
     * <p>⭐ Unreal re-reads the mode after applying, because an effect may have changed it
     * ({@code UpdateWorkingStateFromSyncState}). We get that for free: {@code MoveSolver.step}
     * reads {@code state.modeId} at the top of its own loop, which is after this.
     *
     * @return whether an effect put the body in a mode — Unreal's {@code bModeSetFromInstantEffect},
     *         which a layered move's preferred mode then does not overrule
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
            // not taken at all: its own rules would send the body straight back, and entering it
            // anyway runs an onEnter the body was never allowed — see MoveSolver.wouldLeave
            suggested = false;
        }
        if (suggested) {
            // ⭐ The request's suggested mode first, and on its own: Unreal's OnPreSimulationAdvance
            // queues it before the tick (KinematicActorSimulation.cpp:370-377), not re-entering, and
            // the state machine advances into it at the top of the tick — outside ApplyInstantEffects,
            // so it is not a mode "set from an instant effect" (bModeSetFromInstantEffect), and a
            // layered move's preferred mode may still overrule it. Anything queued after it — an
            // effect's own mode change — wins, as the later of two QueueNextMode calls does there.
            // The same effect a queueNextMode call rides, so the same rules: a mode this body does
            // not have is ignored.
            String before = state.modeId;
            boolean wasRequested = state.modeRequested;
            suggestedMode.modeId = input.suggestedMovementMode;
            // ⚠️ A client's, not a request: the effect it rides marks the mode as requested, and
            // that is the one thing a suggestion must never make it — see MoveState.modeRequested,
            // which is what keeps it out of flight. One it entered is not requested; one it only
            // repeated stays as the body had it.
            state.modeRequested = suggestedMode.apply(state, context) ? false : wasRequested;
            MoveSolver.enterModeAfterWrite(state, modes(), before, false, env, input.tick);
        }
        // ⚠️ Remembered so the hooks can be fired below: an effect changes the mode by WRITING
        // `state.modeId`, which skips onExit/onEnter — see MoveSolver.enterModeAfterWrite.
        String wasMode = state.modeId;
        if (any) {
            // ⚠️ A COPY is applied, and the input's own queue is left alone: the input is recorded
            // and replayed, so consuming it here would make the second run of a corrected tick a
            // tick in which the effect never happened.
            scratchInstantEffects.copyFrom(input.localEffects);
            scratchInstantEffects.applyAll(state, context);
        }
        if (!pendingInstantEffects.isEmpty()) {
            pendingInstantEffects.applyAll(state, context);
        }
        // then what this tick's pre-simulation hooks queued — the jump among them — after what was
        // queued before the tick, as they come later in Unreal's one queue
        if (!preSimulationEffects.isEmpty()) {
            preSimulationEffects.applyAll(state, context);
        }
        // and what was scheduled for this frame, after what was queued for it (each a copy, so a
        // replay of this frame applies it afresh — see ScheduledMovementQueue.due)
        for (int i = 0; i < dueEffects.size(); i++) {
            dueEffects.get(i).apply(state, context);
        }
        // ⚠️ A re-entry is asked for explicitly because the before/after comparison cannot see it.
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
     * <b>Put somewhere else by the editor</b> (doc 63 §11.12) — the Game view's gizmo moving or turning a body in a
     * simulation, as Unreal's editor moves an actor in a session it shows: there and facing so at once, and still.
     * What a {@link com.lowdragmc.entitystudio.core.movement.instant.TeleportEffect} with a facing does on the tick it
     * runs, on this copy and without waiting for a tick — a frozen world has none — and exactly where it is told, as a
     * gizmo is. A proxy told so shows it until the server's next frame says where the body is. The pitch is the state's
     * as the facing is: a controller's look, where one is set, still has the last word.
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
        state.velocity.set(0f, 0f, 0f);
        // on nothing, as a teleport leaves it: what it stood on would carry it on the next tick
        env.blackboard.invalidate(com.lowdragmc.entitystudio.core.movement.CommonBlackboard.LAST_FLOOR_RESULT);
        state.setMovementBase(null);
        env.baseCarry.zero();
        env.baseVelocity.zero();
        env.baseCarryYaw = 0f;
        // a jump, to a Rigid Body node, as a teleport effect's is
        teleports++;
        syncLocationFromWorld();
        applyOrientation();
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
                    // the floor it was standing on is somewhere else now — Unreal's teleport
                    // effects forget it (BasicInstantMovementEffects.cpp:71, 174)
                    env.blackboard.invalidate(
                            com.lowdragmc.entitystudio.core.movement.CommonBlackboard.LAST_FLOOR_RESULT);
                    teleported = true;
                    teleports++;
                    return true;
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
     * <p>Here and nowhere earlier, because this is the one place every way of simulating a tick
     * converges: the owner's predicted tick, the server's simulation of the owner's request, and
     * the owner's re-run of a corrected tick all arrive here with the request that tick carried,
     * so all three queue the same move on the same tick. A START replaces the running montage
     * move — cancel first, so a replayed tick does not stack a second copy on the one the restored
     * snapshot already holds — and a CANCEL ends it.
     */
    private void applyMontageRequest(MoveInput input) {
        MontageMoveIntentBlock request = input.peekIntentBlock(MontageMoveIntentBlock.TYPE);
        if (request == null || request.isEmpty()) {
            return;
        }
        // ⚠️ Behind the switch, not merely formatted behind it: this is the movement tick, and
        // resolving the host entity and the request stream to hand to a logger nobody turned on is
        // work done every montage decision of every mover for ever.
        if (MoveDebug.logCorrections) {
            Entity host = hostEntity();
            ServerPrediction stream = peekPrediction();
            // ⚠️⚠️ The seq of the input being SIMULATED, on both ends, so the two lines can be lined
            // up against each other and against the uplink's. The server has it on its queue; a
            // predicting client has it on the input, because ReplayBackend stamps `input.tick` with
            // the very seq the uplink sends (and stamps it again on every replayed frame, which is
            // the case that matters). This used to fall back to `nextSeq - 1` — the seq most
            // recently GATHERED, which is a different tick from the one being solved and no tick at
            // all during a replay. It read as a one-tick skew between the two ends that was not
            // there, and a session went into chasing it.
            MoveDebug.montageEvent(
                    host != null && host.level().isClientSide ? "client ran" : "server ran",
                    stream != null ? stream.lastAppliedSeq() : input.tick,
                    request.op,
                    request.montageRef,
                    request.startPosition);
        }
        // ⭐ On a server running a client's request, held to the server's own play of the montage
        // first — which montage, how fast, from where (MontageClaims). Never on a replay: a server
        // does not replay, and a client runs its own word.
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
        // ⚠️⚠️ A START replaces whatever is running, so it cancels by kind; a CANCEL ends the one
        // montage it names — see MontageMoveIntentBlock.cancel(String). An exit that arrives after
        // the next montage has already started must not take the newcomer's travel with it.
        boolean changed = request.isStart()
                ? startMontageTravel(request.montageRef, request.startPosition, rate, mix)
                : cancelTravelOf(request.montageRef, request.fadeOut);
        if (changed) {
            markStateDirty();
        }
    }

    /**
     * Replaces whatever montage travel is running with {@code ref}'s, from {@code position} at
     * {@code rate}, mixed in as {@code mix} says.
     */
    private boolean startMontageTravel(String ref, float position, float rate, RootMotionMix mix) {
        boolean changed = state.layered.cancel(MontageRootMotionMove.TYPE);
        var montage = env.assets == null ? null : env.assets.montage(ref);
        if (montage == null) {
            // ⚠️ once, not once a request: the reference is a client's to name, a new one every tick if it likes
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
     * Where the travel of {@code ref} the body carries has got to, had it gone at {@code rate} from where it started —
     * what a re-anchor goes on from, on the travel's own clock ({@code MontageClaims.review} says why). Read off the move
     * itself, which counts every frame it ran, where the claims count server ticks; {@code otherwise} when the body
     * carries none.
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
     * Says why a client's montage travel was not run — once per reason, on the tick it happens and
     * on no other, naming the montage it happened to first. The body being pulled back is all
     * anybody sees otherwise, and the usual cause is a script that never hands the server its play's
     * key.
     *
     * <p>⚠️ Not once per montage: the montage is the client's to name — a clip played as a montage
     * is a reference anybody can spell anew every tick — and a key made of it was one more entry,
     * for every request, in a set that never empties (doc 33 §37.12).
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
            case OTHER_MONTAGE ->
                WarnOnce.warn(
                        said,
                        "montage '{}' did not move the body on the server: what "
                                + "the server plays under prediction key {} is another montage",
                        ref,
                        key);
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

    /** This end's own play under a prediction key, as {@link MontageClaims} holds a claim to it. */
    @Nullable
    private MontageClaims.Play serverPlay(int key) {
        var player = montagePlayer();
        var play = player == null ? null : player.instanceByPredictionKey(key);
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
     * How the montage travel clients asked this server mover for fared: borne out by the server's own
     * play, refused outright, and taken back after running. Diagnostics — an honest client's play is
     * only ever the first.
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
     * <b>Ends a named montage's travel here and now</b>, for a caller that could not get its exit
     * onto the request stream.
     *
     * <p>⚠️ The fallback behind {@link #requestMontageMove}, and it exists because the move no
     * longer watches the mesh: since {@code MontageRootMotionMove} ends only on an exit that names
     * a tick, an exit that is dropped is travel nothing takes back until the asset runs out. A
     * montage whose owner stopped being the predicting copy mid-play is the case — rare, and
     * silently a second of a body carried by an animation that has finished if nobody catches it.
     */
    public boolean cancelMontageTravel(String montageRef) {
        if (!cancelTravelOf(montageRef)) {
            return false;
        }
        markStateDirty();
        return true;
    }

    /**
     * Ends the montage travel {@code ref} names, or all of it when {@code ref} is empty.
     *
     * <p>⚠️ By reference rather than by identity, unlike the component's own book-keeping: the two
     * ends build their own move objects from the same request, so there is no shared object to
     * compare — the name is the only thing both sides agree on, and it is enough to tell a dodge's
     * travel from an attack's.
     */
    private boolean cancelTravelOf(String ref) {
        return cancelTravelOf(ref, 0f);
    }

    /**
     * The same, letting the travel <b>fade</b> over {@code fade} seconds rather than stopping dead
     * — see {@link MontageRootMotionMove#fadeFrom}. A fade of zero is the old behaviour.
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
        // ⚠️ The list is taken once and walked backwards. Both halves of the reason this used to
        // give have evaporated and are written down rather than left as a rule to obey: cancelling
        // no longer removes anything from the group (it marks, and the flush carries it out), so
        // nothing is being removed while indexing; and `moves()` already allocates a copy the moment
        // anything is queued or cancelled — which is this very path from its second match on — so
        // "not a copy" was not true either. It is correct as written for a plainer reason: marking
        // does not disturb the list, so one pass over one snapshot sees every match exactly once.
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
     * <p>Along the body's ground — across its up (doc 43) — which is the world's horizontal for as
     * long as its up is the world's. A body running along a wall is running, not falling.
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
     * Last tick's orientation, so a frame between two ticks can be drawn part way through the turn.
     *
     * <p>Vanilla's {@code yBodyRotO} for the one axis it has. These are captured at the top of
     * {@link #tickMovement}, before the backend runs, which is the same moment
     * {@code LivingEntity.tick} captures its own.
     */
    private float renderYawO;

    private float renderPitchO;
    private float renderRollO;

    /**
     * {@inheritDoc}
     *
     * <p>The three angles are measured against the body's up (doc 43), so the drawn body is the
     * angles turned by the frame they are in — {@link #renderGravityFrame}, which eases a change of
     * up rather than cutting to it.
     */
    @Override
    public Quaternionf renderOrientation(float partialTicks, Quaternionf dest) {
        renderLocalOrientation(partialTicks, dest);
        float time = drawClock - 1 + partialTicks;
        if (!drawnFrame.isPlaced()) {
            // never ticked — an editor preview, or the moment before the first tick — so there is
            // no drawing to ease: the state's own frame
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
                net.minecraft.util.Mth.rotLerp(partialTicks, renderYawO, state.yaw),
                net.minecraft.util.Mth.rotLerp(partialTicks, renderPitchO, state.pitch),
                net.minecraft.util.Mth.rotLerp(partialTicks, renderRollO, state.roll),
                dest);
    }

    /**
     * {@inheritDoc}
     *
     * <p>⚠️ On a server the blend is one tick long whatever {@link #upBlendTime} says, so that at
     * {@code partialTicks = 1} this is exactly the simulation's frame: where a collider or an attack
     * is on the server must not depend on how long a client takes to draw a flip. A client draws
     * what it draws, and everything it places from the drawn body — a bone, an effect's anchor, a
     * dangling chain — goes with the drawing.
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
     * <b>How long a change of up takes to draw</b>, seconds, for a quarter turn or more — a smaller
     * turn takes its share, and never less than the tick it happened in. Drawing only: the body has
     * turned in the simulation the tick the change landed. ⭐ Not Unreal's, which draws nothing of a
     * change of up; the half second is what Minecraft's gravity mods settled on (GravityChanger's
     * {@code rotationTime}).
     */
    @Configurable(name = "es.movement.up_blend_time", tips = "es.movement.up_blend_time.tips")
    @com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber(range = {0, 5})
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
     * <b>Catches the drawing up with the frame the tick left the body in</b>, and tells the entity
     * which frame it is standing in — see {@link #publishFrame}.
     *
     * <p>A body turned with its up keeps its angles but for a twist about the new up
     * ({@code MoveState.turningWithUp}); the angles it is drawn <i>from</i> — this tick's
     * {@link #renderYawO}, vanilla's {@code yBodyRotO} — were captured before the turn, so they take
     * the same twist here, or the body would spin through it on the way to the next tick.
     */
    private void followDrawnFrame(Entity entity) {
        Vector3f up = state.up(new Vector3f());
        boolean turned = !drawnFrame.isPlaced() || !up.equals(drawnFrame.up());
        if (turned) {
            float twist = com.lowdragmc.entitystudio.core.movement.MovementUtils.twistDegrees(
                    drawnFrame.up(), up, renderYawO);
            float blendTicks = entity.level().isClientSide ? upBlendTime * 20f : 1f;
            if (drawnFrame.follow(up, drawClock, twist, blendTicks) && twist != 0f) {
                renderYawO = net.minecraft.util.Mth.wrapDegrees(renderYawO + twist);
                if (ownsTarget && entity instanceof LivingEntity living) {
                    living.yBodyRotO += twist;
                }
            }
        }
        publishFrame(entity);
        if (turned && ownsTarget) {
            // the box stands along the up (EntityMixin.makeBoundingBox), and a box is only made
            // again when the body is put somewhere — so put it where it is
            entity.setPos(entity.getX(), entity.getY(), entity.getZ());
        }
    }

    /**
     * <b>Tells the entity it is standing in a frame of its own</b>, for the vanilla code that asks
     * the entity rather than the mover — where its eyes are, which way it is looking, how to draw it
     * (see {@code IESEntity.esBodyFrame}). Only a mover that writes this body's angles says so, as
     * {@link #applyOrientation} is the only one that writes them; and it keeps saying so until the
     * drawing has come back upright, which is after the simulation has.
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
     * Nothing may go on believing a body is turned by a mover that has stopped — a detached prefab
     * would leave its player drawn on the wall for good.
     */
    @Override
    public void onDisable() {
        super.onDisable();
        BasedRiders.untrack(this);
        basedToldKind = BaseRef.NO_KIND;
        forgetUntoldBasedMovement();
        Entity entity = hostEntity();
        if (entity != null && IESEntity.of(entity).esBodyFrame() == this) {
            IESEntity.of(entity).esSetBodyFrame(null);
        }
        if (target instanceof PhysicsMovementTarget physical) {
            endPhysics(physical);
            // the entity's own again, as it was before the body was made
            target = new EntityMovementTarget(physical.entity());
        }
    }

    @Override
    public float renderYaw(float partialTicks) {
        return net.minecraft.util.Mth.rotLerp(partialTicks, renderYawO, state.yaw);
    }

    @Override
    public float maxSpeed() {
        var mode = modes().get(state.modeId);
        if (mode != null) {
            return mode.maxSpeed(state, settings);
        }
        var character = settings.characterMovement();
        return character == null ? 0f : character.maxSpeed;
    }

    /**
     * <b>What this mover tells navigation it does</b> — Unreal's {@code GetMaxSpeedForNavMovement}, and the rest a
     * voxel world plans with ({@link MovementForNavigation}). Here only how fast it goes in the mode it is in; a mover
     * that knows how it walks, jumps, swims, climbs or flies overrides this and says so. Server thread: it may read
     * the world, as sampling does.
     */
    public MovementForNavigation movementForNavigation() {
        return MovementForNavigation.onlyMoving(maxSpeed());
    }

    // ---- intent (Unreal's AddInputVector / ConsumeInputVector) ----

    /**
     * Adds to this tick's intent. World space, and <b>not</b> normalised.
     *
     * <p>Magnitude is meaningful: half a stick is half speed. The solver clamps the total to 1, so
     * two systems each pushing fully cannot produce double speed.
     *
     * <p><b>Accumulated, not assigned</b>, and cleared on consumption. That is what lets several
     * systems push in one tick without knowing about each other — a controller, a wind volume, a
     * conveyor — which is exactly why Unreal's is an accumulator too.
     */
    public void addInputVector(float x, float y, float z) {
        // ⚠️ Unreal guards the same call and only this one — APawn::AddMovementInput →
        // Internal_AddMovementInput, "if (bForce || !IsMoveInputIgnored())" (Pawn.cpp:861), where
        // IsMoveInputIgnored is "GetController() != nullptr && GetController()->IsMoveInputIgnored()"
        // (Pawn.cpp:810). Flags, orientation and intent blocks are not movement input and are not
        // gated; see ControllerComponent.setIgnoreMoveInput for what that separation is worth.
        //
        // ⚠️⚠️ There is no `force` parameter, and Unreal's `bForce` is the reason to say so rather
        // than to add one. It exists there because a forced push goes through this same funnel; here
        // a conveyor, a wind volume or a knockback is a LAYERED MOVE, which never reaches this
        // method at all — so the parameter would have had exactly one caller, a test, which is the
        // shape of a signature copied rather than needed.
        if (!isMoveInputIgnored()) {
            pendingInput.add(x, y, z);
        }
    }

    public void addInputVector(Vector3fc worldVector) {
        addInputVector(worldVector.x(), worldVector.y(), worldVector.z());
    }

    /**
     * <b>Asks for a velocity this tick rather than a direction</b> — world space, blocks per second.
     * Unreal's {@code SetVelocityInput}; see {@link MoveInputType#VELOCITY}.
     *
     * <p>Assigned, not accumulated: a velocity is a statement of the whole answer, and two of them
     * summed would be a velocity nobody asked for. It replaces any directional push for the tick,
     * and a zero velocity is "stop" rather than "nothing". Gated by the move-input lock like
     * {@link #addInputVector}, because it is the same kind of thing.
     */
    @Override
    public void setVelocityInput(Vector3fc velocity) {
        if (!isMoveInputIgnored()) {
            pendingVelocityInput.set(velocity);
            pendingIsVelocity = true;
        }
    }

    /**
     * Asks for this body to be put into a movement mode on the tick this input is simulated —
     * Unreal's {@code SuggestedMovementMode}, as a request carries it. Empty clears it. For a
     * request from code rather than a producer, {@link #queueNextMode} is the same thing on the
     * instant-effect channel.
     */
    @Override
    public void setSuggestedMovementMode(String modeId) {
        pendingSuggestedMode = modeId == null ? "" : modeId;
    }

    /**
     * How far the movement base so named is turned about this body's up, or {@code NaN} when it cannot be found —
     * what a base-relative request is turned back into world space against. The body's own base when it is the one
     * named, the same lookup a decoded state's base goes through otherwise.
     */
    @Override
    public void baseRelativeApplied(float baseYaw) {
        pendingBaseYawApplied = baseYaw;
    }

    /**
     * <b>Re-reads a base-relative request against the base as it is turned now</b> — Unreal converts at simulation
     * time ({@code GetMoveInput_WorldSpace}). A replay re-runs ticks whose request was turned into world space a round
     * trip ago, and bases are not rewound: on a turning deck the recorded push would point where the deck pointed
     * then. Live, the request was turned this tick and nothing changes. The recorded input is left re-read, so a
     * second replay of the same tick starts from this one.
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

    private final org.joml.Vector3d basePosition = new org.joml.Vector3d();
    private final org.joml.Vector3d baseVelocity = new org.joml.Vector3d();
    private final org.joml.Quaterniond baseRotation = new org.joml.Quaterniond();
    private final org.joml.Quaterniond baseWasRotation = new org.joml.Quaterniond();
    private final Vector3f baseUp = new Vector3f();

    /**
     * <b>Whether this body's controller is refusing movement input</b> — Unreal's
     * {@code APawn::IsMoveInputIgnored}, which is one line and reads exactly like this.
     *
     * <p>⚠️ <b>No controller means not ignored</b>, not "no opinion". An unpossessed pawn is not a
     * locked one, and a body whose prefab simply does not carry a controller has to keep walking —
     * that is every prefab authored before the component existed.
     */
    public boolean isMoveInputIgnored() {
        ControllerComponent controller = controller();
        return controller != null && controller.isMoveInputIgnored();
    }

    /**
     * The controller steering this body, or null — Unreal's {@code GetController}.
     *
     * <p>⚠️ <b>Not cached, unlike {@link #producers()} one screen down.</b> That one caches because
     * it builds a list; this allocates nothing and the walk prunes on {@code hasComponentsInSubtree},
     * so a cache would buy a few instructions and cost the two cases a structure epoch cannot see —
     * a controller switched off, and one switched back on — each of which would leave a body locked
     * or unlocked with no way to tell from the outside.
     */
    @Nullable
    public ControllerComponent controller() {
        return ControllerComponent.of(ControllerComponent.searchRoot(tree(), owner()));
    }

    // ---- move windows: what a montage's windows hold the body's requests to (doc 57) ----

    /**
     * <b>Which of this body's request fields are held back</b> — jump, crouch, walk, or any field another mod's block
     * declared lockable. An Input Lock Window takes and gives back its own; Java may too, for any span. Applied to every
     * request this body's producers gather, a player's and an AI's alike — see {@link MoveInputLocks} for where it
     * bites and where it does not.
     */
    public MoveInputLocks inputLocks() {
        return inputLocks;
    }

    /**
     * <b>Holds the body's turning to {@code override}</b> until {@link #popTurnOverride} gives it back. Overrides stack,
     * and the last one pushed is the one in force — a window inside another says what happens for its span, and the
     * outer one's comes back after it. Applied as requests are gathered, like {@link #inputLocks()}.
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
     * <b>Ends {@code ending} the first tick this body is asked to move</b> — walking out of the tail of a swing: an
     * Input Lock Window's "move ends it after", and anything else that wants the same. Asked as requests are gathered,
     * after the locks: a body whose walk is still held is not asked to move. Forgotten once it is no longer
     * {@linkplain EndOnMove#live() live}.
     */
    public void endOnMove(EndOnMove ending) {
        endOnMove.removeIf(e -> !e.live());
        endOnMove.add(Objects.requireNonNull(ending, "ending"));
    }

    private void applyMoveWindows() {
        // the facing first, from the request as the producers made it: "the keys steer the swing, but may not walk"
        // is a turn window following the push inside a lock on it, and the lock has to take the push out after
        TurnOverride turn = turnOverride();
        // ⚠️ only on a gather somebody steers: writing the facing mints a request, and a body nobody drives would
        // then start applying empty ones (gatherAndApply says why that is not harmless)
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
     * <b>A tick nobody steered, on a body this copy simulates for itself</b> — an AI standing still with nothing to
     * look at: no request is applied, and the blocks of the last one are held ({@link #receiveIntentBlocks}). The turn
     * override is kept in step with them anyway — put in while one is in force, so a Locked window holds the body
     * against its turn generator; taken out once none is, so a window that closed on such a tick does not go on
     * holding it. A predicting client's held blocks are the server's business as much as its own, and are left alone.
     */
    private void holdTurnOverride() {
        TurnOverride turn = turnOverride();
        if (turn == null || !turn.overrides()) {
            pendingIntent.remove(com.lowdragmc.entitystudio.core.movement.turn.TurnOverrideIntentBlock.TYPE);
            return;
        }
        turn.writeHow(pendingIntent.block(com.lowdragmc.entitystudio.core.movement.turn.TurnOverrideIntentBlock.TYPE));
    }

    /**
     * Where the warp target of that name is from the body, in the body's frame, or null when it has none: this tick's
     * as this client resolved it for its request, or — a body this copy steers itself — as the last tick's sample did.
     */
    @Nullable
    private Vector3f towardWarpTarget(String name) {
        Entity host = hostEntity();
        if (host == null) {
            return null;
        }
        var snapshot = intentBuilder.peek(com.lowdragmc.entitystudio.core.warp.MotionWarpingIntentBlock.TYPE);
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
    private final Vector3f turnTarget = new Vector3f();
    private final Vector3f turnUp = new Vector3f();

    public void setIntentFlag(int flag, boolean on) {
        pendingFlags = MoveFlags.with(pendingFlags, flag, on);
    }

    /**
     * Assigns every intent flag at once — what a gathered request does.
     *
     * <p>Wholesale rather than bit by bit, because the producers <i>are</i> the statement of what is
     * held this tick: a bit they did not set is a bit nothing is asking for. It used to be four
     * named calls, which meant a flag beyond those four could be authored, sent and recorded and
     * then never reach the solver.
     *
     * <p>{@code commandedFlags} is deliberately unaffected: {@code gatherAndApply} ORs it back in
     * afterwards, so {@code /es hold} and the tests still work on a mover that also has producers.
     */
    @Override
    public void setIntentFlags(int flags) {
        pendingFlags = flags;
    }

    /**
     * Takes the blocks off a gathered request, to be handed to the solver at {@link #consumeInput}.
     *
     * <p>Held rather than written straight into {@code pending}, for the reason every other part of
     * the intent is: {@link #consumeInput} clears that object at the start of the tick it builds,
     * and a block written before then would be wiped by the very call that was supposed to deliver
     * it. Symptom: a custom button that works in a unit test and does nothing in the world.
     */
    @Override
    public void receiveIntentBlocks(MoveIntent intent) {
        pendingIntent.copyFrom(intent);
    }

    /**
     * The blocks of the last request applied to this mover, held between ticks.
     *
     * <p>Held state like {@link #pendingFlags}, not an edge: a request arrives once per tick and the
     * solver reads it once per tick, but a mover whose producers went quiet keeps asking for what it
     * was last asked for, which is what makes {@code gatherAndApply}'s "nobody is steering" branch
     * mean anything.
     */
    private final MoveIntent pendingIntent = new MoveIntent(0);

    /**
     * Where the controller is looking — separate from where the body is facing.
     *
     * <p>They are different quantities and conflating them is a mistake that is expensive to undo:
     * aim offsets and turn-in-place are both built on the difference, and a mover that turns its
     * whole body to look at something can never express either.
     */
    public void setControlRotation(float yaw, float pitch) {
        controlYaw = yaw;
        controlPitch = pitch;
        controlRotationSet = true;
    }

    /**
     * Which way whatever is steering wants the <b>body</b> to face this tick — a world-space
     * direction, zero for "keep facing where it faces". Unreal's {@code OrientationIntent}; see
     * {@code MoveInput.orientationIntent}.
     *
     * <p>⚠️ <b>Nothing turns the body unless something calls this.</b> A mover pushed with
     * {@link #addInputVector} alone walks without turning, as it does in Unreal: facing the way you
     * walk is a producer's decision ({@code PlayerInputComponent}'s orientation settings), not a
     * property of walking.
     *
     * <p>Cleared on consumption like the rest of the intent, so "nothing said anything" is a state
     * this can return to. Latching it would make the last driver's facing the answer for ever, which
     * is the fault {@link #clearControlRotation} exists to undo for the control rotation.
     */
    @Override
    public void setOrientationIntent(Vector3fc direction) {
        pendingOrientation.set(direction);
    }

    /**
     * Where the controller is looking, or the body's own facing while nothing is steering.
     *
     * <p>The fallback is not a placeholder: an unsteered mover <i>is</i> looking where it faces, so
     * the aim offset an animation graph computes from {@code controlYaw - actorYaw} comes out at
     * zero, which is the truth. Returning the raw field instead reported a control yaw of 0° for
     * every mover ever built — nothing calls {@link #setControlRotation} until a controller exists —
     * so an entity facing south read as 180° of aim offset and its upper body twisted for no reason.
     * Nothing consumed it yet, which is exactly why it would have shipped.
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
     * Forgets who was steering, so the body's own facing becomes the answer again.
     *
     * <p>Called when a driver leaves. Without it the latch is write-once: a mover that has been
     * possessed once reports the last driver's look direction for the rest of its life, and the
     * fallback documented on {@link #controlYaw()} — the one that exists precisely to stop an aim
     * offset being computed against a number nobody is looking along — becomes unreachable. The
     * symptom is an upper body twisted toward wherever the last player happened to be facing,
     * seconds or minutes after they let go.
     */
    public void clearControlRotation() {
        controlRotationSet = false;
        controlYaw = 0f;
        controlPitch = 0f;
    }

    /**
     * The body's own facing, which is the state's and not the entity's.
     *
     * <p>It used to read the target's {@code yaw()}, which on a living entity is where the
     * <b>head</b> is pointing — so an unsteered mover reported an aim offset of however far its
     * host's head happened to be turned, against a body angle taken from somewhere else entirely.
     * Reading the state makes {@link #controlYaw()}'s documented fallback exactly true: with nothing
     * steering, {@code controlYaw − yaw} is zero.
     */
    private float bodyYaw() {
        return state.yaw;
    }

    private float bodyPitch() {
        return state.pitch;
    }

    // ⚠️⚠️⚠️ The two input locks were HERE, as a pair of counters on this class, and they have moved
    // to ControllerComponent — which is where Unreal keeps them (AController) and where the thing
    // that takes them can be addressed. A UMoverComponent has no such API in the engine; these were
    // put on the mover because this project had no controller object at all, and the only reason
    // they worked is that the mover happened to be the one per-body thing everything could find.
    // What is left here is the question a pawn asks its controller: isMoveInputIgnored(), above.

    /**
     * Takes the accumulated intent and clears it — Unreal's {@code ConsumeInputVector}.
     *
     * <p>Exactly once per tick, from the simulation. Consuming it is what makes "several systems
     * each pushed a bit" add up to one decision instead of the last writer winning.
     */
    protected MoveInput consumeInput() {
        MoveInput input = pending;
        input.clear();
        // ⚠️⚠️ A lock taken AFTER something pushed this tick still takes that push — one tick of
        // walking, and Unreal has exactly the same window (it gates AddMovementInput and nothing
        // downstream). There WAS a clear-on-engage here, and it had to go when `force` arrived:
        // a gate at consume time cannot tell a forced push from an ordinary one, so it silently
        // swallowed the conveyor as well as the walk. One gate, where the engine puts it.
        if (pendingIsVelocity) {
            // one kind of move input per tick, as Unreal's request carries one — the velocity is
            // the whole answer, so a directional push alongside it is not added in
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
        // and whether that is a controller's look or the body's own facing standing in for one. The
        // solver cannot tell from the number — every angle is a legal look direction — and the
        // difference decides whether the body-to-look leash applies at all. See MoveFlags.LOOK.
        input.set(MoveFlags.LOOK, controlRotationSet);
        input.orientationIntent.set(pendingOrientation);
        // ⚠️ Whatever the last request's own features asked for, and this call is not optional:
        // clear() above deliberately leaves the block slots holding last tick's objects so they can
        // be reused, and this is what assigns every one of them. Skipping it would leave the solver
        // reading the previous tick's blocks.
        input.copyIntentBlocksFrom(pendingIntent);
        // ⚠️⚠️⚠️ ...and a montage request is spent on the tick it reaches. These blocks are held
        // state — a mover whose producers went quiet keeps asking for what it was last asked — which
        // is right for the character block and wrong for this one, an event. A driver standing still
        // the tick after its START left the builder untouched, so the START stayed here and ran again
        // every tick, restarting its own travel each time, while the server, applying every request
        // it simulates, ran it once. A server running a silent driver as its last request did the same.
        MontageMoveIntentBlock spent = pendingIntent.peek(MontageMoveIntentBlock.TYPE);
        if (spent != null) {
            spent.reset();
        }
        // and what a predicting owner queued for itself, on this frame's input and never its
        // request — see MoveInput.localEffects
        input.localEffects.drainFrom(ownEffects);

        pendingInput.zero();
        pendingOrientation.zero();
        pendingVelocityInput.zero();
        pendingIsVelocity = false;
        pendingSuggestedMode = "";
        // flags are held state, not edges: the solver turns "jump is down" into "jump was pressed".
        // Clearing them here would make a key held across a tick boundary read as a new press.
        return input;
    }

    /**
     * <b>Puts this mover back to {@code snapshot}</b>, for a backend about to replay from
     * {@code newPendingFrame}.
     *
     * <p>Unreal's state machine answers a rollback first, with its {@code RollbackModifiers}
     * ({@code KinematicActorSimulation.cpp:142}, {@code MovementModeStateMachine.cpp:981-1030}): a
     * modifier the restore brought in is started, one it took away is ended, and a survivor keeps
     * its handle. Then everything watching is told — {@link #notifySimulationRollback}.
     */
    void rollBackTo(MoveSnapshot snapshot, Entity entity, int newPendingFrame) {
        // what had started and not yet been told it ended, as the state being thrown away had it
        state.modifiers.startedInto(startedBeforeRollback);
        snapshot.restore(this, entity);
        leftAt(entity); // put here on purpose: not "moved by something else" to the next tick
        state.modifiers.rolledBack(startedBeforeRollback, modifierContext());
        startedBeforeRollback.clear();
        notifySimulationRollback(newPendingFrame);
    }

    private final List<com.lowdragmc.entitystudio.core.movement.modifier.MovementModifier> startedBeforeRollback =
            new ArrayList<>(2);

    /**
     * The simulation was corrected — tell everything that was watching.
     *
     * <p>Once per correction, however many ticks are about to be re-run: what a watcher has to do
     * is resynchronise, and telling it fifteen times would have it do that fifteen times.
     *
     * <p>Clears the blackboard and winds the rollback blackboard back, then — when this mover is on
     * a prefab tree — tells every component on it: Unreal's {@code OnPostSimulationRollback}
     * broadcast. A mover held directly by an entity has no tree and no watchers, which is the
     * ordinary server case.
     *
     * <p><b>Not</b> {@link #onSimulationRollback()}, which this class inherits from
     * {@link ESComponent} and deliberately leaves as a no-op. That one means "you were watching a
     * mover that got corrected"; this one means "you are the mover, announce it". Naming them the
     * same made the subtree walk call back into the mover that started it.
     */
    void notifySimulationRollback(int newPendingFrame) {
        rollbackEpoch++;
        // the next round of tag events may be the correction's doing — see MoverEventContext
        rolledBackSinceDispatch = true;
        // what the pieces left each other describes a timeline that has just been thrown away —
        // Unreal invalidates its board here too (KinematicActorSimulation.cpp:144)
        env.blackboard.invalidate(com.lowdragmc.entitystudio.core.movement.MoverBlackboard.InvalidationReason.ROLLBACK);
        // ...and winds the rollback board back to the frame about to be run again — Unreal's
        // order (KinematicActorSimulation.cpp:144-149)
        env.rollbackBlackboard.beginRollback(newPendingFrame);
        // ...inside which its state machine enters the mode the restore put the body in, when that
        // is not the one it was in: out of one, into the other, the change recorded on the frame run
        // again and announced (OnSimulationRollback, MovementModeStateMachine.cpp:539-547)
        activateMode(newPendingFrame);
        env.rollbackBlackboard.endRollback();
        if (owner() != null) {
            owner().rollbackSubtree();
        }
    }

    /**
     * <b>This mover's rollback blackboard</b>, as the rest of the world reads it — Unreal's
     * {@code GetRollbackBlackboardExternal} ({@code MoverComponent.h:599}). Outside a simulation
     * frame it answers with the values of the last frame that finished; see
     * {@link com.lowdragmc.entitystudio.core.movement.RollbackBlackboard}.
     */
    public final com.lowdragmc.entitystudio.core.movement.RollbackBlackboard rollbackBlackboard() {
        return env.rollbackBlackboard;
    }

    /**
     * How many times this mover has been corrected.
     *
     * <p>A counter rather than a callback for the readers that only need to notice: comparing it
     * against a remembered value is how a per-frame consumer detects a correction it was not
     * present for, which a one-shot notification cannot tell it. The same shape
     * {@code AnimationBlueprintComponent.timelineEpoch} already uses, for the same reason.
     */
    @Override
    public int rollbackEpoch() {
        return rollbackEpoch;
    }

    // ---- the tick ----

    /**
     * <b>Pull the input, then simulate.</b> Once per tick, from the tree pump.
     *
     * <p>Pulling is Mover's shape — {@code UMoverComponent} gathers from its
     * {@code InputProducers} inside its own tick — and Epic's comment says why: if producers pushed,
     * the order of "read the keys" and "simulate them" would be whatever order two components
     * happened to tick in. On a prefab tree that is document order, which is not a thing an author
     * thinks about, and getting it backwards costs one tick of latency that nothing reports.
     *
     * <p>It also retires {@code ticksItself()}. That method existed only because an autonomous
     * mover's clock belonged to whatever sampled its input; now the sampling is here, so the clock
     * is here too, for every role.
     *
     * <p><b>Branches on the role, which is what Unreal does.</b>
     * {@code UCharacterMovementComponent::TickComponent} routes a locally-controlled character to
     * {@code ControlledCharacterMove}, a remotely-driven one to {@code ServerAutonomousProxyTick},
     * and a proxy to {@code SimulatedTick} — because "how many times does this run, and driven by
     * what" is a fact about whose copy this is.
     *
     * <p>⚠️ <b>{@code deltaSeconds} is deliberately ignored.</b> A solver that a client replays during
     * prediction has to take the same step every time or the replay disagrees with what it is
     * replaying, so the step is fixed at {@code MoveInput.dt = 1/20} and is not something the pump
     * gets to vary. Which also means a mover must never be given a
     * {@link com.lowdragmc.entitystudio.runtime.prefab.ESComponent#setTickInterval(int) tick interval}:
     * skipping ticks would not slow it down, it would silently delete them from the simulation.
     */
    @Override
    public void updateTick(float deltaSeconds) {
        // settles which mode a fresh mover is in, before anything can be asked to publish it. A
        // MoveState starts at MovementModes.NONE, and "undecided" is not something to tell a client
        modes();
        if (owner() == null) {
            return;
        }
        switch (role) {
            case AUTONOMOUS -> tickPredicted();
            // a proxy is told where its body is; producers on it would be describing a decision
            // somebody else already made, and SimulatedBackend would throw the result away
            case SIMULATED -> tickMovement();
            case AUTHORITY -> {
                if (prediction != null) {
                    // Somebody holding the controls decides how many times this mover runs, not just
                    // what it runs with: a client whose messages arrived in a burst has to be
                    // simulated once for each, or the two ends disagree about how many ticks
                    // happened. Local producers stay out of it — see WalkForwardComponent.
                    prediction.tick(this);
                    // the montage travel those requests run, held to the server's own play of it
                    // (MontageClaims) — before the comparison, so a correction carries a take-back
                    reviewMontageClaims();
                    // and immediately after, while "the move just applied" is still the newest thing
                    // either end knows about. A tick later the client has moved on and the
                    // comparison would be against a moment that has passed.
                    MoveNetwork.correctIfNeeded(this, hostEntity());
                    // a physics character's state goes every frame instead (doc 61 §3.9.4)
                    MoveNetwork.sendFrameState(this, hostEntity());
                } else {
                    gatherAndApply();
                    tickMovement();
                }
            }
        }
    }

    /**
     * A copy that computes its own position: gather, apply, simulate, then tell the server.
     *
     * <p>The order of the last two is the part worth stating. The sequence number a correction will
     * name is minted by {@link ReplayBackend} as it records the frame, so the request cannot be
     * stamped until after the simulation that recorded it — a client that numbered its own would be
     * agreeing with the server only by luck, and {@code ReplayBackend.sequence}'s javadoc records
     * what happened the one time it did.
     */
    private void tickPredicted() {
        dropCorrectionAlreadyAgreedWith();
        applyReceivedScheduled(); // before the correction, whose replay may be the one that places it
        applyPendingCorrection();
        takeFrameStates();
        resimulatePhysicsIfAsked();
        if (rolledBackSinceDispatch) {
            // what the rollback changed is a round of its own, marked as such: the tick about to run
            // is news, and a jump pressed on the tick a correction lands on is not a taken-back one
            dispatchTagChanges();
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
            // nothing recorded, or nothing on this tree produces input — either way there is no
            // request to name and none to send. A predicting copy with no producer is a copy
            // nobody is driving, which is what the server's silence timeout is for.
            return;
        }
        if (uplink == null) {
            uplink = new MoveUplink();
        }
        uplink.send(replay.session(), intent.withSeq(seq), entity, this);
    }

    /** Made on the first predicted tick, because only a predicting client ever has one. */
    @Nullable
    private MoveUplink uplink;

    /**
     * A correction that has arrived and not been applied yet.
     *
     * <p>Held rather than applied where it lands, which is Unreal's arrangement too:
     * {@code ClientAdjustPosition} sets {@code bUpdatePosition} and the rollback happens in
     * {@code ClientUpdatePositionAfterServerUpdate} on the next movement tick. A correction is a
     * teleport plus a replay of every input since, and doing that from a packet handler moves an
     * entity at a moment nothing else in the tick is expecting it to move.
     *
     * <p>Newest wins: two corrections in one tick describe the same divergence, and the older one is
     * about a moment the newer one has already accounted for.
     */
    @Nullable
    private volatile MoveCorrection pendingCorrection;

    /** Called from the network. Applied on this mover's next predicted tick, not here. */
    public void receiveCorrection(MoveCorrection correction) {
        pendingCorrection = correction;
    }

    /**
     * A physics character's state after one of its frames, as the server ran it (doc 61 §3.9.4) — from the network, kept
     * on this mover's next predicted tick for the frames run again.
     */
    public void receiveFrameState(MoveCorrection state) {
        receivedFrameStates.add(state);
        while (receivedFrameStates.size() > ReplayBackend.DEFAULT_HISTORY) {
            receivedFrameStates.poll();
        }
    }

    private final java.util.concurrent.ConcurrentLinkedQueue<MoveCorrection> receivedFrameStates =
            new java.util.concurrent.ConcurrentLinkedQueue<>();
    /** Reused: a frame state decoded on its way into the frame it is the start of. */
    private final MoveSnapshot frameStateSnapshot = new MoveSnapshot();

    /** The server's frame states put into the frames they start: what a run of the physics again starts those from. */
    private void takeFrameStates() {
        MoveCorrection state;
        Entity entity = hostEntity();
        while ((state = receivedFrameStates.poll()) != null) {
            if (entity != null
                    && backend instanceof ReplayBackend replay
                    && target instanceof PhysicsMovementTarget physical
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
     * <b>Drops a correction for a frame this copy already ended where the server did</b> — Unreal's client-side
     * {@code ShouldReconcile}: the predicted state at that frame against the authority's, rolled back only when they
     * differ ({@code MoverNetworkPredictionLiaison.cpp:61-63}), on what the server compares too — the place, the mode
     * and the modifiers ({@link ServerPrediction#correctionFor}).
     *
     * <p>The server judges the claim the client sent, and a claim can be older than this copy's history: a shove the
     * server put on a frame already run arrives late and is replayed into place ({@link #applyReceivedScheduled}), and
     * the claim that went up before it disagrees — so the correction names the place this copy has already reached, and
     * taken it moves nothing and still rolls back. Checked before a late arrival is placed: a correction that stands
     * places it itself, and one dropped here leaves it to the replay.
     */
    private void dropCorrectionAlreadyAgreedWith() {
        MoveCorrection correction = pendingCorrection;
        Entity entity = hostEntity();
        if (correction == null
                || entity == null
                || !(backend instanceof ReplayBackend replay)
                || target instanceof PhysicsMovementTarget) {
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
        if (!correction.into(correctionSnapshot, this, entity) || !endedAlike(own, correctionSnapshot.state())) {
            return;
        }
        pendingCorrection = null;
        // what the server ran by then is in this copy's frame as well
        scheduled.ranThrough(correction.seq());
    }

    /** {@link #dropCorrectionAlreadyAgreedWith}'s comparison: the server's, on two states. */
    private static boolean endedAlike(MoveState own, MoveState server) {
        if (!own.modeId.equals(server.modeId) || MoveBatch.modifiersOf(own) != MoveBatch.modifiersOf(server)) {
            return false;
        }
        double dx, dy, dz;
        if (own.hasMovementBase()
                && server.hasMovementBase()
                && own.movementBaseKind() == server.movementBaseKind()
                && own.movementBaseKey() == server.movementBaseKey()
                && own.movementBasePart() == server.movementBasePart()) {
            dx = own.relativeX() - server.relativeX();
            dy = own.relativeY() - server.relativeY();
            dz = own.relativeZ() - server.relativeZ();
        } else {
            dx = own.locationX() - server.locationX();
            dy = own.locationY() - server.locationY();
            dz = own.locationZ() - server.locationZ();
        }
        return dx * dx + dy * dy + dz * dz <= MoveCorrection.POSITION_TOLERANCE * MoveCorrection.POSITION_TOLERANCE;
    }

    /**
     * Puts this copy back where the server says it was, and re-runs everything since.
     *
     * <p>The visual offset is measured across the whole operation — restore <i>and</i> replay — so
     * what the drawing has to catch up with is the net error, not the intermediate jump backwards.
     * Taking it around the restore alone would tell the renderer to hide a movement that the replay
     * was about to undo anyway.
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
            // the state was written against a shape this side does not share, so there is nothing
            // safe to roll back to. Already logged by MoveStateCodec; this copy keeps predicting
            return;
        }
        // what the server ran by the move it names is in its state — see ScheduledMovementQueue.ranThrough
        scheduled.ranThrough(correction.seq());
        if (target instanceof PhysicsMovementTarget physical) {
            // put in where the physics runs again from, before this frame (doc 61 §3.9)
            long from = replay.correctPhysicsAfter(this, entity, physical, correction.seq(), correctionSnapshot);
            if (from != Long.MIN_VALUE) {
                physical.physics().rewind().requestResimulation(from);
            }
            correctionsApplied++;
            MoveDebug.clientCorrected(correction.seq(), 0, entity, this);
            return;
        }
        if (!replay.correctAfter(this, entity, correction.seq(), correctionSnapshot)) {
            // the move it names has aged out of the ring, so there is nothing to replay onto it.
            // Taking the state anyway is still right — it is newer than anything here — but every
            // input since is lost, which is what a connection that stalled for two seconds costs.
            rollBackTo(correctionSnapshot, entity, correction.seq() + 1);
            com.lowdragmc.entitystudio.EntityStudio.LOGGER.debug(
                    "correction for move {} arrived after its history expired", correction.seq());
        }
        // ⚠️ On the base where this client has it now, before the offset is measured: with nothing to replay (the
        // correction names the newest move, as on a LAN it mostly does) the restore left the body where the SERVER saw
        // the base, and the drawing would jump back by the two ends' disagreement about the base and creep forward
        // again
        based.resolveIn(entity.level());
        state.resolveMovementBase(based);
        carryToBase(entity);
        leftAt(entity);
        noteVisualDisplacement(entity, wasX, wasY, wasZ);
        correctionsApplied++;
        double jumped = Math.sqrt((entity.getX() - wasX) * (entity.getX() - wasX)
                + (entity.getY() - wasY) * (entity.getY() - wasY)
                + (entity.getZ() - wasZ) * (entity.getZ() - wasZ));
        correctionDistance += jumped;
        correctionRise += entity.getY() - wasY;
        MoveDebug.clientCorrected(correction.seq(), jumped, entity, this);
    }

    /**
     * How many corrections this copy has taken, and how far they moved it in total.
     *
     * <p>Diagnostics, and they exist because "the server disagreed" has no other symptom a person can
     * see: a correction that lands every few ticks is a body that visibly stutters, and a correction
     * that never lands is a body the world cannot touch. Neither one throws, logs or fails a test,
     * so until these were counted the only way to tell them apart was to guess.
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
     * Asks every producer on this mover's own tree what it wants, in tree order.
     *
     * <p>The builder is seeded with the body's facing so "forward" means forward, and the
     * orientation policy runs once at the end rather than once per producer — see
     * {@link OrientationPolicy}.
     */
    @Nullable
    protected MoveIntent gatherInput() {
        List<InputProducerComponent> found = producers();
        if (found.isEmpty()) {
            // Nothing to ask, so nothing is built. Worth the branch: this is every mover in the
            // world that nobody steers, and building a request for it would mint a record per
            // mover per tick — at the thousand-entity scale es_bench measures, twenty thousand a
            // second describing an empty request. Null is also the honest answer to "what did the
            // producers ask for" when there are none.
            return null;
        }
        intentBuilder.reset(state.yaw, state.pitch);
        for (int i = 0; i < found.size(); i++) {
            found.get(i).produceInput(nextSeq, intentBuilder);
        }
        if (montageRequested) {
            // once, on this request: the block is an event, and a request that does not carry it
            // means "no change", so the ticks after it say nothing
            intentBuilder.block(MontageMoveIntentBlock.TYPE).copyFrom(montageRequest);
            montageRequest.reset();
            montageRequested = false;
        }
        if (role == MovementRole.AUTONOMOUS) {
            // the warp targets as this client sees the world, for its own run of the tick, its
            // replays of it and the server's run of it alike — Unreal's FMoverMotionWarpingInputs
            snapshotWarpTargets();
        }
        // ⚠️ AFTER the producers rather than instead of them, which is not the same as Unreal's
        // placement and is deliberate: APawn::AddMovementInput is the one funnel every source goes
        // through there, and ours are components with their own bookkeeping — a producer skipped
        // entirely would not clear its frame cache, and the push it was holding would arrive the
        // tick the lock came off. Everything else a producer writes still counts: "cannot walk" is
        // not "cannot look, jump, or be steered by a script".
        //
        // ⚠️⚠️⚠️ AND THIS IS WHAT DECIDES WHAT GOES ON THE WIRE, which is the whole reason it is
        // not redundant with the gate in addInputVector. The request built here is recorded and
        // sent upstream; the server replays it and has no lock of its own to refuse it with. A
        // client that locked its own movement and still asked the server to walk would be corrected
        // every tick, and it would read as a network fault.
        //
        // ⚠️⚠️⚠️ Written into the block rather than through `move`, which ADDS: `move(0, 0)`
        // contributed nothing and left the walk standing, so this was a no-op from the day it was
        // written — found by MoveInputGateTest, because the end-to-end tests all loop back round
        // through MoveIntent.applyTo into addInputVector and pass either way. peekCharacter also
        // returns null on an untouched builder, which is what the old `touched()` guard was for:
        // calling `move` created the block, and an all-zero request applied absolutely cleared a
        // JUMP something had set by hand.
        CharacterIntentBlock asked = intentBuilder.peekCharacter();
        if (asked != null && isMoveInputIgnored()) {
            asked.forward = 0f;
            asked.strafe = 0f;
            // and a velocity is move input too — the same lock, the same reason it has to be taken
            // off the wire rather than only refused locally
            asked.moveInputType = MoveInputType.DIRECTIONAL_INTENT;
            asked.velocity.zero();
        }
        // and what a montage's windows hold the body to — here for the same two reasons: after every producer, and
        // so it is what goes on the wire
        applyMoveWindows();
        // ⚠️ No orientation policy here any more. There was one — "face the travel, or the camera,
        // and remember the last direction" applied to whatever every producer had gathered — and it
        // is Unreal's AMoverExamplesCharacter::ProduceInput, i.e. a PRODUCER's code, sitting in the
        // mover. It is PlayerInputComponent's now, with the two flags that were on the settings.
        return intentBuilder.build(nextSeq++);
    }

    /**
     * Gathers, and pushes the result in — <b>only when something actually asked for it</b>.
     *
     * <p>"Nobody is steering this" and "somebody is steering it and asked for nothing" are different
     * states, and a built request cannot tell them apart: both are zeros. Applying the zeros either
     * way looks harmless and is not, because {@link MoveIntent#applyTo} is <i>absolute</i> — it sets
     * and clears each flag it knows and latches a control rotation. On a mover with no producers
     * that means an empty request every tick, which wipes intent something else pushed in by hand
     * (a command, a test, a knockback that set a flag) and reports a mover as steered when nothing
     * has ever steered it, so an aim offset gets computed against a control yaw of zero.
     *
     * <p>The request is still returned and still numbered when untouched, because a predicting
     * client must keep sending: silence upstream is what tells the server the driver has gone.
     */
    @Nullable
    private MoveIntent gatherAndApply() {
        MoveIntent intent = gatherInput();
        if (intent != null && intentBuilder.touched()) {
            intent.applyTo(this);
        } else if (intent != null && prediction == null && role != MovementRole.AUTONOMOUS) {
            holdTurnOverride();
        }
        // after, and OR-ed: see commandedFlags. A producer is authoritative for the bits it
        // considered, and this is deliberately not one of them.
        pendingFlags |= commandedFlags;
        return intent;
    }

    /** Reused across ticks: one gather per driven mover per tick is not worth allocating for. */
    private final MoveIntentBuilder intentBuilder = new MoveIntentBuilder();

    /**
     * The number the <b>next</b> gather is stamped with, for producers that want to know.
     *
     * <p>Not the number a correction names — {@link ReplayBackend} mints that, and
     * {@link #tickPredicted} restamps the request with it before sending. This one exists so a
     * producer has something monotonic to reason about without inventing its own counter, and so a
     * server-side gather (an AI) has one at all.
     */
    private int nextSeq;

    /**
     * Producers at or below this mover's object, cached against the tree's shape.
     *
     * <p><b>At or below</b>, which is the inverse of how a producer finds its mover
     * ({@code getComponentInParent}) and therefore the same relation seen from the other end. Nested
     * prefabs included.
     *
     * <p>Cached because this runs every tick on every driven mover and the walk is over objects, not
     * components. Invalidated by {@code structureEpoch}, which every path that attaches, detaches or
     * reparents already bumps — including a script or a line of Java adding a producer to a tree
     * that is already running.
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
     * The physics backend's target while it is on, this mover moves the body and the body rides nothing — on the server,
     * and on the client predicting it, which runs its frames again when the physics runs again (doc 61 §3.9); the
     * entity's otherwise. Swapped in place: the same body, so ownership and facing stand.
     */
    private void choosePhysicsTarget(Entity entity) {
        boolean predicting = role == MovementRole.AUTONOMOUS;
        boolean wanted = isPhysicsBackend()
                && ownsTarget
                && !entity.isPassenger()
                && (predicting || !entity.level().isClientSide);
        if (target instanceof PhysicsMovementTarget physical) {
            if (wanted && physical.isFor(entity)) {
                if (predicting && (physicsPrediction == null || !physicsPrediction.isFor(physical))) {
                    predictWith(physical);
                } else if (!predicting && physicsPrediction != null) {
                    physicsPrediction.close();
                    physicsPrediction = null;
                }
                return;
            }
            endPhysics(physical);
            target = new EntityMovementTarget(entity);
        } else if (wanted && target instanceof EntityMovementTarget) {
            PhysicsMovementTarget physical = PhysicsMovementTarget.create(entity);
            if (physical != null) {
                target = physical;
                if (predicting) {
                    predictWith(physical);
                }
            }
        }
    }

    /** The copy predicting a physics character's body — its client's (doc 61 §3.9); null otherwise. */
    @Nullable
    private PhysicsPrediction physicsPrediction;

    private void predictWith(PhysicsMovementTarget physical) {
        if (physicsPrediction != null) {
            physicsPrediction.close();
        }
        physicsPrediction = new PhysicsPrediction(this, physical);
    }

    /** A physics target done with: the client's prediction of it ended, the feet on the blocks, its bodies gone. */
    private void endPhysics(PhysicsMovementTarget physical) {
        if (physicsPrediction != null) {
            physicsPrediction.close();
            physicsPrediction = null;
        }
        if (physical.isFor(physical.entity())) {
            physical.standOnTheGround();
        }
        physical.destroy();
    }

    /** The body as the last steps left it, the shoves since in it: what a physics character's frame starts from. */
    void pullPhysics(PhysicsMovementTarget physical) {
        var character = settings.characterMovement();
        physical.pull(state, character == null || !character.ignoreBaseRotation);
    }

    @Nullable
    ReplayBackend replayBackend() {
        return backend instanceof ReplayBackend replay ? replay : null;
    }

    /**
     * What the server's word asked run again of the physics run now, the corrections just taken among it — before this
     * frame, which starts from where the run ends — the drawing taken across it as a correction's is.
     */
    private void resimulatePhysicsIfAsked() {
        Entity entity = hostEntity();
        if (physicsPrediction == null || entity == null) {
            return;
        }
        double wasX = entity.getX();
        double wasY = entity.getY();
        double wasZ = entity.getZ();
        if (physicsPrediction.resimulateIfAsked()) {
            noteVisualDisplacement(entity, wasX, wasY, wasZ);
        }
    }

    /** Simulate one tick. Called by whichever thing owns this mover, exactly once per tick. */
    public void tickMovement() {
        Entity entity = hostEntity();
        if (entity == null) {
            return; // nothing to move: an editor preview, or a tree with no host
        }
        if (target == null) {
            // Found rather than given: this mover was authored onto a prefab tree and the tree
            // happens to be running on somebody's entity. Whether it may WRITE to that entity or
            // only read it comes from how the prefab was attached — a mount without
            // ESMountFlags.CONTROL says "nothing about the host changes", so wings on a pig observe
            // the pig while the prefab that IS the boss drives it.
            setTarget(new EntityMovementTarget(entity), tree() != null && tree().controlsHost());
            ownershipFollowsMount = true;
        } else if (ownershipFollowsMount) {
            refreshOwnership(entity);
        }
        choosePhysicsTarget(entity);
        adoptProxyRoleIfNotOurs(entity);
        settleInterpolating(entity);
        // ⚠️ Here as well as inside solve(), because a proxy's backend never calls solve at all —
        // it is told where the body is — and a proxy's state still has to say where the body is
        // when anything asks it.
        syncLocationFromWorld();
        // last tick's orientation, kept so the drawing can sweep to this tick's rather than snap to
        // it. Vanilla does the same with yBodyRotO — which covers the yaw and only the yaw, and a
        // body that banks needs all three.
        renderYawO = state.yaw;
        renderPitchO = state.pitch;
        renderRollO = state.roll;
        drawClock++;
        if (role == MovementRole.AUTONOMOUS && MovementHolds.isHeld(entity)) {
            // the world around it has not arrived: held still, nothing predicted or asked — a body in the physics too
            if (target instanceof PhysicsMovementTarget physical) {
                physical.holdStill();
            }
            return;
        }
        double wasX = entity.getX();
        double wasY = entity.getY();
        double wasZ = entity.getZ();
        absorbExternalPush(entity);
        if (target instanceof PhysicsMovementTarget physical) {
            pullPhysics(physical); // doc 61 §3.2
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
        if (supportsBasedMovement && state.hasMovementBase() && (interpolating || simulated)) {
            BasedRiders.track(this, entity.level());
        }
        followDrawnFrame(entity);
        // ⚠️ The warp windows' script events, now that the tick is solved and not before: they are
        // raised from inside the layered move loop, and a handler that plays a montage edits the
        // very list that loop is walking. See WarpEvents. After the backend rather than inside
        // it, so a replay's dozen solves produce one round of events rather than a dozen — which is
        // also why the backend mutes them while it replays.
        if (warpEvents != null) {
            warpEvents.drain();
        }
        if (ownsTarget) {
            ServerPlayerBookkeeping.afterMoved(entity, wasX, wasY, wasZ);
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
        // A mover that ran may have changed anything in its state, and the state that replicates is
        // decided inside the solver — MoveSolver assigns the mode, a mode assigns the contact
        // normal, and neither of them knows what a component is. So this says "look at me" and the
        // schema works out what actually moved; the alternative, a hand-written comparison of the
        // replicated fields, is the duplicate that was there before and grows with every field.
        markStateDirty();
        // the tick's tag changes, once, last — Unreal's FinalizeFrame applies the frame first
        // (MoverComponent.cpp:356-384): a listener reads the settled stance and flags, and a jump it
        // pulses is next tick's rather than cleared a moment ago
        dispatchTagChanges();
    }

    /**
     * <b>The limb swing vanilla draws a driven body's legs from</b> ({@code walkAnimation}), stepped
     * by how far the body came this tick — {@code LivingEntity.calculateEntityAnimation}, run once
     * the move has happened. Vanilla's own calls come before it, in the entity's tick, and read a
     * stride of nothing, which is why {@code LivingEntityMixin} skips them for a driven body.
     *
     * <p>The stride is measured across the body's up (doc 43): a body walking up a wall has come no
     * way at all the world's horizontal way. A flying animal counts its climb too, as in vanilla.
     */
    private void strideVanillaLimbs(Entity entity) {
        if (!(entity instanceof LivingEntity living) || DrivenEntities.drivingMover(entity) != this) {
            return;
        }
        Vector3f came = new Vector3f((float) (entity.getX() - entity.xo), (float) (entity.getY() - entity.yo), (float)
                (entity.getZ() - entity.zo));
        com.lowdragmc.entitystudio.core.movement.MovementUtils.worldToLocal(upDirection(new Vector3f()), came);
        float stride = entity instanceof net.minecraft.world.entity.animal.FlyingAnimal
                ? came.length()
                : (float) Math.sqrt(came.x * came.x + came.z * came.z);
        ((com.lowdragmc.entitystudio.mixin.LivingEntityInvoker) living).entitystudio$updateWalkAnimation(stride);
    }

    /**
     * <b>Whether the world may shove this body.</b> Fireworks, explosions, currents, other entities.
     *
     * <p>On, because a mover nobody has configured should behave like a Minecraft entity — the same
     * default {@link SharedSettings} takes for its speeds. Off is for a body that is <i>not</i> a
     * physical object in the world's sense: a lift, a cutscene rig, a boss that decides for itself
     * where it stands. It is the whole of the switch, deliberately, rather than a scale: "how much
     * is this pushed" already has an owner in vanilla ({@code KNOCKBACK_RESISTANCE} and
     * {@code EXPLOSION_KNOCKBACK_RESISTANCE}, both applied before the push ever reaches us), and a
     * second scale on top of those would be two answers to one question.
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
     * <b>Whether the body is carried again after the level has ticked</b> — Unreal's
     * {@code bSupportsKinematicBasedMovement}, with the same default (on). With it off, a base that moves after the
     * body's own tick (a rigid body, an entity that ticks later) leaves the body a tick behind it, and On Based Movement
     * Applied is never raised. The carry at the start of each tick still happens. Turn it off for a crowd of bodies that
     * never stand on anything that moves.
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
     * <b>What the body is to the level's rigid bodies</b> ({@link RigidBodyInteraction}): walls to it, as to Unreal's Mover
     * (the default); pushed by its body's shape, as by a vanilla entity; or the body a rigid body itself — the physics
     * backend, Unreal's ChaosMover (doc 61), driven by its modes through a {@link PhysicsMovementTarget}, its client
     * predicting it and running its frames again with the physics where the server disagrees ({@link PhysicsPrediction}).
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

    /** Whether the body is a rigid body the physics moves now: the backend on, and not kept off it (a seat). */
    public boolean movesInThePhysics() {
        return target instanceof PhysicsMovementTarget;
    }

    /**
     * What {@code deltaMovement} held when this mover last finished with it — blocks per tick.
     *
     * <p>Not state and not replicated: it is a record of what <i>we</i> wrote, used to tell our own
     * writes from everybody else's, and a copy restored by a rollback would be a record of a tick
     * that no longer happened.
     */
    private final Vector3f ourLastVelocity = new Vector3f();

    private boolean haveWrittenVelocity;

    /**
     * Below this, a difference is noise rather than a shove. Blocks per tick.
     *
     * <p>{@code LivingEntity.aiStep} zeroes any component of {@code deltaMovement} under 0.003 —
     * "cull the last millimetre" — which shows up here as a difference we did not make. Its largest
     * possible magnitude is 0.003√3 ≈ 0.0052, so this sits just above it. Everything real is orders
     * of magnitude larger: the gentlest thing on the list is a water current at about 0.014.
     */
    private static final float PUSH_EPSILON = 0.006f;

    /**
     * <b>Anything that wrote {@code deltaMovement} since our last tick was pushing this body.</b>
     *
     * <p>{@code EntityMovementTarget.sweep} assigns {@code deltaMovement} from the mover's own
     * velocity every single tick, so a shove written from outside is overwritten before it can
     * displace anything. That is not a knockback bug; it is every push in the game:
     *
     * <ul>
     *   <li>{@code LivingEntity.knockback} — measured, before any of this existed: the identical
     *       hit moved an ordinary pig 6.61 blocks and a driven one <b>0.00</b></li>
     *   <li>{@code FireworkRocketEntity} boosting an elytra</li>
     *   <li>{@code Explosion}, and {@code Entity.push} — one entity shoving another</li>
     *   <li>{@code updateFluidHeightAndDoFluidPushing} — water and lava currents</li>
     *   <li>{@code onInsideBubbleColumn} / {@code onAboveBubbleCol}</li>
     *   <li>honey, slime, beds, pumpkins — every block that bounces or grabs</li>
     * </ul>
     *
     * <p><b>The difference is the push, whether the source assigned or added.</b> Somebody who added
     * {@code Z} leaves a difference of {@code Z}; somebody who assigned {@code X} over the {@code Y}
     * we left leaves {@code X − Y}, and adding that to our velocity of {@code Y × 20} gives
     * {@code X × 20} — which is what they asked for. One rule covers both, which is why this
     * replaces the hand-written bridge that knockback used to need.
     *
     * <p><b>It becomes a layered move rather than going into the velocity</b>, for the reason the
     * whole layered-move mechanism exists: a replayed tick is reproduced from a snapshot, a
     * {@code MoveInput} and the world, and a velocity written in from the side is in none of them.
     * Additive and one tick long — a push adds to whatever the mode decided, and it is an event
     * rather than a force applied over time.
     *
     * <h2>⭐ Whose shove it is: one rule, by where it is written (doc 54 §9, §11)</h2>
     *
     * <p>What is written <b>inside the body's own move</b> — the blocks it stands in and lands on, a bubble column, a
     * slime block, a mod's block alike — is part of the frame: {@code EntityMixin} hands it over where vanilla writes
     * it ({@link #absorbWorldPush}), every copy that runs the solver takes it, and a replay of the frame takes it again.
     * <b>Everything written between two of the body's ticks</b> — another body walking into it ({@code Entity.push}),
     * a blow ({@code LivingEntity.knockback}), a blast, a rocket, a current ({@code baseTick}), a trident, whatever a
     * mod adds — is outside its simulation, and, on the client steering the body, so is the server's own velocity
     * echoed back on every hurt ({@code ServerEntity.sendChanges}'s {@code hurtMarked} branch sends it to the player it
     * belongs to). The copy that has the world as it is, other bodies included, is the server's. So:
     *
     * <ul>
     *   <li><b>The server</b> takes it. For a body a client is driving ({@link #isDrivenByAClient}) it is put on the
     *       soonest frame that client has not run and the client is told — Unreal's {@code Schedule Layered Move
     *       (Authority)}, see {@link #scheduleForTheDriver} — so both ends run it on the same frame and neither is
     *       corrected. Any other body takes it next tick.</li>
     *   <li><b>The client steering the body</b> ({@link MovementRole#AUTONOMOUS}) takes none of it. It draws every
     *       other body a tenth of a second late ({@code ProxyTimeline}), so a shove it worked out from where it saw
     *       the boss is a shove the server, which has the boss where it is, did not make. ⚠️ Measured before this
     *       rule: four in five of a boss fight's corrections were the two ends shoving the player against two
     *       different bosses (doc 54 §6). What it could have worked out for itself — a current, its own riptide —
     *       reaches it three frames later this way, and on the same frame as on the server: the price of one
     *       rule for everything vanilla and every mod writes there, chosen over making exceptions (the user's ruling,
     *       2026-10-25, doc 54 §11). A shove that has to land at once belongs in the simulation itself, as a mode or a
     *       layered move, the way gliding and levitation do.</li>
     *   <li><b>A proxy</b> runs no solver ({@link #mayAbsorbPushes}): it is drawn from the server's frames, which
     *       write its {@code deltaMovement} every tick, and it would read every one of them as a push.</li>
     *   <li>A mover merely <b>watching</b> a host — wings on a pig — must not decide the pig was shoved. It does not
     *       need its own check: {@link #adoptProxyRoleIfNotOurs}, one line above the call site, has already demoted
     *       any mover that does not own what it is attached to. ⚠️ There <i>was</i> an {@code ownsTarget} term here as
     *       well and mutation testing found it dead — neither half could be removed without the other still passing
     *       every test, which is the shape of one condition written twice.</li>
     * </ul>
     *
     * <h2>⚠️ The steering client used to take all of it, and before that none</h2>
     *
     * <p>None was the bubble-column bug: a column is the same block, on the same tick, running the same vanilla method
     * on both ends, and refusing it made the client wrong on purpose — <b>58 blocks of correction in 60 ticks</b>, the
     * player sinking while the server rose. The cure taken was "a copy that simulates takes every shove", on the
     * reasoning that a push the server decides is written by server code and a client-side difference cannot see it.
     * That reasoning was wrong twice over — {@code Entity.push} runs on the client, from the client's late copy of the
     * other body, and the hurt echo reaches the client's own player — and the cure that holds is the split above: what
     * the body's own move meets on every copy that simulates, everything else on the server. ⚠️ The current and the
     * riptide were made exceptions once, worked out by the steering client too, and the current's exception is what a
     * replay lost: it was put on the body between frames, where nothing a replay re-runs carries it.
     *
     * <p>Which leaves one real obligation on the suppression: every vanilla write to {@code deltaMovement} that we have
     * <b>reimplemented</b> must actually be suppressed, or the server will take it for a shove. That is what
     * {@code PlayerMixin} and {@code LocalPlayerMixin} are for, and it is why they use the same predicate this does.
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
         * ⚠️⚠️⚠️ A velocity that has been CLEARED is not a shove, and reading it as one is how a
         * driven body came to walk at half speed.
         *
         * Measured on a player walking forward on flat ground with nothing within five blocks:
         * "we left 0.000,-0.000,0.078 and found 0.000,0.000,0.000", every single tick. Something in
         * vanilla's own per-tick handling zeroes what we wrote — so the difference below is exactly
         * MINUS our own walk, and this turned that into an additive layered move that cancelled it.
         * The result was a body oscillating between 1.567 and 2.750 blocks/s against a walk speed
         * of 4.317, on both ends and out of phase, which the server then corrected the owner for
         * about seven times a second. With this guard: a flat 4.317 every tick and no corrections
         * at all.
         *
         * A shove leaves motion behind. "Everything we asked for is gone" is the signature of
         * somebody else's bookkeeping, not of being hit, and the one interpretation it can never
         * deserve is "you were hit backwards at exactly your own speed".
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
        if (target instanceof PhysicsMovementTarget physical) {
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
        var push = com.lowdragmc.entitystudio.core.movement.layered.LinearVelocityMove.push(
                new Vector3f(dx * 20f, dy * 20f, dz * 20f),
                0f,
                com.lowdragmc.entitystudio.core.movement.layered.MoveMixMode.ADDITIVE_VELOCITY);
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
            queueLayeredMove(push);
        }
    }

    /**
     * <b>Puts a shove the server decided on onto the soonest frame the client steering this body has not run</b>, and
     * tells that client — Unreal's {@code Schedule Layered Move (Authority)} ({@code ChaosMoverBlueprintLibrary.h:73-86}):
     * both ends run it on that frame, so the client is not corrected for a shove it could not have seen coming.
     *
     * <p>⚠️ <b>Which frame is ours, not Unreal's.</b> Unreal puts an authority's event a fixed
     * {@code EventSchedulingMinDelaySeconds} ahead, 0.3 by default ({@code ChaosMoverBackend.cpp:459-487}), because
     * its proxies resimulate on the same frames and every client's round trip has to fit inside it. Ours are drawn
     * from the server's frames and simulate nothing, so only the steering client has to be in time, and its own round
     * trip is the whole of the wait: a shove lands about as late as vanilla's own knockback packet would have, three
     * frames in single player rather than six — bounded as {@link #soonestFrameItsDriverHasNotRun} says, while the
     * scheduling a script asks for still waits Unreal's {@link #eventSchedulingMinDelay}.
     *
     * <p>⚠️ <b>A client that has gone quiet is still the one steering.</b> This copy runs the body only on that client's
     * frames, and stands on the last of them while it is silent ({@link ServerPrediction#tick}), so the shove waits for
     * them with everything else scheduled there. Taken here at once instead, it moved this copy alone: a client that
     * stalled for half a second as the boss came up was never told of her shove and was corrected two blocks when it
     * spoke again (doc 54 §14). On resuming the client reads what came before it runs a tick, so the shove is on time.
     *
     * <p>⚠️⚠️ <b>One shove a silence.</b> Standing still, the body is felt from rest every tick — a body pushing into it
     * pushes again, a second blow knocks back from nothing — and all of it would land on the same frame, summed: a
     * launch nobody dealt. The first is kept and the rest are the same shove felt again, the way a stalled vanilla client
     * takes only the last velocity it was sent (review, doc 54 §14.1).
     *
     * @return the frame, or {@link #NO_FRAME_YET} when there is nobody to agree with — no client driving it, no frame
     *         run yet, or a full queue — and the shove is this copy's alone, next tick
     */
    private int scheduleForTheDriver(com.lowdragmc.entitystudio.core.movement.layered.LayeredMove push) {
        if (!isDrivenByAClient()
                || lastSimFrame == NO_FRAME_YET
                || !(hostEntity() instanceof net.minecraft.server.level.ServerPlayer driver)) {
            return NO_FRAME_YET;
        }
        // a silence is known by the frame the body stands on through it
        boolean silent = prediction.isStopped();
        if (silent && silentShoveFrame != NO_FRAME_YET && silentShoveOn == prediction.lastAppliedSeq()) {
            return silentShoveFrame;
        }
        int frame = soonestFrameItsDriverHasNotRun(driver);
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
     * The soonest of this body's frames that the client steering it can still run on time if it is told now.
     *
     * <p>Counted from the newest request it has sent, which is the frame it had run when it last said anything: it
     * runs one frame for every tick this takes to reach it — a round trip, since that request was sent half of one
     * ago — and, since it reads this only at the start of a tick, it may have sent one more on the way and run another
     * before it does. Three frames past what it last sent in single player (two left a big knockback replayed a frame
     * late now and then, doc 54 §14). Never sooner than the next frame this copy runs. One that arrives late anyway is
     * put in its place by a replay ({@link #applyReceivedScheduled}) — still not a correction.
     *
     * <p>⚠️ <b>Never more than twice as late as Unreal would put it</b> — {@link #eventSchedulingMinDelay} past the newest
     * of the client's frames this copy holds: the ones taken to run this tick and, of the requests waiting
     * ({@link ServerPrediction#backlog}), as many again — moves that arrived rather than numbers that were said. Both
     * numbers it is counted from are the client's to say: the round trip is its answer to the keep-alive, and the newest
     * request is whatever number it last sent. A client that said a request a thousand frames on, answered the keep-alive
     * late, or sent its whole buffer of moves ahead would otherwise have every blow it was dealt put where it never
     * arrives, or seconds on.
     *
     * <p>⚠️⚠️ Not past the frame this copy last ran: the requests waiting are frames the client has already run — two of
     * them as the server aims, six to ten after a stall — and so are the ones this tick took off the queue before the
     * shove was felt. Unreal's own count starts from a buffer its time dilation holds at two. Counted from the frame run,
     * the bound fell on frames the client was past and every blow then landed late (doc 54 §14).
     */
    private int soonestFrameItsDriverHasNotRun(net.minecraft.server.level.ServerPlayer driver) {
        int heard = prediction.newestHeard();
        int from = heard == ServerPrediction.NONE_HEARD ? lastSimFrame : Math.max(lastSimFrame, heard);
        int roundTrip = (int) Math.ceil(Math.max(0, driver.connection.latency()) / 50.0);
        long held = (long) Math.max(lastSimFrame, prediction.lastAppliedSeq())
                + Math.min(prediction.backlog(), schedulingDelayFrames());
        return (int) Math.min((long) from + roundTrip + 3, held + schedulingDelayFrames());
    }

    /**
     * <b>A shove the body's own move met</b> — handed over by {@code EntityMixin} where vanilla writes it inside
     * {@code Entity.move}, the one place it can be told apart from everything else: what the blocks it stands in do
     * ({@code checkInsideBlocks}) and what the block it lands on does ({@code EntityMovementTarget.landOn}).
     *
     * <p>The same channel as {@link #absorbExternalPush} — an additive, one-tick layered move — for the same reason: a
     * replayed tick is reproduced from a snapshot, a {@code MoveInput} and the world, and a velocity written in from
     * the side is in none of them.
     *
     * <p>⭐ <b>Taken by every copy that simulates, the client steering the body included</b>: it is met during the
     * frame's own move, so the same frame meets it on both ends and again on a replay — what prediction <i>is</i>.
     * Everything written between ticks is the server's ({@link #absorbExternalPush}). Counted as this body's own
     * velocity from here on, so the difference read at the next tick does not take it for a second, foreign shove —
     * which matters only for a move vanilla makes between ticks itself (a riptide's lift).
     *
     * <p>Gated the same way: {@link #pushedByTheWorld} is the author's switch, and a copy that does not run the solver
     * is told the answer rather than working one out.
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
        queueLayeredMove(com.lowdragmc.entitystudio.core.movement.layered.LinearVelocityMove.push(
                new Vector3f((float) push.x * 20f, (float) push.y * 20f, (float) push.z * 20f),
                0f,
                com.lowdragmc.entitystudio.core.movement.layered.MoveMixMode.ADDITIVE_VELOCITY));
    }

    /**
     * Whether this copy may turn a write it did not make into a layered move.
     *
     * <p>One method rather than the same two terms in both absorbers, and that is not tidiness: the
     * two channels see different <i>moments</i> — between ticks, and inside {@code Entity.move} — but
     * there is only one question about who is allowed to conclude anything, and a copy that answered
     * it differently in the two places would absorb a bubble column while refusing a firework.
     * It also means the condition has one test rather than one tested and one copied.
     */
    private boolean mayAbsorbPushes() {
        return pushedByTheWorld && role.simulates();
    }

    /**
     * ⭐⭐⭐ <b>Whether what we are looking at is our own velocity being damped rather than a shove.</b>
     *
     * <p>This is the difference between {@link #absorbExternalPush} working and it cancelling the
     * walk, and the distinction is geometric: <b>vanilla's own per-tick handling only ever scales
     * our velocity down along the direction it already had</b> — friction, drag, the slowdown on
     * soul sand — while <b>a shove adds a component</b>. A firework, an explosion, a current, one
     * entity walking into another: every one of them either changes the direction or makes it
     * bigger. None of them can be written as {@code k × ours} with {@code k} in 0..1.
     *
     * <p>⚠️⚠️⚠️ Measured, because the old code had no such test and read damping as a shove. A
     * player walking forward on flat ground with nothing within five blocks: the server left
     * {@code 0.200} and found {@code 0.100} the next tick, the client left {@code 0.078} and found
     * {@code 0.000}. So every tick this manufactured an additive layered move of "minus half your
     * own walk" and the mode spent the next tick climbing back — a body oscillating between 1.567
     * and 2.750 against a walk speed of 4.317, <b>on both ends and out of phase</b>, which the
     * server corrected the owner for about seven times a second. Every one of those corrections is
     * the player's body being pulled. With this test: a flat 4.317, and no corrections at all.
     *
     * <p>⚠️ The tolerance is on the <i>perpendicular</i> part, not on the length. A shove directly
     * along the direction of travel is the one case that looks most like damping, so it is judged
     * by {@code k} alone: anything that makes the body faster, or sends it backwards, is a shove.
     */
    private boolean isOurOwnVelocityDecaying(Vec3 now) {
        // ⚠️⚠️⚠️ The two axes are judged SEPARATELY, and mixing them was a regression of its own.
        // Judged as one 3-D vector, "sped up along the direction we were already going" reads as a
        // shove — which is exactly what gravity does to a body on its way DOWN and not on its way
        // up. A knock-up therefore had its fall absorbed and its rise ignored, and the arc a
        // watcher drew went back to stuttering. Reported as "猪的上升下降又有卡顿感了".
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
     * A backend has just replayed this mover outside {@link #tickMovement} — a correction, or a
     * scheduled effect that arrived for a frame already run.
     *
     * <p>⚠️ The body's velocity is now the replay's, and the replay is this mover's own simulation,
     * so it is what the next tick compares against. Left at what the tick before the replay wrote,
     * the next {@link #absorbExternalPush} reads the difference the replay made as a shove from
     * outside and applies it a second time, as an additive move the server never made.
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
     * The half of {@link MovementMode#clearsFallDistance} that is allowed to touch the world.
     *
     * <p>Fall distance is the entity's, written by {@code Entity.move} — the one piece of vanilla
     * this project deliberately keeps — so a mode cannot clear it without reaching out of the pure
     * half of the tick. It states the property instead and this reads it, once, after the
     * simulation. Vanilla does the same work in three unrelated places: {@code resetFallDistance()}
     * in {@code handleOnClimbable}, another in {@code Player.travel}'s flight branch, and
     * {@code checkSlowFallDistance()} at the top of the elytra branch.
     *
     * <p><b>Only for a body this mover owns.</b> A prefab mounted on a pig to watch it must not
     * decide whether the pig takes fall damage.
     *
     * <p>Idempotent, which is what makes it safe under replay: a correction re-runs these ticks and
     * clearing an already-cleared counter costs nothing. Reaching for the sliding-down-a-ladder case
     * without it is the bug — thirty blocks of ladder is thirty blocks of fall damage on the step
     * off the bottom.
     */
    private void clearFallDistanceIfTheModeSaysSo(Entity entity) {
        MovementMode mode = modes().get(state.modeId);
        if (mode != null && mode.clearsFallDistance(state)) {
            entity.resetFallDistance();
        }
    }

    /**
     * A mover that does not decide where its body is, is a proxy — whatever it thought it was.
     *
     * <p>{@link MovementRole#AUTHORITY} is the default because it is right for the overwhelming
     * majority of movers, which are on a server and own what they move. There are two ways for that
     * default to be wrong, and they are the same wrongness:
     *
     * <ul>
     *   <li><b>It is on a client.</b> The position belongs to the server, and running the full
     *       solver against it means fighting the interpolation that is already applying the server's
     *       answer.</li>
     *   <li><b>It does not own its target.</b> A {@code character_movement} authored onto a prefab
     *       and mounted on a pig gets the pig as its host — deliberately, so an animation graph on
     *       that prefab can read a real velocity — but the pig is already being moved by its own AI.
     *       This one bites on the <i>server</i>, where the default would otherwise be taken
     *       literally and two authorities would push one body.</li>
     * </ul>
     *
     * <p>Both mean "this copy reports, it does not decide", which is what {@link
     * MovementRole#SIMULATED} already says — so it is one rule rather than two guards, and the
     * backend that goes with it already knows how to read a body instead of moving one.
     *
     * <p>The choke point is here rather than at each construction site because there is more than one
     * of those, and the prefab-tree one has nobody to assign it anything. ({@code StudioBody} answers
     * {@link MovementRole#unclaimed} for a body that has no mover yet.)
     */
    private void adoptProxyRoleIfNotOurs(Entity entity) {
        if (role == MovementRole.AUTHORITY && (entity.level().isClientSide || !ownsTarget)) {
            setRole(MovementRole.SIMULATED);
            setBackend(SimulatedBackend.INSTANCE);
            warnIfVelocityIsNotBroadcast(entity);
        }
    }

    /**
     * <b>Nine vanilla entity types have their velocity withheld, and a mover watching one of them
     * reads zero.</b>
     *
     * <p>{@code EntityType.defaultTrackDeltasSupplier()} excludes {@code PLAYER}, {@code WITHER},
     * {@code BAT}, both item frames, {@code PAINTING}, {@code LEASH_KNOT}, {@code END_CRYSTAL} and
     * {@code LLAMA_SPIT}. A mover that only watches its host ({@code SimulatedBackend.observe}) takes
     * the velocity from {@code getDeltaMovement}, which for those is whatever this client last
     * computed locally — nothing. So the mover reports a stationary entity and the animation graph
     * blends an idle over a body that is moving. A mover that drives its body is told its velocity
     * on its own channel, so this is only about the watching kind.
     *
     * <p><b>{@code PLAYER} is no longer one of them</b> — {@code ESPlayerVelocity} turns its
     * broadcast on at setup. The other eight are left alone, so this still fires for a mover watching
     * a wither or a bat, and it still fires once rather than being silent: a velocity of zero looks
     * exactly like standing still.
     */
    private void warnIfVelocityIsNotBroadcast(Entity entity) {
        if (!entity.level().isClientSide || ownsTarget || entity.getType().trackDeltas()) {
            return;
        }
        com.lowdragmc.entitystudio.EntityStudio.LOGGER.warn(
                "[es] a mover is watching a {} — vanilla "
                        + "does not broadcast that type's velocity, so this copy will read zero and "
                        + "anything blending on speed will see it standing still",
                net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType()));
    }

    /**
     * Settles whether this copy draws its body from the server's frames ({@link #interpolating}):
     * a proxy of a body this mover drives — which is a client's copy of a body somebody else moves,
     * since a server's proxy is always one that only watches its host ({@link #refreshOwnership}).
     * Once a tick, before anything reads the state.
     *
     * <p>⚠️ What was said before it started is in {@link #state} — the snapshot of a mover whose
     * control just went to somebody else, or one that has just been handed its body — and that is
     * what the next difference applies on top of, so it is where {@link #received} starts. Nothing
     * is filed under a frame until the server says something: until then the body is left where it
     * is, rather than drawn at a frame it was never at.
     *
     * <p>⚠️⚠️ <b>With where the body stands</b>, taken from the entity first. A fresh mover's state
     * is at the origin until its first tick reads the world, and the server sends a location only
     * when it changes: a tree built on this side alone (a reload) or late (a prefab that took a
     * retry to read) was told only the differences since, so the first of them — a turn, a mode —
     * filed the origin, and the body was drawn there, into a chunk this client had not loaded,
     * where nothing ticks it again (review, 2026-10-25).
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
     * <b>Draws a client's copy of a body somebody else moves as the server had it at this tick's
     * frame of the timeline</b> ({@code ProxyTimeline}) — Unreal's interpolated simulated proxy
     * ({@code TFixedInterpolateService::FinalizeFrame}, {@code NetworkPredictionService_Interpolate.inl:194-275}),
     * which Mover itself recommends for every body this client does not steer: "Characters controlled
     * by other players are typically poor candidates for forward prediction … Consider using
     * Interpolated mode" ({@code Mover/README.md:203}).
     *
     * <p>Nothing is guessed. The state, the position and the velocity are all one frame's, the frame
     * the server said them at; the timeline holds when it runs out of frames rather than carrying the
     * body on past what was said, and between two ticks the drawing lerps from one frame to the next
     * as it does for anything vanilla draws. A body the server put more than
     * {@link #TELEPORT_BLOCKS} from where it was is drawn there rather than slid there.
     */
    void presentReplicated(Entity entity) {
        com.lowdragmc.entitystudio.runtime.entity.ProxyTimeline timeline =
                com.lowdragmc.entitystudio.runtime.entity.ESLevelRuntime.timelineOf(entity.level());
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
            // ⭐ On the base as THIS client draws it, not where the server saw it: the two are a round trip and an
            // interpolation apart, and a rider placed by the server's capture slides about on the deck it is drawn on
            // — which Unreal's does (doc 58, UE §7 #26). A base this client cannot find leaves it where the server's
            // capture puts it
            if (held != null && state.isOnMovementBase(held) && held.isValidBase()) {
                state.rebindMovementBase(held);
            } else {
                based.resolveIn(entity.level());
                state.resolveMovementBase(based);
            }
            state.catchUpWithMovementBase(); // in the air off it too: drawn off the deck as this client has it
        }
        if (entity.isPassenger()) {
            // a passenger is where its vehicle seats it, and the vehicle is drawn by vanilla's own
            // interpolation, not by this timeline: the frame's position would put the rider ahead of
            // the seat it is drawn in. The state is the frame's all the same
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
        if (dx * dx + dy * dy + dz * dz > TELEPORT_BLOCKS * TELEPORT_BLOCKS) {
            entity.setOldPosAndRot();
            renderYawO = state.yaw;
            renderPitchO = state.pitch;
            renderRollO = state.roll;
            drawnAngularVelocityFrom.set(state.angularVelocityDegrees);
        }
    }

    /**
     * Unreal's {@code TeleportThreshold} for an interpolated body, 500 cm
     * ({@code MoverDataModelTypes.cpp:289-293}): two frames further apart than this are a teleport,
     * drawn at the second rather than lerped across.
     */
    static final double TELEPORT_BLOCKS = 5.0;

    /** The newest frame the server has said anything about this body at, or {@code Long.MIN_VALUE}. Tests and the debugger. */
    public long newestReplicatedFrame() {
        return replicated.newestFrame();
    }

    /** Whether this copy draws its body from the server's frames — see {@link #presentReplicated}. */
    public boolean isInterpolating() {
        return interpolating;
    }

    // ---- where a watched body is looking (client only) ----
    //
    // Vanilla's look angles, which vanilla sends and nothing of ours does: eased over the steps the
    // packet asks for, as LivingEntity.lerpTo does with them. The body itself is not here — it is
    // drawn from the server's frames (presentReplicated).

    private float lerpYRot;
    private float lerpXRot;
    private int lerpSteps;

    // ---- the drawn body catching up with the simulated one (client only) ----
    //
    // These were fields on StudioEntity, which meant smoothing a corrected body was something one
    // entity class could do. It is a movement concern: it exists because a mover's answer and the
    // server's answer differ, and it is spent by the mover's own clock.

    /** How far behind its own simulation the <b>drawn</b> body is, and shrinking. */
    private double offsetX, offsetY, offsetZ;

    private double prevOffsetX, prevOffsetY, prevOffsetZ;

    /** Fraction of the offset that survives a tick. 0.7 spends about 90% of it in seven ticks. */
    private static final double OFFSET_DECAY = 0.7;
    /** Beyond this a correction is a teleport, and pretending otherwise is a body sliding across a room. */
    private static final double MAX_OFFSET = 2.0;

    /**
     * Says whose copy this is and installs the driver that role implies.
     *
     * <p>Separate from {@link #setRole} because that one is deliberately just the fact — a test that
     * wants a replay backend on an authoritative mover should be able to say so. This is the pairing
     * gameplay wants, and a fresh {@link ReplayBackend} each time a copy becomes autonomous: its
     * history describes a possession that has ended, and a correction naming a move from the previous
     * one would restore a state belonging to a different session.
     */
    public void assumeRole(MovementRole role) {
        if (this.role == role) {
            return;
        }
        if (this.role == MovementRole.AUTONOMOUS) {
            // it has been refusing broadcasts while it predicted; anything the server decided in
            // that time was skipped, and a change-driven channel will not say it again
            requestFullState();
            // and drop anything still in flight about the session that just ended: a correction
            // names a move in the old numbering, and a fresh ReplayBackend starts again at zero, so
            // it would resolve against a frame belonging to a different session
            pendingCorrection = null;
            receivedFrameStates.clear();
            if (uplink != null) {
                uplink.forget();
            }
            // and what it had queued for a frame of its own prediction that it will not now run
            ownEffects.clear();
            // and what was scheduled for this session's frames: a server's are the server's to run
            // now, and this copy's own were for a prediction that has ended — kept, they ran in the
            // next session at frames that meant something else there
            receivedScheduled.clear();
            scheduled.clear();
            // and the two things a driver leaves behind. The control rotation is latched while
            // something is steering, so that an aim offset can be the difference between where the
            // body faces and where the driver looks; left latched, this mover reports an ex-driver's
            // last look direction for the rest of its life and the documented fallback — the body's
            // own facing — becomes unreachable. The symptom is an upper body twisted toward wherever
            // somebody was standing minutes ago. (The orientation memory has the same fault in the
            // other angle, and PlayerInputComponent forgets it when its body stops being steered.)
            clearControlRotation();
        }
        setRole(role);
        if (role == MovementRole.AUTONOMOUS) {
            // the look a watcher was easing toward is a round trip old and this copy now steers it;
            // left armed, it would turn the head back toward it on the next tick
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
     * <b>What vanilla's position packet is still good for here: where the body is looking.</b>
     *
     * <p>The position is not taken, by anybody. A copy that steers the body has computed its own
     * this tick, and the server's is a round trip behind with no sequence on it — its corrections
     * arrive on their own channel, naming the move they refer to. A copy that watches the body
     * draws it from the server's frames ({@link #presentReplicated}): vanilla's packet leaves before
     * the entity ticks, every second or third tick, so it is a frame older than everything else the
     * server says about the body and cannot be put on the timeline beside it.
     *
     * <p>The look angles are vanilla's alone — nothing of ours carries where a body looks — so a
     * watching copy eases toward them over the packet's steps, as {@code LivingEntity.lerpTo} does.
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
        entity.setYRot(entity.getYRot() + net.minecraft.util.Mth.wrapDegrees(lerpYRot - entity.getYRot()) / lerpSteps);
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
     * Records that something moved this body without it moving itself, so the render can lag behind
     * and catch up rather than jumping.
     *
     * <p>Unreal does exactly this and the detail worth copying is <i>which</i> thing moves:
     * {@code SmoothClientPosition_UpdateVisuals} sets {@code Mesh->SetRelativeLocation}, leaving the
     * capsule where the correction put it. Smoothing the simulation instead is the mistake that makes
     * a character walk through walls it has already been corrected out of.
     *
     * @param fromX where it was standing a moment ago, before the correction
     */
    public void noteVisualDisplacement(Entity entity, double fromX, double fromY, double fromZ) {
        double dx = offsetX + (fromX - entity.getX());
        double dy = offsetY + (fromY - entity.getY());
        double dz = offsetZ + (fromZ - entity.getZ());
        if (dx * dx + dy * dy + dz * dz > MAX_OFFSET * MAX_OFFSET) {
            // too far to be a correction — a teleport, a respawn, a dimension change. Smoothing it
            // would draw the body sliding across the intervening ground
            offsetX = offsetY = offsetZ = 0;
            prevOffsetX = prevOffsetY = prevOffsetZ = 0;
            return;
        }
        offsetX = dx;
        offsetY = dy;
        offsetZ = dz;
        // ⚠️ the offset the frame lerps FROM moves with it: the drawn body is
        // lerp(p, old, now) + lerp(p, prevOffset, offset), and the old position is about to become
        // this one — so what it was drawn lerping from goes into prevOffset. Without this, a correction
        // taken between ticks (a packet lands before the frame's tick, most frames at a high frame
        // rate) moved the drawn body by (1 − p)·(here − old) in one frame: the rest of the tick's
        // motion at once, even when the correction itself was nothing (G3c obstacle course review H1)
        prevOffsetX += entity.xo - entity.getX();
        prevOffsetY += entity.yo - entity.getY();
        prevOffsetZ += entity.zo - entity.getZ();
        // and stop the renderer interpolating across the move as well. It lerps from the position
        // captured at the start of this tick to wherever the body is now, which spans the whole
        // correction — so without this the drawn body travels the jump AND carries the offset that
        // exists to hide it, arriving at roughly twice the error in the wrong direction. Vanilla's
        // own Entity.moveTo pairs every discontinuous reposition with exactly this call.
        entity.setOldPosAndRot();
    }

    /**
     * Turns the outstanding offset with the base the body stands on: it is a displacement on the deck, and left
     * pointing where it pointed it would draw the body sliding across the deck as the deck turns (Unreal turns its
     * smoothing state with the base, {@code BasedMovementUtils.cpp}).
     */
    private void rotateVisualOffset(org.joml.Quaterniond turn) {
        if (offsetX == 0 && offsetY == 0 && offsetZ == 0 && prevOffsetX == 0 && prevOffsetY == 0 && prevOffsetZ == 0) {
            return;
        }
        org.joml.Vector3d turned = turn.transform(offsetX, offsetY, offsetZ, basePosition);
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
                net.minecraft.util.Mth.lerp(partialTicks, prevOffsetX, offsetX),
                net.minecraft.util.Mth.lerp(partialTicks, prevOffsetY, offsetY),
                net.minecraft.util.Mth.lerp(partialTicks, prevOffsetZ, offsetZ));
    }

    // ---- the pieces a backend composes ----
    //
    // Package-visible rather than public: they are the inside of a tick, and the order they run in
    // is a backend's business, not a caller's. Split apart because replay needs them separately —
    // it hands back a recorded input instead of taking a fresh one, and it runs the pair many times
    // for one real tick.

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
        env.resimulating = resimulating;
        sampleWarping(entity);
    }

    // ---- motion warping (doc 34): what the montage move warps toward, read before each solve ----

    /** What the warp asks of user code, as events a script hears; made when first asked for. */
    @Nullable
    private transient com.lowdragmc.entitystudio.runtime.warp.WarpEvents warpEvents;

    /** This mover's warp events — see {@link com.lowdragmc.entitystudio.runtime.warp.WarpEvents}. */
    public com.lowdragmc.entitystudio.runtime.warp.WarpEvents warpEvents() {
        if (warpEvents == null) {
            warpEvents = new com.lowdragmc.entitystudio.runtime.warp.WarpEvents();
        }
        return warpEvents;
    }

    @Nullable
    private transient com.lowdragmc.entitystudio.runtime.warp.WorldEntityLocator warpLocator;

    @Nullable
    private transient net.minecraft.world.level.Level warpLocatorOf;
    /** True for the length of a replay, so a script does not hear a warp begin twice. */
    transient boolean replaying;

    /** The two components {@link #sampleWarping} reads off the entity; see {@link #refreshWarpSources}. */
    @Nullable
    private transient com.lowdragmc.entitystudio.runtime.warp.MotionWarpingComponent warpComponent;

    @Nullable
    private transient com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent warpBlueprint;

    @Nullable
    private transient com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime warpSourcesOf;

    private transient int warpSourcesEpoch = Integer.MIN_VALUE;

    /**
     * Finds the two components the warp samples from, and keeps the answer until the entity's shape
     * changes — {@code ESEntityRuntime.shapeEpoch()}.
     *
     * <p><b>The entity's shape, not this mover's own tree's</b>, which is where this differs from
     * {@link #bodyShape()} and {@link #producers()}. Those look inside the asset the mover is part
     * of and key on {@code owner().structureEpoch()}. These two are <i>entity</i>-level lookups —
     * across every mount, the controlling one ranked first — so a second prefab arriving with a
     * warping component on it changes the answer without touching this tree at all.
     *
     * <p>Worth caching because the walk ran every tick on every mover <b>and once more per replayed
     * tick</b>: a single correction replays the whole saved history, so one hitch paid for the walk
     * tens of times. A field read per mount replaces it.
     *
     * <p>⚠️⚠️ <b>Only a positive answer is remembered, and only while it is still running.</b> The
     * shape epoch does not move when a component is switched off or on, and {@code Set Component
     * Enabled} is a <i>script node</i> — so "switch the warping off while stunned" is a thing an
     * author can write, and a memo keyed on shape alone would ignore it. An {@code isActive()} field
     * read per tick catches the switch-off (and a component whose tree was replaced by one of the
     * same shape, which the epoch also cannot see); re-walking whenever the answer is absent catches
     * the switch-on. So a body that <b>has</b> the component stops walking for it, and one that has
     * not goes on walking for it and pays the epoch on top — a map read per mount, against a walk it
     * was doing anyway.
     *
     * <p>⚠️ An entity carrying <b>more than one</b> warping component is an authoring mistake that
     * {@code find} otherwise resolves in silence: it ranks the controlling mount first and returns.
     * Counted whenever the shape changed, and <b>not</b> gated on the answer changing, because the
     * extra one is usually the one that loses — so the answer is exactly what does not change.
     *
     * <p>⚠️ What that does <b>not</b> cover, said outright: a second component that was there all
     * along and is <i>switched on</i> later raises no shape change, and the remembered answer is
     * still running, so nothing re-walks and nothing counts. Nor does a mount's {@code CONTROL} flag
     * being flipped, which changes which component {@code find} prefers without changing any tree.
     * Both need the authoring mistake to exist in the first place, which is what this warns about
     * the moment it is visible at all.
     */
    private void refreshWarpSources(@Nullable com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime runtime) {
        int epoch = runtime == null ? Integer.MIN_VALUE : runtime.shapeEpoch();
        boolean shapeChanged = runtime != warpSourcesOf || epoch != warpSourcesEpoch;
        warpSourcesOf = runtime;
        warpSourcesEpoch = epoch;
        // the two are refreshed independently: a body with a blueprint and no warping component
        // should not re-walk for the blueprint it already has, every tick, because of the one it
        // has not got
        if (shapeChanged || !stillRunning(warpBlueprint)) {
            warpBlueprint = runtime == null
                    ? null
                    : runtime.find(com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent.class);
        }
        if (shapeChanged || !stillRunning(warpComponent)) {
            warpComponent = runtime == null
                    ? null
                    : runtime.find(com.lowdragmc.entitystudio.runtime.warp.MotionWarpingComponent.class);
            if (shapeChanged && warpComponent != null) {
                warnIfSeveralWarpComponents(runtime);
            }
        }
    }

    /** A remembered component is worth keeping only while it is the one {@code find} would return. */
    private static boolean stillRunning(@Nullable com.lowdragmc.entitystudio.runtime.prefab.ESComponent component) {
        return component != null && component.isActive();
    }

    private static void warnIfSeveralWarpComponents(com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime runtime) {
        var all = runtime.findAll(
                com.lowdragmc.entitystudio.runtime.warp.MotionWarpingComponent.class, new java.util.ArrayList<>());
        if (all.size() < 2) {
            return;
        }
        // keyed on where they sit rather than on the entity: the same mistake in the same prefab is
        // one message however many bodies wear it
        StringBuilder where = new StringBuilder();
        for (var candidate : all) {
            where.append(where.isEmpty() ? "" : ", ")
                    .append(candidate.owner() == null ? "?" : candidate.owner().name());
        }
        com.lowdragmc.entitystudio.core.util.WarnOnce.warn(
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
    public com.lowdragmc.entitystudio.core.warp.WarpTargetSet stateEnvWarpTargetsForTest() {
        return env.warpTargets;
    }

    /**
     * The warping component the last sample paired this mover with — the one it reads. ⚠️ Remembered, not
     * found again each tick ({@link #refreshWarpSources}): a debugger asking which component is read has to ask
     * this, as a fresh find can name another (one switched back on after the memo moved past it).
     */
    @Nullable
    public com.lowdragmc.entitystudio.runtime.warp.MotionWarpingComponent warpSource() {
        return warpComponent;
    }

    /**
     * The body's warp targets, resolved for this tick, and the skeleton and scripts a window may
     * need — Unreal reads all three off the actor at the moment its adapter is called
     * ({@code MotionWarpingCharacterAdapter.cpp:76-122}); here they are sampled with the rest of
     * the world so that the solver reads nothing live.
     */
    private void sampleWarping(Entity entity) {
        var runtime = com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime.of(entity);
        refreshWarpSources(runtime);
        var warping = warpComponent;
        var events = warpEvents();
        events.muted = replaying;
        env.rootMotionScripts = events;
        env.warpListener = events;
        var blueprint = warpBlueprint;
        env.skeleton = blueprint == null ? null : blueprint.montageSkeleton();
        // ⚠️ not judged twice in one tick: a snapshot taken for this tick's request already judged the
        // switch-off conditions, and a replay never does (resolveInto says why)
        boolean judge = !replaying && !warpSnapshotTaken;
        warpSnapshotTaken = false;
        if (warping == null) {
            env.warpTargets.removeAll();
        } else {
            warping.resolveInto(env.warpTargets, env.position, state.yaw, warpLocator(entity), events, judge);
        }
    }

    private com.lowdragmc.entitystudio.runtime.warp.WorldEntityLocator warpLocator(Entity entity) {
        if (warpLocator == null || warpLocatorOf != entity.level()) {
            warpLocator = new com.lowdragmc.entitystudio.runtime.warp.WorldEntityLocator(entity.level());
            warpLocatorOf = entity.level();
        }
        return warpLocator;
    }

    /**
     * <b>The warp targets as this client sees the world, into this tick's request</b> — what Unreal's
     * backend does as it produces a locally controlled body's input ({@code ChaosMoverBackend.cpp:565-583}),
     * and the reason the request carries them is {@link com.lowdragmc.entitystudio.core.warp.MotionWarpingIntentBlock}'s.
     * Resolved from where the body stands at the start of the tick, as the sample about to be taken
     * for the tick is, with the switch-off conditions judged here rather than there. Only for a body
     * that warps at all: one with no warping component asks the request for nothing.
     */
    private void snapshotWarpTargets() {
        Entity entity = hostEntity();
        if (entity == null) {
            return;
        }
        refreshWarpSources(com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime.of(entity));
        var warping = warpComponent;
        if (warping == null) {
            return;
        }
        var block = intentBuilder.block(com.lowdragmc.entitystudio.core.warp.MotionWarpingIntentBlock.TYPE);
        warpOwner.set(entity.getX(), entity.getY(), entity.getZ());
        var events = warpEvents();
        events.muted = false; // the live tick, whatever a correction replayed just before it
        warping.resolveInto(block.targets, warpOwner, state.yaw, warpLocator(entity), events, true);
        // the frame the bodies those targets follow were drawn at — what the server measures them against
        var timeline = com.lowdragmc.entitystudio.runtime.entity.ESLevelRuntime.timelineOf(entity.level());
        block.viewFrame =
                timeline == null || timeline.frame() == com.lowdragmc.entitystudio.runtime.entity.ProxyTimeline.NONE
                        ? com.lowdragmc.entitystudio.core.warp.MotionWarpingIntentBlock.NO_FRAME
                        : timeline.frame();
        warpSnapshotTaken = true;
    }

    /** Where the body stands for {@link #snapshotWarpTargets}; reused. */
    private final org.joml.Vector3d warpOwner = new org.joml.Vector3d();

    /** Set by {@link #snapshotWarpTargets}, spent by the sample that follows it — see {@link #sampleWarping}. */
    private transient boolean warpSnapshotTaken;

    /**
     * <b>The tick's warp targets are the ones its request carries</b>, when it carries any
     * ({@link com.lowdragmc.entitystudio.core.warp.MotionWarpingIntentBlock}): on the steering client the
     * ones it resolved, on its replays the same, on the server running its requests the client's as
     * {@link com.lowdragmc.entitystudio.core.warp.MotionWarpingIntentBlock#hold} takes them — held to this side's own of
     * the same name by as far as the body it follows went since the frame the client drew it at, to the body it follows
     * when this side has none, and to where this side's body would let go of it ({@code Judge.letsGo}, its switch-off
     * conditions; a place nothing here can let go of is not taken at all).
     *
     * <p>⚠️ <b>Stricter than Unreal</b>, which takes the client's targets as they come: a client could otherwise
     * warp its body toward any point it liked.
     */
    private void takeWarpTargets(MoveInput input) {
        var asked = input.peekIntentBlock(com.lowdragmc.entitystudio.core.warp.MotionWarpingIntentBlock.TYPE);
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
        int behind = asked.viewFrame == com.lowdragmc.entitystudio.core.warp.MotionWarpingIntentBlock.NO_FRAME
                ? com.lowdragmc.entitystudio.runtime.entity.ProxyTimeline.MAX_FRAMES + 1
                : (int) Math.max(1, Math.min(TRAVEL_TICKS, now - asked.viewFrame + 1));
        com.lowdragmc.entitystudio.core.warp.MotionWarpingIntentBlock.hold(
                asked.targets,
                env.warpTargets,
                new com.lowdragmc.entitystudio.core.warp.MotionWarpingIntentBlock.Judge() {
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
                    public boolean letsGo(com.lowdragmc.entitystudio.core.warp.WarpTarget target) {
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
            com.lowdragmc.entitystudio.EntityStudio.LOGGER.info(
                    "[es][server] warp targets at frame {} held to ours: " + "theirs {} ours {} took {}",
                    input.tick,
                    asked.targets,
                    env.warpTargets,
                    heldTargets);
        }
        env.warpTargets.copyFrom(heldTargets);
    }

    /** Reused by {@link #takeWarpTargets}. */
    private final com.lowdragmc.entitystudio.core.warp.WarpTargetSet heldTargets =
            new com.lowdragmc.entitystudio.core.warp.WarpTargetSet();

    /**
     * <b>How far {@code entity} went in its last {@code ticks} game ticks</b>, blocks — the furthest a copy
     * drawn that many ticks behind can have it from where it is now. Its driving mover's own count
     * ({@link #travelOverLastTicks}); vanilla's motion that many times over when it has none.
     *
     * <p>⚠️ The way it went, not how fast it goes now: a body that dashed and stopped is as far from where a
     * watcher still draws it as the dash took it, and its speed now says nothing of that.
     */
    public static double travelOver(Entity entity, int ticks) {
        MovementComponent mover = com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime.drivingMover(entity);
        return mover != null
                ? mover.travelOverLastTicks(entity.level().getGameTime(), ticks)
                : entity.getDeltaMovement().length() * ticks;
    }

    /**
     * How far this mover's body went in each of the last {@link #TRAVEL_TICKS} game ticks, a ring by game time —
     * everything that moved it, counted from where its last tick left it: its own moves (however many a server
     * runs for its client in one tick), a teleport or a shove between ticks.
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
    private final com.lowdragmc.entitystudio.core.movement.EntityLocator entityLocator = (id, dest) -> {
        Entity host = hostEntity();
        Entity found = host == null ? null : host.level().getEntity(id);
        if (found == null) {
            return false;
        }
        dest.set(found.getX(), found.getY(), found.getZ());
        return true;
    };

    /**
     * The montages of the animation this mover's own tree plays, or null where it plays none —
     * Unreal's {@code MoverComp->GetPrimaryVisualComponent()}.
     *
     * <p>⚠️⚠️⚠️ <b>A montage's travel does NOT ask this, and this javadoc used to say it did.</b>
     * It described the game-thread variant — the move polling every tick whether its montage was
     * still playing — which was removed because a client advances its montages on the frame and a
     * server on the tick, so the same question got different answers on the two copies. The
     * simulation owns that clock now: see {@code MoveEnv.montages}, whose own comment states the
     * constraint in bold, and {@code MontageRootMotionMove}. Every claim below that turned on the
     * polling went with it — including "a mover with no montages to ask never ends a travel early",
     * which was the quiet failure the lookup was said to protect against.
     *
     * <p>This tree's, not the entity's: a sword mounted beside the character plays its own montages,
     * and a montage of the <i>character's</i> travel must not be confused with one of them.
     * Within the tree the first blueprint in document order answers (the root's comes first).
     *
     * <p>⚠️ From the tree's <b>root</b>, not from this component's own object, which is the one
     * difference from {@link #bodyShape()}: a body shape belongs to whatever object carries the
     * mover, while the blueprint is the tree's and is usually above it. Searching from here would
     * find nothing on a mover mounted below the root.
     *
     * <p>Cached by the root it was found under <b>and</b> that root's structure epoch: an epoch is
     * only unique within one object, so keying on the number alone would keep a previous tree's
     * blueprint across a re-adoption whenever the two happened to agree.
     */
    @Nullable
    private com.lowdragmc.entitystudio.core.montage.MontagePlayer montagePlayer() {
        var tree = owner() == null ? null : owner().tree();
        ESObject root = tree == null ? null : tree.root();
        if (root == null) {
            return null;
        }
        int epoch = root.structureEpoch();
        if (root != blueprintOf || epoch != blueprintEpoch) {
            blueprint = root.getComponentInChildren(
                    com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent.class);
            blueprintOf = root;
            blueprintEpoch = epoch;
        }
        var found = blueprint;
        return found == null || !found.isActive() ? null : found.montages();
    }

    @Nullable
    private transient com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent blueprint;

    @Nullable
    private transient ESObject blueprintOf;

    private transient int blueprintEpoch = -1;

    // the tree's library, in the shape a montage root-motion move reads; rebuilt only when the
    // tree's library changes, which is never in practice and once on a test's re-adoption
    @Nullable
    private transient com.lowdragmc.entitystudio.core.montage.MontageAssets montageAssets;

    @Nullable
    private transient ESAssets montageAssetsOf;

    @Nullable
    private com.lowdragmc.entitystudio.core.montage.MontageAssets montageAssets() {
        var tree = owner() == null ? null : owner().tree();
        ESAssets library = tree == null ? null : tree.assets();
        if (library == null) {
            return null;
        }
        if (library != montageAssetsOf) {
            montageAssetsOf = library;
            montageAssets = new com.lowdragmc.entitystudio.core.montage.MontageAssets() {
                @Override
                public com.lowdragmc.entitystudio.core.montage.Montage montage(String ref) {
                    return library.get(ESAssetKinds.MONTAGE, ref);
                }

                @Override
                public com.lowdragmc.entitystudio.core.clip.Clip clip(String name) {
                    return library.get(ESAssetKinds.CLIP, name);
                }
            };
        }
        return montageAssets;
    }

    /**
     * Where an authored layered move finds its graph — this tree's library, adapted.
     *
     * <p>Beside {@link #montageAssets()} and cached the same way, on the identity of the library
     * rather than per tick: the adapter is one object per tree, and rebuilding it every tick would
     * allocate for every mover in the world to answer the same way.
     */
    @Nullable
    private com.lowdragmc.entitystudio.core.movement.graph.MoveGraphAssets moveGraphAssets() {
        var tree = owner() == null ? null : owner().tree();
        ESAssets library = tree == null ? null : tree.assets();
        if (library == null) {
            return null;
        }
        if (library != moveGraphAssetsOf) {
            moveGraphAssetsOf = library;
            moveGraphAssets = ref -> library.get(ESAssetKinds.COMPILED_MOVE_GRAPH, ref);
        }
        return moveGraphAssets;
    }

    /**
     * The movement graph {@code ref} names, compiled, from this body's own library — where its mover runs an authored
     * move from ({@link #moveGraphAssets}); null when its library has none, or it has no library.
     */
    @Nullable
    public com.lowdragmc.entitystudio.core.movement.graph.CompiledMoveGraph compiledMoveGraph(@Nullable String ref) {
        var assets = moveGraphAssets();
        return assets == null || ref == null ? null : assets.graph(ref);
    }

    @Nullable
    private ESAssets moveGraphAssetsOf;

    @Nullable
    private com.lowdragmc.entitystudio.core.movement.graph.MoveGraphAssets moveGraphAssets;

    /**
     * Whether anything is layered over this body's movement right now.
     *
     * <p>Public because it is an ordinary question about a body that callers outside this package
     * legitimately ask — a scenario saying whether a dash was running at a given frame, for one.
     */
    public boolean hasLayeredMoves() {
        return state.layered.size() > 0;
    }

    /**
     * Runs the solver once, against whatever was last sampled, and puts the facing it decided on.
     *
     * <p>The rotation is applied <b>here</b> rather than inside the solver because the solver's one
     * way out is a {@link MoveExecutor} and its whole value is that it touches nothing else; the
     * facing is state it computes, and this is the seam where computed state becomes a world that
     * has moved. Guarded on {@code target} being the executor's owner is unnecessary — the only
     * caller that passes something else is a test with no entity to turn.
     */
    void solve(MoveInput input, MoveExecutor executor) {
        // ⭐ One frame of the rollback blackboard around all of it — Unreal bookends its simulation
        // tick with BeginSimulationFrame/EndSimulationFrame (KinematicActorSimulation.cpp:391, 409),
        // which is what stamps a value with the frame it was written on, and what keeps the rest of
        // the world reading last frame's values until this one has finished.
        env.rollbackBlackboard.beginSimulationFrame(input.tick);
        lastSimFrame = input.tick;
        try {
            solveFrame(input, executor);
        } finally {
            env.rollbackBlackboard.endSimulationFrame();
        }
    }

    /**
     * The frame this mover last simulated — what a schedule counts from, as Unreal's counts from its
     * current frame. What it counts is the backend's: a predicting owner's request numbers, the same
     * request numbers on a server running that owner's requests, and game ticks for everything else.
     */
    private int lastSimFrame = NO_FRAME_YET;

    private static final int NO_FRAME_YET = Integer.MIN_VALUE;

    /**
     * The next tick this mover simulates is frame {@code frame} — the request a server is running
     * for the client driving this body, so that both ends number that tick the same and a scheduled
     * effect lands on it on both. Taken once, by {@link StandaloneBackend}.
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
     * The frame numbering is starting again — a new backend, or a server that has started running a
     * client's requests, numbered by the client. Everything kept against the old numbers is started
     * again with it.
     */
    private void restartFrames() {
        scheduled.restart(lastSimFrame == NO_FRAME_YET ? 0 : lastSimFrame + 1);
        lastSimFrame = NO_FRAME_YET;
        frameOverride = NO_FRAME_YET;
        env.rollbackBlackboard.restart();
    }

    /**
     * <b>The jump key's edge</b>, once a tick and before anything reads it — see
     * {@link MoveInput#jumpJustPressed}. Against the state, so a replay works the same edge out again.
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
     * <b>Just before the simulation runs a tick</b> — Unreal's {@code OnPreSimulationTick}
     * ({@code MoverComponent.h:112}, broadcast from {@code OnPreSimulate},
     * {@code MoverComponent.cpp:844-847}), which is where Unreal's character mover jumps
     * ({@code UCharacterMoverComponent::OnMoverPreSimulationTick}) and where its example pawn queues
     * a double jump.
     *
     * <p>⭐ What is queued from here is <b>this tick's</b>, on every copy that runs the tick: an instant
     * effect is applied before the modes are asked, and a layered move starts in this tick's solve.
     * Queued anywhere else, both wait for the next tick and a predicting owner's are its own alone.
     *
     * <p>⚠️⚠️ So it runs <b>inside the simulation</b> — on the server running the owner's request, on
     * the owner predicting it, and again on every replay of the tick. What it decides has to follow
     * from the state and the input, as a mode's does; anything else happens once per replay.
     */
    protected void onPreSimulationTick(MoveInput input) {}

    /** Something outside the mover's own class that wants {@link #onPreSimulationTick} too. */
    @FunctionalInterface
    public interface PreSimulationListener {
        void onPreSimulationTick(MovementComponent mover, MoveInput input);
    }

    /** Binds to {@link #onPreSimulationTick} — Unreal's {@code OnPreSimulationTick} is a multicast delegate. */
    public void addPreSimulationListener(PreSimulationListener listener) {
        Objects.requireNonNull(listener, "listener");
        if (!preSimulationListeners.contains(listener)) {
            preSimulationListeners.add(listener);
        }
    }

    public void removePreSimulationListener(PreSimulationListener listener) {
        preSimulationListeners.remove(listener);
    }

    /**
     * <b>The mode has just changed</b> — Unreal's {@code OnMovementModeChanged}
     * ({@code MoverComponent.h:128}), broadcast as its state machine advances, after the new mode's
     * {@code Activate} ({@code MovementModeStateMachine.cpp:891}).
     *
     * <p>⚠️ Inside the simulation, as Unreal's is: on the server running the owner's request, on the
     * owner predicting it, and again on every replay of the tick. What it decides has to follow from
     * the state, as {@link #onPreSimulationTick}'s does — queueing a layered move is right; anything
     * the world would notice twice asks {@code env.resimulating} first.
     */
    protected void onMovementModeChanged(String previous, String next) {}

    /** Something outside the mover's own class that wants {@link #onMovementModeChanged} too. */
    @FunctionalInterface
    public interface MovementModeChangedListener {
        void onMovementModeChanged(MovementComponent mover, String previous, String next);
    }

    /** Binds to {@link #onMovementModeChanged} — Unreal's is a multicast delegate. */
    public void addMovementModeChangedListener(MovementModeChangedListener listener) {
        Objects.requireNonNull(listener, "listener");
        if (!modeChangedListeners.contains(listener)) {
            modeChangedListeners.add(listener);
        }
    }

    public void removeMovementModeChangedListener(MovementModeChangedListener listener) {
        modeChangedListeners.remove(listener);
    }

    private final List<MovementModeChangedListener> modeChangedListeners = new ArrayList<>(1);

    /**
     * ⚠️ Over a copy, each still bound when its turn comes, as Unreal's native multicast delegate: a listener that lets
     * go of itself as it hears — a task that waited for this change — used to make the one after it miss the change.
     * One added as it is told hears the next change, not this one, as Unreal's copied invocation list has it. (Mover's
     * delegate is a dynamic one, which still calls an entry another took off mid-broadcast, {@code ScriptDelegates.h:1436-1448};
     * this skips it.)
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

    // ---- gameplay tags: Unreal's UMoverComponent tag API (MoverComponent.h:364-745, doc R10) ----

    /**
     * <b>Every tag the body holds</b> — Unreal's {@code GetGameplayTags}: what its mode, its running
     * modifiers and layered moves and its stance give it (see {@link StateTags}), and the ones added
     * from outside. A new container, the caller's to keep.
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
     * Whether the body holds a tag — Unreal's {@code HasGameplayTag}. What "is it in the air" is asked with.
     *
     * @param tagToFind  the tag
     * @param exactMatch that very tag, rather than it or a tag under it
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
     * <b>Gives the body a tag from outside the simulation</b> — Unreal's {@code AddGameplayTag}: a loose tag, held
     * until Remove Gameplay Tag takes it off, which every question about the body's tags counts.
     *
     * <p>Unreal's, down to what it does not do: this copy's alone — not sent to anyone, not rolled back, not saved,
     * not counted (added twice, it goes on one removal). So the landing does not read it: to stop one, queue a
     * modifier carrying {@code mover.disable_landing}. Two things do read it, as in Unreal — the jump and root
     * motion's vertical — so on a body a player predicts, add those on both copies.
     *
     * @param tagToAdd the tag
     * @implNote What the simulation reads is kept away from it: {@link MoverTags#DISABLE_LANDING} counts only from
     * the state, as ChaosMover's does. The jump reads it in {@code canActorJump}, before the tick; one added on a
     * predicted body is a disagreement the server corrects unless every simulating copy adds it, and a replay re-runs
     * the past with the tags as they are now.
     */
    @ScriptCallable(keywords = "add tag")
    public void addGameplayTag(GameplayTag tagToAdd) {
        if (tagToAdd == null || tagToAdd.isNone() || externalTags.hasTagExact(tagToAdd)) {
            return;
        }
        externalTags.add(tagToAdd);
        // Unreal skips the announcement when the simulation already gives the body the tag
        // (MoverComponent.cpp:752): as far as a listener can tell, nothing changed
        if (!dispatchedTags.hasTagExact(tagToAdd)) {
            announceTag(tagToAdd, true, externalEvent(), true);
        }
    }

    /**
     * Add Gameplay Tag for each of a set — Unreal's {@code AddGameplayTags}.
     *
     * @param tagsToAdd the tags
     */
    @ScriptCallable(keywords = "add tags")
    public void addGameplayTags(GameplayTagContainer tagsToAdd) {
        // a copy, as removal takes one: a listener told of the first may change the set handed in
        for (GameplayTag tag : List.copyOf(tagsToAdd.explicit())) {
            addGameplayTag(tag);
        }
    }

    /**
     * Takes off a tag Add Gameplay Tag put on — Unreal's {@code RemoveGameplayTag}. Not one the body's mode, stance,
     * modifiers or moves give it: those are the simulation's.
     *
     * @param tagToRemove the tag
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
     * Remove Gameplay Tag for each of a set — Unreal's {@code RemoveGameplayTags}.
     *
     * @param tagsToRemove the tags
     */
    @ScriptCallable(keywords = "remove tags")
    public void removeGameplayTags(GameplayTagContainer tagsToRemove) {
        for (GameplayTag tag : List.copyOf(tagsToRemove.explicit())) {
            removeGameplayTag(tag);
        }
    }

    /**
     * <b>Ends every layered move and modifier carrying a tag</b> — Unreal's {@code CancelFeaturesWithTag}, and what
     * a cleanse is: the thing that removes a debuff is usually not the thing that applied it, and every slow that
     * wants to be clearable says so by being tagged. A queued one never starts, a running one ends the way any end
     * does. Never the mode.
     *
     * <p>On the copy it runs on, as Unreal's: on a body a player predicts it holds when both copies do it — a script
     * that runs on both does — and a copy that does not simulate its own movement refuses.
     *
     * @param tagToCancel       the tag
     * @param requireExactMatch that very tag, rather than it or a tag under it
     * @return whether anything carried it — ours; Unreal's hands back nothing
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
     * Whether a layered move or modifier, running, queued or scheduled, carries a tag — Unreal's
     * {@code HasFeaturesWithTag} as its header describes it.
     *
     * @param tagToFind         the tag
     * @param requireExactMatch that very tag, rather than it or a tag under it
     * @implNote Unreal's body looks at the queues alone ({@code MovementModeStateMachine.cpp:785-821}), so a feature
     * already running is not found there; this finds both.
     */
    @ScriptCallable(pure = true)
    public boolean hasFeaturesWithTag(GameplayTag tagToFind, boolean requireExactMatch) {
        return state.modifiers.hasTag(tagToFind, requireExactMatch)
                || state.layered.hasTag(tagToFind, requireExactMatch)
                || scheduled.hasMoveWithTag(tagToFind, requireExactMatch);
    }

    /**
     * Told when the body starts or stops holding a tag — Unreal's {@code OnGameplayTagAdded} /
     * {@code OnGameplayTagRemoved} ({@code MoverComponent.h:143-149}); implement either or both.
     *
     * <p>The simulation's changes come in one round after each tick this copy runs, once the tick has
     * settled — Unreal's {@code FinalizeFrame} ({@code MoverComponent.cpp:373-385}) — so a replay's
     * dozen solves are one round, and a tag that came and went inside one tick was never held as far
     * as anybody outside can tell. The ones going first, then the ones arriving, as there. A tag also
     * held from outside is not announced by the simulation: it has been held all along. A server
     * running a player's requests runs one tick per request, so it has a round per request. The tags
     * added and removed from outside are announced at once.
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
     * @param causedByRollback this copy was rewound and replayed since the last round — a correction
     *                         from the server, or a replay fitting in something that arrived late —
     *                         so the change may be a prediction taken back rather than anything
     *                         new. Only that round: the tick after the replay is news. ⚠️ Unreal's
     *                         non-Chaos backends never set it; this does. Not set on a proxy, whose
     *                         state is simply replaced by what arrives
     */
    public record MoverEventContext(int frame, boolean causedByRollback) {}

    // ---- the mover's events as a script hears them (ESEvent) ----

    /** One tag arriving or going, as {@link #ON_GAMEPLAY_TAG_ADDED} and {@link #ON_GAMEPLAY_TAG_REMOVED} hand it over. */
    public record GameplayTagChange(GameplayTag tag, boolean external, boolean causedByRollback) {}

    /**
     * <b>The mover driving the body the script rides</b> — the one its unwired tag nodes talk about, which may
     * be on another mount. Looked for again when the entity's mounts change, when it starts or stops riding, and
     * when the one it had stops running.
     */
    private static final ESEvent.Locator<MovementComponent> DRIVING_MOVER = new ESEvent.Locator<>() {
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
        public net.minecraft.network.chat.Component describe() {
            return net.minecraft.network.chat.Component.translatable("es.event.locator.driving_mover");
        }
    };

    @Nullable
    private static MovementComponent drivingMoverOf(ESObject listener) {
        Entity host = listener.tree() == null ? null : listener.tree().host();
        return host == null ? null : DrivenEntities.drivingMover(host);
    }

    /**
     * <b>The body started holding a tag</b> — Unreal's {@code OnGameplayTagAdded} on the mover
     * ({@code MoverComponent.h:143-149}): landing is {@code mover.is_on_ground} arriving. Told after each tick
     * this copy runs — a correction's replay in a round of its own — and at once for a tag added from outside;
     * see {@link GameplayTagListener}. The filter hears the tag or any child of it.
     */
    public static final ESEvent<MovementComponent, GameplayTagChange> ON_GAMEPLAY_TAG_ADDED =
            tagEvent("entitystudio:mover/gameplay_tag_added", "es.event.mover.gameplay_tag_added", true);

    /** <b>The body stopped holding a tag</b> — Unreal's {@code OnGameplayTagRemoved} on the mover. */
    public static final ESEvent<MovementComponent, GameplayTagChange> ON_GAMEPLAY_TAG_REMOVED =
            tagEvent("entitystudio:mover/gameplay_tag_removed", "es.event.mover.gameplay_tag_removed", false);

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
                    mover.addGameplayTagListener(adapted);
                    return () -> mover.removeGameplayTagListener(adapted);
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
     * <b>The body was stopped by something</b> — Unreal's {@code HandleImpact} / {@code OnHandleImpact}, as an
     * event: a thud, dust, a stagger, a wall-jump, a charge that breaks what it ran into. Movement already
     * recovers from the collision; this is for reacting to it. Heard by the scripts on the mover's own prefab.
     *
     * <p>⚠️ <b>Standing on the floor is not an impact.</b> Gravity meets the ground twenty times a second; while
     * the body begins a tick grounded, only what was taken horizontally counts. The tick it <i>lands</i> on is not
     * grounded yet, so a landing still fires and says so on {@code landing}.
     *
     * <p>⚠️ Raised by the machine that simulated the tick — the server always, the client predicting its own
     * body — and never during a correction's replay ({@link #announceImpact}), so a graph gates on authority
     * only for what is the server's to do.
     */
    public static final ESEvent<MovementComponent, MovementImpact> ON_MOVEMENT_IMPACT = ESEvent.builder(
                    "entitystudio:mover/movement_impact",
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
    public Subscription onMovementImpact(java.util.function.Consumer<MovementImpact> listener) {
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
     * <b>The body's base carried it</b> — Unreal's {@code OnBasedMovementApplied} ({@code MoverComponent.h:138-141}):
     * after each level tick in which the body simulated while a base carried it, once the base has moved, with how far
     * the base moved and turned the body since the last time. When the body steps off one base, onto another or off it
     * altogether, it is told once with nothing in it. For keeping something in step with what the body rides: a camera
     * that turns with the ship, a held aim that should not slide off.
     *
     * <p>Raised where the body is simulated, as Unreal's is: the server, and the client predicting its own body. Never
     * during a correction's replay. A mover with Supports Based Movement off never raises it. ⚠️ The carry at the start
     * of a tick is told as it was asked: a wall that stopped part of it is not taken off (Unreal's is).
     */
    public static final ESEvent<MovementComponent, BasedMovementApplied> ON_BASED_MOVEMENT_APPLIED = ESEvent.builder(
                    "entitystudio:mover/based_movement_applied",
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
    public Subscription onBasedMovementApplied(java.util.function.Consumer<BasedMovementApplied> listener) {
        return basedMovementDelegate.add(listener);
    }

    public void addGameplayTagListener(GameplayTagListener listener) {
        Objects.requireNonNull(listener, "listener");
        if (!tagListeners.contains(listener)) {
            if (tagListeners.isEmpty()) {
                // what is held now is the baseline, not news
                dispatchedTags.clear();
                modes();
                env.tags.collect(state, dispatchedTags);
                rolledBackSinceDispatch = false;
            }
            tagListeners.add(listener);
        }
    }

    public void removeGameplayTagListener(GameplayTagListener listener) {
        tagListeners.remove(listener);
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

    /**
     * Tells the listeners what the tick changed — see {@link GameplayTagListener}. Nothing is worked
     * out for a mover nobody listens to. {@link #tickMovement} calls it once its tick has settled.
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
        // ⚠️ Unreal's order: the body's set is replaced BEFORE anybody is told
        // (MoverComponent.cpp:379-384), so a listener that adds or removes a tag from outside is
        // judged against what the body holds now. Told after, one taking a tag off as the simulation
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
        // ⚠️ Over a copy: a listener that takes itself off — a script switching itself off on
        // landing — shifted the list under the loop, and the one after it never heard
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
        } finally {
            inPreSimulation = false;
        }
    }

    /** Whether a pre-simulation hook is running — what routes {@link #queueInstantEffect} into this tick. */
    private transient boolean inPreSimulation;

    /**
     * <b>The shared settings as the modifiers already running leave them</b>, for a pre-simulation
     * hook — which runs before the tick works its own out: that waits until after the instant effects,
     * and one queued from the hook is among them (see {@link #solveFrame}). A modifier that starts
     * this tick is not in it yet. Worked out from the state alone, so a replay gets the same answer.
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

    private void solveFrame(MoveInput input, MoveExecutor executor) {
        turnRequestWithBase(input);
        takeWarpTargets(input);
        // Unreal's state machine enters the mode the state names at the top of the tick when it is
        // not the one it is in — at first, when that is none (MovementModeStateMachine.cpp:227-235):
        // so a fresh body's starting mode is entered, recorded and announced like any other
        activateMode(input.tick);
        applyMontageRequest(input);
        runScheduled(input);
        observeJumpKey(input);
        preSimulationTick(input);
        // ⚠️ peek, not block: a mover with no legs is entitled to have allocated none, and
        // MovementBackendGameTest asserts exactly that. Asking the creating way would have made this
        // read "it has legs now" for every mover in the world.
        CharacterMoveBlock legs = state.peek(CharacterMoveBlock.TYPE);
        // ⚠️ What the platform did, BEFORE the instant effects: Unreal's based movement runs ahead
        // of the simulation tick, and a jump off a platform is handed the platform's velocity
        // (JumpImpulseEffect) — which this is where it is worked out.
        adoptWorldTransform(legs, preSimulationSettings(), input.dt);
        teleported = false;
        // ⚠️ BEFORE the solver, which is Unreal's order too (MovementModeStateMachine applies
        // instant effects and only then reads the mode). An effect may force the mode, and the
        // transition rules run inside the step — so applying afterwards would run a whole tick in
        // the mode the caller was trying to replace.
        scratch.modeSetByInstantEffect = applyInstantEffects(input, executor);
        if (teleported) {
            // somewhere else now, and on nothing — Unreal's teleport leaves the body with no base
            // (BasicInstantMovementEffects.cpp:61-66). The solver starts from where it landed.
            syncLocationFromWorld();
            state.setMovementBase(null);
            env.baseCarry.zero();
            env.baseVelocity.zero();
            env.baseCarryYaw = 0f;
        }
        // ⚠️ After the instant effects and before the step. After, because an effect may have
        // forced a mode and a remap modifier is entitled to redirect the mode the tick actually
        // runs in; before, because the settings a tick uses must not change part-way through it.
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
        // ⚠️ The world is the authority on where the body ended up, and the state has been tracking
        // it through every sweep (LocationTracker). Re-reading it here costs nothing and makes the
        // state that is about to be published — and possibly sent as a correction — exactly the
        // entity's position rather than a sum of narrowed sweep results.
        syncLocationFromWorld();
        if (executor instanceof PhysicsMovementTarget physical) {
            // the frame's end drives the body (doc 61 §3.11)
            physical.drive(state, isGroundedMode(state.modeId));
        }
        settleMovementBase(legs);
        // and nothing else. Putting the facing onto the body used to happen here, which meant a
        // replay did it once per replayed tick and a proxy — whose backend never calls this — never
        // did it at all, so a body whose orientation arrived over the wire was drawn facing wherever
        // vanilla last guessed. It happens once, after the backend, in applyOrientation().
        // Every change inside the tick entered its own mode as it went
        activeMode = state.modeId;
    }

    /**
     * The mode whose {@code onEnter} last ran on this copy — Unreal's {@code CurrentModeName}, which
     * is the state machine's and not the state's. Null until the first tick enters one.
     */
    @Nullable
    private String activeMode;

    /**
     * Enters the mode the state names if it is not the one this copy is in: at the top of a tick, and
     * inside a rollback that restored another — see {@link #notifySimulationRollback}.
     */
    private void activateMode(int tick) {
        ModeTable table = modes(); // which fills a state that names no mode with the starting one
        if (state.modeId.equals(activeMode)) {
            return;
        }
        MoveSolver.enterModeAfterWrite(
                state,
                table,
                activeMode == null ? com.lowdragmc.entitystudio.core.movement.MovementModes.NONE : activeMode,
                false,
                env,
                tick);
        activeMode = state.modeId;
    }

    /**
     * Tells the state where the body actually is.
     *
     * <p>Cheap and idempotent, and called wherever the world may have moved the body without the
     * simulation: at the top of a tick, and again once the tick has run. Everything between the two
     * is tracked through the executor, which is the only thing that knows what a sweep <i>achieved</i>
     * as opposed to what it was asked for.
     */
    private void syncLocationFromWorld() {
        Entity entity = hostEntity();
        if (entity != null) {
            state.setLocationWorld(entity.getX(), entity.getY(), entity.getZ());
        }
    }

    /**
     * <b>Puts the state in step with the world, and works out what the platform under the body did
     * to it</b> — Unreal's {@code UBasedMovementUtils::ApplyMovementBaseChange}, which its based
     * movement runs ahead of the simulation tick.
     *
     * <p>The order inside matters and is not obvious:
     * <ol>
     *   <li>the location is taken from the entity <b>first</b>, so the base-relative offset the
     *       carry is computed from is exact rather than a tick out of date;</li>
     *   <li>the base's transform is then re-captured, which moves where {@code locationX()} says the
     *       body is by exactly one tick of the platform's travel — rotation included;</li>
     *   <li>that difference becomes {@link MoveEnv#baseCarry}, and the location is put <b>back</b>.
     *       The body has not moved yet: the solver sweeps the carry, and leaving the state
     *       pre-carried would have the tracker apply it a second time when that sweep reported what
     *       it achieved.</li>
     * </ol>
     *
     * <p>Which base is the one the last tick ended on ({@link #settleMovementBase}): nothing is looked for here.
     *
     * <p>⭐ A replay carries too, against the base where it is <b>now</b> — bases are not rewound (Unreal's
     * reconcile): the first replayed tick catches the body up with all the travel since the state it was put back
     * to, and the rest carry nothing, because the base does not move while they run. What the body would leave the
     * base with is then the last speed lived through, the replay having no travel of its own to measure.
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
            // body's tick — every kind that can say should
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
     * <b>What the body ends the tick standing on</b> — Unreal's {@code CaptureFinalState}: found after the move, along
     * the body's own down, so a lift going down faster than a body falls is still under it (it carried the body
     * down first), and a body on a wall stands on what is on the wall.
     *
     * <p>Still on the same base, the body is not re-measured against it (Unreal's guard against creep); on another, or
     * off, it is, with the world location kept.
     */
    private void settleMovementBase(@Nullable CharacterMoveBlock legs) {
        Entity entity = hostEntity();
        if (entity == null) {
            return;
        }
        if (target instanceof PhysicsMovementTarget) {
            // the joints carry it: what it stands on moves it in the physics, not as a base of this mover's (doc 61)
            state.setMovementBase(null);
            leftAt(entity);
            return;
        }
        MovementBase held = state.liveMovementBase();
        boolean grounded = legs != null && legs.grounded;
        MovementBase standing = based.find(entity, grounded, upDirection(baseUp), held);
        if (standing != null && state.isOnMovementBase(standing)) {
            if (standing != held) {
                state.rebindMovementBase(standing);
            }
            if (!state.isCarriedByBase()) {
                state.setMovementBase(standing); // down on the deck it jumped off: carried by it again
            }
        } else if (standing == null && !grounded && held != null && stillOffItsDeck()) {
            // off it into the air — a jump, a step off its edge: still measured against it, not carried (MoveState's
            // carriedByBase says why)
            state.leaveMovementBase();
        } else {
            state.setMovementBase(standing);
        }
        leftAt(entity);
    }

    /**
     * Whether a body in the air off its base is still only that — a jump, a fall off its edge — rather than gone off on
     * its own: swimming, flying, gliding, or further than {@link #OFF_THE_DECK} from where it left the deck. Gone, it is
     * measured in the world again: the two ends' small disagreement about how the deck is turned grows with the distance
     * from it, and in the world there is none. Read off the state, so the two ends let go on the same frame.
     */
    private boolean stillOffItsDeck() {
        if (!com.lowdragmc.entitystudio.core.movement.MovementModes.FALLING.equals(state.modeId)) {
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
     * <b>Carries the body once more after the level has ticked</b> — Unreal's based movement tick after its base's
     * (for a simulated base, after physics): what moved the base after this body's own tick — a rigid body stepped
     * once the entities have moved, an entity that ticks after this one — moves the body now, so the two are drawn
     * together rather than the body a tick behind. Run for every body on a base by {@link BasedRiders}; a base that
     * moved before the body's tick has already carried it, and this finds nothing to do.
     *
     * <p>The same carry as the tick's own: swept, the body sliding along the base where something stops it, the
     * facing turned by the base's turn about the body's up; the location stays where it is on the base. A watched body
     * is only put back on its base where this client draws it now ({@link #presentReplicated}'s rule).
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
        if (interpolating) {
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

    /** What the base carried and turned the body by at the start of its last live frame (path A) — the debugger's. */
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

    /** A live frame's carry at its start, for the event and the debugger. ⚠️ What was asked: a wall stopping part of it is not taken off. */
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
     * After a tick this copy simulated: off the base it was telling about — onto another, or off any — the event is told
     * nothing, once, and what it had not told yet is dropped (Unreal's {@code UpdateBasedMovementScheduling}). Onto one,
     * the frame it got on is the first it tells about. With Supports Based Movement off nothing is kept, as Unreal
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
     * The carry outside a tick — after the level's ({@link #carryAfterTick}) and after a correction ({@link
     * #applyPendingCorrection}): the base's travel since its last capture, swept; the body sliding along the base
     * where something stops it; the facing turned by the base's turn about the body's up.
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
            // ⚠️ the sweep writes the carry into deltaMovement, and left there the next tick reads it as a shove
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
     * {@code Entity.move} drops a move whose square length is this or less — about 3e-4 of a block — so a carry this
     * small is put rather than swept: swept, a creeping base (a rigid body settling, a rider near a slow turn's pivot)
     * would leave its rider behind a sliver at a time.
     */
    private static final float TOO_SMALL_TO_SWEEP = 1e-7f;

    /**
     * Where the body was left by the last thing that settled its base — the end of its tick, the carry after the
     * level's. Somewhere else at the next tick, something else moved it (a teleport, a piston), and what it stands on
     * is asked again before anything carries it. In another level, the base it had is let go first: a key names a base
     * only in its own level.
     */
    private double leftAtX = Double.NaN;

    private double leftAtY;
    private double leftAtZ;

    @Nullable
    private net.minecraft.world.level.Level leftAtLevel;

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
    private final com.lowdragmc.entitystudio.core.movement.MoveExecutor.SweepResult carryAfterTickSweep =
            new com.lowdragmc.entitystudio.core.movement.MoveExecutor.SweepResult();

    /**
     * <b>Where this body is heading, if nothing changes</b> — Unreal's
     * {@code UMoverComponent::GetPredictedTrajectory}.
     *
     * <p>Runs the real solver forward on a copy of this mover's state, against an executor that
     * touches no world — so every mode, layered move, transition and modifier is honoured, because
     * they are the same objects. {@link MovePredictor} says what a prediction cannot know (walls,
     * the world changing, new input, a modifier ending); all four matter and none is a bug.
     *
     * <p>⚠️ The samples are <b>offsets from where the body is now</b>, not world positions, because
     * a world position is exactly the number a float cannot hold far from spawn — the same trap the
     * plane constraint fell into. (The solver does have a position to give now; that is not the
     * reason, and it was half of it when this was written.)
     *
     * <p>⚠️⚠️ The returned trajectory belongs to this mover and is <b>refilled by the next call</b>.
     * Read what you need before asking again; do not keep it.
     *
     * @param dt      seconds per step; this mover's own tick length is the faithful choice
     * @param samples how many steps, capped at {@link MoveTrajectory#MAX_SAMPLES}
     */
    public MoveTrajectory predictTrajectory(float dt, int samples) {
        int wanted = Math.max(1, Math.min(samples, MoveTrajectory.MAX_SAMPLES));
        // ⚠️ Built on first use and kept: a mover that never predicts pays nothing, and one that
        // draws a trajectory every frame allocates once. Grown, never shrunk, for the same reason.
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
     * Where a prediction leaves the body — what {@link #predictMovement} hands over.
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
     * <b>Where this body is heading, if nothing changes</b> — Unreal's {@code GetPredictedTrajectory}, read at its end:
     * the real movement run forward on a copy, every mode, layered move, transition rule and modifier honoured because
     * they are the same objects. An AI asking whether it is about to walk off a ledge, a camera leading the body, an
     * animation starting a stop before the body stops.
     *
     * <p>⚠️ An offset, not a place: a world position is the number a float is worst at. ⚠️⚠️ A prediction cannot see
     * walls, cannot see the world change, and assumes the same input is held the whole way — read the mode rather than
     * assume a walking body is still walking at the end of it.
     *
     * @param seconds how far ahead, in seconds
     * @param samples how many steps to get there — fewer is not just cheaper but different, since acceleration and
     *                mode changes are decided per step; one a tick, twenty a second, is what the real run does
     * @return where it ends up; nothing moved when it looks no time ahead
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
     * <b>Tells the tree that the body was stopped by something</b> — Unreal's
     * {@code UMoverComponent::HandleImpact}, which broadcasts for the same reason.
     *
     * <h2>⚠️⚠️⚠️ Not while resimulating</h2>
     *
     * <p>A correction rewinds and re-runs every tick since; a client that had already thudded into
     * a wall would thud again, once per replayed tick, and the count would depend on how late the
     * packet was. {@link MoveEnv#resimulating} is the only thing that can tell a lived tick from a
     * re-run one, which is exactly what it is for — the same distinction a layered move uses to
     * avoid re-firing its own start.
     *
     * <p>⚠️ So an impact is raised on the machines that <b>simulate</b> the body: the server always,
     * and the client predicting its own. A simulated proxy never solves, so it never reports one —
     * which is honest rather than a gap: a proxy is being told where a body is, not working it out.
     */
    private void announceImpact() {
        if (env.resimulating || !impacts.hasImpact() || impactDelegate.isEmpty()) {
            return;
        }
        impactDelegate.broadcast(impacts.impact().on(hostEntity()));
    }

    /**
     * <b>Puts the simulated orientation onto the body.</b> Once per tick, whatever drove it.
     *
     * <p>Here rather than inside {@link #solve} because not every role solves: a proxy is told its
     * orientation over the wire and a replay solves a dozen times for one real tick. What every role
     * has in common is that at the end of its tick, {@link MoveState} holds the answer and the
     * world does not yet.
     *
     * <h2>The body and the look are two angles, and only sometimes the same one</h2>
     *
     * <p>With something steering they are Unreal's Pawn rotation and Controller rotation: the body
     * runs where the stick points, the head looks where the camera does, and the difference is what
     * an aim offset is made of. Minecraft keeps both — {@code yBodyRot} beside {@code yRot} — so
     * this maps onto vanilla rather than inventing anything, and it keeps {@code yRot} meaning what
     * every vanilla system reads it as (ray casts, aggro, {@code getLookAngle}, the camera).
     *
     * <p>With nothing steering there is one answer and both get it, which is what an AI mob or a
     * {@code studio_entity} has always done.
     *
     * <h2>Two things it must not do</h2>
     *
     * <ul>
     *   <li><b>Turn a host it does not own.</b> A mount without {@code CONTROL} says in as many words that
     *       nothing about the host changes; its mover reads the pig and reports it, and a pig turned
     *       by both its own AI and a decorative pair of wings is the two-authorities failure that
     *       does not throw.</li>
     *   <li><b>Overwrite a look that arrived from the network.</b> A simulated proxy is told where
     *       its subject is looking by vanilla's own rotation packet, on its own schedule; writing
     *       the body angle over it would delete the aim offset on every copy except the one being
     *       played.</li>
     * </ul>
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
     * The entity being moved.
     *
     * <p><b>The tree's owner is the answer</b> — {@code PrefabInstance} is the mechanism for "the
     * tree knows what it is running in", and it is the same on both sides, since the server holds
     * trees too (doc 17 §3'). No entity class holds a mover in a field any more.
     *
     * <p>The target is consulted first only because it can be <i>given</i> one directly: a test
     * builds a mover with no tree behind it and hands it an entity, and a mover whose target was
     * reassigned should move what it was handed rather than what its tree says. On a tree the two
     * agree — {@link #tickMovement} fills the target from exactly this context.
     */
    @Override
    @Nullable
    public Entity hostEntity() {
        if (target instanceof EntityMovementTarget entityTarget) {
            return entityTarget.entity();
        }
        if (target instanceof PhysicsMovementTarget physical) {
            return physical.entity();
        }
        return super.hostEntity();
    }

    // ---- the body's stance, and the shape it wears (doc 28 §4) ----

    /**
     * What the modes want the body to be doing with itself this tick.
     *
     * <p>The base mover has no legs and asks for nothing but to stand; a body that never leaves
     * {@link Stance#STANDING} is a body with no crouch, and it did not have to declare that anywhere.
     * {@code CharacterMovementComponent} reads its answer off the state its modes wrote.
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

    private final java.util.function.Predicate<com.lowdragmc.entitystudio.core.tags.GameplayTag> heldBySimulation =
            tag -> env.tags.heldBySimulation(state, tag, false);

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

    /**
     * Decides this tick's pose and box and refreshes the entity when the box changed. Runs after the simulation on the
     * copy that owns the body. With no shape on the tree the pose is simply what was asked.
     */
    private void settleStance(Entity entity) {
        BodyShapeComponent shape = bodyShape();
        Stance wanted = requestedStance();
        com.lowdragmc.entitystudio.runtime.body.TaggedShape row = null;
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
     * <b>Tells vanilla what this body is doing</b>, for the systems that read its own flags.
     *
     * <p>The mirror image of {@code MoveEnvSampler}: that reads the world into the simulation, this
     * writes the simulation's answer back out to the four bits vanilla keeps on the entity. Neither
     * is an authority on the other — each of these is a value <i>we</i> decided, being published to
     * the code that already reads it.
     *
     * <p>Why it has to happen at all: these bits are set from the keyboard, outside {@code travel},
     * so suppressing the integrator never touched them (doc 28 §1.3). A driven dragon whose mover
     * has no crouch still crouched when its rider held shift — {@code Player.maybeBackOffFromEdge}
     * reads {@code isShiftKeyDown()} <i>inside</i> {@code Entity.move}, so it would not walk off a
     * ledge either.
     *
     * <p>Each is a re-assert rather than a suppression, which is this project's rule for vanilla
     * state it wants to own: the vanilla writes still happen and are simply overwritten by the
     * answer the simulation reached, so anything vanilla does <i>besides</i> setting the bit —
     * sending the sneak packet, its own bookkeeping — carries on.
     */
    private void publishVanillaFlags(Entity entity) {
        if (!(entity instanceof net.minecraft.world.entity.LivingEntity living)) {
            return;
        }
        Stance stance = stance();
        // shift: what Entity.move's edge protection, the nametag and the scaffolding read
        living.setShiftKeyDown(stance == Stance.CROUCHING);
        living.setSwimming(stance == Stance.SWIMMING);
        if (this instanceof CharacterMovementView legs) {
            living.setSprinting(legs.isSprinting());
        }
        if (entity instanceof net.minecraft.world.entity.player.Player player) {
            // ⚠️ Written every tick from our state, which is what switches vanilla's own toggle off
            // in practice: LocalPlayer.aiStep's double tap and its clear-on-landing both write this
            // field, and both are simply overwritten here on the tick that follows. The mixin stops
            // the toggle from being SENT; this is what makes the value right on both sides.
            var legs = state.peek(CharacterMoveBlock.TYPE);
            player.getAbilities().flying = legs != null && legs.flying && player.getAbilities().mayfly;
        }
    }

    /**
     * The {@code body_shape} on this mover's tree, or null — the authored answer to how much room
     * the body takes up, which {@link BodyShapes} resolves against the mover's stance.
     *
     * <p>The reference is cached by structure epoch like {@link #producers()}, and <b>not</b>
     * filtered by {@code isActive} on the way in: a component switched off in the Inspector changes
     * no structure, so the filter would have gone stale. Callers ask {@code isActive()} at the moment
     * they use it.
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
     * Adds a group per mode, and one holding a group per transition, under this component's own rows.
     *
     * <p>Both hang off {@link #modes()} rather than off a field, so the annotation parser cannot
     * find them by itself. Thirty lines here is the whole price of a mover's behaviour being
     * authorable — the alternative, which this class had, was declaring each mode's numbers a second
     * time on the component.
     */
    @Override
    public void buildConfigurator(ConfiguratorGroup father) {
        super.buildConfigurator(father); // this component's own @Configurable rows
        ModeTable table = modes();
        // ⭐ A group per settings bundle, before the modes, because these are the numbers several
        // of them share. What is here is decided by what the modes declared — a mover with no swim
        // has no swimming group at all, which is the whole point of a collection.
        for (MovementSettings bundle : settings.all()) {
            addGroup(father, bundle.displayName(), bundle, false);
        }
        for (MovementMode mode : table.all()) {
            addGroup(father, mode.id(), mode, false);
        }
        // ⚠️ The rules in ONE group after the modes, FOLDED, and each rule in it folded too. A
        // character puts a rule on every mode it may interrupt, each with two flags an author rarely
        // touches: open they ran the Inspector a whole screen past the modes, and folded, a bar
        // apiece among the modes still did.
        ConfiguratorGroup rules = new ConfiguratorGroup("es.movement.transitions", true);
        for (MovementMode mode : table.all()) {
            // titled by both, since the same rule may be on more than one mode
            for (MoveTransition transition : table.transitionsOf(mode.id())) {
                addGroup(rules, mode.id() + " > " + transition.id(), transition, true);
            }
        }
        for (MoveTransition transition : table.transitions()) {
            addGroup(rules, transition.id(), transition, true);
        }
        if (!rules.getConfigurators().isEmpty()) {
            father.addConfigurators(rules);
        }
    }

    /** A named, collapsible box — omitted entirely when the thing has nothing to tune. */
    private static void addGroup(ConfiguratorGroup father, String title, Object annotated, boolean folded) {
        ConfiguratorGroup group = new ConfiguratorGroup(title, folded);
        ConfiguratorParser.createConfigurators(group, annotated);
        if (annotated instanceof com.lowdragmc.entitystudio.core.movement.modes.WalkingMode walking) {
            TurnGeneratorRows.add(group, walking);
        }
        if (!group.getConfigurators().isEmpty()) {
            father.addConfigurators(group);
        }
    }

    /**
     * The modes' and transitions' authored numbers, each under its own id.
     *
     * <p>By id and never by position: registration order can differ between installations once a
     * third mod adds a mode, and a positional encoding would silently give one mode another's
     * numbers. It is the same reason {@code MoveStateBlock} is reached through a registered type.
     *
     * <p>Modes and transitions are kept in <b>separate</b> maps rather than one flat one, because
     * nothing stops a transition and a mode sharing an id — they are different kinds of thing and
     * the ids are authored by different people. Flattened, the collision would look like a mode
     * loading a transition's numbers, which is a silent nonsense rather than an error.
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
        // every map written even when empty, so a nested prefab's override of one entry is not an
        // override of the whole map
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
        // absent means "written before this thing had that number", which must leave its own default
        // standing rather than zero it
        if (from.get(id) instanceof CompoundTag one) {
            PersistedParser.deserializeNBT(one, annotated, provider);
        }
    }
}
