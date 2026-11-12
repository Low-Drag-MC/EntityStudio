package com.lowdragmc.entitystudio.core.warp;

import com.lowdragmc.entitystudio.core.state.ESStateIn;
import com.lowdragmc.entitystudio.core.state.ESStateOut;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.UnaryOperator;
import org.jetbrains.annotations.Nullable;

/**
 * The warp targets a body has, by name — Unreal's {@code WarpTargets} array on
 * {@code UMotionWarpingComponent} ({@code MotionWarpingComponent.h:275}), with the same
 * add-or-update-by-name rule ({@code .cpp:687-707}).
 *
 * <p>A list rather than a map: a body has a handful at most (a target, a ledge), the lookups are
 * by a short name a few times a tick, and a list copies and serialises in order. Bounded at
 * {@link #MAX} for the reason every replicated collection here is bounded — this crosses the wire
 * whenever it changes.
 */
public final class WarpTargetSet {

    /** More than any move set needs; a body accumulating more is a script that never removes. */
    public static final int MAX = 16;

    private final List<WarpTarget> targets = new ArrayList<>(2);

    @Nullable
    public WarpTarget find(String name) {
        if (name == null || name.isEmpty()) {
            return null;
        }
        for (int i = 0; i < targets.size(); i++) {
            WarpTarget target = targets.get(i);
            if (target.name().equals(name)) {
                return target;
            }
        }
        return null;
    }

    /**
     * Puts a target in under its name, replacing one already there.
     *
     * @return false when the set is full and the target was refused
     */
    public boolean addOrUpdate(WarpTarget target) {
        for (int i = 0; i < targets.size(); i++) {
            if (targets.get(i).name().equals(target.name())) {
                targets.set(i, target);
                return true;
            }
        }
        if (targets.size() >= MAX) {
            return false;
        }
        targets.add(target);
        return true;
    }

    /** @return whether one of that name was there */
    public boolean remove(String name) {
        for (int i = 0; i < targets.size(); i++) {
            if (targets.get(i).name().equals(name)) {
                targets.remove(i);
                return true;
            }
        }
        return false;
    }

    /** @return how many were removed */
    public int removeAll() {
        int count = targets.size();
        targets.clear();
        return count;
    }

    /** Rewrites every target through {@code change}; null drops it. What a switch-off effect does. */
    public void replaceAll(UnaryOperator<WarpTarget> change) {
        for (int i = targets.size() - 1; i >= 0; i--) {
            WarpTarget changed = change.apply(targets.get(i));
            if (changed == null) {
                targets.remove(i);
            } else {
                targets.set(i, changed);
            }
        }
    }

    public int size() {
        return targets.size();
    }

    public boolean isEmpty() {
        return targets.isEmpty();
    }

    public WarpTarget get(int index) {
        return targets.get(index);
    }

    /** The targets in insertion order; read-only. */
    public List<WarpTarget> all() {
        return Collections.unmodifiableList(targets);
    }

    public void copyFrom(WarpTargetSet other) {
        if (other == this) {
            return;
        }
        targets.clear();
        targets.addAll(other.targets); // records are immutable: sharing them is a copy
    }

    public void write(ESStateOut out) {
        out.varInt(targets.size());
        for (int i = 0; i < targets.size(); i++) {
            targets.get(i).write(out);
        }
    }

    /**
     * Replaces the contents with what was written.
     *
     * <p>⚠️ <b>Every entry is decoded, and the surplus is dropped afterwards</b> rather than the
     * loop stopping at {@link #MAX}. This field is one {@code custom} block inside a component's
     * state, and the network path writes no length in front of it — so a sender that somehow wrote
     * more than {@code MAX} would leave those bytes in the buffer and every field decoded after it,
     * in every component after this one, would be read from the wrong offset. Our own writer cannot
     * do it; a version-skewed or hostile one can.
     */
    public void read(ESStateIn in) {
        targets.clear();
        int count = in.varInt();
        for (int i = 0; i < count; i++) {
            WarpTarget target = WarpTarget.read(in);
            if (i < MAX) {
                targets.add(target);
            }
        }
    }

    @Override
    public boolean equals(Object obj) {
        return obj instanceof WarpTargetSet other && targets.equals(other.targets);
    }

    @Override
    public int hashCode() {
        return targets.hashCode();
    }

    @Override
    public String toString() {
        return targets.toString();
    }
}
