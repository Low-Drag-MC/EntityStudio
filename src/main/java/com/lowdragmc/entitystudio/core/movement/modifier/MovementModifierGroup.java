package com.lowdragmc.entitystudio.core.movement.modifier;

import com.lowdragmc.entitystudio.core.movement.MoveInput;
import com.lowdragmc.entitystudio.core.movement.MoveState;
import com.lowdragmc.entitystudio.core.movement.SharedSettings;
import com.lowdragmc.entitystudio.core.state.ESStateBytes;
import com.lowdragmc.entitystudio.core.state.ESStateIn;
import com.lowdragmc.entitystudio.core.state.ESStateOut;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.core.tags.TagWire;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.Predicate;
import org.jetbrains.annotations.Nullable;

/**
 * The modifiers on one body — Unreal's {@code FMovementModifierGroup}.
 *
 * <p>Two lists, and the queue is not an optimisation: a modifier queued during a tick becomes active at the start of
 * the next, never part-way through the tick that queued it. That timing is ours (Unreal keeps {@code QueuedModifiers}
 * too but flushes them at the top of every sub-step), and here it is a correctness rule: a tick's settings are derived
 * once, before the mode runs, so a modifier joining half-way would apply to some sub-steps and not others, depending
 * on how many a mode happened to take.
 */
public final class MovementModifierGroup {

    /** More than this is a bug or a hostile packet. */
    public static final int MAX_MODIFIERS = 16;

    private final List<MovementModifier> active = new ArrayList<>(2);
    private final List<MovementModifier> queued = new ArrayList<>(2);
    private final ESStateBytes payload = new ESStateBytes(32);

    /**
     * Handles are minted here and are local to this copy (see {@link MovementModifier#adoptHandleIfUnset}). Starts at
     * 1 because 0 means "none".
     */
    private int nextHandle = 1;

    /**
     * Nothing active, nothing queued, and nothing waiting to be told it ended. Without the last, cancelling the only
     * modifier left one waiting, the tick skipped the flush that fires it, and its {@code onEnd} came whenever the next
     * modifier happened to be queued, if ever.
     */
    public boolean isEmpty() {
        return active.isEmpty() && queued.isEmpty() && departed.isEmpty();
    }

    public int activeCount() {
        return active.size();
    }

    public MovementModifier activeAt(int index) {
        return active.get(index);
    }

    public int queuedCount() {
        return queued.size();
    }

    public MovementModifier queuedAt(int index) {
        return queued.get(index);
    }

    /**
     * Queues one, to become active next tick.
     *
     * <p>Not when one it {@linkplain MovementModifier#matches matches} is queued, or running and not finishing at the
     * next {@link #flush}, which would drop this one for it (one of a kind). Told now, the caller holds no handle that
     * cancels nothing. The one there with no handle (restored from a snapshot or off the wire) takes this one's, as the
     * flush hands it over.
     *
     * @return its handle — or, for one already there with none, that one's new handle — or
     *         {@link MovementModifier#NO_HANDLE} when there was no room or one already there has a handle of its own
     */
    public int queue(MovementModifier modifier) {
        if (modifier == null) {
            return MovementModifier.NO_HANDLE;
        }
        MovementModifier there = alreadyThere(modifier);
        boolean full = there == null && active.size() + queued.size() >= MAX_MODIFIERS;
        if (full || there != null && there.handle() != MovementModifier.NO_HANDLE) {
            return MovementModifier.NO_HANDLE;
        }
        int handle = nextHandle++;
        if (nextHandle == MovementModifier.NO_HANDLE) {
            nextHandle = 1; // wrapped; 0 is reserved
        }
        if (there != null) {
            there.adoptHandleIfUnset(handle);
            return handle;
        }
        modifier.assignHandle(handle);
        queued.add(modifier);
        return handle;
    }

    /** What the next flush would drop {@code candidate} for: a match queued, or running and staying. */
    @Nullable
    private MovementModifier alreadyThere(MovementModifier candidate) {
        for (int i = 0; i < active.size(); i++) {
            if (!active.get(i).isFinished() && active.get(i).matches(candidate)) {
                return active.get(i);
            }
        }
        for (int i = 0; i < queued.size(); i++) {
            if (queued.get(i).matches(candidate)) {
                return queued.get(i);
            }
        }
        return null;
    }

    /** Ends the one with this handle, wherever it is. @return whether it was there */
    public boolean cancel(int handle) {
        if (handle == MovementModifier.NO_HANDLE) {
            return false;
        }
        return removeIf(m -> m.handle() == handle);
    }

    /**
     * Ends every modifier carrying {@code tag}, running or queued — Unreal's {@code CancelModifiersByTag}: a running
     * one leaves at once and is told at the next flush ({@code onEnd}); a queued one never starts. Unreal's only zeroes
     * the running one's duration, so it runs, and holds its tags, until that flush.
     */
    public boolean cancelByTag(GameplayTag tag, boolean exact) {
        if (tag == null || tag.isNone()) {
            return false;
        }
        return removeIf(m -> m.hasGameplayTag(tag, exact));
    }

    /** Whether a modifier running or queued carries {@code tag}. */
    public boolean hasTag(GameplayTag tag, boolean exact) {
        return activeHasTag(tag, exact) || anyHas(queued, tag, exact);
    }

    /** Whether a running modifier carries {@code tag} — what a body holding it means. */
    public boolean activeHasTag(GameplayTag tag, boolean exact) {
        return anyHas(active, tag, exact);
    }

    private static boolean anyHas(List<MovementModifier> list, GameplayTag tag, boolean exact) {
        for (int i = 0; i < list.size(); i++) {
            if (list.get(i).hasGameplayTag(tag, exact)) {
                return true;
            }
        }
        return false;
    }

    /** Adds the tags the running modifiers give a body to {@code into}. */
    public void collectActiveTags(GameplayTagContainer into) {
        for (int i = 0; i < active.size(); i++) {
            active.get(i).collectGameplayTags(into);
        }
    }

    /** Ends every modifier of a kind. */
    public boolean cancel(MovementModifierType<?> type) {
        return type != null && removeIf(m -> m.type() == type);
    }

    private boolean removeIf(Predicate<MovementModifier> doomed) {
        // No onEnd here: the events belong to whoever drives the tick, the only place with a context to hand them,
        // so this records what left and `flush` fires for it. Firing here, a cancel called from outside a tick
        // would run presentation code with no frame around it.
        boolean removed = active.removeIf(m -> {
            if (doomed.test(m)) {
                departed.add(m);
                return true;
            }
            return false;
        });
        // a queued one never started, so it never ends either — it simply never happened
        removed |= queued.removeIf(doomed);
        return removed;
    }

    /** What left since the last {@link #flush}, so their {@code onEnd} can be fired in a frame. */
    private final List<MovementModifier> departed = new ArrayList<>(1);

    /**
     * Starts what was queued, ends what is finished, and advances the clock. Once per tick, before the settings for
     * that tick are derived.
     *
     * @param dt seconds this tick covers
     */
    public void flush(float dt, MovementModifier.Context context) {
        for (int i = active.size() - 1; i >= 0; i--) {
            MovementModifier modifier = active.get(i);
            if (modifier.isFinished()) {
                active.remove(i);
                departed.add(modifier);
            }
        }
        for (int i = 0; i < departed.size(); i++) {
            departed.get(i).onEnd(context);
        }
        departed.clear();

        for (int i = 0; i < queued.size(); i++) {
            MovementModifier modifier = queued.get(i);
            // Unreal's rule: only one of a kind at a time. A second is dropped rather than stacked, because two
            // modifiers scaling the same setting compose in an order nobody declared.
            MovementModifier running = matching(modifier);
            if (running == null) {
                active.add(modifier);
                modifier.onStart(context);
                continue;
            }
            // The handle has to change hands, as Unreal's
            // `ActiveModifier->OverwriteHandleIfInvalid(QueuedModifier->GetHandle())` does here. After a rollback the
            // running copy, restored from a snapshot, has no handle; the client re-queues its own and finds it
            // already active. Dropping the queued one handle and all left the caller's handle matching nothing, and
            // the modifier could never be cancelled.
            running.adoptHandleIfUnset(modifier.handle());
        }
        queued.clear();

        for (int i = 0; i < active.size(); i++) {
            active.get(i).elapsed += dt;
        }
    }

    /** The active modifier {@code candidate} would duplicate, or null. */
    private MovementModifier matching(MovementModifier candidate) {
        for (int i = 0; i < active.size(); i++) {
            if (active.get(i).matches(candidate)) {
                return active.get(i);
            }
        }
        return null;
    }

    /**
     * Derives this tick's settings: {@code into} is overwritten with {@code authored} and then every active modifier
     * gets to change it. The whole reason a modifier needs no cleanup — see {@link MovementModifier}.
     *
     * <p>Ceilings last ({@link MovementModifier#isCeiling}), the rest in the order they started: a haste and a cap
     * give the cap whichever started first. Unreal's modifiers change the settings in the order they start, so which
     * wins there is the order they happened to be queued in.
     */
    public void deriveSettings(SharedSettings authored, SharedSettings into, MoveState state) {
        into.copyFrom(authored);
        for (int i = 0; i < active.size(); i++) {
            if (!active.get(i).isCeiling()) {
                active.get(i).applyTo(into, state);
            }
        }
        for (int i = 0; i < active.size(); i++) {
            if (active.get(i).isCeiling()) {
                active.get(i).applyTo(into, state);
            }
        }
    }

    /**
     * Every active modifier's {@link MovementModifier#onPreMovement} — Unreal's, per sub-step. The
     * ones it reaches are the ones {@link #postMovement} reaches for the same slice.
     */
    public void preMovement(MovementModifier.Context context, MoveInput slice) {
        hooking.clear();
        hooking.addAll(active);
        for (int i = 0; i < hooking.size(); i++) { // indexed: no iterator, every slice
            hooking.get(i).onPreMovement(context, slice);
        }
    }

    /**
     * Every {@link MovementModifier#onPostMovement} for the slice {@link #preMovement} opened.
     *
     * <p>The same modifiers, cancelled or not. Unreal takes the active list once per sub-step and hands both hooks that
     * list, and a cancel there only marks the modifier finished, so one cancelled part-way through a slice (by its own
     * hook or another's) still closes the slice it opened. Taking the list again here would give it the pre hook and
     * never the post that {@link MovementModifier#onPostMovement} promises.
     */
    public void postMovement(MovementModifier.Context context, MoveInput slice) {
        for (int i = 0; i < hooking.size(); i++) {
            hooking.get(i).onPostMovement(context, slice);
        }
        hooking.clear();
    }

    /**
     * The slice's modifiers, taken when it opened. A copy, because a hook may cancel a modifier (its own included),
     * which removes from {@link #active} while the loop walks it, and the next modifier would silently miss its hook.
     */
    private final List<MovementModifier> hooking = new ArrayList<>(2);

    /**
     * The one with this handle, active or queued — or null. Unreal's {@code FindMovementModifier},
     * which looks in the same two places in the same order.
     */
    @Nullable
    public MovementModifier find(int handle) {
        if (handle == MovementModifier.NO_HANDLE) {
            return null;
        }
        for (int i = 0; i < active.size(); i++) {
            if (active.get(i).handle() == handle) {
                return active.get(i);
            }
        }
        for (int i = 0; i < queued.size(); i++) {
            if (queued.get(i).handle() == handle) {
                return queued.get(i);
            }
        }
        return null;
    }

    /**
     * The first that is a {@code kind} — subclasses included, as Unreal's {@code IsChildOf} — active
     * before queued. Unreal's {@code FindMovementModifierByType}.
     */
    @Nullable
    public <T extends MovementModifier> T find(Class<T> kind) {
        for (int i = 0; i < active.size(); i++) {
            if (kind.isInstance(active.get(i))) {
                return kind.cast(active.get(i));
            }
        }
        for (int i = 0; i < queued.size(); i++) {
            if (kind.isInstance(queued.get(i))) {
                return kind.cast(queued.get(i));
            }
        }
        return null;
    }

    /**
     * Exact equality, for {@code MoveState.matches}: "did the replay reproduce this".
     *
     * <p>Both lists and their clocks: a modifier with a different {@code elapsed} expires on a different tick, a
     * divergence that only shows up later and is then impossible to trace back here. Handles are deliberately not
     * compared: minted locally, the same modifier legitimately has different handles on the client and the server, and
     * every modifier would mismatch on every tick.
     */
    public boolean matches(MovementModifierGroup other) {
        return other != null && sameList(active, other.active) && sameList(queued, other.queued);
    }

    private boolean sameList(List<MovementModifier> ours, List<MovementModifier> theirs) {
        if (ours.size() != theirs.size()) {
            return false;
        }
        for (int i = 0; i < ours.size(); i++) {
            MovementModifier a = ours.get(i);
            MovementModifier b = theirs.get(i);
            if (a.type() != b.type()
                    || a.duration != b.duration
                    || a.elapsed != b.elapsed
                    || !a.gameplayTags.equals(b.gameplayTags)) {
                return false;
            }
            payload.clear();
            a.write(payload);
            byte[] left = payload.toByteArray();
            payload.clear();
            b.write(payload);
            if (!Arrays.equals(left, payload.toByteArray())) {
                return false;
            }
        }
        return true;
    }

    public void clear() {
        active.clear();
        queued.clear();
        departed.clear();
    }

    public void copyFrom(MovementModifierGroup other) {
        active.clear();
        queued.clear();
        // what was waiting for its onEnd belongs to the timeline being replaced
        departed.clear();
        for (int i = 0; i < other.active.size(); i++) {
            active.add(other.active.get(i).copy());
        }
        for (int i = 0; i < other.queued.size(); i++) {
            queued.add(other.queued.get(i).copy());
        }
        // never back: a restored snapshot rewound the counter, and the next modifier queued took a handle somebody
        // from the discarded timeline still held, so cancelling it cancelled the wrong thing. Unreal's generator is
        // static and a rollback does not touch it
        nextHandle = Math.max(nextHandle, other.nextHandle);
    }

    /**
     * Unreal's {@code RollbackModifiers}: the state was just put back to an earlier one, and {@code before} is what
     * {@link #startedInto} said until then. One the rollback brought in is started, one it took away is ended, and one
     * that survived keeps the handle it had (a restored copy may have none, and the caller holding it must still reach
     * it).
     *
     * <p>{@link MovementModifier#onStart} and {@link MovementModifier#onEnd} bracket a modifier's life on this copy; a
     * correction that swaps the set out from under them would otherwise leave one begun and never ended, or the
     * reverse.
     */
    public void rolledBack(List<MovementModifier> before, MovementModifier.Context context) {
        for (int i = 0; i < active.size(); i++) {
            MovementModifier restored = active.get(i);
            MovementModifier was = matchIn(before, restored);
            if (was != null) {
                restored.adoptHandleIfUnset(was.handle());
            } else {
                restored.onStart(context);
            }
        }
        for (int i = 0; i < before.size(); i++) {
            if (matchIn(active, before.get(i)) == null) {
                before.get(i).onEnd(context);
            }
        }
    }

    /**
     * What has started and not yet been told it ended — what {@link #rolledBack} is handed afterwards.
     *
     * <p>A cancelled one waiting for its {@code onEnd} included: Unreal's cancel only asks, and the modifier stays in
     * its active list until the next sub-step flushes the request, so that is where its rollback finds it. Left out,
     * one cancelled just before a correction that restored it was started a second time and ended once.
     */
    public void startedInto(List<MovementModifier> into) {
        into.clear();
        into.addAll(active);
        into.addAll(departed);
    }

    private static MovementModifier matchIn(List<MovementModifier> list, MovementModifier candidate) {
        for (int i = 0; i < list.size(); i++) {
            if (list.get(i).matches(candidate)) {
                return list.get(i);
            }
        }
        return null;
    }

    /**
     * Both lists travel: a modifier queued on the tick a snapshot was taken has not started yet, and a replay that
     * dropped it would start a tick the original did not. By index on the wire, by id on disk, as
     * {@code LayeredMoveGroup.write} for the same reason.
     */
    public void write(ESStateOut out) {
        if (out.onDisk()) {
            out.varInt(NAMED);
        }
        writeList(active, out);
        writeList(queued, out);
    }

    public void read(ESStateIn in) {
        departed.clear();
        int first = in.varInt();
        boolean named = first == NAMED;
        readList(active, in, named ? in.varInt() : first, named);
        readList(queued, in, in.varInt(), named);
    }

    /**
     * Leads a save, whose kinds are named; a count is never negative, so the two forms are told apart. A save from
     * before a modifier's tags were a set does not read (it wrote one string where a set is now); not kept compatible.
     */
    private static final int NAMED = -1;

    private void writeList(List<MovementModifier> list, ESStateOut out) {
        out.varInt(list.size());
        for (int i = 0; i < list.size(); i++) {
            MovementModifier modifier = list.get(i);
            if (out.onDisk()) {
                out.utf(modifier.type().id());
            } else {
                out.varInt(modifier.type().index());
            }
            out.f32(modifier.duration);
            out.f32(modifier.elapsed);
            TagWire.write(out, modifier.gameplayTags);
            // bound for wherever `out` is, as a layered move's payload is — see
            // LayeredMoveGroup.writePayload for what sharing the wire buffer did to a save
            ESStateBytes buffer = payload;
            if (out.onDisk()) {
                if (diskPayload == null) {
                    diskPayload = new ESStateBytes(32).forDisk();
                }
                buffer = diskPayload;
            }
            buffer.clear();
            modifier.write(buffer);
            byte[] bytes = buffer.toByteArray();
            out.bytes(bytes, 0, bytes.length);
        }
    }

    @Nullable
    private ESStateBytes diskPayload;

    private void readList(List<MovementModifier> list, ESStateIn in, int count, boolean named) {
        list.clear();
        for (int i = 0; i < count; i++) {
            MovementModifierType<?> type =
                    named ? MovementModifiers.byId(in.utf()) : MovementModifiers.byIndex(in.varInt());
            float duration = in.f32();
            float elapsed = in.f32();
            GameplayTagContainer tags = new GameplayTagContainer();
            TagWire.read(in, tags);
            byte[] raw = in.bytes();
            if (type == null || list.size() >= MAX_MODIFIERS) {
                continue;
            }
            MovementModifier modifier = type.create();
            modifier.duration = duration;
            modifier.elapsed = elapsed;
            modifier.gameplayTags.set(tags);
            modifier.read(ESStateBytes.reading(raw));
            list.add(modifier);
        }
    }
}
