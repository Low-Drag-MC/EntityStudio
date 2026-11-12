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
    public record Item(GameplayTag stateTag, StateTreeReference stateTreeReference) {}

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
        put(overrideItems, item, Item::stateTag);
    }

    /** The override for {@code stateTag} taken off — the last one moved into its place, as Unreal's; false when none. */
    public boolean removeOverride(GameplayTag stateTag) {
        return remove(overrideItems, stateTag, Item::stateTag);
    }

    /**
     * Unreal's {@code AddOverride} on any list of rows by state tag ({@code StateTreeReference.h:188-221}): {@code item}
     * where the row for its tag is, else one more at the end.
     */
    public static <T> void put(List<T> rows, T item, java.util.function.Function<T, GameplayTag> tagOf) {
        for (int i = 0; i < rows.size(); i++) {
            if (Objects.equals(tagOf.apply(rows.get(i)), tagOf.apply(item))) {
                rows.set(i, item);
                return;
            }
        }
        rows.add(item);
    }

    /**
     * Unreal's {@code RemoveOverride} on any list of rows by state tag ({@code StateTreeReference.h:224-238}): the row
     * for {@code stateTag} taken off, the last one moved into its place ({@code RemoveAtSwap}); false when none.
     */
    public static <T> boolean remove(
            List<T> rows, GameplayTag stateTag, java.util.function.Function<T, GameplayTag> tagOf) {
        for (int i = 0; i < rows.size(); i++) {
            if (Objects.equals(tagOf.apply(rows.get(i)), stateTag)) {
                int last = rows.size() - 1;
                rows.set(i, rows.get(last));
                rows.remove(last);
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
            copy.overrideItems.add(
                    new Item(item.stateTag(), item.stateTreeReference().copy()));
        }
        return copy;
    }
}
