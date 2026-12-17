package com.lowdragmc.entitystudio.runtime.movement;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.movement.MoveInput;
import com.lowdragmc.entitystudio.core.movement.MoveIntent;
import com.lowdragmc.entitystudio.core.state.ESStateBytes;
import com.lowdragmc.entitystudio.core.state.ESStateSchema;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.runtime.entity.ESPackets;
import com.lowdragmc.minebox3d.mc.LevelRewind;
import com.lowdragmc.minebox3d.mc.sync.SyncedBodies;
import java.util.Arrays;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Set;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

/**
 * Server: what each mover on the physics backend ran this tick, and the state the steps left it in, sent to every
 * client predicting a body of its own in the physics near it, which runs it in its own timeline from then on
 * ({@link PhysicsProxy}, doc 61 §3.16) — Unreal's networked physics replicating a remote's inputs and states to the
 * clients that resimulate it. Hit by the car a client steers, a parked car or another player's moves at once, where
 * followed it was a wall the server had put there a round trip ago.
 *
 * <p>Each message is stamped with the frame of its client's that the tick ran, as the bodies' sync stamps its states
 * (MineBox3D's {@code SyncedBodies.Prediction}): the client's own tick for it. A tick that ran none of its frames sends it
 * nothing, as the bodies' sync holds nothing against such a tick.
 *
 * <p>Server thread only.
 */
@EventBusSubscriber(modid = EntityStudio.MODID)
public final class MoveRelay {

    /**
     * How much further than the bodies' sync sends every tick a body is relayed, in seconds of the two bodies closing:
     * a client takes one in a little before it reaches what it predicts, from what it heard a round trip ago.
     */
    static final double LEAD_SECONDS = 0.5;

    /** One message's records, under {@link MovePayloads#MAX_MESSAGE} with room for the header. */
    private static final int MESSAGE_BUDGET = MovePayloads.MAX_MESSAGE - 64;

    /**
     * How often a state that has not changed goes in full anyway, in ticks: a client that had no use for the last full
     * one (the mover was not one it could run yet) has one within a second.
     */
    static final int FULL_STATE_EVERY = 20;

    /**
     * This tick's messages by whom they go to; a null value for a player predicting nothing in the physics, or whose
     * frame did not run this tick.
     */
    private static final Map<ServerPlayer, Outgoing> OUTGOING = new IdentityHashMap<>();

    /**
     * Each mover's state as relayed this tick and last, and to whom: one unchanged since goes to those sent it last
     * tick as a word that it is, as a property Unreal replicates goes only when changed. A parked car is most of them.
     */
    private static Map<MovementComponent, Relayed> relayedThisTick = new IdentityHashMap<>();

    private static Map<MovementComponent, Relayed> relayedLastTick = new IdentityHashMap<>();

    private MoveRelay() {}

    /**
     * {@code mover} after the level's steps: what its frame this tick ran on ({@code ranOn}, null where none ran) and
     * where the steps left it, on its way to the clients predicting near it.
     */
    static void ran(MovementComponent mover, Entity entity, PhysicsBodyTarget physical, @Nullable MoveInput ranOn) {
        if (!(entity.level() instanceof ServerLevel level)) {
            return;
        }
        float[] bounds = null;
        float speed = 0;
        Relayed relayed = null;
        for (ServerPlayer player : level.players()) {
            Outgoing out;
            if (OUTGOING.containsKey(player)) {
                out = OUTGOING.get(player);
            } else {
                out = Outgoing.of(player);
                OUTGOING.put(player, out);
            }
            if (out == null || out.steered == mover) {
                continue;
            }
            if (bounds == null) {
                bounds = physical.body().bounds(new float[6]);
                speed = physical.body().linearVelocity(new Vector3f()).length();
            }
            double reach = SyncedBodies.PREDICTED_RADIUS + LEAD_SECONDS * (out.speed + speed);
            if (LevelRewind.distanceSquared(bounds, out.centre) > reach * reach) {
                continue;
            }
            if (relayed == null) {
                relayed = relayed(mover, entity, ranOn, level.getGameTime());
            }
            out.add(relayed.recordFor(player));
        }
    }

    private static Relayed relayed(MovementComponent mover, Entity entity, @Nullable MoveInput ranOn, long gameTime) {
        byte[] state = MoveStateCodec.write(mover);
        Relayed last = relayedLastTick.get(mover);
        boolean unchanged = last != null
                && Math.floorMod(gameTime + entity.getId(), FULL_STATE_EVERY) != 0
                && Arrays.equals(last.state, state);
        Relayed relayed = new Relayed(entity.getId(), ranOn, state, unchanged ? last.to : Set.of());
        relayedThisTick.put(mover, relayed);
        return relayed;
    }

    /** Every level has stepped: this tick's messages go. */
    @SubscribeEvent
    public static void onServerTickEnd(ServerTickEvent.Post event) {
        if (OUTGOING.isEmpty() && relayedLastTick.isEmpty()) {
            return;
        }
        try {
            for (Outgoing out : OUTGOING.values()) {
                if (out != null) {
                    out.send();
                }
            }
        } finally {
            OUTGOING.clear();
            Map<MovementComponent, Relayed> last = relayedLastTick;
            relayedLastTick = relayedThisTick;
            relayedThisTick = last;
            relayedThisTick.clear();
        }
    }

    /** Nothing of one server's movers or players kept into the next (single player, a world quit and another opened). */
    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        OUTGOING.clear();
        relayedThisTick.clear();
        relayedLastTick.clear();
    }

    /**
     * One mover's tick as relayed. Its record — the entity, what its frame ran on, and its state, each length-prefixed so
     * one a client cannot read is skipped — written at most twice, the state in full or as unchanged since the last
     * record sent.
     */
    private static final class Relayed {
        final int id;

        @Nullable
        final byte[] input;

        final byte[] state;
        /** Who was sent it last tick, where the state has not changed since; empty where it has. */
        final Set<ServerPlayer> toLastTick;

        final Set<ServerPlayer> to = Collections.newSetFromMap(new IdentityHashMap<>());

        @Nullable
        byte[] full;

        @Nullable
        byte[] unchanged;

        Relayed(int id, @Nullable MoveInput ranOn, byte[] state, Set<ServerPlayer> toLastTick) {
            this.id = id;
            if (ranOn != null) {
                ESStateBytes bytes = new ESStateBytes(64);
                ranOn.write(bytes);
                input = bytes.toByteArray();
            } else {
                input = null;
            }
            this.state = state;
            this.toLastTick = toLastTick;
        }

        byte[] recordFor(ServerPlayer player) {
            to.add(player);
            if (toLastTick.contains(player)) {
                return unchanged == null ? unchanged = write(false) : unchanged;
            }
            return full == null ? full = write(true) : full;
        }

        private byte[] write(boolean withState) {
            ESStateBytes out = new ESStateBytes(withState ? state.length + 64 : 64);
            out.varInt(id);
            out.bool(input != null);
            if (input != null) {
                out.bytes(input, 0, input.length);
            }
            out.bool(withState);
            if (withState) {
                out.bytes(state, 0, state.length);
            }
            return out.toByteArray();
        }
    }

    /** What one client is sent this tick. */
    private static final class Outgoing {
        final ServerPlayer player;
        final int frame;
        final Vec3 centre;
        final float speed;
        final MovementComponent steered;
        /** Made with the first record: most ticks most players are sent none. */
        @Nullable
        ESStateBytes records;

        int count;

        private Outgoing(ServerPlayer player, int frame, Vec3 centre, float speed, MovementComponent steered) {
            this.player = player;
            this.frame = frame;
            this.centre = centre;
            this.speed = speed;
            this.steered = steered;
        }

        /** The player's, if their client predicts a body in the physics and this tick ran one of its frames. */
        @Nullable
        static Outgoing of(ServerPlayer player) {
            MovementComponent steered = DrivenEntities.steeredMover(player);
            Entity body = DrivenEntities.steeredBody(player);
            ServerPrediction prediction = steered == null ? null : steered.peekPrediction();
            if (body == null
                    || prediction == null
                    || !(steered.target() instanceof PhysicsBodyTarget physical)
                    || !physical.isFor(body)) {
                return null;
            }
            int frame = prediction.frameRanAt(player.level().getGameTime());
            if (frame == ServerPrediction.NONE_HEARD) {
                return null;
            }
            float speed = physical.body().linearVelocity(new Vector3f()).length();
            return new Outgoing(player, frame, body.position(), speed, steered);
        }

        void add(byte[] record) {
            if (record.length > MESSAGE_BUDGET) {
                // read past the limit, the message would end the client's connection: run there on a guess instead
                WarnOnce.warn("relay-too-large", "a relayed move of {} bytes is too large to send", record.length);
                return;
            }
            if (records == null) {
                records = new ESStateBytes(Math.max(512, record.length));
            } else if (count > 0 && records.size() + record.length > MESSAGE_BUDGET) {
                send();
            }
            records.writeRaw(record, 0, record.length);
            count++;
        }

        void send() {
            if (count == 0 || records == null) {
                return;
            }
            ESStateSchema<MoveIntent> schema = MoveIntent.schema();
            ESStateBytes message = new ESStateBytes(records.size() + 16);
            message.i32(frame);
            message.varInt(schema.size());
            message.i16(schema.digest(schema.size()));
            message.varInt(count);
            message.writeAll(records);
            ESPackets.sendTo(player, new MovePayloads.Relay(message.toByteArray()));
            records.clear();
            count = 0;
        }
    }
}
