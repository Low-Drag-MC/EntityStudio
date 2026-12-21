package com.lowdragmc.entitystudio.runtime.notify;

import com.lowdragmc.entitystudio.core.montage.MontageInstance;
import com.lowdragmc.entitystudio.core.montage.MontagePlayer;
import com.lowdragmc.entitystudio.core.montage.MontageReplication;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.function.IntUnaryOperator;
import java.util.function.LongSupplier;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import org.jetbrains.annotations.Nullable;

/**
 * "A walk ended this play", for a player's body Minecraft moves (doc 94 §12, review item 3). Their walk is read on their
 * own client alone ({@code VanillaMoveWindows}), so an Input Lock Window ending its montage on a walk ended the client's
 * copy alone: a montage the server played, an ability only the server runs, or one whose end the server takes from no
 * client went on playing there and for everyone watching — and the server's next record played it again on the client.
 *
 * <p>So the client says which play its walk ended ({@link #claim}), and the server ends its own once its own window on
 * that play has passed ({@link #arm}): a client can end nothing its walk could not. A claim the server's window has not
 * reached yet — the client is ahead on a play it predicted — waits for it, a couple of seconds at most. Until the server
 * is heard to have stopped it, the client keeps the server's records off the play ({@link MontageReplication.StoppedAhead}).
 * A body a mover of ours drives needs none of it: the server simulates the player's requests and ends the play itself.
 *
 * <p>Offered to the notifies by the animation blueprint whose montages these are.
 */
public final class PlayEndClaims {

    /** Sends a claim up — the blueprint's call to the server. */
    @FunctionalInterface
    public interface Sender {
        void send(String montage, int predictionKey, int authorityId);
    }

    /** How long, in ticks, a claim waits for the server's window on its play to pass. */
    private static final int CLAIM_TICKS = 40;

    /** How many claims wait at most: a client naming plays the server never has is not kept for. */
    private static final int MOST = 8;

    private record Claim(String montage, int key, int authorityId, long until) {
        /** Whether this claim names {@code instance}: by the server's id for it, else by the key it was predicted under. */
        boolean names(MontageInstance instance) {
            if (!instance.assetRef().equals(montage)) {
                return false;
            }
            return authorityId != 0
                    ? instance.instanceId() == authorityId
                    : key != 0 && instance.predictionKey() == key;
        }
    }

    private final MontagePlayer montages;
    private final IntUnaryOperator authorityIdOf;
    private final MontageReplication.StoppedAhead stoppedAhead;
    private final Sender sender;
    private final LongSupplier gameTime;

    /** On the server: the plays whose window has passed, by instance id, waiting for a claim. */
    private final Map<Integer, MovementComponent.EndOnMove> armed = new HashMap<>(2);
    /** On the server: claims for plays whose window has not passed here yet. */
    private final List<Claim> waiting = new ArrayList<>(1);

    /**
     * @param authorityIdOf a play here → the server's instance id for it, or 0 where it is not known
     * @param stoppedAhead  the plays this copy stopped ahead of the server, which its records are kept off
     */
    public PlayEndClaims(
            MontagePlayer montages,
            IntUnaryOperator authorityIdOf,
            MontageReplication.StoppedAhead stoppedAhead,
            Sender sender,
            LongSupplier gameTime) {
        this.montages = montages;
        this.authorityIdOf = authorityIdOf;
        this.stoppedAhead = stoppedAhead;
        this.sender = sender;
        this.gameTime = gameTime;
    }

    /** Whether the server takes claims for {@code body} here: a player's no mover of ours drives, on the server. */
    public static boolean takesClaimsFor(@Nullable Entity body) {
        return body instanceof Player && !body.level().isClientSide() && ESEntityRuntime.drivingMover(body) == null;
    }

    /**
     * On the client whose walk ended {@code play} (already stopped here): tells the server, and keeps its records off
     * the play until it is heard to have stopped it too — a play a record made here; one this copy made itself, under a
     * key, takes no record to begin with. A play only this copy has — no key, no server id — needs nobody told.
     */
    public void claim(int play) {
        MontageInstance instance = montages.instance(play);
        if (instance == null || instance.assetRef().isEmpty()) {
            return;
        }
        int authorityId = authorityIdOf.applyAsInt(play);
        int key = instance.predictionKey();
        if (authorityId == 0 && key == 0) {
            return;
        }
        stoppedAhead.add(authorityId);
        sender.send(instance.assetRef(), key, authorityId);
    }

    /** On the server: {@code play}'s window has passed — a claim for it ends it now, or when one comes. */
    public void arm(int play, MovementComponent.EndOnMove ending) {
        forgetOld();
        MontageInstance instance = montages.instance(play);
        if (instance == null) {
            return;
        }
        for (int i = 0; i < waiting.size(); i++) {
            if (waiting.get(i).names(instance)) {
                waiting.remove(i);
                ending.end();
                return;
            }
        }
        armed.put(play, ending);
    }

    /**
     * On the server: the client says its walk ended a play — ended here if its window has passed here. A play the client
     * names by its key, not knowing the server's id for it (one it made itself), is pinned to the one under that key here
     * now, when there is one: a play under the key that starts later is another, a run playing the same montage again,
     * which the claim waiting for its play's window would otherwise have ended.
     */
    public void receive(String montage, int predictionKey, int authorityId) {
        forgetOld();
        if (authorityId == 0) {
            MontageInstance named = montages.instanceByPredictionKey(predictionKey, montage);
            if (named != null) {
                authorityId = named.instanceId();
            }
        }
        Claim claim = new Claim(montage, predictionKey, authorityId, gameTime.getAsLong() + CLAIM_TICKS);
        Iterator<Map.Entry<Integer, MovementComponent.EndOnMove>> each =
                armed.entrySet().iterator();
        while (each.hasNext()) {
            Map.Entry<Integer, MovementComponent.EndOnMove> entry = each.next();
            MontageInstance instance = montages.instance(entry.getKey());
            if (instance != null && claim.names(instance)) {
                each.remove();
                entry.getValue().end(); // and nothing more of the walk: what ending it does may arm again
                return;
            }
        }
        if (waiting.size() >= MOST) {
            waiting.remove(0);
        }
        waiting.add(claim);
    }

    private void forgetOld() {
        long now = gameTime.getAsLong();
        waiting.removeIf(claim -> claim.until() < now);
        armed.values().removeIf(ending -> !ending.live());
    }

    /** Forgets everything — the blueprint switched off. */
    public void clear() {
        armed.clear();
        waiting.clear();
        stoppedAhead.clear();
    }
}
