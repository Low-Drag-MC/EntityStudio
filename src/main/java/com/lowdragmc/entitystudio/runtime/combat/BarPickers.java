package com.lowdragmc.entitystudio.runtime.combat;

import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.SelectorConfigurator;
import com.lowdragmc.lowdraglib2.gui.ui.utils.UIElementProvider;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;
import net.minecraft.network.chat.Component;

/** The bar components' two drop-downs: a look, and a kind of bar. */
final class BarPickers {

    private BarPickers() {}

    static Configurator style(
            String nameKey, String tipsKey, BarStyles.Kind kind, Supplier<String> get, Consumer<String> set) {
        List<String> ids = withCurrent(BarStyles.of(kind), get.get());
        var picker = new SelectorConfigurator<>(nameKey, get, set, ids.getFirst(), true, ids, id -> id);
        picker.selector.setCandidateUIProvider(UIElementProvider.text(BarStyles::name));
        picker.setTips(Component.translatable(tipsKey));
        return picker;
    }

    static Configurator bar(Supplier<String> get, Consumer<String> set) {
        List<String> ids = new ArrayList<>();
        for (StatBar bar : StatBars.all()) {
            ids.add(bar.id());
        }
        ids = withCurrent(ids, get.get());
        var picker = new SelectorConfigurator<>("", get, set, ids.getFirst(), true, ids, id -> id);
        picker.selector.setCandidateUIProvider(UIElementProvider.text(BarPickers::barName));
        return picker;
    }

    private static Component barName(String id) {
        StatBar bar = StatBars.get(id);
        return bar != null ? bar.name() : Component.literal(id);
    }

    /** A saved id nothing registers any more stays pickable, so opening the component does not change it. */
    private static List<String> withCurrent(List<String> ids, String current) {
        if (current == null || current.isEmpty() || ids.contains(current)) {
            return ids;
        }
        List<String> all = new ArrayList<>(ids);
        all.add(current);
        return all;
    }
}
