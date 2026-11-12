package com.lowdragmc.entitystudio.runtime.script;

import com.lowdragmc.entitystudio.core.movement.MovementModes;
import com.lowdragmc.entitystudio.runtime.movement.MoverClasses;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.SearchComponentConfigurator;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandle;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandleHelpers;
import com.lowdragmc.lowdraglib2.utils.LocalizationUtils;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.regex.Pattern;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;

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

    public static final TypeHandle MOVEMENT_MODE =
            TypeHandleHelpers.customType(String.class, "ES_MOVEMENT_MODE", "Movement Mode");

    static {
        TypeHandleHelpers.setCustomColor(MOVEMENT_MODE, 0xFF8FB8E8);
        TypeHandleHelpers.setCustomDefaultValue(MOVEMENT_MODE, () -> "");
        // Unlabelled, as every inline editor here is: the port draws its own name beside it.
        TypeHandleHelpers.setCustomConfigurable(
                MOVEMENT_MODE,
                (value, type) -> IConfigurable.create(group -> group.addConfigurator(
                        modePicker("", () -> value.getValue() instanceof String s ? s : "", value::setValue))));
    }

    private EsMovementTypeHandles() {}

    /** Forces the class to load, so the properties above are set before the first graph is drawn. */
    public static void init() {}

    /**
     * The mode list: every mode a registered kind of mover is built with, then the ones this package ships, by
     * name; searchable by name, id and the mover that has it. A {@code namespace:path} typed that is not one of them
     * is offered too, so a mode added at run time can still be named.
     */
    public static Configurator modePicker(String label, Supplier<String> current, Consumer<String> set) {
        // asked here, on the render thread, before the search asks on a thread of its own — see MoverClasses
        MoverClasses.all();
        return new SearchComponentConfigurator<>(
                label,
                current,
                set,
                "",
                true,
                EsMovementTypeHandles::search,
                EsMovementTypeHandles::text,
                EsMovementTypeHandles::candidate);
    }

    /** What a typed mode id has to look like to be offered: a registry id, {@code namespace:path}. */
    private static final Pattern TYPED_ID = Pattern.compile("[a-z0-9_.-]+:[a-z0-9_./-]+");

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
            if (needle.isEmpty()
                    || id.toLowerCase(Locale.ROOT).contains(needle)
                    || text(id).toLowerCase(Locale.ROOT).contains(needle)
                    || mode.getValue().stream()
                            .anyMatch(mover ->
                                    translated(mover).toLowerCase(Locale.ROOT).contains(needle))) {
                results.accept(id);
            }
        }
        // a mode no mover here builds — one added at run time — named by hand
        if (!exact && TYPED_ID.matcher(needle).matches()) {
            results.accept(needle);
        }
    }

    /** A mode's name: {@code es.movement_mode.es_walking} when there is one, else its id. */
    public static String text(String id) {
        if (id.isEmpty()) {
            return translated("es.movement_mode.none");
        }
        String key = MovementModes.labelKey(id);
        return LocalizationUtils.exist(key) ? translated(key) : id;
    }

    private static UIElement candidate(String id) {
        List<Component> tooltip = new ArrayList<>(2);
        if (!id.isEmpty()) {
            List<String> movers = modes().getOrDefault(id, List.of());
            tooltip.add(Component.literal(id).withStyle(ChatFormatting.GRAY));
            tooltip.add(
                    movers.isEmpty()
                            ? Component.translatable("es.movement_mode.no_mover")
                            : Component.translatable(
                                    "es.movement_mode.of",
                                    String.join(
                                            ", ",
                                            movers.stream()
                                                    .map(EsMovementTypeHandles::translated)
                                                    .toList())));
        }
        return DeclarationDocs.row(Component.literal(text(id)), tooltip);
    }

    private static String translated(String key) {
        return Component.translatable(key).getString();
    }
}
