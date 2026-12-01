package com.lowdragmc.entitystudio.gui.editor.effects;

import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.gui.editor.configurator.GameplayTagContainerConfigurator;
import com.lowdragmc.entitystudio.gui.editor.resource.AssetPickers;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.tags.EsGameplayTags;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.NumberConfigurator;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * A cooldown's rows, laid out the one way wherever something cools down — an ability's settings, a combo move: its
 * seconds and tags first, what nearly everything fills in (es-builtin-res sheet), a warning when nothing
 * would cool it down, and an
 * effect of its own tucked under them for what those cannot say, with what that effect reads.
 */
public final class CooldownRows {

    /** Every row's name and tips, each the caller's literal so the lang check sees it. */
    public record Keys(
            String seconds,
            String secondsTips,
            String tags,
            String tagsTips,
            String custom,
            String customTips,
            String effect,
            String effectTips) {}

    private CooldownRows() {}

    /**
     * @param id        the element id stem: {@code id + "_seconds"} the seconds, {@code id + "_custom"} the effect's group
     * @param effectRef the cooldown effect it is put on with — its own, or the built-in one the seconds and tags put it on
     */
    public static List<Configurator> of(
            Keys keys,
            String id,
            Supplier<Number> seconds,
            Consumer<Number> setSeconds,
            Supplier<GameplayTagContainer> tags,
            Consumer<GameplayTagContainer> setTags,
            Supplier<String> effect,
            Consumer<String> setEffect,
            Supplier<String> effectRef) {
        NumberConfigurator secondsRow = new NumberConfigurator(keys.seconds(), seconds, setSeconds, 0f, true);
        secondsRow.setRange(0, Float.MAX_VALUE).setWheel(0.1f);
        secondsRow.setTips(keys.secondsTips());
        secondsRow.setId(id + "_seconds");

        Configurator tagsRow = GameplayTagContainerConfigurator.of(keys.tags(), tags, setTags, true)
                .setTips(keys.tagsTips());

        ConfiguratorGroup custom =
                new ConfiguratorGroup(keys.custom(), effect.get().isEmpty());
        custom.setTips(keys.customTips());
        custom.setId(id + "_custom");
        custom.addConfigurators(
                AssetPickers.row(keys.effect(), ESAssetKinds.EFFECT, effect, setEffect)
                        .setTips(keys.effectTips()),
                // and the seconds passed, the data.duration they are handed as
                new EffectParameterReadout(
                        () -> EditorEffectLibrary.readsOf(effectRef.get()),
                        () -> seconds.get().floatValue() > 0f ? List.of(EsGameplayTags.DATA_DURATION) : List.of(),
                        null));
        return List.of(secondsRow, tagsRow, new CooldownWarning(effectRef, tags), custom);
    }
}
