package com.lowdragmc.entitystudio.runtime.movement;

import com.lowdragmc.entitystudio.core.movement.modes.WalkingMode;
import com.lowdragmc.entitystudio.core.movement.turn.TurnGenerator;
import com.lowdragmc.entitystudio.core.movement.turn.TurnGenerators;
import com.lowdragmc.lowdraglib2.configurator.ConfiguratorParser;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorSelectorConfigurator;

import java.util.ArrayList;
import java.util.List;

/**
 * <b>The Inspector row that picks a mode's turn generator</b> — Unreal's
 * {@code UPROPERTY(EditAnywhere, Instanced) TObjectPtr<UObject> TurnGenerator}, which draws as a
 * class picker with the chosen object's own properties nested under it
 * ({@code WalkingMode.h:58-60}).
 *
 * <h2>⚠️ Why this lives here and not on the generator</h2>
 *
 * <p>{@code EsShape} draws its own variants by implementing {@code IConfigurable} beside the data.
 * A turn generator cannot: {@code ArchitectureGuardTest.theReplayedSimulationIsPure} forbids
 * {@code core/movement} — the packages a rollback re-runs — from naming LDLib2 at all, annotations
 * excepted. So the data stays clean and the drawing happens on this side, which is the same split
 * {@code ConfiguredInstantNotify} uses for notifies.
 *
 * <p>⭐ The rows under the picker are built by <b>walking the chosen generator's own
 * {@code @Configurable} fields</b>, not by a table here. A generator somebody else registers
 * therefore gets its dials drawn with no edit to this file — which is the whole point of the slot
 * being an extension point rather than an enum.
 */
final class TurnGeneratorRows {

    /** What the picker shows for "no generator": the mode turns at the mover's own rate. */
    private static final String NONE = "";

    private TurnGeneratorRows() {
    }

    static void add(ConfiguratorGroup group, WalkingMode walking) {
        List<String> choices = new ArrayList<>();
        choices.add(NONE);
        choices.addAll(TurnGenerators.ids());

        Configurator picker = new ConfiguratorSelectorConfigurator<>(
                "es.movement.turn.generator",
                () -> {
                    TurnGenerator active = walking.turnGenerator();
                    return active == null ? NONE : active.id();
                },
                chosen -> choose(walking, chosen),
                NONE, true, choices, TurnGeneratorRows::label,
                (chosen, rows) -> dials(walking, rows));
        picker.setTips("es.movement.turn.generator.tip");
        group.addConfigurator(picker);
    }

    /**
     * What the picker does when a kind is chosen.
     *
     * <p>⚠️⚠️⚠️ <b>Only when the kind actually changed.</b> The selector calls its setter whenever
     * the group is rebuilt, and rebuilding is what editing one of the nested dials causes — so
     * setting unconditionally replaces the generator with a fresh one on every keystroke and throws
     * away the number that was just typed. The symptom is a field that will not hold a value, which
     * reads as a broken text box rather than as a rebuild.
     *
     * <p>Package-visible and separate from the lambda so it can be tested: a UI callback nothing
     * can call is a UI callback nothing has checked.
     */
    static void choose(WalkingMode walking, String chosen) {
        TurnGenerator active = walking.turnGenerator();
        String now = active == null ? NONE : active.id();
        if (now.equals(chosen)) {
            return;
        }
        walking.setTurnGenerator(chosen == null || chosen.equals(NONE) ? null
                : TurnGenerators.create(chosen));
    }

    /**
     * The chosen generator's own dials, drawn exactly as the annotation walk would have drawn them.
     *
     * <p>⚠️ Read from the <b>live</b> generator rather than from the {@code chosen} id, so the rows
     * are bound to the object the mode is actually holding. Building them from a fresh instance of
     * that kind would draw the right numbers and edit a throwaway.
     */
    private static void dials(WalkingMode walking, ConfiguratorGroup rows) {
        TurnGenerator active = walking.turnGenerator();
        if (active != null) {
            ConfiguratorParser.createConfigurators(rows, active);
        }
    }

    /** The translation key a kind is shown under — {@code es:linear} → {@code es.turn.es_linear}. */
    private static String label(String id) {
        return id.equals(NONE) ? "es.movement.turn.none"
                : "es.movement.turn." + id.replace(':', '_');
    }
}
