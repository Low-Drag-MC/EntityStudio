package com.lowdragmc.entitystudio.core.statetree;

import java.util.UUID;

/**
 * <b>A struct a binding can read from or write to</b> — Unreal's {@code FStateTreeBindableStructDesc}: its name (for
 * messages), layout, where it lives at run time ({@code handle}, which says what kind of source it is) and the id the
 * editor's binding paths name.
 */
public record StateTreeBindableStructDesc(String name, StateTreePropertyAccess.Layout layout, StateTreeDataHandle handle,
                                          UUID id) {

    public StateTreeDataHandle.Source source() {
        return handle.source();
    }

    @Override
    public String toString() {
        return name;
    }
}
