package com.lowdragmc.entitystudio.runtime.notify;

import com.lowdragmc.entitystudio.core.ability.InterruptWindowSource;
import com.lowdragmc.entitystudio.core.ability.InterruptWindows;
import com.lowdragmc.entitystudio.core.notify.NotifyContext;
import com.lowdragmc.entitystudio.core.notify.NotifyKind;
import com.lowdragmc.entitystudio.core.notify.NotifyType;
import com.lowdragmc.entitystudio.core.notify.NotifyTypes;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import java.util.List;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/**
 * Interruptible Window — a span of a move's montage in which the abilities it lists may cut the move short: the dodge
 * in a swing's recovery, a skill after its last blow.
 *
 * <p>The other half of GAS's two-sided interrupt: the ability that interrupts says so in its own
 * {@code Cancel Abilities With Tag}; this says when, on the move being interrupted. Once a montage has one of these,
 * every ability that would cancel it may do so only inside one that lists it — outside, it is refused, or waits if it
 * buffers ({@code AbilitySettings.bufferSeconds}). A montage with none is cut short whenever something cancels it. See
 * {@link InterruptWindows}.
 *
 * <p>Nothing happens at its edges: the windows are found by the playhead's position when an ability asks to start, on
 * each side from its own play, so a window cut short leaves nothing behind.
 *
 * <p>Ours: Unreal has no such notify — a project writes a notify state that flips {@code SetCanBeCanceled} or adds a
 * blocking tag over the span.
 */
public final class InterruptWindowNotify extends ConfiguredStateNotify<Void> implements InterruptWindowSource {

    public static final String ID = "es:interrupt_window";
    public static final NotifyType<InterruptWindowNotify> TYPE = NotifyTypes.register(
            // a montage's own track is all InterruptWindows reads: a clip is played by several moves
            NotifyType.builder(ID, NotifyKind.STATE, InterruptWindowNotify::new)
                    .montageOnly()
                    .color(0xFF7FD36A)
                    .build());

    @Configurable(name = "es.notify.interrupt.by", tips = "es.notify.interrupt.by.tips")
    private GameplayTagContainer interruptibleBy = new GameplayTagContainer();

    public InterruptWindowNotify() {}

    public InterruptWindowNotify(List<String> abilityTags) {
        interruptibleBy = GameplayTagContainer.ofNames(abilityTags);
    }

    @Override
    public GameplayTagContainer interruptibleBy() {
        return interruptibleBy;
    }

    public InterruptWindowNotify setInterruptibleBy(@Nullable GameplayTagContainer tags) {
        interruptibleBy = tags == null ? new GameplayTagContainer() : tags;
        return this;
    }

    @Override
    public NotifyType<?> type() {
        return TYPE;
    }

    /**
     * The bar reads who may interrupt: {@code ability.dodge · ability.skill}. Nobody, said, for none: an empty one is
     * not nothing, it keeps the whole montage from being interrupted.
     */
    @Override
    public String label() {
        if (interruptibleBy.isEmpty()) {
            return Component.translatable("es.notify.interrupt.nobody").getString();
        }
        StringBuilder out = new StringBuilder();
        for (GameplayTag tag : interruptibleBy.explicit()) {
            if (!out.isEmpty()) {
                out.append(" · ");
            }
            out.append(tag.name());
        }
        return out.toString();
    }

    @Override
    @Nullable
    public Void begin(NotifyContext ctx) {
        return null;
    }

    @Override
    public void end(NotifyContext ctx, @Nullable Void state) {}
}
