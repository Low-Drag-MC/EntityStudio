package com.lowdragmc.entitystudio.runtime.notify;

import com.lowdragmc.entitystudio.core.notify.NotifyKind;
import com.lowdragmc.entitystudio.core.notify.NotifyType;
import com.lowdragmc.entitystudio.core.notify.NotifyTypes;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;

/**
 * <b>Tag Window</b> — a window on a clip or montage during which the body holds a tag.
 *
 * <p>"The blade is out", "this stage may be followed by the next": each is a tag held for a span of an animation and
 * read by whatever asks — an ability's blocked tags, a script's {@code Has Tag}, an AI's condition. Before tags existed
 * this was a named montage window and a script variable set on its begin and cleared on its end, which had to be cleared
 * on every path the montage could leave by (doc 32 §8.5); the tag is dropped by the notify runtime whichever way the
 * window closes. See {@link LooseTagWindowNotify} for where it is held.
 *
 * <p>Where a window says something the framework already has a word for, that window is the better pick: when the move
 * may be cut short is an {@link InterruptWindowNotify}, when the next stage may start a {@link ComboWindowNotify}.
 *
 * <p>⚠️ Unreal has no such notify: a tag over a span of a montage is an ability's {@code ActivationOwnedTags} for the
 * ability's whole run, or a project's own notify state. This one is the bridge between the timeline and the tag layer.
 */
public final class TagWindowNotify extends LooseTagWindowNotify {

    public static final String ID = "es:tag_window";
    public static final NotifyType<TagWindowNotify> TYPE = NotifyTypes.register(
            NotifyType.builder(ID, NotifyKind.STATE, TagWindowNotify::new).build());

    public TagWindowNotify() {
    }

    public TagWindowNotify(GameplayTag tag) {
        super(tag);
    }

    @Override
    public NotifyType<?> type() {
        return TYPE;
    }
}
