package com.lowdragmc.entitystudio.client.fx;

import com.lowdragmc.entitystudio.runtime.script.EsScriptTypeHandles;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.SearchComponentConfigurator;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.gui.ui.utils.UIElementProvider;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandleHelpers;
import com.lowdragmc.photon.client.fx.FX;
import com.lowdragmc.photon.client.fx.FXHelper;
import com.lowdragmc.photon.client.gameobject.IFXObject;
import com.lowdragmc.photon.client.gameobject.emitter.IParticleEmitter;
import com.lowdragmc.photon.client.gameobject.emitter.particle.ParticleEmitter;
import com.lowdragmc.photon.client.gameobject.emitter.particle.ParticleRendererSetting;
import com.lowdragmc.photon.client.postfx.PhotonPostFX;
import com.lowdragmc.photon.client.postfx.runtime.CompiledEffect;
import com.lowdragmc.photon.client.postfx.runtime.PostEffectStack;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Supplier;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

/** The FX picker every FX-playing thing draws: a search over every {@code .fx} the client can see, as Photon's own sub-emitter setting draws it. */
public final class FxPickers {

    private FxPickers() {}

    /**
     * @param father the group to add the row to
     * @param nameKey the row's label key; its {@code .tips} is the tooltip
     */
    public static void addPhotonFxPicker(
            ConfiguratorGroup father, String nameKey, Supplier<String> current, Consumer<String> chosen) {
        // asked when the search runs: a row built before the packs were walked would offer nothing for the rest of
        // its life. FXHelper.listAllFX caches the answer and drops it on reload, so asking per keystroke costs one
        // volatile read
        add(father, nameKey, new FxAssetRow(nameKey, current, chosen, search(FxPickers::allFx)));
    }

    /**
     * The same search as the editor of a script's FX pin ({@code EsScriptTypeHandles.FX_ASSET}) — set from here because
     * only a client knows what FX there are. Unlabelled, as every inline pin editor is.
     */
    public static void registerPinEditor() {
        TypeHandleHelpers.setCustomConfigurable(
                EsScriptTypeHandles.FX_ASSET,
                (value, type) -> IConfigurable.create(group -> addPhotonFxPicker(
                        group, "", () -> value.getValue() instanceof String id ? id : "", value::setValue)));
    }

    /**
     * The drivable numbers of post effect {@code effect}, by Photon's name, with their defaults, in the effect's order;
     * empty when no effect answers to the path. Call on the render thread: an effect not yet used is compiled here.
     */
    public static Map<String, Float> postEffectNumbers(String effect) {
        Map<String, Float> numbers = new LinkedHashMap<>();
        try {
            IResourcePath path = effect.isEmpty() ? null : PhotonPostFX.parsePath(effect);
            CompiledEffect compiled = path == null ? null : PostEffectStack.resolveEffect(path);
            if (compiled != null) {
                for (CompiledEffect.ParamSpec spec : compiled.schema()) {
                    if (spec.defaultValue() instanceof Number value) {
                        numbers.put(spec.name(), value.floatValue());
                    }
                }
            }
        } catch (RuntimeException e) {
            // not a valid path: nothing to offer
        }
        return numbers;
    }

    private static List<String> allFx() {
        List<String> candidates = new ArrayList<>();
        for (ResourceLocation fx : FXHelper.listAllFX()) {
            candidates.add(fx.toString());
        }
        return candidates;
    }

    /** A picker over the objects of the FX {@code fx} names right now — asked when the search runs, so a change of FX is seen. */
    public static void addObjectPicker(
            ConfiguratorGroup father,
            String nameKey,
            Supplier<String> fx,
            Supplier<String> current,
            Consumer<String> chosen) {
        warmOnTick(addSearch(father, nameKey, current, chosen, () -> objectNames(fx.get())), fx);
    }

    /** A picker over the emitters of the FX {@code fx} names that draw models: those a body's pose can be copied into. */
    public static void addModelEmitterPicker(
            ConfiguratorGroup father,
            String nameKey,
            Supplier<String> fx,
            Supplier<String> current,
            Consumer<String> chosen) {
        warmOnTick(addSearch(father, nameKey, current, chosen, () -> modelEmitterNames(fx.get())), fx);
    }

    /**
     * A picker over the properties of {@code object} in the FX {@code fx} names that a drive can
     * animate — its own transform, and each of its runtime slots that has keyframable channels
     * ({@link FxPropertyTypes#paths}).
     */
    public static void addPropertyPicker(
            ConfiguratorGroup father,
            String nameKey,
            Supplier<String> fx,
            Supplier<String> object,
            Supplier<String> current,
            Consumer<String> chosen) {
        warmOnTick(
                addSearch(father, nameKey, current, chosen, () -> FxPropertyTypes.paths(fx.get(), object.get())), fx);
    }

    private static Configurator addSearch(
            ConfiguratorGroup father,
            String nameKey,
            Supplier<String> current,
            Consumer<String> chosen,
            Supplier<List<String>> candidates) {
        return add(
                father,
                nameKey,
                new SearchComponentConfigurator<>(
                        nameKey,
                        current,
                        value -> chosen.accept(value == null ? "" : value),
                        "",
                        true,
                        search(candidates),
                        value -> value,
                        UIElementProvider.text(
                                value -> Component.literal(value == null || value.isEmpty() ? "---" : value))));
    }

    private static Configurator add(ConfiguratorGroup father, String nameKey, Configurator picker) {
        if (!nameKey.isEmpty()) {
            picker.setTips(Component.translatable(nameKey + ".tips"));
        }
        father.addConfigurator(picker);
        return picker;
    }

    private static BiConsumer<String, Consumer<String>> search(Supplier<List<String>> candidates) {
        return (word, handler) -> {
            String search = word.toLowerCase(Locale.ROOT);
            for (String candidate : candidates.get()) {
                if (Thread.currentThread().isInterrupted()) {
                    return; // the search runs off-thread and is cancelled when the query moves on
                }
                if (candidate.toLowerCase(Locale.ROOT).contains(search)) {
                    handler.accept(candidate);
                }
            }
        };
    }

    /**
     * Loads the FX on the UI thread before any search worker can. The object and slot pickers' candidates are
     * computed on the search worker ({@link #addSearch}), so the first {@link FXHelper#getFX} for an id would happen
     * there, and loading an FX compiles Photon's shaders: off the render thread that poisons every material it has,
     * for the session. {@code FXHelper}'s cache is a {@code ConcurrentHashMap}, so once the id is in it the worker
     * only reads. Costs one string comparison a tick.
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
            // the name the author gave it, the one a playing FX is searched by; name() is its type's
            names.add(object.getName());
        }
        return names;
    }

    /** The names of the FX's emitters that draw models, as authored, in the FX editor's order. */
    public static List<String> modelEmitterNames(String fxId) {
        FX fx = fxOf(fxId);
        if (fx == null) {
            return List.of();
        }
        List<String> names = new ArrayList<>();
        for (IFXObject object : fx.getFxData().objects()) {
            if (object instanceof ParticleEmitter emitter
                    && emitter.config.renderer.getRenderMode() == ParticleRendererSetting.Mode.Model) {
                names.add(object.getName());
            }
        }
        return names;
    }

    /**
     * Whether any emitter of the FX loops on its own — Photon's per-emitter {@code looping}, which is on by default and
     * is the only loop a Photon FX has (its timeline cannot repeat). Such an FX never finishes by itself: a
     * {@code Play Effect} that fires it leaves it running until something stops it, which is what the Details pane
     * warns about. False for an id no {@code .fx} answers to.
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
     * The one id → FX parse: null for an empty id, an unparseable one, or one no {@code .fx} answers to. Every spawn
     * and every picker goes through here.
     *
     * <p>Call on the thread that draws: {@link FXHelper#getFX} loads on a miss, and loading compiles shaders — see
     * {@link #warmOnTick} and {@code FxSpawns.levelOf}'s callers, which check the side before they get here.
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
