package com.lowdragmc.entitystudio.runtime.movement;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.movement.instant.InstantMoveEffect;
import com.lowdragmc.entitystudio.core.movement.instant.InstantMoveEffectType;
import com.lowdragmc.entitystudio.core.movement.instant.InstantMoveEffects;
import com.lowdragmc.entitystudio.core.movement.layered.LayeredMove;
import com.lowdragmc.entitystudio.core.movement.layered.LayeredMoveType;
import com.lowdragmc.entitystudio.core.movement.layered.LayeredMoves;
import com.lowdragmc.entitystudio.core.state.ESStateBytes;
import com.lowdragmc.entitystudio.core.state.ESStateIn;
import com.lowdragmc.entitystudio.core.state.ESStateOut;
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
        registrar.playToClient(MovePayloads.FrameState.TYPE, MovePayloads.FrameState.STREAM_CODEC,
                MoveNetwork::frameState);
        registrar.playToClient(MovePayloads.Scheduled.TYPE, MovePayloads.Scheduled.STREAM_CODEC,
                MoveNetwork::scheduled);
    }

    /**
     * The server scheduling something for one of this client's own frames — its
     * {@code scheduleInstantEffectAsAuthority} / {@code scheduleLayeredMoveAsAuthority}. Handed to
     * the mover and put in place on its next predicted tick, as a correction is.
     *
     * <p>⚠️ The only movement message that carries an effect or a move, and it runs server to
     * client. Nothing a client sends does: a server runs the effects its own code queued.
     */
    private static void scheduled(MovePayloads.Scheduled payload, IPayloadContext context) {
        MovementComponent mover = drivingMover(context.player());
        if (mover == null) {
            return;
        }
        ESStateBytes in = ESStateBytes.reading(payload.message());
        long origin = in.varLong();
        int frame = in.i32();
        Object item = readItem(in);
        if (item != null) {
            mover.receiveScheduled(origin, frame, item);
        }
    }

    /** Tells the client driving a body what the server scheduled for which of its frames. */
    static void sendScheduled(ServerPlayer player, long origin, int frame,
                              @Nullable InstantMoveEffect effect, @Nullable LayeredMove move) {
        ESStateBytes out = new ESStateBytes(64);
        out.varLong(origin);
        out.i32(frame);
        writeItem(out, effect, move);
        com.lowdragmc.entitystudio.runtime.entity.ESPackets.sendTo(player,
                new MovePayloads.Scheduled(out.toByteArray()));
    }

    private static final int EFFECT = 0;
    private static final int MOVE = 1;

    /**
     * One effect or move: which of the two, its kind's wire index, and its bytes — length-prefixed,
     * as {@code LayeredMoveGroup} writes its moves, so that a kind the receiver lacks is skipped on
     * its own rather than desynchronising what follows.
     */
    static void writeItem(ESStateOut out, @Nullable InstantMoveEffect effect, @Nullable LayeredMove move) {
        ESStateBytes payload = new ESStateBytes(32);
        if (effect != null) {
            out.varInt(EFFECT);
            out.varInt(effect.type().index());
            effect.write(payload);
        } else if (move != null) {
            out.varInt(MOVE);
            out.varInt(move.type().index());
            move.write(payload);
        } else {
            throw new IllegalArgumentException("nothing to write");
        }
        byte[] bytes = payload.toByteArray();
        out.bytes(bytes, 0, bytes.length);
    }

    /** @return the effect or move read, or null when this build has no kind of that index */
    @Nullable
    static Object readItem(ESStateIn in) {
        int kind = in.varInt();
        int index = in.varInt();
        byte[] raw = in.bytes();
        if (kind == EFFECT) {
            InstantMoveEffectType<?> type = InstantMoveEffects.byIndex(index);
            if (type == null) {
                return null;
            }
            InstantMoveEffect effect = type.create();
            effect.read(ESStateBytes.reading(raw));
            return effect;
        }
        if (kind == MOVE) {
            LayeredMoveType<?> type = LayeredMoves.byIndex(index);
            if (type == null) {
                return null;
            }
            LayeredMove move = type.create();
            move.read(ESStateBytes.reading(raw));
            return move;
        }
        return null;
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

    /** A physics character's state after one of its frames — kept for the frames run again (doc 61 §3.9.4). */
    private static void frameState(MovePayloads.FrameState payload, IPayloadContext context) {
        MovementComponent mover = drivingMover(context.player());
        if (mover == null) {
            return;
        }
        mover.receiveFrameState(MoveCorrection.read(ESStateBytes.reading(payload.message())));
    }

    /**
     * A physics character's state after the frame of its client's this tick ran, to that client — every frame, as Unreal
     * replicates a physics character's state (doc 61 §3.9.4).
     */
    static void sendFrameState(MovementComponent mover, @Nullable Entity entity) {
        ServerPrediction prediction = mover.peekPrediction();
        if (prediction == null || !(entity instanceof ServerPlayer player)) {
            return;
        }
        MoveCorrection state = prediction.frameStateFor(mover, entity.level().getGameTime());
        if (state == null) {
            return;
        }
        ESStateBytes buffer = new ESStateBytes(64);
        state.write(buffer);
        com.lowdragmc.entitystudio.runtime.entity.ESPackets.sendTo(player,
                new MovePayloads.FrameState(buffer.toByteArray()));
    }

    /**
     * Sends a correction to the player it is about, if there is one to send.
     *
     * <p>Called by the server after it has simulated the moves a client asked for. Silent agreement
     * is the normal case and costs nothing — {@link ServerPrediction#correctionFor} returns null
     * unless the two ends actually disagree: by more than {@link MoveCorrection#POSITION_TOLERANCE},
     * or about the mode, or about the modifiers.
     */
    static void correctIfNeeded(MovementComponent mover, @Nullable Entity entity) {
        ServerPrediction prediction = mover.peekPrediction();
        if (prediction == null || !(entity instanceof ServerPlayer player)) {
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
