package com.lowdragmc.entitystudio.core.statetree;

import com.lowdragmc.entitystudio.core.tags.GameplayTag;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * <b>Which Linked Asset states run another tree</b> — Unreal's {@code FStateTreeReferenceOverrides}
 * ({@code StateTreeReference.h:177-255}): per state tag, the tree and parameters a Linked Asset state with that tag runs
 * instead of its own asset when it is made ({@link StateTreeExecutionContext#setLinkedStateTreeOverrides}).
 */
public final class StateTreeReferenceOverrides {

    /** Unreal's {@code FStateTreeReferenceOverrideItem} ({@code :129-175}): a state tag and the reference its state runs. */
    public record Item(GameplayTag stateTag, StateTreeReference stateTreeReference) {
    }

    private final List<Item> overrideItems = new ArrayList<>();

    /** Every override taken off. */
    public void reset() {
        overrideItems.clear();
    }

    /** {@code reference} — a copy of it — for {@code stateTag}: the tag's override replaced where it is, else one more. */
    public void addOverride(GameplayTag stateTag, StateTreeReference reference) {
        addOverride(new Item(stateTag, reference.copy()));
    }

    /** {@code item}, replacing the override for its tag where that is, else one more. */
    public void addOverride(Item item) {
        for (int i = 0; i < overrideItems.size(); i++) {
            if (Objects.equals(overrideItems.get(i).stateTag(), item.stateTag())) {
                overrideItems.set(i, item);
                return;
            }
        }
        overrideItems.add(item);
    }

    /** The override for {@code stateTag} taken off — the last one moved into its place, as Unreal's; false when none. */
    public boolean removeOverride(GameplayTag stateTag) {
        for (int i = 0; i < overrideItems.size(); i++) {
            if (Objects.equals(overrideItems.get(i).stateTag(), stateTag)) {
                int last = overrideItems.size() - 1;
                overrideItems.set(i, overrideItems.get(last));
                overrideItems.remove(last);
                return true;
            }
        }
        return false;
    }

    /** The overrides, in order — read only. */
    public List<Item> getOverrideItems() {
        return Collections.unmodifiableList(overrideItems);
    }

    /** Another table of the same overrides, each reference copied. */
    public StateTreeReferenceOverrides copy() {
        StateTreeReferenceOverrides copy = new StateTreeReferenceOverrides();
        for (Item item : overrideItems) {
            copy.overrideItems.add(new Item(item.stateTag(), item.stateTreeReference().copy()));
        }
        return copy;
    }
}
