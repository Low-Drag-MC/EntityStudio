package com.lowdragmc.entitystudio.runtime.combat;

import com.lowdragmc.lowdraglib2.configurator.accessors.EnumAccessor;
import com.lowdragmc.lowdraglib2.configurator.ui.BooleanConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.SelectorConfigurator;
import com.lowdragmc.lowdraglib2.gui.ui.utils.UIElementProvider;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;
import net.minecraft.network.chat.Component;

/** The stat bar element's fields in the Inspector: a kind of bar, a look, a switch, a column. */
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

    static Configurator look(Supplier<String> get, Consumer<String> set) {
        List<String> ids = withCurrent(BarLooks.all(), get.get());
        var picker = new SelectorConfigurator<>("es.bars.look", get, set, BarLooks.BAR, true, ids, id -> id);
        picker.selector.setCandidateUIProvider(UIElementProvider.text(BarLooks::name));
        picker.setTips(Component.translatable("es.bars.look.tips"));
        return picker;
    }

    static Configurator toggle(String key, Supplier<Boolean> get, Consumer<Boolean> set) {
        var toggle = new BooleanConfigurator(key, get, set, false, true);
        toggle.setTips(Component.translatable(key + ".tips"));
        return toggle;
    }

    static Configurator column(Supplier<StatBarElement.VanillaColumn> get, Consumer<StatBarElement.VanillaColumn> set) {
        var picker = EnumAccessor.create(
                "es.bars.vanilla_column",
                List.of(StatBarElement.VanillaColumn.values()),
                get,
                set,
                StatBarElement.VanillaColumn.NONE,
                true);
        picker.setTips(Component.translatable("es.bars.vanilla_column.tips"));
        return picker;
    }

    private static Component barName(String id) {
        StatBar bar = StatBars.get(id);
        return bar != null ? bar.name() : Component.literal(id);
    }

    /** A saved id nothing offers any more stays pickable, so opening the element does not change it. */
    private static List<String> withCurrent(List<String> ids, String current) {
        if (current == null || current.isEmpty() || ids.contains(current)) {
            return ids;
        }
        List<String> all = new ArrayList<>(ids);
        all.add(current);
        return all;
    }
}
