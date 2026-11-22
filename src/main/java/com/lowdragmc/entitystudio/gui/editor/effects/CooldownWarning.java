package com.lowdragmc.entitystudio.gui.editor.effects;

import com.lowdragmc.entitystudio.core.effects.EffectDef;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.gui.ui.data.TextWrap;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import java.util.function.Supplier;
import net.minecraft.network.chat.Component;

/**
 * Beside an ability's or a combo move's cooldown rows: said when nothing would ever be cooling down — the cooldown
 * effect grants no tag and none is given beside it, Cooldown Seconds filled in alone most often. A cooldown is told by
 * the tags it grants (Unreal's {@code CheckCooldown}), and seconds are only how long they are held.
 *
 * <p>Asked again a few times a second, as the rows above change. The label is hidden, not this row: a row not displayed
 * is not ticked, and this one has to go on asking.
 */
public final class CooldownWarning extends Configurator {

    private static final int WARNING = 0xFFE8C14A;
    private static final int EVERY_TICKS = 10;

    private final Supplier<String> cooldownEffect;
    private final Supplier<GameplayTagContainer> ownTags;
    private final Label warning = new Label();
    private int ticks;

    /**
     * @param cooldownEffect the cooldown effect it is put on with, empty for none ({@code cooldownEffectRef})
     * @param ownTags        its own cooldown tags beside the effect's
     */
    public CooldownWarning(Supplier<String> cooldownEffect, Supplier<GameplayTagContainer> ownTags) {
        super("es.cooldown.check");
        this.cooldownEffect = cooldownEffect;
        this.ownTags = ownTags;
        // the line alone, as the parameter readout shows its lines: no name beside it
        super.label.setDisplay(false);
        lineContainer.layout(layout -> layout.widthPercent(100));
        inlineContainer.layout(layout -> layout.widthPercent(100));
        warning.textStyle(style -> style.textColor(WARNING)
                .textWrap(TextWrap.WRAP)
                .adaptiveWidth(false)
                .adaptiveHeight(true));
        warning.setText(Component.translatable("es.cooldown.no_tags"));
        warning.layout(layout -> layout.widthPercent(100));
        addInlineChild(warning);
        refresh();
    }

    @Override
    public void screenTick() {
        super.screenTick();
        if (++ticks >= EVERY_TICKS) {
            ticks = 0;
            refresh();
        }
    }

    private void refresh() {
        warning.setDisplay(coolsDownByNothing());
    }

    private boolean coolsDownByNothing() {
        String ref = cooldownEffect.get();
        if (ref == null || ref.isEmpty()) {
            return false;
        }
        EffectDef def = EditorEffectLibrary.INSTANCE.effect(ref);
        GameplayTagContainer tags = AbilitySystemComponent.cooldownTagsOf(def, ownTags.get());
        return tags != null && tags.isEmpty();
    }
}
