package com.lowdragmc.entitystudio.runtime.movement;

import com.lowdragmc.entitystudio.core.movement.graph.CompiledMoveGraph;
import com.lowdragmc.entitystudio.core.movement.modes.WalkingMode;
import com.lowdragmc.entitystudio.core.movement.turn.GraphTurnGenerator;
import com.lowdragmc.entitystudio.core.movement.turn.TurnGenerator;
import com.lowdragmc.entitystudio.core.movement.turn.TurnGenerators;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.InspectorFields;
import com.lowdragmc.entitystudio.runtime.prefab.VarTypeRows;
import com.lowdragmc.entitystudio.runtime.script.MoveGraphAssets;
import com.lowdragmc.lowdraglib2.configurator.ConfiguratorParser;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorSelectorConfigurator;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;
import org.jetbrains.annotations.Nullable;

/**
 * The Inspector row that picks a mode's turn generator — Unreal's walking mode
 * {@code UPROPERTY(EditAnywhere, Instanced) TObjectPtr<UObject> TurnGenerator}, a class picker with the chosen object's
 * properties nested under it.
 *
 * <p>Here, not on the generator: {@code EsShape} draws its variants by implementing {@code IConfigurable} beside the
 * data, but {@code ArchitectureGuardTest.theReplayedSimulationIsPure} forbids {@code core/movement} (what a rollback
 * re-runs) from naming LDLib2 beyond annotations. So the drawing is on this side, the split
 * {@code ConfiguredInstantNotify} uses for notifies.
 *
 * <p>The rows under the picker come from walking the chosen generator's own {@code @Configurable} fields, not a table
 * here, so a generator another mod registers gets its dials with no edit to this file.
 *
 * <p>Also the picker of the facing of a body vanilla moves ({@code PlayerFacingComponent}), which turns by the same
 * kinds.
 */
public final class TurnGeneratorRows {

    /** What the picker shows for "no generator": the mode turns at the mover's own rate. */
    private static final String NONE = "";

    private TurnGeneratorRows() {}

    static void add(ConfiguratorGroup group, WalkingMode walking) {
        add(group, walking::turnGenerator, walking::setTurnGenerator, "es.movement.turn.generator");
    }

    /**
     * The picker for a generator held wherever {@code get} and {@code set} reach, under the row name {@code key} (its
     * tips under {@code key + ".tip"}).
     */
    public static void add(
            ConfiguratorGroup group,
            Supplier<@Nullable TurnGenerator> get,
            Consumer<@Nullable TurnGenerator> set,
            String key) {
        List<String> choices = new ArrayList<>();
        choices.add(NONE);
        choices.addAll(TurnGenerators.ids());

        Configurator picker = new ConfiguratorSelectorConfigurator<>(
                key,
                () -> {
                    TurnGenerator active = get.get();
                    return active == null ? NONE : active.id();
                },
                chosen -> choose(get, set, chosen),
                NONE,
                true,
                choices,
                TurnGeneratorRows::label,
                (chosen, rows) -> dials(get.get(), rows));
        picker.setTips(key + ".tip");
        group.addConfigurator(picker);
    }

    static void choose(WalkingMode walking, String chosen) {
        choose(walking::turnGenerator, walking::setTurnGenerator, chosen);
    }

    /**
     * What the picker does when a kind is chosen — only when the kind actually changed. The selector calls its setter
     * whenever the group is rebuilt, which editing a nested dial causes; setting unconditionally would replace the
     * generator on every keystroke and discard the number just typed, which looks like a broken text box.
     *
     * <p>Package-visible and separate from the lambda so it can be tested.
     */
    static void choose(Supplier<@Nullable TurnGenerator> get, Consumer<@Nullable TurnGenerator> set, String chosen) {
        TurnGenerator active = get.get();
        String now = active == null ? NONE : active.id();
        if (now.equals(chosen)) {
            return;
        }
        set.accept(chosen == null || chosen.equals(NONE) ? null : TurnGenerators.create(chosen));
    }

    /**
     * The chosen generator's own dials. Read from the live generator, not the {@code chosen} id, so the rows are bound
     * to the object the holder holds; a fresh instance of the kind would draw the right numbers and edit a throwaway.
     */
    private static void dials(@Nullable TurnGenerator active, ConfiguratorGroup rows) {
        if (active instanceof GraphTurnGenerator drawn) {
            graphDials(drawn, rows);
        } else if (active != null) {
            ConfiguratorParser.createConfigurators(rows, active);
        }
    }

    /**
     * The graph generator's rows are the graph's, not the class's. Two things the annotation walk cannot do:
     *
     * <ul>
     *   <li>{@code graphRef} is a {@code String} (because {@code core/movement} may not name an asset picker) and
     *       would draw as a text box to type a path into; the picker belongs on this side.
     *   <li>The graph's declared variables: one row each, read from the compiled asset, so a different graph changes
     *       the rows with no edit here. Without them the graph runs on its authored defaults for ever.
     * </ul>
     *
     * <p>Rows come from {@link VarTypeRows}, as in the animation blueprint's variable panel, never a hand-picked
     * widget: a hand-rolled number box drew a {@code bool} as a number and left a {@code vector}'s Y and Z
     * unreachable. Asking the type gives the right rows even for a type registered elsewhere.
     *
     * <p>An unresolved reference draws the picker and nothing else: it is not a graph with no variables, but a graph
     * this side has not got.
     */
    private static void graphDials(GraphTurnGenerator drawn, ConfiguratorGroup rows) {
        rows.addConfigurator(InspectorFields.assetRef(
                "es.movement.turn.graph", ESAssetKinds.MOVE_GRAPH, () -> drawn.graphRef, ref -> drawn.graphRef = ref));
        CompiledMoveGraph graph = MoveGraphAssets.compiled(drawn.graphRef);
        if (graph == null) {
            return;
        }
        float[] block = graph.newParameters();
        for (CompiledMoveGraph.Parameter parameter : graph.parameters()) {
            String name = parameter.name();
            int width = parameter.type().width();
            float[] defaults = new float[width];
            for (int c = 0; c < width && parameter.slot() + c < block.length; c++) {
                defaults[c] = block[parameter.slot() + c];
            }
            VarTypeRows.build(
                    rows,
                    name,
                    parameter.type(),
                    new VarTypeRows.Access() {
                        @Override
                        public float get(int component) {
                            return drawn.value(name, component, defaults[component]);
                        }

                        @Override
                        public void set(int component, float value) {
                            drawn.setValue(name, component, width, value);
                        }
                    },
                    defaults,
                    false);
        }
    }

    /**
     * The translation key a kind is shown under: {@code es:linear} → {@code es.movement.turn.es_linear}. Built from
     * the id so another mod's generator gets a key with no edit here. {@code LangCoverageTest} scans literals and
     * cannot see these, so {@code TurnGeneratorRowsTest} checks the shipped ones.
     */
    static String label(String id) {
        return id.equals(NONE) ? "es.movement.turn.none" : "es.movement.turn." + id.replace(':', '_');
    }
}
