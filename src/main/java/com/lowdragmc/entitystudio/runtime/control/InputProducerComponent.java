package com.lowdragmc.entitystudio.runtime.control;

import com.lowdragmc.entitystudio.core.movement.MoveIntentBuilder;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;

/**
 * <b>Something that decides what a mover should be asked to do.</b> Unreal's
 * {@code IMoverInputProducerInterface}.
 *
 * <p>An AI, a player's keyboard, a scripted cutscene and a test harness are all the same shape from
 * the mover's side, which is the whole reason this exists as a type: "who is steering" stopped being
 * a static registry the mover consults and became a component on the tree, exactly like everything
 * else in this project. A prefab with a {@code walk_forward} on it walks; the same prefab with a
 * {@code player_input} on it instead is driven by a person; one with both is an authoring mistake
 * that composes rather than crashes.
 *
 * <p><b>Pulled, not pushed.</b> The mover asks, inside its own tick, immediately before it
 * simulates — {@code UMoverComponent} does the same, and Epic's comment says why: if producers push,
 * the order of "read the keys" and "simulate them" depends on which order two components happened to
 * tick in, and on a prefab tree that order is whatever the document happened to be built in. A pull
 * makes it one statement in one method.
 *
 * <h2>The contract, and it is not optional</h2>
 *
 * <blockquote><b>A producer may remember whatever it likes across ticks. What it emits must be
 * self-contained.</b></blockquote>
 *
 * <p>Both halves are load-bearing. The first is why {@code PlayerInputComponent} can hold a last
 * affirmative direction and why a producer can debounce a key: a rollback replays the
 * {@code MoveIntent}s the client saved and <b>never re-runs this method</b>, so nothing in here is
 * on the replay path.
 *
 * <p>The second is the one that gets broken. A producer that reads the world — "am I standing in
 * water", "is there a wall ahead" — and lets the answer change what it emits has made the request
 * depend on state the server evaluates at a different moment, so the two ends compute different
 * things from the same keys. The symptom is a character that is occasionally yanked backwards, it
 * appears under load, and everything about it points at the network rather than at the line that
 * caused it. Ask the mover for state through {@link #produceInput}'s arguments, or emit a flag and
 * let a movement mode do the reading.
 */
public abstract class InputProducerComponent extends ESComponent {

    /**
     * Contributes this tick's request.
     *
     * <p>Several producers on one tree are all called, in tree order, into the same builder — see
     * {@link MoveIntentBuilder} for how contributions combine. The builder arrives pre-seeded with
     * the body's own facing, so a producer that only wants "forward" need not say where forward is.
     *
     * <p>⚠️ <b>The orientation is this method's job</b>, as it is Unreal's producer's
     * ({@code OrientationIntent}): a request that says nothing about facing leaves the body facing
     * where it faces, whatever it is pushed toward. {@code PlayerInputComponent} fills it in from its
     * two flags with {@code OrientationPolicy}; any other producer that wants the body to turn says
     * so with {@link MoveIntentBuilder#orientTo}.
     *
     * @param simTick the sequence number this request will be recorded under, for a producer that
     *                wants to rate-limit or to stamp something. Never used to look anything up
     */
    public abstract void produceInput(int simTick, MoveIntentBuilder out);

    /**
     * The facing this producer asked for this tick was overruled: a turn override (a Turn Window) wrote its own after
     * every producer had spoken ({@code MovementComponent.pushTurnOverride}). A producer that remembers a facing to go on
     * asking for forgets it here — {@code PlayerInputComponent}'s last direction pushed — or the body turns back to it the
     * tick the override ends, toward wherever the player was heading before the window. Nothing by default.
     */
    public void onOrientationOverridden() {
    }
}
