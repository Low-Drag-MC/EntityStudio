package com.lowdragmc.entitystudio.client.fx;

import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.SearchComponentConfigurator;
import com.lowdragmc.lowdraglib2.gui.ui.elements.TextField;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.gui.ui.utils.UIElementProvider;
import com.lowdragmc.photon.client.fx.FX;
import com.lowdragmc.photon.client.fx.FXHelper;
import com.lowdragmc.photon.client.gameobject.IFXObject;
import com.lowdragmc.photon.client.gameobject.emitter.IParticleEmitter;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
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
     * A picker over the properties of {@code object} in the FX {@code fx} names that a drive can
     * animate — its own transform, and each of its runtime slots that has keyframable channels
     * ({@link FxPropertyTypes#paths}).
     */
    public static void addPropertyPicker(ConfiguratorGroup father, String nameKey, Supplier<String> fx,
                                         Supplier<String> object, Supplier<String> current, Consumer<String> chosen) {
        warmOnTick(addSearch(father, nameKey, current, chosen, () -> FxPropertyTypes.paths(fx.get(), object.get())), fx);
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
        offerEverythingOnFocus(picker);
        father.addConfigurator(picker);
        return picker;
    }

    /**
     * <b>Opening the box offers the whole list</b>, rather than whatever the last query left in it.
     *
     * <p>LDLib2's search box runs its search from the text field's <i>value listener</i> and from
     * nowhere else, so a box that is opened — or cleared back to the text it already held — searches
     * for nothing and shows the previous result. What an author sees is an empty dropdown on an FX
     * that has ten objects, and the only way out is to type a character; that was reported.
     *
     * <p>⚠️ <b>Two writes.</b> The first sets the text without notifying and the second changes it
     * back to empty <i>with</i> a notify, because a field set to the value it already has notifies
     * nobody — which is the whole bug. Both happen inside one event, so nothing is drawn in between.
     *
     * <p>Clearing the text on the way in is also the behaviour of every other search box an author
     * meets (Unity's, an IDE's): the current value is in the row behind the box, and typing filters
     * from the top rather than appending to a name that is already there. Cancelling puts the value
     * back, which is LDLib2's own {@code hide()}.
     */
    private static void offerEverythingOnFocus(SearchComponentConfigurator<String> picker) {
        TextField field = picker.searchComponent.textField;
        field.addEventListener(UIEvents.FOCUS, e -> {
            field.setText(" ", false);
            field.setText("", true);
        });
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
