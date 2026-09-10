package com.lowdragmc.entitystudio.client.fx;

import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.SearchComponentConfigurator;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.gui.ui.utils.UIElementProvider;
import com.lowdragmc.photon.client.fx.FX;
import com.lowdragmc.photon.client.fx.FXHelper;
import com.lowdragmc.photon.client.fx.timeline.property.ConfigValueType;
import com.lowdragmc.photon.client.gameobject.FXObject;
import com.lowdragmc.photon.client.gameobject.IFXObject;
import com.lowdragmc.photon.client.gameobject.emitter.IParticleEmitter;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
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
    public static void addPhotonFxPicker(ConfiguratorGroup father, String nameKey, Supplier<String> current, Consumer<String> chosen) {
        // asked when the search runs, like the sibling pickers: a row built before the packs were
        // walked would offer nothing for the rest of its life. FXHelper.listAllFX caches the answer
        // and drops it on reload, so asking per keystroke costs one volatile read
        addSearch(father, nameKey, current, chosen, () -> {
            List<String> candidates = new ArrayList<>();
            for (ResourceLocation fx : FXHelper.listAllFX()) {
                candidates.add(fx.toString());
            }
            return candidates;
        });
    }

    /** A picker over the objects of the FX {@code fx} names right now — asked when the search runs, so a change of FX is seen. */
    public static void addObjectPicker(ConfiguratorGroup father, String nameKey, Supplier<String> fx,
                                       Supplier<String> current, Consumer<String> chosen) {
        warmOnTick(addSearch(father, nameKey, current, chosen, () -> objectNames(fx.get())), fx);
    }

    /**
     * A picker over the runtime slots of {@code object} in the FX {@code fx} names whose kind is in
     * {@code accepted} — what the value this row will feed can actually be written into.
     */
    public static void addSlotPicker(ConfiguratorGroup father, String nameKey, Supplier<String> fx, Supplier<String> object,
                                     Set<ConfigValueType> accepted, Supplier<String> current, Consumer<String> chosen) {
        warmOnTick(addSearch(father, nameKey, current, chosen, () -> slotPaths(fx.get(), object.get(), accepted)), fx);
    }

    private static Configurator addSearch(ConfiguratorGroup father, String nameKey, Supplier<String> current, Consumer<String> chosen,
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
        return picker;
    }

    /**
     * ⚠️ <b>Loads the FX on the UI thread before any search worker can.</b> The object and slot
     * pickers answer out of the chosen FX, and their candidate supplier runs on the search worker
     * ({@link #addSearch}) — so the <i>first</i> {@link FXHelper#getFX} for an id would happen
     * there, and loading an FX compiles Photon's shaders: off the render thread that poisons every
     * material it has, for the session, exactly as an FX loaded on the server thread does.
     *
     * <p>{@code FXHelper}'s cache is a {@code ConcurrentHashMap}, so once the id is in it the
     * worker only ever reads. One string comparison a tick and one load per id the author picks.
     */
    private static void warmOnTick(Configurator picker, Supplier<String> fx) {
        String[] warmed = {null};
        picker.addEventListener(UIEvents.TICK, e -> {
            String id = fx.get();
            if (!Objects.equals(id, warmed[0])) {
                warmed[0] = id;
                fxOf(id);
            }
        });
    }

    /** The names of the FX's objects as authored, in the FX editor's order; empty for an id no {@code .fx} answers to. */
    public static List<String> objectNames(String fxId) {
        FX fx = fxOf(fxId);
        if (fx == null) {
            return List.of();
        }
        List<String> names = new ArrayList<>();
        for (IFXObject object : fx.getFxData().objects()) {
            names.add(object.name());
        }
        return names;
    }

    /**
     * The runtime slots of {@code object}'s kind whose type is in {@code accepted}, as the dotted
     * keys {@code FxHandle.set} takes. What is offered is the caller's business, because what will
     * be written is: a 0..1 progress offered an INT slot is rounded to a step function, and a
     * colour slot handed a number sits there as the wrong type and fails the first read.
     */
    public static List<String> slotPaths(String fxId, String object, Set<ConfigValueType> accepted) {
        FX fx = fxOf(fxId);
        if (fx == null || object == null || object.isEmpty()) {
            return List.of();
        }
        for (IFXObject candidate : fx.getFxData().objects()) {
            if (object.equals(candidate.name()) && candidate instanceof FXObject fxObject) {
                List<String> paths = new ArrayList<>();
                for (var binding : fxObject.getFXObjectType().runtimeBindings()) {
                    if (accepted.contains(binding.type)) {
                        paths.add(binding.path);
                    }
                }
                return paths;
            }
        }
        return List.of();
    }

    /** {@link #slotPaths} narrowed to the FLOAT slots — what a 0..1 progress is written into without being rounded away. */
    public static List<String> floatSlotPaths(String fxId, String object) {
        return slotPaths(fxId, object, FLOAT_ONLY);
    }

    /** What a progress or a curve — a fraction — may be written into. */
    public static final Set<ConfigValueType> FLOAT_ONLY = Set.of(ConfigValueType.FLOAT);

    /**
     * Whether any emitter of the FX loops on its own — Photon's per-emitter {@code looping}, which
     * is <b>on by default</b> and is the only loop a Photon FX has (its timeline cannot repeat). Such
     * an FX never finishes by itself: a {@code Play Effect} that fires it leaves it running until
     * something stops it, which is what the Details pane warns about. False for an id no {@code .fx}
     * answers to.
     */
    public static boolean hasLoopingEmitter(String fxId) {
        FX fx = fxOf(fxId);
        if (fx == null) {
            return false;
        }
        for (IFXObject object : fx.getFxData().objects()) {
            // the runtime layer an emitter answers through is created lazily over its config, so
            // asking the asset's own object is asking the authored value
            if (object instanceof IParticleEmitter emitter && emitter.isLooping()) {
                return true;
            }
        }
        return false;
    }

    /**
     * <b>The one id → FX parse</b>: null for an empty id, an unparseable one, or one no {@code .fx}
     * answers to. Every spawn and every picker goes through here, so "what counts as an fx id" is
     * written once.
     *
     * <p>⚠️ On the thread that draws. {@link FXHelper#getFX} loads on a miss, and loading compiles
     * shaders — see {@link #warmOnTick} and {@code FxSpawns.levelOf}'s callers, which check the side
     * before they get here.
     */
    @Nullable
    public static FX fxOf(String fxId) {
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
