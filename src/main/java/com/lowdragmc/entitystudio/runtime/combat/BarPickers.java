package com.lowdragmc.entitystudio.runtime.combat;

import com.lowdragmc.entitystudio.runtime.collision.ColliderComponent;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.SelectorConfigurator;
import com.lowdragmc.lowdraglib2.gui.ui.utils.UIElementProvider;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;
import net.minecraft.network.chat.Component;

/** The bar components' drop-downs: a kind of bar, a look, a preset. */
final class BarPickers {

    private BarPickers() {}

    static Configurator bar(Supplier<String> get, Consumer<String> set) {
        List<String> ids = new ArrayList<>();
        for (StatBar bar : StatBars.all()) {
            ids.add(bar.id());
        }
        ids = withCurrent(ids, get.get());
        var picker = new SelectorConfigurator<>("es.bars.bar", get, set, ids.getFirst(), true, ids, id -> id);
        picker.selector.setCandidateUIProvider(UIElementProvider.text(BarPickers::barName));
        picker.setTips(Component.translatable("es.bars.bar.tips"));
        return picker;
    }

    /** The looks {@code choices} gives, asked again each tick: a HUD row's follow its place. */
    static Configurator look(
            String tipsKey, Supplier<String> get, Consumer<String> set, Supplier<List<String>> choices) {
        Supplier<List<String>> offered = () -> withCurrent(choices.get(), get.get());
        List<String> ids = offered.get();
        var picker = new SelectorConfigurator<>(
                "es.bars.look", get, set, ids.isEmpty() ? BarLooks.BAR : ids.getFirst(), true, ids, id -> id);
        picker.selector.setCandidateUIProvider(UIElementProvider.text(BarLooks::name));
        picker.setTips(Component.translatable(tipsKey));
        return ColliderComponent.liveChoices(picker, offered);
    }

    /**
     * Fills the rows with a preset's; shows the preset the rows are, or Custom once they are edited away from every
     * one.
     */
    static Configurator preset(String tipsKey, List<String> presets, Supplier<String> get, Consumer<String> set) {
        List<String> ids = new ArrayList<>(presets);
        ids.add(BarPresets.CUSTOM);
        var picker = new SelectorConfigurator<>(
                "es.bars.preset",
                get,
                chosen -> {
                    if (!BarPresets.CUSTOM.equals(chosen)) {
                        set.accept(chosen);
                    }
                },
                BarPresets.CUSTOM,
                true,
                ids,
                id -> id);
        picker.selector.setCandidateUIProvider(UIElementProvider.text(BarPresets::name));
        picker.setTips(Component.translatable(tipsKey));
        return picker;
    }

    private static Component barName(String id) {
        StatBar bar = StatBars.get(id);
        return bar != null ? bar.name() : Component.literal(id);
    }

    /** A saved id nothing offers any more stays pickable, so opening the component does not change it. */
    private static List<String> withCurrent(List<String> ids, String current) {
        if (current == null || current.isEmpty() || ids.contains(current)) {
            return ids;
        }
        List<String> all = new ArrayList<>(ids);
        all.add(current);
        return all;
    }
}
