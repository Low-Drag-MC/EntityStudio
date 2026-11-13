package com.lowdragmc.entitystudio.core.movement;

import com.lowdragmc.entitystudio.core.movement.turn.TurnGenerator;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import java.util.List;
import org.jetbrains.annotations.Nullable;

/**
 * One way of moving — walking, falling, swimming, a dragon's glide.
 *
 * <p>An object with authored numbers and no simulation state. A mode is created per mover, so a boss can walk faster
 * than the zombie next to it, and its {@code @Configurable} fields become inspector rows and NBT through the
 * component that holds it. It may not have a field it writes during a tick: per-mover simulation state goes in a
 * {@link MoveStateBlock} it declares and reaches through {@link MoveState#block(MoveStateBlockType)}, which a rollback
 * restores. A plain field would survive the rollback and silently desynchronise.
 *
 * <p>Mechanically enforced: every non-static field on an implementation must carry {@code @Configurable} or
 * {@code @Persisted}, so a test tells "authored number" from "state I am keeping" and a bare field turns the guard
 * red. Stricter than Mover, which relies on the rule being remembered.
 *
 * <p>Objects in a registry, not an enum with a switch — the biggest lesson from Unreal's
 * {@code UCharacterMovementComponent}, where a new mode means {@code MOVE_Custom}, a four-bit id, an empty
 * {@code PhysCustom} hook and edits in seven places, which is why Mover 2.0 replaced it with this shape. A dragon adds
 * a glide by writing one class and putting it in its own {@link ModeTable}; nothing in this package is touched.
 *
 * <p>Implementations are subclassable, on purpose: Mover reuses walking four times over ({@code USimpleWalkingMode}
 * → {@code USmoothWalkingMode} → {@code USimpleSpringWalkingMode}), and "like walking but…" is the common case. They
 * were once final with a static {@code INSTANCE}, which prevented that for no benefit — statelessness was never what
 * the {@code final} protected.
 */
public interface MovementMode {

    /**
     * Which state blocks this mode keeps between ticks. A mover's state is the union of this over the modes it builds,
     * so a dragon's mover carries a dragon's blocks and nothing else, and adding a mode brings its block with it.
     *
     * <p>A block a mode reaches for and did not declare is not replicated: it works locally and a watcher never hears
     * of it, a divergence with nothing to see. So declaring is not optional for a mode that calls
     * {@link MoveState#block}; {@code MovementModeContractTest} checks the built-in ones.
     *
     * <p>Empty by default: a mode with no memory of its own reads the velocity, the settings and this tick's input and
     * writes a proposed move.
     */
    default List<MoveStateBlockType<?>> stateBlocks() {
        return List.of();
    }

    /**
     * Which bundles of authored numbers this mode reads — Unreal's {@code SharedSettingsClasses}, which every shipped
     * mode fills in its constructor. A mover materialises the union over the modes and transitions it was built from,
     * so a flying sword with no ground mode carries no ground numbers, in memory, the Inspector or on disk; see
     * {@link SharedSettings}.
     *
     * <p>A bundle a mode reads and did not declare is not there: {@link SharedSettings#get} answers null, as Unreal's
     * {@code FindSharedSettings} does, and a mode dereferencing it anyway would only work beside whichever other mode
     * happened to declare it. So declaring is not optional; {@code MovementModeContractTest} checks the built-in ones.
     * Empty by default.
     */
    default List<MovementSettingsType<?>> sharedSettingsClasses() {
        return List.of();
    }

    /**
     * Which input blocks this mode reads: the character block's push, look and buttons, or a block of its own
     * feature's ({@link MoveInput#intentBlock}).
     *
     * <p>Ours, not Unreal's: its modes read input with {@code FindDataByType} and declare nothing, so nothing there can
     * say which inputs a mover responds to. Here the union over a mover's modes is what the editor lists its inputs by
     * and what warns a script writing a block the target does not read. Undeclared, the block still reaches the mode
     * (the request carries it either way), but the editor does not list it under this mover, and a script writing it
     * is told nothing here reads it.
     *
     * <p>Empty by default (a homing sword reads no input). The character block need not be named: every mover reads it
     * ({@code MovementComponent.inputBlocksRead}).
     */
    default List<MoveIntentBlockType<?>> inputBlocks() {
        return List.of();
    }

    /** Namespaced registry id — {@code "es:walking"}, {@code "mymod:glide"}. Stable across sides. */
    String id();

    /**
     * How this mode turns the body, or null for the solver's default — Unreal's {@code TurnGenerator}, an
     * {@code EditAnywhere, Instanced} property that {@code UWalkingMode}, {@code UNavWalkingMode} and their async twins
     * each carry, and which {@code GenerateMove} lets replace the turn the shared helper already filled in.
     *
     * <p>Per mode, not per mover: a body that snaps its heading while walking and eases it while flying is two
     * generators on two modes, neither knowing of the other.
     *
     * <p>Null means the default rule, not no turning: {@code MoveSolver} turns at
     * {@code CharacterMovementSettings.turningRate} when a mode has no opinion, as Unreal falls back to
     * {@code ComputeAngularVelocityDegrees(..., TurningRate)}.
     */
    @Nullable
    default TurnGenerator turnGenerator() {
        return null;
    }

    /**
     * Turn intent into a desired velocity and displacement, reading only its arguments and its own authored numbers.
     * Nothing here may touch the world: this half of the tick has to be replayable, and the executor is deliberately
     * not a parameter.
     */
    void generateMove(MoveState state, MoveInput input, MoveEnv env, SharedSettings settings, ProposedMove out);

    /**
     * Apply the proposed move through the world and update the state from what actually happened. The only place a
     * mode may call {@code executor}, and where it decides it is no longer the right mode
     * ({@link ProposedMove#requestMode} on {@code proposed}): whether you walked off a ledge is only knowable after
     * trying to walk.
     */
    void simulate(
            MoveState state,
            MoveInput input,
            MoveEnv env,
            SharedSettings settings,
            ProposedMove proposed,
            MoveExecutor executor,
            MoveExecutor.SweepResult scratch);

    // ---- what other systems ask about a mode, so nobody has to compare id strings ----

    /**
     * The tags this mode gives a body while it runs — Unreal's {@code UBaseMovementMode::GameplayTags}: walking
     * carries {@link MoverTags#IS_ON_GROUND}, falling {@link MoverTags#IS_IN_AIR} and {@link MoverTags#IS_FALLING},
     * and so on. "Is it in the air" is asked with these, so a mode added later is in the air to every reader by
     * carrying the tag — see {@link MoverTags}.
     */
    default GameplayTagContainer gameplayTags() {
        return GameplayTagContainer.EMPTY;
    }

    /**
     * Whether this mode carries {@code tag} — Unreal's {@code UBaseMovementMode::HasGameplayTag}. Unless
     * {@code exact}, a parent is found too: {@code mover} matches a mode carrying {@code mover.is_falling}.
     */
    default boolean hasGameplayTag(GameplayTag tag, boolean exact) {
        GameplayTagContainer tags = gameplayTags();
        return exact ? tags.hasTagExact(tag) : tags.hasTag(tag);
    }

    /** Ceiling for this mode, so a normalised play rate has something to divide by. */
    default float maxSpeed(MoveState state, SharedSettings settings) {
        var character = settings.characterMovement();
        return character == null ? 0f : character.maxSpeed;
    }

    /**
     * Whether being in this mode means the world's fall-damage accumulator should be forgotten.
     *
     * <p>A question rather than a call, because the solver may not touch the world: fall distance lives on the entity,
     * written by {@code Entity.move} (the piece of vanilla this project keeps), so clearing it would reach out of the
     * pure half of the tick. The mode states the property and {@code MovementComponent} acts on it once, after the
     * simulation — like {@link #gameplayTags()}, a fact about the mode that somebody else consumes.
     *
     * <p>Takes the state because vanilla's answer is not constant: climbing and creative flight clear it
     * unconditionally ({@code handleOnClimbable}, {@code Player.travel}), a glide only while descending gently
     * ({@code checkSlowFallDistance}).
     */
    default boolean clearsFallDistance(MoveState state) {
        return false;
    }

    /**
     * Entering this mode — Unreal's {@code Activate}, with the mover's context as Unreal hands its modes the
     * {@code FMoverSimContext}.
     *
     * <p>Runs again on every replay, switching modes being part of the simulation, so it may touch {@link MoveState}
     * and the blackboards on {@code env} and nothing else: a sound played here would play once per correction, and a
     * counter outside the state would drift by one each time. Whether this is a replay is
     * {@link MoveEnv#resimulating}; the change that brought the body here, with its tick, is already on the rollback
     * blackboard ({@link CommonBlackboard#LAST_MODE_CHANGE_RECORD}), as Unreal writes it between the old mode's
     * {@code Deactivate} and this one's {@code Activate}.
     */
    default void onEnter(MoveState state, String from, MoveEnv env) {}

    /**
     * Leaving this mode — Unreal's {@code Deactivate}. Replayed, with the same restriction as
     * {@link #onEnter}.
     */
    default void onExit(MoveState state, String to, MoveEnv env) {}

    /**
     * The rules that belong to this mode, asked only while it runs and before the mover's global ones — Unreal's
     * {@code UBaseMovementMode::Transitions}.
     *
     * <p>Handed to the table when the mode is put on it ({@link ModeTable#put}), which keeps them: every field of a
     * mode is authored data ({@code MovementModeContractTest}), so a mode answers this by making its rules (a list
     * built here, or a static one) rather than holding a list. More can be added for a mode later with
     * {@link ModeTable#transition(String, MoveTransition)}.
     */
    default List<MoveTransition> transitions() {
        return List.of();
    }

    /**
     * This mode was put on a mover under {@code modeId} — Unreal's {@code OnRegistered(ModeName, SimContext)}. Once
     * per mover, when its table is built or the mode is added to a running one. Where a mode declares the rollback
     * blackboard entries it keeps, as Unreal's do: {@code env.rollbackBlackboard.createEntry(...)}.
     *
     * <p>There is no mode-level "the simulation was rolled back", nor in Unreal. What a mode derives and must forget on
     * a correction goes on {@link MoveEnv#blackboard}, which a correction clears; what it must wind back goes on
     * {@link MoveEnv#rollbackBlackboard}.
     */
    default void onRegistered(String modeId, MoveEnv env) {}

    /** This mode was taken off a mover — Unreal's {@code OnUnregistered(SimContext)}. */
    default void onUnregistered(MoveEnv env) {}
}
