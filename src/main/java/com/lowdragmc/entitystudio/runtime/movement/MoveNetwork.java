package com.lowdragmc.entitystudio.runtime.movement;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.state.ESStateBytes;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import org.jetbrains.annotations.Nullable;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;

/**
 * Both movement channels, wired to the side that handles each.
 *
 * <p><b>A client may drive exactly one thing: itself.</b> That is the authorisation rule, in full,
 * and it is a property of the message rather than a check — {@link MovePayloads} carries no entity
 * id, so the handler below resolves the subject from {@code context.player()} and there is nothing
 * for a hostile client to name. Possession is gone (doc 21 §0), so "drive somebody else" is not a
 * case that has to be refused; it is a case that cannot be expressed.
 *
 * <p>Registered here rather than beside {@code ESStateNetwork} because they are different topics
 * with different lifetimes, but under the same version string: NeoForge namespaces a registrar by
 * mod id and version, so both live in {@code entitystudio:1} and a protocol bump moves them
 * together.
 */
@EventBusSubscriber(modid = EntityStudio.MODID)
public final class MoveNetwork {

    private MoveNetwork() {
    }

    @SubscribeEvent
    public static void register(RegisterPayloadHandlersEvent event) {
        var registrar = event.registrar("1");
        registrar.playToServer(MovePayloads.Input.TYPE, MovePayloads.Input.STREAM_CODEC,
                MoveNetwork::input);
        registrar.playToClient(MovePayloads.Correction.TYPE, MovePayloads.Correction.STREAM_CODEC,
                MoveNetwork::correction);
    }

    /**
     * A client saying what it did.
     *
     * <p>Creating the {@link ServerPrediction} is what "this mover is being driven" <i>means</i>:
     * {@code MovementComponent.updateTick} routes to the queue as soon as one exists, and stops
     * gathering local input. So the first message a client sends is also the handover, and it needs
     * no separate one — which is the whole reason there is no "start driving" packet.
     */
    private static void input(MovePayloads.Input payload, IPayloadContext context) {
        if (!(context.player() instanceof ServerPlayer player)) {
            return;
        }
        MovementComponent mover = drivingMover(player);
        if (mover == null) {
            // no prefab with a mover that drives them. Not an error: a player can send one last
            // message on the tick their prefab came off
            return;
        }
        mover.prediction().receive(MoveBatch.read(ESStateBytes.reading(payload.message())));
        // vanilla refreshes this from its own move packet handler, which we have stopped sending.
        // Without it, `player-idle-timeout` (off by default, on plenty of servers) kicks a player
        // who has been running around for the whole timeout — the one input it watches is the one
        // that no longer arrives.
        player.resetLastActionTime();
    }

    /**
     * The server telling one client it was wrong.
     *
     * <p>Handed to the mover rather than applied here: a correction is a teleport plus a replay of
     * every input since, and doing that from a packet handler moves an entity at a moment nothing
     * else in the tick expects it to move. See {@code MovementComponent.receiveCorrection}.
     */
    private static void correction(MovePayloads.Correction payload, IPayloadContext context) {
        Player player = context.player();
        MovementComponent mover = drivingMover(player);
        if (mover == null) {
            return;
        }
        mover.receiveCorrection(MoveCorrection.read(ESStateBytes.reading(payload.message())));
    }

    /**
     * Sends a correction to the player it is about, if there is one to send.
     *
     * <p>Called by the server after it has simulated the moves a client asked for. Silent agreement
     * is the normal case and costs nothing — {@link ServerPrediction#correctionFor} returns null
     * unless the two ends actually disagree past {@link MoveCorrection#POSITION_TOLERANCE}.
     */
    static void correctIfNeeded(MovementComponent mover, @Nullable Entity entity) {
        ServerPrediction prediction = mover.peekPrediction();
        if (prediction == null || !(entity instanceof ServerPlayer player)) {
            return;
        }
        // ⚠️⚠️⚠️ <b>The host is never corrected</b> — Unreal's rule, and it is a gate we simply did
        // not have. {@code UCharacterMovementComponent::ControlledCharacterMove} is two branches:
        //
        //   if (GetLocalRole() == ROLE_Authority)                      PerformMovement(...);
        //   else if (GetLocalRole() == ROLE_AutonomousProxy
        //            && IsNetMode(NM_Client))                          ReplicateMoveToServer(...);
        //
        // A listen server's host and a standalone game are {@code ROLE_Authority}, so they move and
        // are done: no prediction, no claim, no correction, ever. Only a real network client takes
        // the second branch. We took the second branch for everybody, which in a single player world
        // means a client being corrected against a server that is the same person — measured at 20
        // corrections in 77 seconds of ordinary play, the worst 1.13 blocks, which is a snap nobody
        // should ever have seen. Vanilla agrees, from the other direction: it takes the client's
        // position for its own player and only sanity-checks the speed.
        //
        // <p>Accepting rather than merely not correcting, because the two copies have to stay
        // together for everything the server resolves — hits, collision, what other entities see.
        // Not correcting alone would let them drift apart with nothing to pull them back; taking the
        // client's answer pins the server to it, which is what "the client is authoritative" means
        // and what vanilla's own move handler does.
        if (ownsTheServer(player)) {
            prediction.acceptClaim(mover, entity);
            return;
        }
        MoveCorrection correction = prediction.correctionFor(mover, entity);
        if (correction == null) {
            return;
        }
        ESStateBytes buffer = new ESStateBytes(64);
        correction.write(buffer);
        com.lowdragmc.entitystudio.runtime.entity.ESPackets.sendTo(player,
                new MovePayloads.Correction(buffer.toByteArray()));
    }

    /**
     * Whether this player <b>is</b> the server — the single player, or the one hosting a world they
     * opened to LAN.
     *
     * <p>Unreal's {@code IsNetMode(NM_Client)} inverted: that is false for a standalone game and for
     * a listen server, which is exactly the two cases this is true for. ⚠️ Deliberately the OWNER
     * rather than "is there an integrated server" — somebody who joined a LAN world is a real remote
     * client on somebody else's machine, and correcting them is right.
     */
    private static boolean ownsTheServer(ServerPlayer player) {
        var server = player.getServer();
        return server != null && server.isSingleplayerOwner(player.getGameProfile());
    }

    /**
     * The mover on a prefab that was attached with a policy that drives this entity.
     *
     * <p>Not {@code ESLevelRuntime.mover}, which falls back to an observing mover when there is
     * no driving one — the right answer for "what is this entity's movement like" and the wrong one
     * here. A pair of wings on a player must not be the thing a keyboard steers.
     */
    @Nullable
    private static MovementComponent drivingMover(@Nullable Entity entity) {
        return entity == null ? null : ESEntityRuntime.drivingMover(entity);
    }
}
