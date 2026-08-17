package com.lowdragmc.entitystudio.runtime.movement;

import com.lowdragmc.entitystudio.core.movement.MoveEnv;
import com.lowdragmc.entitystudio.core.movement.MoveInput;
import com.lowdragmc.entitystudio.core.movement.MoveSettings;
import com.lowdragmc.entitystudio.core.movement.MoveSolver;
import com.lowdragmc.entitystudio.core.movement.MoveState;
import com.lowdragmc.entitystudio.core.movement.ModeTable;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

/**
 * <b>Turns motion into movement</b> — the bottom of the chain, and the level that knows nothing
 * about intent.
 *
 * <p>Unreal's {@code UMovementComponent}: it has a velocity, it has something it moves
 * ({@link IMovementTarget}, their {@code UpdatedComponent}), it has the modes it can be in, and it
 * can push that thing through the world. It does not know whether anyone is steering, what a floor
 * is, or that legs exist.
 *
 * <p><b>Why the level exists at all.</b> Everything that moves without being steered lives here: a
 * projectile, a lift, a piece of scenery on a path, and — already on this project's roadmap — a
 * montage's root motion pushing a character through an attack. Folding it into the level above
 * would mean each of those carrying an intent buffer that is always zero and a controller that is
 * always null, which is precisely the position Unreal's {@code UProjectileMovementComponent} exists
 * to avoid.
 *
 * <p>Runs on the <b>tick</b>, never the frame. Movement has to be deterministic and replayable, and
 * an entity that is off screen has to keep moving.
 */
public abstract class MovementComponent extends ESComponent implements MovementView {

    /** The kind of mover this is, resolved through {@link MovementProfiles}. */
    @Configurable(name = "es.movement.profile")
    protected String profile = MovementProfiles.HUMANOID;

    protected final MoveState state = new MoveState();
    protected final MoveSolver.Scratch scratch = new MoveSolver.Scratch();
    protected final MoveEnv env = new MoveEnv();
    protected MoveSettings settings = MoveSettings.defaults();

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

    public String profile() {
        return profile;
    }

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
     * <p><b>Declared here, at the level that knows nothing about intent, floors or legs</b>, because
     * having several ways to move is orthogonal to being steered: a homing sword is armed, seeking or
     * returning, and it has no controller. This used to be implemented three levels up, on
     * {@link CharacterMovementComponent}, which meant anything wanting a mode machine had to inherit
     * a jump budget and a walk speed it would never read. That is the same mistake Unreal made by
     * welding its mode machine to {@code UCharacterMovementComponent} and {@code ACharacter}, and the
     * reason a floating boss there ends up routing around the component instead of using it.
     *
     * <p>Calling {@code super} is the extension path for the levels below: a dragon adds a glide to
     * whatever a character already had.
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

    // ---- velocity API (Unreal's UMovementComponent surface) ----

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
     * The intent for this tick. The base has none — nothing is steering it — so it is always zero,
     * which is exactly what "a thing with velocity and no driver" means.
     */
    protected MoveInput consumeInput() {
        pending.clear();
        return pending;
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
}
