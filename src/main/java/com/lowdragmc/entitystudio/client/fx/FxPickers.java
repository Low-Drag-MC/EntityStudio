package com.lowdragmc.entitystudio.client.fx;

import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.SearchComponentConfigurator;
import com.lowdragmc.lowdraglib2.gui.ui.utils.UIElementProvider;
import com.lowdragmc.photon.client.fx.FXHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** The FX picker every FX-playing thing draws: a search over every {@code .fx} the client can see, as Photon's own sub-emitter setting draws it. */
public final class FxPickers {

    private FxPickers() {
    }

    /**
     * @param father the group to add the row to
     * @param nameKey the row's label key; its {@code .tips} is the tooltip
     */
    public static void addEffectPicker(ConfiguratorGroup father, String nameKey, Supplier<String> current, Consumer<String> chosen) {
        List<String> candidates = new ArrayList<>();
        for (ResourceLocation fx : FXHelper.listAllFX()) {
            candidates.add(fx.toString());
        }
        var picker = new SearchComponentConfigurator<>(nameKey, current,
                value -> chosen.accept(value == null ? "" : value), "", true,
                (word, handler) -> {
                    String search = word.toLowerCase(Locale.ROOT);
                    for (String candidate : candidates) {
                        if (Thread.currentThread().isInterrupted()) {
                            return;   // the search runs off-thread and is cancelled when the query moves on
                        }
                        if (candidate.toLowerCase(Locale.ROOT).contains(search)) {
                            handler.accept(candidate);
                        }
                    }
                },
                value -> value,
                UIElementProvider.text(value -> Component.literal(value == null || value.isEmpty() ? "---" : value)));
        picker.setTips(Component.translatable(nameKey + ".tips"));
        father.addConfigurator(picker);
    }

    /** {@code effect}'s last path segment — what fits on a bar or a header. */
    public static String labelOf(String effect) {
        ResourceLocation id = ResourceLocation.tryParse(effect);
        String path = id == null ? effect : id.getPath();
        int slash = path.lastIndexOf('/');
        return slash < 0 ? path : path.substring(slash + 1);
    }
}
