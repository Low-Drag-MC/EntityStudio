package com.lowdragmc.entitystudio.client.fx;

import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.SearchComponentConfigurator;
import com.lowdragmc.lowdraglib2.gui.ui.utils.UIElementProvider;
import com.lowdragmc.photon.client.fx.FXHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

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
        addSearch(father, nameKey, current, chosen, () -> candidates);
    }

    /** A picker over the objects of the FX {@code fx} names right now — asked when the search runs, so a change of FX is seen. */
    public static void addObjectPicker(ConfiguratorGroup father, String nameKey, Supplier<String> fx,
                                       Supplier<String> current, Consumer<String> chosen) {
        addSearch(father, nameKey, current, chosen, () -> objectNames(fx.get()));
    }

    /** A picker over the numeric runtime slots of {@code object} in the FX {@code fx} names — what a number can be written into. */
    public static void addSlotPicker(ConfiguratorGroup father, String nameKey, Supplier<String> fx, Supplier<String> object,
                                     Supplier<String> current, Consumer<String> chosen) {
        addSearch(father, nameKey, current, chosen, () -> slotPaths(fx.get(), object.get()));
    }

    private static void addSearch(ConfiguratorGroup father, String nameKey, Supplier<String> current, Consumer<String> chosen,
                                  Supplier<List<String>> candidates) {
        var picker = new SearchComponentConfigurator<>(nameKey, current,
                value -> chosen.accept(value == null ? "" : value), "", true,
                (word, handler) -> {
                    String search = word.toLowerCase(Locale.ROOT);
                    for (String candidate : candidates.get()) {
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

    /** The names of the FX's objects as authored, in the FX editor's order; empty for an id no {@code .fx} answers to. */
    public static List<String> objectNames(String fxId) {
        com.lowdragmc.photon.client.fx.FX fx = fxOf(fxId);
        if (fx == null) {
            return List.of();
        }
        List<String> names = new ArrayList<>();
        for (com.lowdragmc.photon.client.gameobject.IFXObject object : fx.getFxData().objects()) {
            names.add(object.name());
        }
        return names;
    }

    /**
     * The runtime slots of {@code object}'s kind that take a number — INT, FLOAT, BOOL — as the
     * dotted keys {@code FxHandle.set} takes. A colour or a curve slot is not offered: a number
     * written into one would sit there as the wrong type and fail the first read.
     */
    public static List<String> slotPaths(String fxId, String object) {
        com.lowdragmc.photon.client.fx.FX fx = fxOf(fxId);
        if (fx == null || object == null || object.isEmpty()) {
            return List.of();
        }
        for (com.lowdragmc.photon.client.gameobject.IFXObject candidate : fx.getFxData().objects()) {
            if (object.equals(candidate.name()) && candidate instanceof com.lowdragmc.photon.client.gameobject.FXObject fxObject) {
                List<String> paths = new ArrayList<>();
                for (var binding : fxObject.getFXObjectType().runtimeBindings()) {
                    switch (binding.type) {
                        case INT, FLOAT, BOOL -> paths.add(binding.path);
                        default -> {
                        }
                    }
                }
                return paths;
            }
        }
        return List.of();
    }

    /** {@link #slotPaths} narrowed to the FLOAT slots — what a 0..1 progress is written into without being rounded away. */
    public static List<String> floatSlotPaths(String fxId, String object) {
        com.lowdragmc.photon.client.fx.FX fx = fxOf(fxId);
        if (fx == null || object == null || object.isEmpty()) {
            return List.of();
        }
        for (com.lowdragmc.photon.client.gameobject.IFXObject candidate : fx.getFxData().objects()) {
            if (object.equals(candidate.name()) && candidate instanceof com.lowdragmc.photon.client.gameobject.FXObject fxObject) {
                List<String> paths = new ArrayList<>();
                for (var binding : fxObject.getFXObjectType().runtimeBindings()) {
                    if (binding.type == com.lowdragmc.photon.client.fx.timeline.property.ConfigValueType.FLOAT) {
                        paths.add(binding.path);
                    }
                }
                return paths;
            }
        }
        return List.of();
    }

    /**
     * Whether any emitter of the FX loops on its own — Photon's per-emitter {@code looping}, which
     * is <b>on by default</b> and is the only loop a Photon FX has (its timeline cannot repeat). Such
     * an FX never finishes by itself: a {@code Play Effect} that fires it leaves it running until
     * something stops it, which is what the Details pane warns about. False for an id no {@code .fx}
     * answers to.
     */
    public static boolean hasLoopingEmitter(String fxId) {
        com.lowdragmc.photon.client.fx.FX fx = fxOf(fxId);
        if (fx == null) {
            return false;
        }
        for (com.lowdragmc.photon.client.gameobject.IFXObject object : fx.getFxData().objects()) {
            // the runtime layer an emitter answers through is created lazily over its config, so
            // asking the asset's own object is asking the authored value
            if (object instanceof com.lowdragmc.photon.client.gameobject.emitter.IParticleEmitter emitter
                    && emitter.isLooping()) {
                return true;
            }
        }
        return false;
    }

    @Nullable
    private static com.lowdragmc.photon.client.fx.FX fxOf(String fxId) {
        ResourceLocation id = fxId == null || fxId.isEmpty() ? null : ResourceLocation.tryParse(fxId);
        return id == null ? null : FXHelper.getFX(id);
    }

    /** {@code effect}'s last path segment — what fits on a bar or a header. */
    public static String labelOf(String effect) {
        ResourceLocation id = ResourceLocation.tryParse(effect);
        String path = id == null ? effect : id.getPath();
        int slash = path.lastIndexOf('/');
        return slash < 0 ? path : path.substring(slash + 1);
    }
}
