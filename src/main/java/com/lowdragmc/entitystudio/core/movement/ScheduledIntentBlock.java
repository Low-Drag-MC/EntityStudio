package com.lowdragmc.entitystudio.core.movement;

import com.lowdragmc.entitystudio.core.movement.instant.InstantMoveEffect;
import com.lowdragmc.entitystudio.core.movement.instant.InstantMoveEffectType;
import com.lowdragmc.entitystudio.core.movement.instant.InstantMoveEffects;
import com.lowdragmc.entitystudio.core.movement.layered.LayeredMove;
import com.lowdragmc.entitystudio.core.movement.layered.LayeredMoveType;
import com.lowdragmc.entitystudio.core.movement.layered.LayeredMoves;
import com.lowdragmc.entitystudio.core.state.ESStateBytes;
import com.lowdragmc.entitystudio.core.state.ESStateField;
import com.lowdragmc.entitystudio.core.state.ESStateIn;
import com.lowdragmc.entitystudio.core.state.ESStateOut;
import com.lowdragmc.entitystudio.core.state.ESStateSchema;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * <b>What one tick's request schedules</b> — an effect or a move the predicting owner asked for with
 * {@code scheduleInstantEffect} / {@code scheduleLayeredMove}, travelling to the server on the
 * request of the tick it was asked on.
 *
 * <p>The frame it is to run on is not sent: it is {@link Entry#delay} frames after the one before
 * the request — the last frame run when it was asked for, Unreal's "current frame" — which both
 * ends know, and so both ends schedule it for the same frame. Scheduled when the tick that carries
 * it is simulated — on the owner, on the server, and again on every replay of that tick, which
 * {@link ScheduledMovementQueue#schedule} makes harmless.
 *
 * @see InstantEffectIntentBlock the same thing for "now"
 */
public final class ScheduledIntentBlock implements MoveIntentBlock {

    /** More than this on one request is a bug or a hostile packet. */
    public static final int MAX_ENTRIES = 8;

    /** One scheduled effect or move, and how many frames after the request it runs. */
    public record Entry(int delay, @Nullable InstantMoveEffect effect, @Nullable LayeredMove move) {

        Entry copy() {
            return new Entry(delay, effect == null ? null : effect.copy(), move == null ? null : move.copy());
        }
    }

    public static final ESStateSchema<ScheduledIntentBlock> SCHEMA =
            ESStateSchema.<ScheduledIntentBlock>builder()
                    .custom("entries", ESStateField.NET,
                            (block, out) -> block.write(out),
                            (block, in) -> block.read(in))
                    .build();

    public static final MoveIntentBlockType<ScheduledIntentBlock> TYPE =
            MoveIntentBlocks.register("es:scheduled", ScheduledIntentBlock::new, SCHEMA);

    private final List<Entry> entries = new ArrayList<>(2);

    public boolean add(int delay, InstantMoveEffect effect) {
        return add(new Entry(Math.max(1, delay), effect.copy(), null));
    }

    public boolean add(int delay, LayeredMove move) {
        return add(new Entry(Math.max(1, delay), null, move.copy()));
    }

    private boolean add(Entry entry) {
        if (entries.size() >= MAX_ENTRIES) {
            return false;
        }
        entries.add(entry);
        return true;
    }

    public List<Entry> entries() {
        return entries;
    }

    public boolean isEmpty() {
        return entries.isEmpty();
    }

    /** Moves everything in {@code other} into this one, leaving {@code other} empty. */
    public void drainFrom(ScheduledIntentBlock other) {
        for (int i = 0; i < other.entries.size() && entries.size() < MAX_ENTRIES; i++) {
            entries.add(other.entries.get(i));
        }
        other.entries.clear();
    }

    @Override
    public void copyFrom(MoveIntentBlock other) {
        if (other instanceof ScheduledIntentBlock block) {
            entries.clear();
            for (int i = 0; i < block.entries.size(); i++) {
                entries.add(block.entries.get(i).copy());
            }
        }
    }

    /** ⚠️ By count, not contents — the reason {@link InstantEffectIntentBlock#matches} gives. */
    @Override
    public boolean matches(MoveIntentBlock other) {
        return other instanceof ScheduledIntentBlock block && entries.isEmpty() && block.entries.isEmpty();
    }

    @Override
    public void reset() {
        entries.clear();
    }

    /** The furthest ahead a request may schedule: a minute. A delay is a number a client chose. */
    public static final int MAX_DELAY = 20 * 60;

    /** ⚠️ Read off a client's packet: a delay past any sensible one would overflow the frame it names. */
    @Override
    public void sanitise() {
        for (int i = 0; i < entries.size(); i++) {
            Entry entry = entries.get(i);
            if (entry.delay() > MAX_DELAY) {
                entries.set(i, new Entry(MAX_DELAY, entry.effect(), entry.move()));
            }
        }
    }

    // ---- the wire ----

    private static final int EFFECT = 0;
    private static final int MOVE = 1;

    private void write(ESStateOut out) {
        out.varInt(entries.size());
        for (int i = 0; i < entries.size(); i++) {
            Entry entry = entries.get(i);
            out.varInt(entry.delay());
            writeItem(out, entry.effect(), entry.move());
        }
    }

    private void read(ESStateIn in) {
        entries.clear();
        int count = in.varInt();
        for (int i = 0; i < count; i++) {
            int delay = in.varInt();
            Object item = readItem(in);
            if (entries.size() >= MAX_ENTRIES) {
                continue;
            }
            if (item instanceof InstantMoveEffect effect) {
                entries.add(new Entry(Math.max(1, delay), effect, null));
            } else if (item instanceof LayeredMove move) {
                entries.add(new Entry(Math.max(1, delay), null, move));
            }
        }
    }

    /**
     * One effect or move: which of the two, its kind's wire index, and its bytes — length-prefixed,
     * as {@code LayeredMoveGroup} writes its moves, so that a kind the receiver lacks is skipped on
     * its own rather than desynchronising what follows. Shared with the server's own scheduling
     * message, which carries the same thing.
     */
    public static void writeItem(ESStateOut out, @Nullable InstantMoveEffect effect, @Nullable LayeredMove move) {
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
    public static Object readItem(ESStateIn in) {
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
}
