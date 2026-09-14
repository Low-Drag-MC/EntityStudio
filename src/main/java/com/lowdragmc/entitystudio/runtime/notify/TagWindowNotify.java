package com.lowdragmc.entitystudio.runtime.notify;

import com.lowdragmc.entitystudio.core.notify.NotifyContext;
import com.lowdragmc.entitystudio.core.notify.NotifyKind;
import com.lowdragmc.entitystudio.core.notify.NotifyType;
import com.lowdragmc.entitystudio.core.notify.NotifyTypes;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystems;
import com.lowdragmc.entitystudio.runtime.rpc.ESRpc;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import org.jetbrains.annotations.Nullable;

/**
 * <b>Tag Window</b> — a window on a clip or montage during which the body holds a tag.
 *
 * <p>"From here to here this attack cannot be cancelled", "this stage may be followed by the next",
 * "the blade is out": each is a tag held for a span of an animation and read by whatever asks — an
 * ability's blocked tags, a script's {@code Has Tag}, an AI's condition. Before tags existed this
 * was a named montage window and a script variable set on its begin and cleared on its end, which
 * had to be cleared on every path the montage could leave by (doc 32 §8.5); the tag is dropped by
 * the notify runtime whichever way the window closes.
 *
 * <p><b>Local on every side that plays the animation</b> ({@link AbilitySystemComponent#addLooseTag}):
 * the server plays the montage, the owning client predicts it, the watchers replicate it, and each
 * crosses the window itself. Sending the tag as well would put a second copy on the side that
 * already has it and add a round trip to the side that does not need it.
 *
 * <p>⚠️ Unreal has no such notify: a tag over a span of a montage is an ability's
 * {@code ActivationOwnedTags} for the ability's whole run, or a project's own notify state. This
 * one is the bridge between the timeline and the tag layer, and is what {@code CancelWindow} and
 * {@code ComboWindow} in the sword example are made of now.
 */
public final class TagWindowNotify extends ConfiguredStateNotify<AbilitySystemComponent> {

    public static final String ID = "es:tag_window";
    public static final NotifyType<TagWindowNotify> TYPE = NotifyTypes.register(
            NotifyType.builder(ID, NotifyKind.STATE, TagWindowNotify::new).build());

    @Configurable(name = "es.notify.tag", tips = "es.notify.tag.tips")
    private GameplayTag tag = GameplayTag.NONE;

    /** How many times the tag is held for the window — for a gate that counts rather than checks. */
    @Configurable(name = "es.notify.tag_count", tips = "es.notify.tag_count.tips")
    @ConfigNumber(range = {1, 64})
    private int count = 1;

    public TagWindowNotify() {
    }

    public TagWindowNotify(GameplayTag tag) {
        this.tag = tag == null ? GameplayTag.NONE : tag;
    }

    public GameplayTag tag() {
        return tag;
    }

    public void setTag(@Nullable GameplayTag tag) {
        this.tag = tag == null ? GameplayTag.NONE : tag;
    }

    public int count() {
        return count;
    }

    public void setCount(int count) {
        this.count = Math.max(1, count);
    }

    @Override
    public NotifyType<?> type() {
        return TYPE;
    }

    /** The bar reads the tag, so a timeline of windows reads as what the body is doing. */
    @Override
    public String label() {
        return tag.name();
    }

    @Override
    public boolean canRelabel() {
        return true;
    }

    /** Typing on the bar sets the tag; a name that is not one is refused and the bar keeps the old. */
    @Override
    public boolean relabel(String label) {
        GameplayTag next = GameplayTag.tryOf(label);
        if (next == null || next == tag) {
            return false;
        }
        tag = next;
        return true;
    }

    @Override
    @Nullable
    public AbilitySystemComponent begin(NotifyContext ctx) {
        if (tag.isNone()) {
            return null;
        }
        AbilitySystemComponent system = AbilitySystems.of(ctx.host());
        if (system == null) {
            ESRpc.warnOnce("tag-window-no-asc:" + ctx.sourceName(),
                    "a Tag Window on '{}' opened on a body with no Ability System component, so '{}' "
                            + "is held by nothing — add the component to the prefab", ctx.sourceName(), tag);
            return null;
        }
        system.addLooseTag(tag, count);
        return system;
    }

    /** Lets go on the component that took it — not on whatever the host resolves to now. */
    @Override
    public void end(NotifyContext ctx, @Nullable AbilitySystemComponent system) {
        if (system != null) {
            system.removeLooseTag(tag, count);
        }
    }
}
