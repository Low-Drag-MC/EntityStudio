package com.lowdragmc.entitystudio.core.movement.modifier;

import com.lowdragmc.entitystudio.core.movement.SharedSettings;
import com.lowdragmc.entitystudio.core.movement.MoveState;
import com.lowdragmc.entitystudio.core.state.ESStateBytes;
import com.lowdragmc.entitystudio.core.state.ESStateIn;
import com.lowdragmc.entitystudio.core.state.ESStateOut;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.core.tags.TagWire;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * The modifiers on one body — Unreal's {@code FMovementModifierGroup}.
 *
 * <h2>⚠️ Two lists, and the second one is not an optimisation</h2>
 *
 * <p>A modifier queued during a tick becomes active at the <b>start of the next one</b>, never
 * part-way through the tick that queued it. ⚠️ That timing is ours: Unreal keeps
 * {@code QueuedModifiers} too but flushes them at the top of every sub-step
 * ({@code MovementModeStateMachine.cpp:271}). Here it is a correctness rule rather than a
 * scheduling nicety: the settings for a tick are derived once, before the mode runs, so a modifier
 * that joined half-way through would apply to some substeps and not others — and which ones would
 * depend on how many substeps a mode happened to take.
 */
public final class MovementModifierGroup {

    /** More than this is a bug or a hostile packet. */
    public static final int MAX_MODIFIERS = 16;

    private final List<MovementModifier> active = new ArrayList<>(2);
    private final List<MovementModifier> queued = new ArrayList<>(2);
    private final ESStateBytes payload = new ESStateBytes(32);

    /**
     * Handles are minted here and are <b>local to this copy</b> — see
     * {@link MovementModifier#adoptHandleIfUnset}. Starts at 1 because 0 means "none".
     */
    private int nextHandle = 1;

    /**
     * ⚠️ Nothing active, nothing queued, <b>and nothing waiting to be told it ended</b>. Cancelling
     * the only modifier left one waiting, and the tick then skipped the flush that fires it — its
     * {@code onEnd} came whenever the next modifier happened to be queued, if ever.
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
     * @return its handle, or {@link MovementModifier#NO_HANDLE} when there was no room
     */
    public int queue(MovementModifier modifier) {
        if (modifier == null || active.size() + queued.size() >= MAX_MODIFIERS) {
            return MovementModifier.NO_HANDLE;
        }
        int handle = nextHandle++;
        if (nextHandle == MovementModifier.NO_HANDLE) {
            nextHandle = 1;   // wrapped; 0 is reserved
        }
        modifier.assignHandle(handle);
        queued.add(modifier);
        return handle;
    }

    /** Ends the one with this handle, wherever it is. @return whether it was there */
    public boolean cancel(int handle) {
        if (handle == MovementModifier.NO_HANDLE) {
            return false;
        }
        return removeIf(m -> m.handle() == handle);
    }

    /**
     * Ends every modifier carrying {@code tag}, running or queued — Unreal's
     * {@code CancelModifiersByTag} ({@code MovementModifier.cpp:145-160}): a running one leaves at
     * once and is told at the next flush ({@code onEnd}); a queued one never starts. ⚠️ Unreal's
     * only zeroes the running one's duration, so it runs — and holds its tags — until that flush.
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

    /** Whether a <b>running</b> modifier carries {@code tag} — what a body holding it means. */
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

    private boolean removeIf(java.util.function.Predicate<MovementModifier> doomed) {
        // ⚠️ Cancelled modifiers do NOT get onEnd here. The events belong to whoever is driving
        // the tick — it is the only place that has a context to hand them — so this reports what
        // left and `flush` fires for it. Firing from here would mean a cancel called from outside
        // a tick ran presentation code with no frame around it.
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
     * <b>Starts what was queued, ends what is finished, and advances the clock.</b> Once per tick,
     * before the settings for that tick are derived.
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
            // ⚠️⚠️ Unreal's note, kept: only one of a kind at a time. A second is dropped rather
            // than stacked, because two modifiers scaling the same setting compose in an order
            // nobody declared — and the order a list happens to be in is not a design.
            MovementModifier running = matching(modifier);
            if (running == null) {
                active.add(modifier);
                modifier.onStart(context);
                continue;
            }
            // ⚠️⚠️⚠️ THE HANDLE HAS TO CHANGE HANDS, which Unreal does right here
            // (`ActiveModifier->OverwriteHandleIfInvalid(QueuedModifier->GetHandle())`) and which
            // this did not, despite carrying that comment. The case is a rollback: a replay
            // restores a modifier from a snapshot, and a snapshot does not carry the local handle
            // — so the running copy has none. The client then re-queues its own, finds the
            // restored one already active, and used to throw its own away handle and all. The
            // caller's handle then matched nothing, `cancelModifier` returned false for ever, and
            // the debuff could not be removed by anything.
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
     * Derives this tick's settings: {@code into} is overwritten with {@code authored} and then
     * every active modifier gets to change it.
     *
     * <p>⭐ The whole reason a modifier needs no cleanup — see {@link MovementModifier}.
     */
    public void deriveSettings(SharedSettings authored, SharedSettings into, MoveState state) {
        into.copyFrom(authored);
        for (int i = 0; i < active.size(); i++) {
            active.get(i).applyTo(into, state);
        }
    }

    /**
     * Every active modifier's {@link MovementModifier#onPreMovement} — Unreal's, per sub-step. The
     * ones it reaches are the ones {@link #postMovement} reaches for the same slice.
     */
    public void preMovement(MovementModifier.Context context,
                            com.lowdragmc.entitystudio.core.movement.MoveInput slice) {
        hooking.clear();
        hooking.addAll(active);
        for (int i = 0; i < hooking.size(); i++) {   // indexed: no iterator, every slice
            hooking.get(i).onPreMovement(context, slice);
        }
    }

    /**
     * Every {@link MovementModifier#onPostMovement} for the slice {@link #preMovement} opened.
     *
     * <p>⚠️ <b>The same modifiers, cancelled or not.</b> Unreal takes the active list once per
     * sub-step and hands both hooks that list ({@code MovementModeStateMachine.cpp:290, 520-523}),
     * and a cancel there only marks the modifier finished — so one cancelled part-way through a slice,
     * by its own hook or another's, still closes the slice it opened. Taken again here, it had its
     * pre hook and never the post, which {@link MovementModifier#onPostMovement} promises it.
     */
    public void postMovement(MovementModifier.Context context,
                             com.lowdragmc.entitystudio.core.movement.MoveInput slice) {
        for (int i = 0; i < hooking.size(); i++) {
            hooking.get(i).onPostMovement(context, slice);
        }
        hooking.clear();
    }

    /**
     * The slice's modifiers, taken when it opened — ⚠️ a copy, because a hook may cancel a modifier,
     * its own included, and a cancel removes from {@link #active} while the loop is walking it: the
     * modifier after the cancelled one would silently miss its hook.
     */
    private final List<MovementModifier> hooking = new ArrayList<>(2);

    /**
     * The one with this handle, active or queued — or null. Unreal's {@code FindMovementModifier},
     * which looks in the same two places in the same order.
     */
    @org.jetbrains.annotations.Nullable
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
    @org.jetbrains.annotations.Nullable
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
     * Exact equality, for {@code MoveState.matches} — "did the replay reproduce this".
     *
     * <p>⚠️ Both lists and their clocks. A modifier with a different {@code elapsed} is a
     * modifier that will expire on a different tick, which is a divergence that only shows up
     * later and is then impossible to trace back to here.
     *
     * <p>⚠️⚠️ Handles are deliberately NOT compared: they are minted locally, so the same
     * modifier legitimately has different handles on the client and the server, and comparing
     * them would report every modifier as a mismatch on every tick.
     */
    public boolean matches(MovementModifierGroup other) {
        return other != null
                && sameList(active, other.active)
                && sameList(queued, other.queued);
    }

    private boolean sameList(List<MovementModifier> ours, List<MovementModifier> theirs) {
        if (ours.size() != theirs.size()) {
            return false;
        }
        for (int i = 0; i < ours.size(); i++) {
            MovementModifier a = ours.get(i);
            MovementModifier b = theirs.get(i);
            if (a.type() != b.type() || a.duration != b.duration || a.elapsed != b.elapsed
                    || !a.gameplayTags.equals(b.gameplayTags)) {
                return false;
            }
            payload.clear();
            a.write(payload);
            byte[] left = payload.toByteArray();
            payload.clear();
            b.write(payload);
            if (!java.util.Arrays.equals(left, payload.toByteArray())) {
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
        // ⚠️ never back: a restored snapshot rewound the counter, and the next modifier queued took
        // a handle somebody from the discarded timeline still held — cancelling it cancelled the
        // wrong thing. Unreal's generator is static and a rollback does not touch it
        // (MovementModifier.cpp:11-23)
        nextHandle = Math.max(nextHandle, other.nextHandle);
    }

    /**
     * <b>Unreal's {@code RollbackModifiers}</b> ({@code MovementModeStateMachine.cpp:981-1030}): the
     * state was just put back to an earlier one, and {@code before} is what {@link #startedInto}
     * said until then. One the rollback brought in is started, one it took away is ended, and one
     * that survived keeps the handle it had — a restored copy may have none, and the caller holding
     * it must still reach it.
     *
     * <p>Against what the hooks promise: {@link MovementModifier#onStart} and
     * {@link MovementModifier#onEnd} bracket a modifier's life on this copy, and a correction that
     * swaps the set out from under them would otherwise leave one begun and never ended, or the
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
     * What has started and not yet been told it ended — what {@link #rolledBack} is handed
     * afterwards.
     *
     * <p>⚠️ A cancelled one waiting for its {@code onEnd} included: Unreal's cancel only asks, and
     * the modifier stays in its active list until the next sub-step flushes the request, so that is
     * where its rollback finds it. Left out, one cancelled just before a correction that restored
     * it was started a second time and ended once.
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
     * ⚠️ Both lists travel. A modifier queued on the tick a snapshot was taken has not started
     * yet, and a replay that dropped it would start a tick the original did not.
     *
     * <p>By index on the wire, by id on disk — see {@code LayeredMoveGroup.write}, which has the
     * same two forms for the same reason.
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
     * Leads a save, whose kinds are named — a count is never negative, so the two forms are told
     * apart. ⚠️ A save from before a modifier's tags were a set (R10) does not read: it wrote one
     * string where a set is now, and it is not kept compatible.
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
            MovementModifierType<?> type = named
                    ? MovementModifiers.byId(in.utf()) : MovementModifiers.byIndex(in.varInt());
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
