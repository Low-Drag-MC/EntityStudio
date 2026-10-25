package com.lowdragmc.entitystudio.runtime.entity;

import com.lowdragmc.entitystudio.core.state.ESStateBytes;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.Arrays;

/**
 * The receiving end of {@link ESStatePayload}: <b>applied at once when this side is describing the
 * same tree, held until the next tick when it is not.</b>
 *
 * <p>A slot is a position, so the two sides have to agree about what is in each one. They usually
 * do, and then the message is applied where it arrives. They can legitimately disagree for a tick —
 * a mount arrives in the pairing bundle and its prefab is instantiated by the entity tick that
 * follows, a component adds objects from its own tick — and during that window the server's slot 0 and this side's slot
 * 0 can be different components. Each message therefore carries the shape its slot numbers were
 * numbered against ({@code ESEntityRuntime.shapeHash}); a mismatch is <b>held, not
 * applied</b>, because decoding it would interpret one component's field mask against another
 * component's schema and there would be nothing to see afterwards but wrong values.
 *
 * <p>Held messages are replayed straight after {@code ESLevelRuntime.tick} in the same client
 * tick, so the ordinary case — a client joining, a mount arriving — costs no latency and no round
 * trip. Only when a message still cannot be applied after that does this copy ask the server for
 * the whole state again; that request is the price of sending differences rather than whole states,
 * and it is only ever paid when something genuinely went wrong. See {@link ESStateResyncPayload}.
 *
 * <p>Held on {@code ESEntityRuntime} rather than in a table of its own — that is already
 * the per-entity per-level record, and it is swept when the entity goes.
 */
public final class ESStateReceiver {

    private ESStateReceiver() {
    }

    /**
     * Splits a bundle up and applies or queues each entity's part. Runs on the client's main thread
     * — {@code IPayloadContext} hands it over already scheduled, so the tree is not being walked by
     * the render thread at the same time.
     */
    static void receive(ESStatePayload payload, IPayloadContext context) {
        Level level = context.player().level();
        byte[] message = payload.message();
        ESStateBytes in = ESStateBytes.reading(message);
        // the frame all of it is true at — the heartbeat the watched bodies' timeline runs on, and
        // what each of them files what it is told under (ESStateSync.flush)
        long frame = in.varLong();
        ESLevelRuntime.of(level).timeline().heard(frame);
        int count = in.varInt();
        for (int n = 0; n < count; n++) {
            int entityId = in.varInt();
            int start = in.readerIndex();       // the shape hash, then the body
            in.i16();
            ESStateWire.skip(in);
            int end = in.readerIndex();
            Entity entity = level.getEntity(entityId);
            if (entity == null) {
                // unreachable in practice: ServerEntity.addPairing sends the spawn bundle before it
                // fires the event that sends the first state, and the stream is ordered
                continue;
            }
            ESEntityRuntime handle = ESLevelRuntime.forIncomingState(entity);
            if (handle.hasPendingMessages() || !applyOne(handle, in, start, end, frame)) {
                // either something older is still waiting — and a difference is only meaningful
                // after the ones before it — or this side is not describing the same tree yet
                handle.receive(frame, Arrays.copyOfRange(message, start, end));
            }
        }
    }

    /**
     * Applies whatever is queued for this entity. Called from the entity tick, client side, and
     * <b>after</b> the trees have been brought up to date.
     */
    public static void apply(Entity entity, ESEntityRuntime handle) {
        boolean stuck = drain(handle);
        // a component that was refusing broadcasts and has stopped — see ESComponent.acceptsState —
        // missed everything decided while it refused, and nothing will mention it again
        boolean caughtUp = false;
        var slots = handle.replicating();
        for (int i = 0; i < slots.size(); i++) {
            caughtUp |= slots.get(i).takeFullStateRequest();
        }
        if (caughtUp) {
            handle.forgetResyncedShape();
        }
        if ((stuck || caughtUp) && handle.requestResync()) {
            PacketDistributor.sendToServer(new ESStateResyncPayload(entity.getId()));
        }
    }

    /**
     * Applies everything queued for this entity.
     *
     * @return true when at least one message could not be applied, so this copy is behind
     */
    public static boolean drain(ESEntityRuntime handle) {
        ESEntityRuntime.Held held;
        boolean stuck = false;
        while ((held = handle.pollMessage()) != null) {
            byte[] message = held.message();
            ESStateBytes in = ESStateBytes.reading(message);
            if (!applyOne(handle, in, 0, message.length, held.frame())) {
                stuck = true;
            }
        }
        return stuck;
    }

    /**
     * Reads one entity's part, if this side is describing the same tree.
     *
     * @param frame the server frame it is true at
     * @return false when it was not applied at all — either the shape disagrees or a slot is missing
     */
    private static boolean applyOne(ESEntityRuntime handle, ESStateBytes in, int start,
                                    int end, long frame) {
        in.readerIndex(start);
        short shape = (short) in.i16();
        if (shape != handle.shapeHash() || handle.replicating().isEmpty()) {
            in.readerIndex(end);
            return false;
        }
        boolean complete = ESStateWire.apply(handle.replicating(), in, frame);
        in.readerIndex(end);
        return complete;
    }
}
