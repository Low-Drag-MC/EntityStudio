package com.lowdragmc.entitystudio.core.movement.modifier;

import com.lowdragmc.entitystudio.core.movement.SharedSettings;
import com.lowdragmc.entitystudio.core.movement.MoveState;
import com.lowdragmc.entitystudio.core.state.ESStateBytes;
import com.lowdragmc.entitystudio.core.state.ESStateIn;
import com.lowdragmc.entitystudio.core.state.ESStateOut;

import java.util.ArrayList;
import java.util.List;

/**
 * The modifiers on one body — Unreal's {@code FMovementModifierGroup}.
 *
 * <h2>⚠️ Two lists, and the second one is not an optimisation</h2>
 *
 * <p>A modifier queued during a tick becomes active at the <b>start of the next one</b>, never
 * part-way through the tick that queued it. Unreal keeps {@code QueuedModifiers} separate for this
 * and it is a correctness rule, not a scheduling nicety: the settings for a tick are derived once,
 * before the mode runs, so a modifier that joined half-way through would apply to some substeps
 * and not others — and which ones would depend on how many substeps a mode happened to take.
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

    public boolean isEmpty() {
        return active.isEmpty() && queued.isEmpty();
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

    /** Ends every modifier carrying {@code tag} — Unreal's {@code CancelModifiersByTag}. */
    public boolean cancelByTag(String tag) {
        if (tag == null || tag.isEmpty()) {
            return false;
        }
        return removeIf(m -> m.hasTag(tag));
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

    /** Every active modifier's {@link MovementModifier#onPreMovement} — Unreal's, per sub-step. */
    public void preMovement(MovementModifier.Context context,
                            com.lowdragmc.entitystudio.core.movement.MoveInput slice) {
        if (active.isEmpty()) {
            return;
        }
        List<MovementModifier> hooked = hooked();
        for (int i = 0; i < hooked.size(); i++) {   // indexed: no iterator, every slice
            hooked.get(i).onPreMovement(context, slice);
        }
        hooking.clear();
    }

    /** Every active modifier's {@link MovementModifier#onPostMovement}. */
    public void postMovement(MovementModifier.Context context,
                             com.lowdragmc.entitystudio.core.movement.MoveInput slice) {
        if (active.isEmpty()) {
            return;
        }
        List<MovementModifier> hooked = hooked();
        for (int i = 0; i < hooked.size(); i++) {
            hooked.get(i).onPostMovement(context, slice);
        }
        hooking.clear();
    }

    /**
     * The active ones, copied — ⚠️ because a hook may cancel a modifier, its own included, and a
     * cancel removes from {@link #active} while the loop is walking it: the modifier after the
     * cancelled one would silently miss its hook. The cancelled one gets no hooks after the one it
     * is in, and its {@code onEnd} at the next {@link #flush}, like any other cancel.
     */
    private List<MovementModifier> hooked() {
        hooking.clear();
        hooking.addAll(active);
        return hooking;
    }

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
                    || !a.tag.equals(b.tag)) {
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
        for (int i = 0; i < other.active.size(); i++) {
            active.add(other.active.get(i).copy());
        }
        for (int i = 0; i < other.queued.size(); i++) {
            queued.add(other.queued.get(i).copy());
        }
        nextHandle = other.nextHandle;
    }

    /**
     * ⚠️ Both lists travel. A modifier queued on the tick a snapshot was taken has not started
     * yet, and a replay that dropped it would start a tick the original did not.
     */
    public void write(ESStateOut out) {
        writeList(active, out);
        writeList(queued, out);
    }

    public void read(ESStateIn in) {
        readList(active, in);
        readList(queued, in);
    }

    private void writeList(List<MovementModifier> list, ESStateOut out) {
        out.varInt(list.size());
        for (int i = 0; i < list.size(); i++) {
            MovementModifier modifier = list.get(i);
            out.varInt(modifier.type().index());
            out.f32(modifier.duration);
            out.f32(modifier.elapsed);
            out.utf(modifier.tag);
            payload.clear();
            modifier.write(payload);
            byte[] bytes = payload.toByteArray();
            out.bytes(bytes, 0, bytes.length);
        }
    }

    private void readList(List<MovementModifier> list, ESStateIn in) {
        list.clear();
        int count = in.varInt();
        for (int i = 0; i < count; i++) {
            int index = in.varInt();
            float duration = in.f32();
            float elapsed = in.f32();
            String tag = in.utf();
            byte[] raw = in.bytes();
            MovementModifierType<?> type = MovementModifiers.byIndex(index);
            if (type == null || list.size() >= MAX_MODIFIERS) {
                continue;
            }
            MovementModifier modifier = type.create();
            modifier.duration = duration;
            modifier.elapsed = elapsed;
            modifier.tag = tag;
            modifier.read(ESStateBytes.reading(raw));
            list.add(modifier);
        }
    }
}
