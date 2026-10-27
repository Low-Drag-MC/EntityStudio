package com.lowdragmc.entitystudio.runtime.notify;

import com.lowdragmc.entitystudio.core.notify.NotifyKind;
import com.lowdragmc.entitystudio.core.notify.NotifyType;
import com.lowdragmc.entitystudio.core.notify.NotifyTypes;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;

/**
 * <b>Combo Window</b> — a span of a move's montage in which the next stage of its combo may start: the body holds the
 * window's tag, and the next stage's ability lists that tag among the tags it requires. The GAS way of chaining one
 * ability into the next — what the Wither Queen's and the snow sword's combo tables are made of.
 *
 * <p>A {@link LooseTagWindowNotify} of its own kind so the timeline says what the span is for: when the next stage may
 * start, beside when the move may be cut short ({@link InterruptWindowNotify}) and when the body may move
 * ({@link InputLockWindowNotify}).
 *
 * <p>⚠️ Ours: Unreal has no such notify; a project writes one, or uses Combo Graph's.
 */
public final class ComboWindowNotify extends LooseTagWindowNotify {

    public static final String ID = "es:combo_window";
    public static final NotifyType<ComboWindowNotify> TYPE = NotifyTypes.register(
            NotifyType.builder(ID, NotifyKind.STATE, ComboWindowNotify::new).color(0xFFB07FE0).build());

    public ComboWindowNotify() {
    }

    public ComboWindowNotify(GameplayTag opens) {
        super(opens);
    }

    @Override
    public NotifyType<?> type() {
        return TYPE;
    }
}
