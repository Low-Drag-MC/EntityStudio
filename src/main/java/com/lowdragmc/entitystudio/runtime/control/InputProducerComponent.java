package com.lowdragmc.entitystudio.runtime.control;

import com.lowdragmc.entitystudio.core.movement.MoveInputLocks;
import com.lowdragmc.entitystudio.core.movement.MoveIntentBuilder;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import org.joml.Vector3f;

/**
 * Something that decides what a mover should be asked to do — Unreal's {@code IMoverInputProducerInterface}. A
 * player's keys, an AI, a cutscene, a test harness: all the same shape to the mover. "Who is steering" is a component
 * on the tree rather than a registry the mover consults; a prefab with both {@code walk_forward} and
 * {@code player_input} is an authoring mistake, but one that composes rather than crashes.
 *
 * <p>Pulled, not pushed: the mover asks inside its own tick, immediately before it simulates, as
 * {@code UMoverComponent} does. Pushed, the order of "read the keys" and "simulate them" would depend on component
 * order in the prefab.
 *
 * <p><b>A producer may remember whatever it likes across ticks; what it emits must be self-contained.</b> A
 * rollback replays the saved requests and never re-runs {@link #produceInput}, which is why remembering is safe. A
 * producer that reads the world (am I in water, is there a wall) and lets it change the request makes the two ends
 * compute different things from the same keys: a body occasionally yanked back under load, which looks like a
 * network fault. Emit a flag and let a movement mode do the reading.
 */
public abstract class InputProducerComponent extends ESComponent {

    /**
     * Contributes this tick's request. Every producer on the tree writes into the same builder, in tree order
     * ({@link MoveIntentBuilder} says how they combine); it arrives seeded with the body's own facing.
     *
     * <p>Facing is this method's job, as Unreal's {@code OrientationIntent} is: a request that says nothing about it
     * leaves the body facing where it faces, whatever it is pushed toward ({@link MoveIntentBuilder#orientTo}).
     *
     * @param simTick the sequence number the request is recorded under; never used to look anything up
     */
    public abstract void produceInput(int simTick, MoveIntentBuilder out);

    /**
     * A turn override (a Turn Window) overruled this tick's facing. A producer that remembers a facing to go on
     * asking for forgets it here, or the body turns back to it when the override ends.
     */
    public void onOrientationOverridden() {}

    /**
     * The request this producer is making ahead of the tick, world space: what its frames have written since the last
     * tick took them, its latest frame's push — Unreal's pending input vector, which a pawn's input adds to between its
     * movement's ticks. Only a producer whose input comes between ticks has one: a player's keys, on the machine they
     * steer from. Nothing for a field {@code locks} holds, as the tick's gather would take it out.
     *
     * @return whether it has one, written into {@code dest}; false leaves {@code dest} alone
     */
    public boolean pendingPush(Vector3f dest, MoveInputLocks locks) {
        return false;
    }
}
