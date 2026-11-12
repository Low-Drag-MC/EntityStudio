package com.lowdragmc.entitystudio.core.movement;

import com.lowdragmc.entitystudio.core.movement.turn.TurnGenerator;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import java.util.List;
import org.jetbrains.annotations.Nullable;

/**
 * One way of moving — walking, falling, swimming, a dragon's glide.
 *
 * <p><b>An object with authored numbers and no simulation state.</b> A mode is created per mover, so
 * a boss can walk faster than the zombie next to it, and its {@code @Configurable} fields become
 * inspector rows and NBT through the component that holds it. What it may <i>not</i> have is a field
 * it writes during a tick: per-mover simulation state goes in a {@link MoveStateBlock} it declares
 * and reaches through {@link MoveState#block(MoveStateBlockType)}, which is what a rollback restores.
 * A mode that remembered something in a plain field would survive the rollback and desynchronise,
 * and it would do so silently.
 *
 * <p>That rule is <b>mechanically enforced</b>: every non-static field on an implementation must
 * carry {@code @Configurable} or {@code @Persisted}, so "authored number" and "state I am keeping"
 * are distinguishable by a test rather than by reading the code. Adding a bare field turns the guard
 * red. This is the one place we are stricter than Mover, which relies on the same rule being
 * remembered.
 *
 * <p><b>Objects in a registry, not an enum with a switch.</b> This is the single biggest lesson from
 * Unreal's {@code UCharacterMovementComponent}: adding a movement mode there means
 * {@code MOVE_Custom}, a four-bit id, an empty {@code PhysCustom} hook and edits in seven places,
 * which is why almost nobody does it and why Epic's own answer (Mover 2.0) replaced it with exactly
 * this shape. Here a dragon adds a glide by writing one class and putting it in its own
 * {@link ModeTable}; nothing in this package is touched.
 *
 * <p><b>Implementations are subclassable, on purpose.</b> Mover reuses walking four times over
 * ({@code USimpleWalkingMode} → {@code USmoothWalkingMode} → {@code USimpleSpringWalkingMode}) and a
 * mode "like walking but…" is the common case. These used to be final classes with private
 * constructors and a static {@code INSTANCE}, which made that impossible for no benefit —
 * statelessness was never what the {@code final} was protecting.
 */
public interface MovementMode {

    /**
     * <b>Which state blocks this mode keeps between ticks.</b>
     *
     * <p>What a mover declares its state to be is the union of this over the modes it builds — so a
     * dragon's mover carries a dragon's blocks and nothing else, and adding a mode brings its block
     * with it rather than needing a second edit somewhere.
     *
     * <p>⚠️ <b>A block a mode reaches for and did not declare is not replicated.</b> It exists in
     * memory and works locally, and a watcher never hears about it — which is a divergence with
     * nothing to see. Declaring is therefore not optional for any mode that calls
     * {@link MoveState#block}; {@code MovementModeContractTest} checks the built-in ones.
     *
     * <p>Empty by default, because a mode with no memory of its own is a perfectly good mode: it
     * reads the velocity, the settings and this tick's input and writes a proposed move.
     */
    default List<MoveStateBlockType<?>> stateBlocks() {
        return List.of();
    }

    /**
     * <b>Which bundles of authored numbers this mode reads</b> — Unreal's
     * {@code SharedSettingsClasses}, which every shipped mode fills in its own constructor
     * ({@code WalkingMode.cpp:22}, {@code FallingMode.cpp:28}, …).
     *
     * <p>A mover materialises the union of this over the modes and transitions it was built from,
     * so a flying sword that has no ground mode carries no ground numbers — not in memory, not in
     * the Inspector, not on disk. That is the whole reason settings are a collection rather than
     * one struct; see {@link SharedSettings}.
     *
     * <p>⚠️ <b>A bundle a mode reads and did not declare is not there.</b>
     * {@link SharedSettings#get} answers null, exactly as Unreal's {@code FindSharedSettings} does,
     * and a mode that dereferenced it anyway would be a mode that only works beside whichever other
     * mode happened to declare it. Declaring is therefore not optional;
     * {@code MovementModeContractTest} checks the built-in ones.
     *
     * <p>Empty by default: a mode with numbers of its own and no shared ones is a perfectly good
     * mode.
     */
    default List<MovementSettingsType<?>> sharedSettingsClasses() {
        return List.of();
    }

    /**
     * <b>Which input blocks this mode reads</b> — the character block's push, look and buttons, or a block
     * of its own feature's ({@link MoveInput#intentBlock}).
     *
     * <p>⚠️ <b>Ours, not Unreal's.</b> Its modes read input with {@code FindDataByType} and declare
     * nothing ({@code WalkingMode.cpp:41}), so nothing there can say which inputs a mover responds to. Here
     * a mover class's answer is the union of this over the modes it builds, which is what the editor lists
     * a mover's inputs by and what a script writing a block the target does not read is warned with.
     * Undeclared, the block still reaches the mode — the request carries it either way — but the editor does not
     * list it under this mover, and a script writing it is told nothing here reads it.
     *
     * <p>Empty by default: a mode that reads no input is a perfectly good mode (a homing sword). The character
     * block need not be named — every mover reads it ({@code MovementComponent.inputBlocksRead}).
     */
    default List<MoveIntentBlockType<?>> inputBlocks() {
        return List.of();
    }

    /** Namespaced registry id — {@code "es:walking"}, {@code "mymod:glide"}. Stable across sides. */
    String id();

    /**
     * <b>How this mode turns the body</b>, or null to use the solver's default — Unreal's
     * {@code TurnGenerator}, an {@code EditAnywhere, Instanced} property that
     * {@code UWalkingMode}, {@code UNavWalkingMode} and their async twins each carry
     * ({@code WalkingMode.h}), and which {@code GenerateMove} lets replace the turn the shared
     * helper had already filled in.
     *
     * <p>⭐ <b>Per mode and not per mover</b>, which is the whole point of the slot being here: a
     * body that snaps its heading while walking and eases it while flying is two generators on two
     * modes, and neither mode has to know the other exists.
     *
     * <p>Null by default, and null means <i>the default rule</i> rather than <i>no turning</i> —
     * {@code MoveSolver} turns at {@code CharacterMovementSettings.turningRate} when a mode has no opinion, exactly
     * as Unreal falls back to {@code ComputeAngularVelocityDegrees(..., TurningRate)}.
     */
    @Nullable
    default TurnGenerator turnGenerator() {
        return null;
    }

    /**
     * Turn intent into a desired velocity and displacement. <b>Reads only its arguments and its own
     * authored numbers.</b>
     *
     * <p>Nothing here may touch the world: that is the half of the tick that has to be replayable,
     * and the executor is deliberately not a parameter.
     */
    void generateMove(MoveState state, MoveInput input, MoveEnv env, SharedSettings settings, ProposedMove out);

    /**
     * Apply the proposed move through the world and update the state from what actually happened.
     *
     * <p>The only place a mode may call {@code executor}. Also where a mode decides it is no longer
     * the right mode — by calling {@link ProposedMove#requestMode} on {@code proposed} — because
     * whether you have walked off a ledge is only knowable after trying to walk.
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
     * <b>The tags this mode gives a body while it runs</b> — Unreal's
     * {@code UBaseMovementMode::GameplayTags} ({@code MovementMode.h:112-114}): walking carries
     * {@link MoverTags#IS_ON_GROUND}, falling {@link MoverTags#IS_IN_AIR} and
     * {@link MoverTags#IS_FALLING}, and so on. What "is it in the air" is asked with, so a mode added
     * later is in the air to every reader by carrying the tag — see {@link MoverTags}.
     */
    default GameplayTagContainer gameplayTags() {
        return GameplayTagContainer.EMPTY;
    }

    /**
     * Whether this mode carries {@code tag} — Unreal's {@code UBaseMovementMode::HasGameplayTag}
     * ({@code MovementMode.cpp:133-141}). Unless {@code exact}, a parent is found too: {@code mover}
     * matches a mode carrying {@code mover.is_falling}.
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
     * <p><b>A question rather than a call, because the solver may not touch the world.</b> Fall
     * distance lives on the entity — it is written by {@code Entity.move}, which is the one piece of
     * vanilla this project deliberately keeps — so a mode that wanted to clear it would have to
     * reach out of the pure half of the tick. Instead the mode states the property and
     * {@code MovementComponent} acts on it, once, after the simulation. The same shape as
     * {@link #gameplayTags()}: a fact about the mode that somebody else consumes.
     *
     * <p>Takes the state because vanilla's own answer is not constant: climbing and creative flight
     * clear it unconditionally ({@code handleOnClimbable}, {@code Player.travel}), while a glide
     * clears it only while descending gently ({@code checkSlowFallDistance}).
     */
    default boolean clearsFallDistance(MoveState state) {
        return false;
    }

    /**
     * Entering this mode — Unreal's {@code Activate} ({@code MovementMode.h:51}), with the mover's
     * context as Unreal hands its modes the {@code FMoverSimContext}.
     *
     * <p><b>Runs again on every replay</b>, because switching modes is part of the simulation. It
     * may therefore touch {@link MoveState} and the blackboards on {@code env} and nothing else: a
     * sound played here would play once per correction, and a counter incremented outside the state
     * would drift by one each time. Whether this is a replay is {@link MoveEnv#resimulating}, and
     * the change that brought the body here — with the tick it happened on — is already on the
     * rollback blackboard ({@link CommonBlackboard#LAST_MODE_CHANGE_RECORD}), as Unreal writes it
     * between the old mode's {@code Deactivate} and this one's {@code Activate}.
     */
    default void onEnter(MoveState state, String from, MoveEnv env) {}

    /**
     * Leaving this mode — Unreal's {@code Deactivate}. Replayed, with the same restriction as
     * {@link #onEnter}.
     */
    default void onExit(MoveState state, String to, MoveEnv env) {}

    /**
     * <b>The rules that belong to this mode</b>, asked only while it runs and before the mover's
     * global ones — Unreal's {@code UBaseMovementMode::Transitions} ({@code MovementMode.h:108-110}).
     *
     * <p>Handed to the table when the mode is put on it ({@link ModeTable#put}), which keeps them
     * from then on: a mode's every field is authored data or nothing ({@code MovementModeContractTest}),
     * so a mode answers this by <i>making</i> its rules — a list built here, or a static one — rather
     * than holding a list of its own. More can be added for a mode after the fact with
     * {@link ModeTable#transition(String, MoveTransition)}.
     */
    default List<MoveTransition> transitions() {
        return List.of();
    }

    /**
     * This mode was put on a mover under {@code modeId} — Unreal's
     * {@code OnRegistered(ModeName, SimContext)} ({@code MovementMode.h:47}). Once per mover, when
     * its table is built or the mode is added to a running one.
     *
     * <p>⭐ Where a mode declares the rollback blackboard entries it keeps, as Unreal's do
     * ({@code SimpleWalkingMode.cpp:14-22}): {@code env.rollbackBlackboard.createEntry(...)}.
     *
     * <p>⚠️ There is no mode-level "the simulation was rolled back" — Unreal has none either. What a
     * mode derives and must forget on a correction goes on {@link MoveEnv#blackboard}, which a
     * correction clears; what it must wind back goes on {@link MoveEnv#rollbackBlackboard}.
     */
    default void onRegistered(String modeId, MoveEnv env) {}

    /** This mode was taken off a mover — Unreal's {@code OnUnregistered(SimContext)}. */
    default void onUnregistered(MoveEnv env) {}
}
