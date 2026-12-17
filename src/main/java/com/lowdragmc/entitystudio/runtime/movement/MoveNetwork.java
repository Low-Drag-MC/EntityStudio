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
import com.lowdragmc.entitystudio.runtime.entity.ESPackets;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import org.jetbrains.annotations.Nullable;

/**
 * The movement channels, wired to the side that handles each.
 *
 * <p>A client may drive exactly one thing ({@link DrivenEntities#steeredBody}): itself, or while it rides a vehicle that
 * names it the controlling passenger, that vehicle (doc 80 §4.1.2) — what vanilla already lets it drive. That is the
 * whole authorisation rule, and it is a property of the message rather than a check: {@link MovePayloads} carries no
 * entity id, only which of the two it is about, the handlers resolve the body from {@code context.player()} and what
 * it rides, and there is nothing for a hostile client to name. Possession is gone (doc 21 §0), so "drive somebody
 * else" cannot be expressed.
 *
 * <p>Registered apart from {@code ESStateNetwork} (a different topic) but under the same version string, so a protocol
 * bump moves them together.
 */
@EventBusSubscriber(modid = EntityStudio.MODID)
public final class MoveNetwork {

    private MoveNetwork() {}

    @SubscribeEvent
    public static void register(RegisterPayloadHandlersEvent event) {
        var registrar = event.registrar("1");
        registrar.playToServer(MovePayloads.Input.TYPE, MovePayloads.Input.STREAM_CODEC, MoveNetwork::input);
        registrar.playToClient(
                MovePayloads.Correction.TYPE, MovePayloads.Correction.STREAM_CODEC, MoveNetwork::correction);
        registrar.playToClient(
                MovePayloads.FrameState.TYPE, MovePayloads.FrameState.STREAM_CODEC, MoveNetwork::frameState);
        registrar.playToClient(
                MovePayloads.Scheduled.TYPE, MovePayloads.Scheduled.STREAM_CODEC, MoveNetwork::scheduled);
        registrar.playToClient(MovePayloads.Relay.TYPE, MovePayloads.Relay.STREAM_CODEC, MoveNetwork::relay);
    }

    /** What others' physics movers ran, to the prediction of this client's own body, which may run them (doc 61 §3.16). */
    private static void relay(MovePayloads.Relay payload, IPayloadContext context) {
        Player player = context.player();
        PhysicsPrediction prediction = player == null ? null : PhysicsPrediction.of(player.level());
        if (prediction != null) {
            prediction.heard(ESStateBytes.reading(payload.message()));
        }
    }

    /**
     * The server scheduling something for one of this client's own frames ({@code scheduleInstantEffectAsAuthority},
     * {@code scheduleLayeredMoveAsAuthority}). Handed to the mover and put in place on its next predicted tick, as a
     * correction is.
     *
     * <p>The only movement message carrying an effect or a move, and it runs server to client: a server runs only the
     * effects its own code queued.
     */
    private static void scheduled(MovePayloads.Scheduled payload, IPayloadContext context) {
        MovementComponent mover = steeredBy(context.player(), payload.subject());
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
    static void sendScheduled(
            Driver driver, long origin, int frame, @Nullable InstantMoveEffect effect, @Nullable LayeredMove move) {
        ESStateBytes out = new ESStateBytes(64);
        out.varLong(origin);
        out.i32(frame);
        writeItem(out, effect, move);
        ESPackets.sendTo(driver.player(), new MovePayloads.Scheduled(driver.subject(), out.toByteArray()));
    }

    private static final int EFFECT = 0;
    private static final int MOVE = 1;

    /**
     * One effect or move: which of the two, its kind's wire index, and its bytes, length-prefixed (as
     * {@code LayeredMoveGroup} writes its moves) so a kind the receiver lacks is skipped without desynchronising what
     * follows.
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
     * A client saying what it did. Creating the {@link ServerPrediction} is what "this mover is being driven" means:
     * {@code MovementComponent.updateTick} routes to the queue once one exists and stops gathering local input. So the
     * first message is also the handover, and there is no "start driving" packet.
     */
    private static void input(MovePayloads.Input payload, IPayloadContext context) {
        if (!(context.player() instanceof ServerPlayer player)) {
            return;
        }
        MovementComponent mover = steeredBy(player, payload.subject());
        if (mover == null) {
            // not an error: a player can send one last message on the tick their prefab came off, or they got on or
            // off something
            return;
        }
        mover.prediction().receive(MoveBatch.read(ESStateBytes.reading(payload.message())));
        // vanilla refreshes this from its own move packet, which we no longer send; without it
        // `player-idle-timeout` kicks a player who has been running around the whole time
        player.resetLastActionTime();
    }

    /**
     * The server telling one client it was wrong. Handed to the mover ({@code MovementComponent.receiveCorrection})
     * rather than applied here: a correction is a teleport plus a replay, and a packet handler would move the entity
     * at a moment nothing else in the tick expects.
     */
    private static void correction(MovePayloads.Correction payload, IPayloadContext context) {
        MovementComponent mover = steeredBy(context.player(), payload.subject());
        if (mover == null) {
            return;
        }
        mover.receiveCorrection(MoveCorrection.read(ESStateBytes.reading(payload.message())));
    }

    /** A physics character's state after one of its frames, kept for the frames run again (doc 61 §3.9.4). */
    private static void frameState(MovePayloads.FrameState payload, IPayloadContext context) {
        MovementComponent mover = steeredBy(context.player(), payload.subject());
        if (mover == null) {
            return;
        }
        mover.receiveFrameState(MoveCorrection.read(ESStateBytes.reading(payload.message())));
    }

    /**
     * A physics character's state after this tick's frame of its client, sent to that client every frame, as Unreal
     * replicates a physics character's state (doc 61 §3.9.4).
     */
    static void sendFrameState(MovementComponent mover, @Nullable Entity entity) {
        ServerPrediction prediction = mover.peekPrediction();
        Driver driver = prediction == null ? null : driverOf(entity);
        if (driver == null) {
            return;
        }
        MoveCorrection state = prediction.frameStateFor(mover, entity.level().getGameTime());
        if (state == null) {
            return;
        }
        ESStateBytes buffer = new ESStateBytes(64);
        state.write(buffer);
        ESPackets.sendTo(driver.player(), new MovePayloads.FrameState(driver.subject(), buffer.toByteArray()));
    }

    /**
     * Sends a correction to the player it is about, if there is one, after the server has simulated the client's
     * moves. {@link ServerPrediction#correctionFor} returns null unless the ends disagree: by more than
     * {@link MoveCorrection#POSITION_TOLERANCE}, or about the mode, or the modifiers.
     */
    static void correctIfNeeded(MovementComponent mover, @Nullable Entity entity) {
        ServerPrediction prediction = mover.peekPrediction();
        Driver driver = prediction == null ? null : driverOf(entity);
        if (driver == null) {
            return;
        }
        MoveCorrection correction = prediction.correctionFor(mover, entity);
        if (correction == null) {
            return;
        }
        ESStateBytes buffer = new ESStateBytes(64);
        correction.write(buffer);
        ESPackets.sendTo(driver.player(), new MovePayloads.Correction(driver.subject(), buffer.toByteArray()));
    }

    /** Tells the client driving a body that the server has just put it somewhere — {@link ServerPrediction#teleported}. */
    static void sendTeleported(MovementComponent mover, @Nullable Entity entity) {
        ServerPrediction prediction = mover.peekPrediction();
        Driver driver = prediction == null ? null : driverOf(entity);
        if (driver == null) {
            return;
        }
        MoveCorrection teleport = prediction.teleported(mover);
        if (teleport == null) {
            return;
        }
        ESStateBytes buffer = new ESStateBytes(64);
        teleport.write(buffer);
        ESPackets.sendTo(driver.player(), new MovePayloads.Correction(driver.subject(), buffer.toByteArray()));
    }

    /** The player steering a body from their client, and what the messages about it call it to them. */
    record Driver(ServerPlayer player, byte subject) {}

    /**
     * Who steers {@code body} from their client: the player it is, unless they ride something (their own mover gives
     * way to it, doc 80 §4.1.2); else its controlling passenger, if a player. Null for a body steered by nobody's
     * client.
     */
    @Nullable
    static Driver driverOf(@Nullable Entity body) {
        if (body instanceof ServerPlayer player) {
            return player.isPassenger() ? null : new Driver(player, MovePayloads.SELF);
        }
        return body != null && body.getControllingPassenger() instanceof ServerPlayer player
                ? new Driver(player, MovePayloads.VEHICLE)
                : null;
    }

    /**
     * The mover a message about {@code subject} means for {@code player}: their own while they ride nothing, the one
     * moving the vehicle they steer while they ride it ({@link DrivenEntities#steeredMover}). Null for a message naming
     * the other of the two, sent on the tick they got on or off: it is about a body that is no longer theirs to steer.
     *
     * <p>Not {@code ESEntityRuntime.mover}, which falls back to an observing mover: right for "what is this entity's
     * movement like", wrong here — wings on a player must not be what a keyboard steers.
     */
    @Nullable
    static MovementComponent steeredBy(@Nullable Player player, byte subject) {
        if (player == null) {
            return null;
        }
        byte riding = player.isPassenger() ? MovePayloads.VEHICLE : MovePayloads.SELF;
        return riding == subject ? DrivenEntities.steeredMover(player) : null;
    }
}
