package com.lowdragmc.entitystudio.runtime.movement;

import com.lowdragmc.entitystudio.core.movement.MoveEnv;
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

    // ---- intent, accumulated between ticks ----

    private final Vector3f pendingInput = new Vector3f();
    private int pendingFlags;
    private float controlYaw;
    private float controlPitch;
    private boolean controlRotationSet;
    private boolean ignoreInput;

    public MoveState state() {
        return state;
    }

    public MoveSettings settings() {
        return settings;
    }

    public void setSettings(MoveSettings settings) {
        this.settings.copyFrom(settings);
    }

    public void setTarget(@Nullable IMovementTarget target) {
        this.target = target;
    }

    @Nullable
    public IMovementTarget target() {
        return target;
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
            target = new EntityMovementTarget(entity);
        }
        simulate(entity);
    }

    /** Sample the world, take the intent, solve, and let the target land the result. */
    protected void simulate(Entity entity) {
        MoveEnvSampler.sample(entity, env, settings);
        MoveInput input = consumeInput();
        input.tick = entity.tickCount;
        MoveSolver.step(state, input, env, settings, modes(), target, scratch);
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
