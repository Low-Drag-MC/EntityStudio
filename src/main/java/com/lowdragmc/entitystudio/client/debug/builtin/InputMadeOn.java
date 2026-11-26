package com.lowdragmc.entitystudio.client.debug.builtin;

import com.lowdragmc.entitystudio.client.debug.DebugLine;
import com.lowdragmc.entitystudio.client.debug.DebugNames;
import com.lowdragmc.entitystudio.runtime.control.PlayerInputComponent;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;

/**
 * Where a body's input is made: the first question the input and controller debuggers answer, because the answer
 * decides what this client can show at all.
 *
 * <p>Input is made on one machine per body and replayed everywhere else: a player's on their own client (their
 * keyboard, their contexts, their locks), any other body's on the server (an AI, a script). A client looking at
 * somebody else's player holds none of it — the keyboard state it has is its own — so a debugger there says where the
 * input is made ({@link #elsewhere}) and stops, rather than showing this machine's keys as if they were theirs.
 *
 * <p>One answer for all three debuggers. The player input section used to ask
 * {@link PlayerInputComponent#steeredHere()} and the other two "is this the local player", two questions that part on
 * exactly the body worth debugging: this client's own player with no mover predicting it. {@link #of} is built on
 * {@code steeredHere}, the answer the frame hook acts on.
 */
public enum InputMadeOn {

    /** This client steers the body: a mover here predicts it, and the keys, contexts and locks shown count. */
    THIS_CLIENT,

    /**
     * This client's own player, and no mover here predicts it — a fault: its contexts are still pushed and its
     * locks still held here, but nothing it presses reaches a mover.
     */
    NOT_STEERED,

    /** Another player's body: made on their client, and nothing of it is on this one. */
    THEIR_CLIENT,

    /** Any other body: made on the server — no key reaches it, and its locks are the server's. */
    SERVER;

    /** Where {@code body}'s input is made, as this client sees it. */
    public static InputMadeOn of(Entity body) {
        if (PlayerInputComponent.steeredHere(body)) {
            return THIS_CLIENT;
        }
        if (body == Minecraft.getInstance().player) {
            return NOT_STEERED;
        }
        return body instanceof Player ? THEIR_CLIENT : SERVER;
    }

    /**
     * Whether the input-side state this client holds for the body is the one that counts — its own player, steered
     * or not: what pushes its contexts ({@code ESClientInput.reconcileContexts}) and holds its view lock.
     */
    public boolean onThisClient() {
        return this == THIS_CLIENT || this == NOT_STEERED;
    }

    /**
     * The one line for input made on another machine, what the player input, input context and controller sections
     * say instead of this client's state, all three in the same words. Indented, and dim: not applicable is not
     * wrong. Only for {@link #THEIR_CLIENT} and {@link #SERVER}; {@code F3 + E} says nothing at all there (the window
     * has this line), or a card of every player in sight would be a column of "made elsewhere".
     *
     * @param owner the body's name, for "made on X's client"
     */
    public DebugLine elsewhere(String owner) {
        return switch (this) {
            case THEIR_CLIENT ->
                new DebugLine("  " + DebugNames.say("es.debugger.input.made_on_their_client", owner), DebugLine.DIM);
            case SERVER -> new DebugLine("  " + DebugNames.say("es.debugger.input.made_on_server"), DebugLine.DIM);
            case THIS_CLIENT, NOT_STEERED ->
                throw new IllegalStateException("input made on this client is not " + "made elsewhere");
        };
    }
}
