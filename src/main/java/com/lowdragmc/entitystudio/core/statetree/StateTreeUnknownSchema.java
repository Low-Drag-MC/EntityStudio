package com.lowdragmc.entitystudio.core.statetree;

import org.jetbrains.annotations.Nullable;

/**
 * <b>A schema this build does not have</b> — a file naming a schema id nobody registered. It keeps the id and what the file
 * said, so the file saves back as it was; the compiler refuses the tree ({@link StateTreeCompiler}).
 */
public final class StateTreeUnknownSchema extends StateTreeSchema {

    private final String typeId;

    @Nullable
    private final Object saved;

    public StateTreeUnknownSchema(String typeId, @Nullable Object saved) {
        this.typeId = typeId;
        this.saved = saved;
    }

    /** The id the file named. */
    public String typeId() {
        return typeId;
    }

    /** What the file said, as read. */
    @Nullable
    public Object saved() {
        return saved;
    }
}
