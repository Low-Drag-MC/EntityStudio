package com.lowdragmc.entitystudio.runtime.notify;

import com.lowdragmc.entitystudio.core.notify.NotifyContext;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystems;
import com.lowdragmc.entitystudio.runtime.rpc.ESRpc;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import org.jetbrains.annotations.Nullable;

/**
 * <b>A window during which the body holds a tag</b> — what {@link TagWindowNotify} is, and what a window with a
 * narrower meaning is made of ({@link ComboWindowNotify}): the tag is held on the body's Ability System as a loose tag
 * from the window's start to its end, however the window closes.
 *
 * <p><b>Local on every side that plays the animation</b> ({@link AbilitySystemComponent#addLooseTag}): the server
 * plays the montage, the owning client predicts it, the watchers replicate it, and each crosses the window itself.
 * Sending the tag as well would put a second copy on the side that already has it and add a round trip to the side that
 * does not need it.
 */
public abstract class LooseTagWindowNotify extends ConfiguredStateNotify<AbilitySystemComponent> {

    @Configurable(name = "es.notify.tag", tips = "es.notify.tag.tips")
    private GameplayTag tag = GameplayTag.NONE;

    /** How many times the tag is held for the window — for a gate that counts rather than checks. */
    @Configurable(name = "es.notify.tag_count", tips = "es.notify.tag_count.tips")
    @ConfigNumber(range = {1, 64})
    private int count = 1;

    protected LooseTagWindowNotify() {}

    protected LooseTagWindowNotify(@Nullable GameplayTag tag) {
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
            ESRpc.warnOnce(
                    "tag-window-no-asc:" + ctx.sourceName(),
                    "a {} on '{}' opened on a body with no Ability System component, so '{}' "
                            + "is held by nothing — add the component to the prefab",
                    type().id(),
                    ctx.sourceName(),
                    tag);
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
