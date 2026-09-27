package com.lowdragmc.entitystudio.runtime.script;

import com.lowdragmc.entitystudio.core.movement.MovementModes;
import com.lowdragmc.entitystudio.runtime.movement.MoverClasses;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.SearchComponentConfigurator;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.data.Horizontal;
import com.lowdragmc.lowdraglib2.gui.ui.data.TextWrap;
import com.lowdragmc.lowdraglib2.gui.ui.data.Vertical;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandle;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandleHelpers;
import com.lowdragmc.lowdraglib2.utils.LocalizationUtils;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * <b>A movement mode, as a pin</b> — {@code Suggested Movement Mode}, {@code Queue Next Mode}, {@code Is Movement
 * Mode}, {@code Apply Velocity}'s forced mode.
 *
 * <p>A {@code String} underneath, the mode's id, exactly as a tag pin is its name ({@link EsTagTypeHandles}); what
 * the handle adds is the editor. Unwired, the pin is a pick of the modes the movers have — each registered kind of
 * mover's {@code buildModes}, found by {@link MoverClasses} — instead of a text box an author has to know the ids
 * for. A plain {@code String} still wires in, so a mode can be worked out at run time.
 *
 * <p>⚠️ Stricter than Unreal, whose {@code QueueNextMode(FName)} and {@code SuggestedMovementMode} are typed-in names
 * in a Blueprint; only its {@code StartingMovementMode} has a list ({@code GetOptions=GetStartingMovementModeNames},
 * {@code MoverComponent.h:212}). A mode added at run time ({@code addMovementMode}) is in no list and can still be
 * typed into the search box.
 */
public final class EsMovementTypeHandles {

    public static final TypeHandle MOVEMENT_MODE = TypeHandleHelpers.customType(String.class,
            "ES_MOVEMENT_MODE", "Movement Mode");

    static {
        TypeHandleHelpers.setCustomColor(MOVEMENT_MODE, 0xFF8FB8E8);
        TypeHandleHelpers.setCustomDefaultValue(MOVEMENT_MODE, () -> "");
        // Unlabelled, as every inline editor here is: the port draws its own name beside it.
        TypeHandleHelpers.setCustomConfigurable(MOVEMENT_MODE, (value, type) -> IConfigurable.create(group ->
                group.addConfigurator(modePicker("",
                        () -> value.getValue() instanceof String s ? s : "",
                        value::setValue))));
    }

    private EsMovementTypeHandles() {
    }

    /** Forces the class to load, so the properties above are set before the first graph is drawn. */
    public static void init() {
    }

    /**
     * The mode list: every mode a registered kind of mover is built with, then the ones this package ships, by
     * name; searchable by name, id and the mover that has it. What was typed and matches nothing is offered too, so
     * a mode added at run time can still be named.
     */
    public static Configurator modePicker(String label, Supplier<String> current, Consumer<String> set) {
        return new SearchComponentConfigurator<>(label, current, set, "", true,
                EsMovementTypeHandles::search, EsMovementTypeHandles::text, EsMovementTypeHandles::candidate);
    }

    /** Each mode id, with the kinds of mover that have it — in the order the movers build them. */
    private static Map<String, List<String>> modes() {
        Map<String, List<String>> modes = new LinkedHashMap<>();
        for (MoverClasses.MoverClass mover : MoverClasses.all()) {
            for (String id : mover.modeIds()) {
                modes.computeIfAbsent(id, ignored -> new ArrayList<>()).add(mover.labelKey());
            }
        }
        for (String id : MovementModes.ids()) {
            modes.computeIfAbsent(id, ignored -> new ArrayList<>());
        }
        return modes;
    }

    private static void search(String word, Consumer<String> results) {
        String needle = word == null ? "" : word.trim().toLowerCase(Locale.ROOT);
        if (needle.isEmpty()) {
            results.accept("");
        }
        boolean exact = false;
        for (Map.Entry<String, List<String>> mode : modes().entrySet()) {
            if (Thread.currentThread().isInterrupted()) {
                return;
            }
            String id = mode.getKey();
            exact |= id.equalsIgnoreCase(needle);
            if (needle.isEmpty() || id.toLowerCase(Locale.ROOT).contains(needle)
                    || text(id).toLowerCase(Locale.ROOT).contains(needle)
                    || mode.getValue().stream().anyMatch(mover -> translated(mover).toLowerCase(Locale.ROOT)
                    .contains(needle))) {
                results.accept(id);
            }
        }
        // a mode no mover here builds — one added at run time — named by hand
        if (!needle.isEmpty() && !exact && needle.contains(":")) {
            results.accept(needle);
        }
    }

    /** A mode's name: {@code es.movement_mode.es_walking} when there is one, else its id. */
    public static String text(String id) {
        if (id.isEmpty()) {
            return translated("es.movement_mode.none");
        }
        String key = labelKey(id);
        return LocalizationUtils.exist(key) ? translated(key) : id;
    }

    /** {@code es:walking} → {@code es.movement_mode.es_walking}. Built from the id, so another mod's mode gets a key. */
    public static String labelKey(String id) {
        return "es.movement_mode." + id.replace(':', '_');
    }

    private static UIElement candidate(String id) {
        Label row = new Label();
        row.textStyle(style -> style.textWrap(TextWrap.HOVER_ROLL)
                .textAlignHorizontal(Horizontal.LEFT)
                .textAlignVertical(Vertical.CENTER));
        row.setOverflowVisible(false);
        row.setText(Component.literal(text(id)));
        if (!id.isEmpty()) {
            List<String> movers = modes().getOrDefault(id, List.of());
            List<Component> tooltip = new ArrayList<>(2);
            tooltip.add(Component.literal(id).withStyle(ChatFormatting.GRAY));
            tooltip.add(movers.isEmpty() ? Component.translatable("es.movement_mode.no_mover")
                    : Component.translatable("es.movement_mode.of", String.join(", ",
                    movers.stream().map(EsMovementTypeHandles::translated).toList())));
            row.style(style -> style.tooltips(tooltip.toArray(Component[]::new)));
        }
        return row;
    }

    private static String translated(String key) {
        return Component.translatable(key).getString();
    }
}
