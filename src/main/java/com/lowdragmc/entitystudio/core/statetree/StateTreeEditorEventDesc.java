package com.lowdragmc.entitystudio.core.statetree;

import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import org.jetbrains.annotations.Nullable;

/**
 * <b>The event a transition or a state waits for, as edited</b> — Unreal's editor {@code FStateTreeEventDesc}
 * ({@code StateTreeState.h:26-66}): a tag, a payload class, and whether selecting with it consumes it.
 */
public final class StateTreeEditorEventDesc {

    public GameplayTag tag = GameplayTag.NONE;
    @Nullable
    public Class<?> payloadStruct;
    public boolean consumeEventOnSelect = true;

    public StateTreeEditorEventDesc() {
    }

    public StateTreeEditorEventDesc(GameplayTag tag) {
        this.tag = tag == null ? GameplayTag.NONE : tag;
    }

    /** A tag or a payload class — Unreal's {@code IsValid}. */
    public boolean isValid() {
        return tag.isValid() || payloadStruct != null;
    }

    StateTreeEventDesc toCompact() {
        return new StateTreeEventDesc(tag, payloadStruct);
    }
}
