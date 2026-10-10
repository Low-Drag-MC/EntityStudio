package com.lowdragmc.entitystudio.gui.editor.statetree;

import com.lowdragmc.entitystudio.core.statetree.StateTreeSchema;
import com.lowdragmc.entitystudio.core.statetree.StateTreeSchemas;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.TasksCompletion;
import com.lowdragmc.entitystudio.core.statetree.StateTreeUnknownSchema;
import com.lowdragmc.lowdraglib2.configurator.ConfiguratorParser;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.SelectorConfigurator;
import com.lowdragmc.lowdraglib2.gui.ColorPattern;
import com.lowdragmc.lowdraglib2.gui.texture.ColorRectTexture;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.data.Vertical;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Inspector;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * <b>Asset Details</b> — Unreal's {@code FStateTreeEditorDataDetails} ({@code ue-editor.md} §2): the schema — the kind of tree,
 * and its own settings inline — and the context it hands every node, each read-only with a CONTEXT mark and its type.
 */
final class StateTreeAssetDetailsPanel extends UIElement {

    private final StateTreeEditorView host;
    private final Inspector inspector = new Inspector();
    private final StateTreeNodeEditor nodes;
    private boolean rebuildRequested = true;

    StateTreeAssetDetailsPanel(StateTreeEditorView host) {
        this.host = host;
        this.nodes = new StateTreeNodeEditor(host, this, () -> rebuildRequested = true);
        layout(l -> {
            l.widthPercent(100);
            l.heightPercent(100);
        });
        inspector.layout(l -> {
            l.widthPercent(100);
            l.heightPercent(100);
        });
        addChild(inspector);
        host.document().onReloaded(() -> rebuildRequested = true);
        addEventListener(UIEvents.TICK, e -> {
            if (rebuildRequested) {
                rebuildRequested = false;
                rebuild();
            }
        });
    }

    private void rebuild() {
        // a change to a row built from the schema's own fields is recorded as it happens — the row's run of changes one step
        inspector.inspect(new AssetDetails(),
                configurator -> host.recordChange("es.state_tree.editor.undo.set_property", configurator), () -> {
                });
    }

    private final class AssetDetails implements IConfigurable {
        @Override
        public void buildConfigurator(ConfiguratorGroup father) {
            StateTreeSchema schema = host.document().data().schema;
            ConfiguratorGroup common = new ConfiguratorGroup("es.state_tree.editor.asset.common", false);
            List<String> ids = new ArrayList<>();
            for (StateTreeSchemas.Type type : StateTreeSchemas.all()) {
                ids.add(type.id());
            }
            String currentId = schemaId(schema);
            if (!ids.contains(currentId)) {
                ids.add(currentId);
            }
            common.addConfigurators(new SelectorConfigurator<>("es.state_tree.editor.asset.schema",
                    () -> schemaId(host.document().data().schema), id -> {
                        StateTreeSchemas.Type type = StateTreeSchemas.byId(id);
                        if (type == null || id.equals(schemaId(host.document().data().schema))) {
                            return;
                        }
                        host.edit("es.state_tree.editor.undo.set_schema", () -> host.document().data().schema = type.create());
                        rebuildRequested = true;
                    }, currentId, true, ids, id -> {
                        StateTreeSchemas.Type type = StateTreeSchemas.byId(id);
                        return type == null ? id : type.nameKey();
                    }));
            if (schema != null && !(schema instanceof StateTreeUnknownSchema)) {
                ConfiguratorParser.createConfigurators(common, schema);
            }
            father.addConfigurators(common);

            if (schema != null) {
                ConfiguratorGroup context = new ConfiguratorGroup("es.state_tree.editor.asset.context", false);
                for (StateTreeSchema.ContextDataDesc desc : schema.contextData()) {
                    context.addConfigurators(contextRow(desc));
                }
                father.addConfigurators(context);
            }

            // Unreal's Evaluators and Global Tasks (StateTreeEditorDataDetails.cpp:223-265), what the schema allows
            if (schema == null || schema.allowEvaluators()) {
                ConfiguratorGroup evaluators = new ConfiguratorGroup("es.state_tree.editor.asset.evaluators", false);
                StateTreeNodeEditor.ListRef list = StateTreeNodeEditor.ListRef.global(
                        StateTreeNodeEditor.ListRef.Where.EVALUATORS);
                nodes.addListButtons(evaluators, list, true);
                nodes.addNodes(evaluators, list);
                father.addConfigurators(evaluators);
            }
            ConfiguratorGroup globalTasks = new ConfiguratorGroup("es.state_tree.editor.asset.global_tasks", false);
            StateTreeNodeEditor.ListRef tasks = StateTreeNodeEditor.ListRef.global(StateTreeNodeEditor.ListRef.Where.GLOBAL_TASKS);
            nodes.addListButtons(globalTasks, tasks, true);
            if (schema == null || schema.allowTasksCompletion()) {
                globalTasks.addConfigurators(new SelectorConfigurator<>("es.state_tree.editor.details.tasks_completion",
                        () -> host.document().data().globalTasksCompletion, value -> {
                            host.edit("es.state_tree.editor.undo.set_property",
                                    () -> host.document().data().globalTasksCompletion = value);
                        }, TasksCompletion.ANY, true, List.of(TasksCompletion.values()), StateTreeTexts::enumKey));
            }
            nodes.addNodes(globalTasks, tasks);
            father.addConfigurators(globalTasks);
        }

        private String schemaId(StateTreeSchema schema) {
            if (schema instanceof StateTreeUnknownSchema unknown) {
                return unknown.typeId();
            }
            StateTreeSchemas.Type type = schema == null ? null : StateTreeSchemas.byClass(schema.getClass());
            return type == null ? "" : type.id();
        }

        /** Unreal's Context row ({@code StateTreeEditorDataDetails.cpp:67-147}): name, CONTEXT, the type. */
        private Configurator contextRow(StateTreeSchema.ContextDataDesc desc) {
            Configurator row = new Configurator();
            Label name = new Label();
            name.setText(Component.literal(desc.name()));
            name.textStyle(style -> style.adaptiveWidth(true).textAlignVertical(Vertical.CENTER));
            Label pill = new Label();
            pill.setText(Component.translatable("es.state_tree.editor.pill.context"));
            pill.textStyle(style -> style.adaptiveWidth(true).textColor(0xFFFFFFFF));
            pill.layout(l -> l.paddingHorizontal(2));
            pill.style(style -> style.backgroundTexture(new ColorRectTexture(0xFF4A6E9A))
                    .tooltips(Component.translatable("es.state_tree.editor.pill.context.tips")));
            Label type = new Label();
            type.setText(Component.literal(desc.type().getSimpleName()));
            type.textStyle(style -> style.adaptiveWidth(true).textColor(ColorPattern.LIGHT_GRAY.color)
                    .textAlignVertical(Vertical.CENTER));
            row.inlineContainer.layout(l -> {
                l.flexDirection(dev.vfyjxf.taffy.style.FlexDirection.ROW);
                l.alignItems(dev.vfyjxf.taffy.style.AlignItems.CENTER);
                l.gapAll(3);
            });
            row.addInlineChild(name);
            row.addInlineChild(pill);
            row.addInlineChild(type);
            return row;
        }
    }
}
