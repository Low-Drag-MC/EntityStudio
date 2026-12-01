package com.lowdragmc.entitystudio.gui.editor.resource;

import com.lowdragmc.entitystudio.core.controlrig.ControlRigDefinition;
import com.lowdragmc.entitystudio.core.controlrig.RigVariables;
import com.lowdragmc.entitystudio.core.effects.EffectParameter;
import com.lowdragmc.entitystudio.core.effects.Executions;
import com.lowdragmc.entitystudio.gui.editor.configurator.GameplayTagLabels;
import com.lowdragmc.entitystudio.gui.editor.controlrig.graph.RigTypeHandles;
import com.lowdragmc.entitystudio.gui.editor.effects.EditorEffectLibrary;
import com.lowdragmc.entitystudio.runtime.controlrig.ControlRigs;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.script.EventParams;
import com.lowdragmc.entitystudio.runtime.script.MoveGraphs;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.network.chat.Component;

/** The kinds whose description page ({@link RegisteredAssetDialog}) says more than a name: formulas, moves, rigs. */
final class RegisteredDescriptions {

    private RegisteredDescriptions() {}

    static void register() {
        RegisteredAssetDialog.describe(ESAssetKinds.CALCULATION, new RegisteredAssetDialog.Describer() {
            @Override
            public void describe(String id, Consumer<Component> lines) {
                calculation(id, lines);
            }

            @Override
            public String nameKey(String id) {
                return EditorEffectLibrary.calculationNameKey(id);
            }
        });
        RegisteredAssetDialog.describe(ESAssetKinds.MOVE_GRAPH, RegisteredDescriptions::move);
        RegisteredAssetDialog.describe(ESAssetKinds.CONTROL_RIG, RegisteredDescriptions::rig);
    }

    private static void calculation(String id, Consumer<Component> lines) {
        List<EffectParameter> parameters = Executions.parametersOf(id);
        lines.accept(Component.translatable(
                parameters.isEmpty() ? "es.calculation.builtin.reads_nothing" : "es.calculation.builtin.reads"));
        for (EffectParameter parameter : parameters) {
            String name = parameter.tag().name();
            lines.accept(Component.literal("  " + GameplayTagLabels.withShortName(name, name) + " — ")
                    .append(parameter.whenMissing()));
        }
        List<String> transients = Executions.transientNamesOf(id);
        if (!transients.isEmpty()) {
            lines.accept(Component.translatable("es.calculation.builtin.transients", String.join(", ", transients)));
        }
    }

    private static void move(String id, Consumer<Component> lines) {
        MoveGraphs.Entry entry = MoveGraphs.get(id);
        if (entry == null || entry.parameters().isEmpty()) {
            return;
        }
        lines.accept(Component.translatable("es.registered.move.pins"));
        for (EventParams.Param parameter : entry.parameters()) {
            lines.accept(Component.literal("  " + parameter.name()));
        }
    }

    private static void rig(String id, Consumer<Component> lines) {
        ControlRigDefinition definition = ControlRigs.get(id);
        if (definition == null) {
            return;
        }
        List<RigVariables.Variable> exposed = definition.variables().variables().stream()
                .filter(RigVariables.Variable::isPublic)
                .toList();
        variables(exposed.stream().filter(v -> !v.readOnly()).toList(), "es.registered.rig.inputs", lines);
        variables(
                exposed.stream().filter(RigVariables.Variable::readOnly).toList(), "es.registered.rig.outputs", lines);
        if (!definition.userEvents().isEmpty()) {
            lines.accept(Component.translatable("es.registered.rig.events"));
            for (String event : definition.userEvents()) {
                lines.accept(Component.literal("  " + event));
            }
        }
    }

    private static void variables(List<RigVariables.Variable> variables, String headingKey, Consumer<Component> lines) {
        if (variables.isEmpty()) {
            return;
        }
        lines.accept(Component.translatable(headingKey));
        for (RigVariables.Variable variable : variables) {
            lines.accept(
                    Component.literal("  " + variable.name() + " — ").append(RigTypeHandles.label(variable.type())));
        }
    }
}
