package com.lowdragmc.entitystudio.runtime.movement;

import com.lowdragmc.entitystudio.core.movement.MoveEnv;
import com.lowdragmc.entitystudio.core.movement.MoveExecutor;
import com.lowdragmc.entitystudio.core.movement.MoveFlags;
import com.lowdragmc.entitystudio.core.movement.MoveInput;
import com.lowdragmc.entitystudio.core.movement.MoveSettings;
import com.lowdragmc.entitystudio.core.movement.MoveSolver;
import com.lowdragmc.entitystudio.core.movement.MoveState;
import com.lowdragmc.entitystudio.core.movement.ModeTable;
import com.lowdragmc.entitystudio.core.movement.MoveTransition;
import com.lowdragmc.entitystudio.core.movement.MovementMode;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.lowdraglib2.configurator.ConfiguratorParser;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.utils.PersistedParser;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.EndTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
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
 */
public abstract class MovementComponent extends ESComponent implements MovementView {

    /** Where a mode's authored numbers live inside {@code _additional}. */
    public static final String MODES_KEY = "modes";
    /** Where a transition's authored numbers live inside {@code _additional}. */
    public static final String TRANSITIONS_KEY = "transitions";

    /**
     * The numbers more than one mode reads.
     *
     * <p>A sub-configurable rather than a set of fields mirrored onto this class: the mirror is what
     * was here, and it silently disagreed with itself — {@code applySettings()} copied five
     * component fields over whatever {@link #setSettings} had just installed, so a profile could not
     * change a walk speed on a component that had ever been attached or deserialised. One
     * declaration, in {@link MoveSettings}, annotated where it lives.
     */
    @Configurable(name = "es.movement.settings", subConfigurable = true)
    protected final MoveSettings settings = new MoveSettings();

    protected final MoveState state = new MoveState();
    protected final MoveSolver.Scratch scratch = new MoveSolver.Scratch();
    protected final MoveEnv env = new MoveEnv();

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
    private boolean ignoreInput;

    private int rollbackEpoch;

    /**
     * Ticks since a replicated position last arrived, for a copy that is being told where it is.
     *
     * <p>Counted so that {@link SimulatedBackend} knows how long it has been guessing. Carrying a
     * velocity forward is only sound while the thing it is guessing about keeps confirming itself;
     * a connection that stalls would otherwise send the drawn body across the room and leave it
     * there, and the first packet back would be a teleport rather than a nudge.
     */
    private int sinceAuthoritative;

    /** Reused by {@link #drift}: one tick's displacement, allocated once per mover rather than per tick. */
    private final Vector3f driftDelta = new Vector3f();

    /** Whether the target is this mover's to move — see {@link #setTarget(IMovementTarget, boolean)}. */
    private boolean ownsTarget;

    public MoveState state() {
        return state;
    }

    public MoveSettings settings() {
        return settings;
    }

    public void setSettings(MoveSettings settings) {
        this.settings.copyFrom(settings);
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
        this.target = target;
        this.ownsTarget = owned && target != null;
        if (target != null) {
            // Seeded, not defaulted to zero. The facing is simulation state from here on, and a
            // mover installed on something already pointing somewhere would otherwise turn it to
            // due north on its first tick, having decided the body was facing 0 all along.
            state.yaw = target.yaw();
            state.pitch = target.pitch();
        }
    }

    @Nullable
    public IMovementTarget target() {
        return target;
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
     */
    public void setBackend(MoveBackend backend) {
        this.backend = Objects.requireNonNull(backend, "backend");
    }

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
        }
        if (state.modeId.isEmpty()) {
            state.modeId = modes.startingMode();
        }
        return modes;
    }

    // ---- velocity ----

    @Override
    public Vector3f velocity(Vector3f dest) {
        return dest.set(state.velocity);
    }

    public void setVelocity(float x, float y, float z) {
        state.velocity.set(x, y, z);
    }

    /** A one-off shove — knockback, an explosion, a dash. Added to whatever is already happening. */
    public void addImpulse(float x, float y, float z) {
        state.velocity.add(x, y, z);
    }

    public void stopMovementImmediately() {
        state.stop();
    }

    @Override
    public float horizontalSpeed() {
        return state.horizontalSpeed();
    }

    @Override
    public float verticalSpeed() {
        return state.velocity.y;
    }

    @Override
    public String modeId() {
        return state.modeId;
    }

    /**
     * Standing on something walkable.
     *
     * <p>The question stays universal even though the storage is not: an animation graph asks it of
     * whatever it is animating, and "no" is the honest answer for a flying sword rather than an
     * error. {@code peek} rather than {@code block}, so asking does not allocate the block on a
     * mover that has no legs.
     */
    @Override
    public boolean isGrounded() {
        var legs = state.peek(com.lowdragmc.entitystudio.core.movement.CharacterMoveBlock.TYPE);
        return legs != null && legs.grounded;
    }

    @Override
    public boolean isFalling() {
        var mode = modes().get(state.modeId);
        return mode != null && mode.isFalling();
    }

    @Override
    public boolean isSwimming() {
        var mode = modes().get(state.modeId);
        return mode != null && mode.isSwimming();
    }

    @Override
    public float maxSpeed() {
        var mode = modes().get(state.modeId);
        return mode == null ? settings.maxWalkSpeed : mode.maxSpeed(state, settings);
    }

    /** Straight up when there is no floor state to read — see {@link #isGrounded()}. */
    @Override
    public Vector3f groundNormal(Vector3f dest) {
        var legs = state.peek(com.lowdragmc.entitystudio.core.movement.CharacterMoveBlock.TYPE);
        return legs == null ? dest.set(0f, 1f, 0f) : dest.set(legs.groundNormal);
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
        if (!ignoreInput) {
            pendingInput.add(x, y, z);
        }
    }

    public void addInputVector(Vector3fc worldVector) {
        addInputVector(worldVector.x(), worldVector.y(), worldVector.z());
    }

    public void setIntentFlag(int flag, boolean on) {
        if (!ignoreInput) {
            pendingFlags = MoveFlags.with(pendingFlags, flag, on);
        }
    }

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

    private float bodyYaw() {
        IMovementTarget moved = target();
        if (moved != null) {
            return moved.yaw();
        }
        Entity entity = hostEntity();
        return entity == null ? 0f : entity.getYRot();
    }

    private float bodyPitch() {
        IMovementTarget moved = target();
        if (moved != null) {
            return moved.pitch();
        }
        Entity entity = hostEntity();
        return entity == null ? 0f : entity.getXRot();
    }

    /** Stops accepting intent — a stun, a cutscene, a dead pawn. Existing velocity still applies. */
    public void setIgnoreInput(boolean ignore) {
        this.ignoreInput = ignore;
        if (ignore) {
            pendingInput.zero();
            pendingFlags = MoveFlags.NONE;
        }
    }

    public boolean isInputIgnored() {
        return ignoreInput;
    }

    /**
     * Takes the accumulated intent and clears it — Unreal's {@code ConsumeInputVector}.
     *
     * <p>Exactly once per tick, from the simulation. Consuming it is what makes "several systems
     * each pushed a bit" add up to one decision instead of the last writer winning.
     */
    protected MoveInput consumeInput() {
        MoveInput input = pending;
        input.clear();
        input.intent.set(pendingInput);
        input.flags = pendingFlags;
        input.controlYaw = controlYaw();
        input.controlPitch = controlPitch();

        pendingInput.zero();
        // flags are held state, not edges: the solver turns "jump is down" into "jump was pressed".
        // Clearing them here would make a key held across a tick boundary read as a new press.
        return input;
    }

    /**
     * The simulation was corrected — tell everything that was watching.
     *
     * <p>Called by a backend that has just restored an older state, <b>before</b> it replays. Once
     * per correction, however many ticks are about to be re-run: what a watcher has to do is
     * resynchronise, and telling it fifteen times would have it do that fifteen times.
     *
     * <p>Reaches the modes (Mover does the same) and, when this mover is on a prefab tree, every
     * component on it. A mover held directly by an entity has no tree and no watchers, which is the
     * ordinary server case.
     *
     * <p><b>Not</b> {@link #onSimulationRollback()}, which this class inherits from
     * {@link ESComponent} and deliberately leaves as a no-op. That one means "you were watching a
     * mover that got corrected"; this one means "you are the mover, announce it". Naming them the
     * same made the subtree walk call back into the mover that started it.
     */
    void notifySimulationRollback() {
        rollbackEpoch++;
        ModeTable table = modes();
        for (MovementMode mode : table.all()) {
            mode.onSimulationRollback(state);
        }
        if (owner() != null) {
            owner().rollbackSubtree();
        }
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
     * The prefab tree's tick hook — <b>only</b> when this component is on a tree.
     *
     * <p>Two things could otherwise reach a mover in one tick: the entity that holds it directly,
     * and the tree walk if it is also mounted on one. Solving twice would just move it at double
     * speed with nothing to indicate why, so which driver owns it is decided by where it is
     * attached rather than by a counter. An earlier version guarded on {@code Entity.tickCount},
     * which is incremented by {@code ServerLevel.tickNonPassenger} and not by {@code Entity.tick()}
     * — so it silently skipped every tick in any test that drove an entity by hand.
     */
    @Override
    public void updateTick() {
        if (owner() != null) {
            tickMovement();
        }
    }

    /** Simulate one tick. Called by whichever thing owns this mover, exactly once per tick. */
    public void tickMovement() {
        Entity entity = hostEntity();
        if (entity == null) {
            return;   // nothing to move: an editor preview, or a tree with no host
        }
        if (target == null) {
            // Found rather than given, which is the whole difference: this mover was authored onto a
            // prefab tree and the tree happens to be running on somebody's entity. It may read that
            // entity; it may not move it.
            setTarget(new EntityMovementTarget(entity), false);
        }
        adoptProxyRoleIfNotOurs(entity);
        backend.tick(this, entity);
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
     * of those, and the prefab-tree one has nobody to assign it anything. A host that does know —
     * {@code StudioEntity} — seeds the role itself from {@link MovementRole#unclaimed}.
     */
    private void adoptProxyRoleIfNotOurs(Entity entity) {
        if (role == MovementRole.AUTHORITY && (entity.level().isClientSide || !ownsTarget)) {
            setRole(MovementRole.SIMULATED);
            setBackend(SimulatedBackend.INSTANCE);
        }
    }

    // ---- the pieces a backend composes ----
    //
    // Package-visible rather than public: they are the inside of a tick, and the order they run in
    // is a backend's business, not a caller's. Split apart because replay needs them separately —
    // it hands back a recorded input instead of taking a fresh one, and it runs the pair many times
    // for one real tick.

    /** Reads the world into this tick's {@link MoveEnv}. */
    void sampleEnv(Entity entity) {
        MoveEnvSampler.sample(entity, env, settings);
    }

    /**
     * Says that somebody authoritative just placed this mover, so the guessing can start again.
     *
     * <p>Called from wherever a replicated position lands — {@code StudioEntity.lerpTo} today.
     */
    public void notePositionReplicated() {
        sinceAuthoritative = 0;
    }

    /** How many ticks a proxy has been carrying its own position forward unconfirmed. */
    int ticksSinceAuthoritative() {
        return sinceAuthoritative;
    }

    /**
     * Carries the entity forward by the velocity it already has — <b>no mode, no intent, no
     * gravity</b> — and returns whether it was allowed to.
     *
     * <p>What a proxy does between two replicated positions. Deliberately not a solve: a proxy has
     * no idea what the thing it is drawing is trying to do, and a mode asked to move something with
     * zero intent would apply friction and bring it to a halt between updates, which is a worse
     * guess than "carry on". Gravity is left out for the same reason it is not added twice — the
     * replicated velocity is a per-tick displacement that already has this tick's gravity in it.
     *
     * <p>The sweep is the ordinary one, so a guess still cannot walk through a wall: if the server
     * is about to be stopped by something, this copy is stopped by the same thing at the same place.
     *
     * <p><b>Only call this if the target is yours</b> ({@link #ownsTarget}). There is no second guard
     * here on purpose: two of them meant neither could be tested on its own, and a mutation that
     * removed either one changed nothing anybody could observe.
     */
    boolean drift(Entity entity) {
        if (target == null || ++sinceAuthoritative > MAX_DRIFT_TICKS) {
            return false;
        }
        Vec3 velocity = entity.getDeltaMovement();
        driftDelta.set((float) velocity.x, (float) velocity.y, (float) velocity.z);
        target.sweep(driftDelta, scratch.sweep);
        return true;
    }

    /**
     * How long a proxy may carry on without being told where it is, in ticks.
     *
     * <p>Half a second. A position arrives every {@code updateInterval} ticks while an entity is
     * moving — two, for {@code studio_entity} — so ten is far outside anything a working connection
     * produces and well inside the distance a guess stays worth making.
     */
    private static final int MAX_DRIFT_TICKS = 10;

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
        MoveSolver.step(state, input, env, settings, modes(), executor, scratch);
        if (target != null) {
            target.setRotation(state.yaw, state.pitch);
        }
    }

    /**
     * The entity being moved, however this component was attached.
     *
     * <p>Two ways in, on purpose. On a prefab tree the answer comes down through
     * {@code PrefabContext} — that is the mechanism for "the tree knows what it is running in".
     * Held directly by an entity there is no tree at all, which is the case that matters most: the
     * server has no prefab trees, and movement is the first thing that has to run there anyway.
     */
    @Nullable
    protected Entity hostEntity() {
        if (target instanceof EntityMovementTarget entityTarget) {
            return entityTarget.entity();
        }
        return owner() == null ? null : owner().context().hostEntity();
    }

    // ---- inspector and NBT for the modes ----

    /**
     * Adds a group per mode and per transition, under this component's own rows.
     *
     * <p>Both hang off {@link #modes()} rather than off a field, so the annotation parser cannot
     * find them by itself. Thirty lines here is the whole price of a mover's behaviour being
     * authorable — the alternative, which this class had, was declaring each mode's numbers a second
     * time on the component.
     */
    @Override
    public void buildConfigurator(ConfiguratorGroup father) {
        super.buildConfigurator(father);   // the shared settings, from @Configurable
        ModeTable table = modes();
        for (MovementMode mode : table.all()) {
            addGroup(father, mode.id(), mode);
        }
        for (MoveTransition transition : table.transitions()) {
            addGroup(father, transition.id(), transition);
        }
    }

    /** A named, collapsible box — omitted entirely when the thing has nothing to tune. */
    private static void addGroup(ConfiguratorGroup father, String title, Object annotated) {
        ConfiguratorGroup group = new ConfiguratorGroup(title, false);
        ConfiguratorParser.createConfigurators(group, annotated);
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
        CompoundTag modeTags = new CompoundTag();
        for (MovementMode mode : table.all()) {
            put(modeTags, mode.id(), mode, provider);
        }
        CompoundTag transitionTags = new CompoundTag();
        for (MoveTransition transition : table.transitions()) {
            put(transitionTags, transition.id(), transition, provider);
        }
        if (!modeTags.isEmpty()) {
            root.put(MODES_KEY, modeTags);
        }
        if (!transitionTags.isEmpty()) {
            root.put(TRANSITIONS_KEY, transitionTags);
        }
        return root.isEmpty() ? EndTag.INSTANCE : root;
    }

    @Override
    public void deserializeAdditionalNBT(Tag tag, HolderLookup.@NotNull Provider provider) {
        if (!(tag instanceof CompoundTag root)) {
            return;
        }
        ModeTable table = modes();
        CompoundTag modeTags = root.getCompound(MODES_KEY);
        for (MovementMode mode : table.all()) {
            read(modeTags, mode.id(), mode, provider);
        }
        CompoundTag transitionTags = root.getCompound(TRANSITIONS_KEY);
        for (MoveTransition transition : table.transitions()) {
            read(transitionTags, transition.id(), transition, provider);
        }
    }

    private static void put(CompoundTag into, String id, Object annotated,
                            HolderLookup.Provider provider) {
        CompoundTag one = PersistedParser.serializeNBT(annotated, provider);
        if (!one.isEmpty()) {
            into.put(id, one);
        }
    }

    private static void read(CompoundTag from, String id, Object annotated,
                             HolderLookup.Provider provider) {
        // absent means "written before this thing had that number", which must leave its own default
        // standing rather than zero it
        if (from.get(id) instanceof CompoundTag one) {
            PersistedParser.deserializeNBT(one, annotated, provider);
        }
    }
}
