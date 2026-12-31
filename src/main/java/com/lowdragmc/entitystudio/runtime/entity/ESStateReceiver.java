package com.lowdragmc.entitystudio.runtime.entity;

import com.lowdragmc.entitystudio.core.state.ESStateBytes;
import java.util.Arrays;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * The receiving end of {@link ESStatePayload}: applied at once when this side describes the same tree, held until the
 * next tick when it does not.
 *
 * <p>A slot is a position, so the sides must agree what is in each. They may disagree for a tick (a mount arrives in
 * the pairing bundle and its tree is built by the following entity tick; a component adds objects from its own tick),
 * when the server's slot 0 and this side's can be different components. Each message carries the shape its slots were
 * numbered against ({@code ESEntityRuntime.shapeHash}), and a mismatch is held, not applied: decoding would read one
 * component's mask against another's schema and leave only wrong values.
 *
 * <p>Held messages are replayed straight after {@code ESLevelRuntime.tick} in the same client tick, so the ordinary
 * case (a client joining, a mount arriving) costs no latency and no round trip. A message that still cannot be
 * applied then, one dropped as more came than are held, or a component that stops refusing broadcasts, makes this copy
 * ask for the whole state again ({@link ESStateResyncPayload}), the price of sending differences. Held on
 * {@code ESEntityRuntime}, the per-entity record already swept when the entity goes.
 */
public final class ESStateReceiver {

    private ESStateReceiver() {}

    /**
     * Splits a bundle up and applies or queues each entity's part. On the client's main thread ({@code IPayloadContext}
     * hands it over already scheduled), so the tree is not walked by the render thread at the same time.
     */
    static void receive(ESStatePayload payload, IPayloadContext context) {
        Level level = context.player().level();
        byte[] message = payload.message();
        ESStateBytes in = ESStateBytes.reading(message);
        // the frame it is all true at: the heartbeat of the watched bodies' timeline, and what each files its state
        // under (ESStateSync.flush)
        long frame = in.varLong();
        ESLevelRuntime.of(level).timeline().heard(frame);
        int count = in.varInt();
        // run once the bundle is all read: an entity's owner-only fields are a second part of it
        ESStateWire.OnReps owed = new ESStateWire.OnReps();
        for (int n = 0; n < count; n++) {
            int entityId = in.varInt();
            int start = in.readerIndex(); // the shape hash, then the body
            in.i16();
            ESStateWire.skip(in);
            int end = in.readerIndex();
            Entity entity = ESLevelRuntime.bodyOf(level, entityId);
            if (entity == null) {
                // unreachable in practice: ServerEntity.addPairing sends the spawn bundle before the first state, and
                // the stream is ordered
                continue;
            }
            ESEntityRuntime handle = ESLevelRuntime.forIncomingState(entity);
            if (handle.hasPendingMessages() || !applyOne(handle, in, start, end, frame, owed)) {
                // something older is still waiting (a delta means something only after the ones before it), or this
                // side has not the trees it is about yet
                handle.receive(frame, Arrays.copyOfRange(message, start, end));
            }
        }
        owed.run();
    }

    /**
     * Applies whatever is queued for this entity. Called from the entity tick, client side, after the trees have been
     * brought up to date.
     */
    public static void apply(Entity entity, ESEntityRuntime handle) {
        if (drain(handle)) {
            handle.couldNotApply();
        }
        // a component that has stopped refusing broadcasts (ESComponent.acceptsState) missed everything decided while
        // it refused, and nothing will mention it again
        var slots = handle.replicating();
        for (int i = 0; i < slots.size(); i++) {
            if (slots.get(i).takeFullStateRequest()) {
                handle.missedState();
            }
        }
        if (handle.wantsResync() && handle.requestResync()) {
            PacketDistributor.sendToServer(new ESStateResyncPayload(ESLevelRuntime.serverIdOf(entity)));
        }
    }

    /**
     * Takes a whole state ({@link ESStateSync#wholeState}) into {@code handle}'s trees.
     *
     * @return false when they are not the trees it is about, or not yet: try again after their next tick
     */
    public static boolean applyWhole(ESEntityRuntime handle, byte[] state, long frame) {
        ESStateWire.OnReps owed = new ESStateWire.OnReps();
        boolean applied = applyOne(handle, ESStateBytes.reading(state), 0, state.length, frame, owed);
        owed.run();
        return applied;
    }

    /**
     * Applies everything queued for this entity.
     *
     * @return true when at least one message could not be applied, so this copy is behind
     */
    public static boolean drain(ESEntityRuntime handle) {
        ESEntityRuntime.Held held;
        boolean stuck = false;
        ESStateWire.OnReps owed = new ESStateWire.OnReps();
        while ((held = handle.pollMessage()) != null) {
            byte[] message = held.message();
            ESStateBytes in = ESStateBytes.reading(message);
            if (!applyOne(handle, in, 0, message.length, held.frame(), owed)) {
                stuck = true;
            }
        }
        owed.run();
        return stuck;
    }

    /**
     * Reads one entity's part, if this side is describing the same tree.
     *
     * @param frame the server frame it is true at
     * @return false when it was not applied at all — the shape disagrees, a slot is missing, or the trees are about to be
     *     built anew and would take it with them
     */
    private static boolean applyOne(
            ESEntityRuntime handle, ESStateBytes in, int start, int end, long frame, ESStateWire.OnReps owed) {
        in.readerIndex(start);
        short shape = (short) in.i16();
        if (handle.isToReload()
                || shape != handle.shapeHash()
                || handle.replicating().isEmpty()) {
            in.readerIndex(end);
            return false;
        }
        boolean complete = ESStateWire.apply(handle.replicating(), in, frame, owed);
        in.readerIndex(end);
        return complete;
    }
}
