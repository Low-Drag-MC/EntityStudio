package com.lowdragmc.entitystudio.runtime.movement;

import com.lowdragmc.entitystudio.runtime.event.ESEvent;
import com.lowdragmc.entitystudio.runtime.script.EsMovementTypeHandles;
import org.joml.Vector3dc;
import org.joml.Vector3f;

/**
 * The mover's simulation, told to whoever listens (doc 90 §7) — Unreal's {@code UMoverComponent} delegates a blueprint
 * can bind. The tags' are {@link MovementComponent#ON_GAMEPLAY_TAG_ADDED} and its pair.
 *
 * <p>Two kinds, as in Unreal:
 *
 * <ul>
 *   <li>Inside the simulation, every tick it runs, a correction's replays included: {@link #ON_PRE_SIMULATION_TICK},
 *       {@link #ON_POST_SIMULATION_TICK}. What a listener decides there has to follow from the state, as a mode's
 *       does.</li>
 *   <li>After the tick has settled, once, never for a replay: everything else. A correction's own changes are a round
 *       of their own, said so by {@code causedByRollback}.</li>
 * </ul>
 *
 * <p>Heard from any mount of the body: the mover is the one driving the entity the script rides.
 */
public final class MoverEvents {

    private MoverEvents() {}

    /** One simulation tick: its frame, its length and whether it is a replay. */
    public record SimulationTick(MovementComponent mover, int frame, float deltaSeconds, boolean resimulating)
            implements ESEvent.Timed {}

    /** The mode the body settled in changed. */
    public record ModeChanged(MovementComponent mover, String previous, String next, boolean causedByRollback) {}

    /** This copy was put back and replayed from {@code firstReplayedFrame}, throwing away up to {@code expungedFrame}. */
    public record Rollback(MovementComponent mover, int firstReplayedFrame, int expungedFrame) {}

    /** A teleport effect, done or refused: {@code to} is where it was asked to go. Doubles, as positions are. */
    public record Teleport(MovementComponent mover, Vector3dc from, float fromYaw, Vector3dc to, float toYaw) {}

    /** A movement mode transition fired, taking the body from one mode to another (or into the same again). */
    public record TransitionTriggered(MovementComponent mover, String transition, String from, String to) {}

    /** The tick's frame is finished with on this copy. */
    public record Finalized(MovementComponent mover) {}

    /**
     * Just before the simulation runs a tick: what is queued here (an instant effect, a layered move) is this tick's.
     * Runs where the body is simulated, and again on every replay of a correction ({@code resimulating}).
     *
     * @implNote Unreal's {@code OnPreSimulationTick}; {@link MovementComponent#addPreSimulationListener} in Java.
     */
    public static final ESEvent<MovementComponent, SimulationTick> ON_PRE_SIMULATION_TICK = tick(
                    "es:mover/pre_simulation_tick", "es.event.mover.pre_simulation_tick")
            .delegate(mover -> mover.preSimulationDelegate)
            .build();

    /**
     * Just after the simulation ran a tick. Runs where the body is simulated, and again on every replay. What is queued
     * here is next tick's; a client's queueing is refused here as anywhere outside its simulation.
     *
     * @implNote Unreal's {@code OnPostSimulationTick}.
     */
    public static final ESEvent<MovementComponent, SimulationTick> ON_POST_SIMULATION_TICK = tick(
                    "es:mover/post_simulation_tick", "es.event.mover.post_simulation_tick")
            .delegate(mover -> mover.postSimulationDelegate)
            .build();

    /**
     * The mode the body is in changed, from one settled tick to the next — once, not for each replayed tick. A change
     * and back within one tick, or a mode entered again, is no change here; the in-simulation Java hook
     * ({@link MovementComponent#addMovementModeChangedListener}) hears those. Every copy hears it, a watching one too.
     *
     * @implNote Unreal's {@code OnMovementModeChanged} as its interpolated proxies and its async backend raise it:
     *     after the frame, from what it settled in. Its synchronous backend raises it inside the simulation, which the
     *     Java hook is.
     */
    public static final ESEvent<MovementComponent, ModeChanged> ON_MOVEMENT_MODE_CHANGED = ESEvent.builder(
                    "es:mover/movement_mode_changed",
                    "es.event.mover.movement_mode_changed",
                    MovementComponent.class,
                    ModeChanged.class)
            .docs("es.event.mover.movement_mode_changed")
            .category("es.event.category.movement")
            .providedBy("es.event.provider.mover")
            .side(ESEvent.Side.BOTH)
            .subscriber((mover, listener) -> mover.onModeChanged(listener))
            .locator(MovementComponent.DRIVING_MOVER)
            .param(
                    "previousMode",
                    EsMovementTypeHandles.MOVEMENT_MODE,
                    "es.event.param.previous_mode",
                    ModeChanged::previous)
            // not "next": the Event node has an output of that name
            .param("newMode", EsMovementTypeHandles.MOVEMENT_MODE, "es.event.param.new_mode", ModeChanged::next)
            .param(
                    "causedByRollback",
                    Boolean.class,
                    "es.event.param.caused_by_rollback",
                    ModeChanged::causedByRollback)
            .filter(
                    "mode",
                    "es.event.filter.new_mode",
                    EsMovementTypeHandles.MOVEMENT_MODE,
                    (mode, changed) -> mode.equals(changed.next()))
            .build();

    /**
     * This copy's prediction was corrected: put back and replayed. Once per correction, after it, however many ticks
     * were replayed. The server never is.
     *
     * @implNote Unreal's {@code OnPostSimulationRollback}, raised there before the replay; here once it is done, when a
     *     script can act on the corrected state. {@code ESComponent.onSimulationRollback} is the Java hook, before.
     */
    public static final ESEvent<MovementComponent, Rollback> ON_SIMULATION_ROLLBACK = ESEvent.builder(
                    "es:mover/simulation_rollback",
                    "es.event.mover.simulation_rollback",
                    MovementComponent.class,
                    Rollback.class)
            .docs("es.event.mover.simulation_rollback")
            .category("es.event.category.movement")
            .providedBy("es.event.provider.mover")
            .side(ESEvent.Side.CLIENT)
            .delegate(mover -> mover.rollbackDelegate)
            .locator(MovementComponent.DRIVING_MOVER)
            .param(
                    "firstReplayedFrame",
                    Integer.class,
                    "es.event.param.first_replayed_frame",
                    Rollback::firstReplayedFrame)
            .param("expungedFrame", Integer.class, "es.event.param.expunged_frame", Rollback::expungedFrame)
            .build();

    /**
     * A teleport effect put the body where it was asked, told after the tick. Not for a replay, nor for a teleport
     * from outside the movement (a command, the server correcting it).
     *
     * @implNote Unreal's {@code OnTeleportSucceeded}.
     */
    public static final ESEvent<MovementComponent, Teleport> ON_TELEPORT_SUCCEEDED = teleport(
                    "es:mover/teleport_succeeded", "es.event.mover.teleport_succeeded")
            .delegate(mover -> mover.teleportSucceededDelegate)
            .build();

    /**
     * A teleport effect found no room for the body where it was asked, and left it where it was.
     *
     * @implNote Unreal's {@code OnTeleportFailed}, without its reason: Unreal's has one value, no room, which is the
     *     only way one fails here too.
     */
    public static final ESEvent<MovementComponent, Teleport> ON_TELEPORT_FAILED = teleport(
                    "es:mover/teleport_failed", "es.event.mover.teleport_failed")
            .delegate(mover -> mover.teleportFailedDelegate)
            .build();

    /**
     * One of the body's movement mode transitions fired — before the mode it names is entered — told after the tick.
     * Not for a replay.
     *
     * @implNote Unreal's {@code OnMovementTransitionTriggered}, which hands over the transition object; here its id.
     */
    public static final ESEvent<MovementComponent, TransitionTriggered> ON_TRANSITION_TRIGGERED = ESEvent.builder(
                    "es:mover/transition_triggered",
                    "es.event.mover.transition_triggered",
                    MovementComponent.class,
                    TransitionTriggered.class)
            .docs("es.event.mover.transition_triggered")
            .category("es.event.category.movement")
            .providedBy("es.event.provider.mover")
            .side(ESEvent.Side.SIMULATING)
            .delegate(mover -> mover.transitionDelegate)
            .locator(MovementComponent.DRIVING_MOVER)
            .param("transition", String.class, "es.event.param.transition", TransitionTriggered::transition)
            .param("from", EsMovementTypeHandles.MOVEMENT_MODE, "es.event.param.from_mode", TransitionTriggered::from)
            .param("to", EsMovementTypeHandles.MOVEMENT_MODE, "es.event.param.to_mode", TransitionTriggered::to)
            .build();

    /**
     * The tick is finished with on this copy: its state settled, its other events told. Every copy, once per tick it
     * moves the body — a server running a player's requests, once per request.
     *
     * @implNote Unreal's {@code OnPostFinalize}, which hands over the sync and aux state; here the mover to ask.
     */
    public static final ESEvent<MovementComponent, Finalized> ON_POST_FINALIZE = ESEvent.builder(
                    "es:mover/post_finalize", "es.event.mover.post_finalize", MovementComponent.class, Finalized.class)
            .docs("es.event.mover.post_finalize")
            .category("es.event.category.movement")
            .providedBy("es.event.provider.mover")
            .side(ESEvent.Side.BOTH)
            .delegate(mover -> mover.finalizeDelegate)
            .locator(MovementComponent.DRIVING_MOVER)
            .param("mover", MovementComponent.class, "es.event.param.mover", Finalized::mover)
            .build();

    private static ESEvent.Builder<MovementComponent, SimulationTick> tick(String id, String key) {
        return ESEvent.builder(id, key, MovementComponent.class, SimulationTick.class)
                .docs(key)
                .category("es.event.category.movement")
                .providedBy("es.event.provider.mover")
                .side(ESEvent.Side.SIMULATING)
                .locator(MovementComponent.DRIVING_MOVER)
                .param("frame", Integer.class, "es.event.param.frame", SimulationTick::frame)
                .param("deltaSeconds", Float.class, "es.event.param.delta_time", SimulationTick::deltaSeconds)
                .param("resimulating", Boolean.class, "es.event.param.resimulating", SimulationTick::resimulating);
    }

    private static ESEvent.Builder<MovementComponent, Teleport> teleport(String id, String key) {
        return ESEvent.builder(id, key, MovementComponent.class, Teleport.class)
                .docs(key)
                .category("es.event.category.movement")
                .providedBy("es.event.provider.mover")
                .side(ESEvent.Side.SIMULATING)
                .locator(MovementComponent.DRIVING_MOVER)
                .param("from", Vector3f.class, "es.event.param.from_location", t -> t.from()
                        .get(new Vector3f()))
                .param("fromYaw", Float.class, "es.event.param.from_yaw", Teleport::fromYaw)
                .param("to", Vector3f.class, "es.event.param.to_location", t -> t.to().get(new Vector3f()))
                .param("toYaw", Float.class, "es.event.param.to_yaw", Teleport::toYaw);
    }
}
