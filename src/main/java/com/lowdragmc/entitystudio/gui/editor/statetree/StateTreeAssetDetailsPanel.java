package com.lowdragmc.entitystudio.gui.editor.statetree;

import com.lowdragmc.entitystudio.core.statetree.PropertyBindingPath;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorColor;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorOps;
import com.lowdragmc.entitystudio.core.statetree.StateTreeProperty;
import com.lowdragmc.entitystudio.core.statetree.StateTreePropertyBag;
import com.lowdragmc.entitystudio.core.statetree.StateTreeSchema;
import com.lowdragmc.entitystudio.core.statetree.StateTreeSchemas;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.TasksCompletion;
import com.lowdragmc.entitystudio.core.statetree.StateTreeUnknownSchema;
import com.lowdragmc.lowdraglib2.configurator.ConfiguratorParser;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.configurator.ui.ColorConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.SelectorConfigurator;
import com.lowdragmc.lowdraglib2.editor.ui.Editor;
import com.lowdragmc.lowdraglib2.gui.texture.Icons;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.data.Vertical;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Inspector;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.elements.TextField;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.gui.util.TreeBuilder;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/**
 * <b>Asset Details</b> — Unreal's {@code FStateTreeEditorDataDetails} ({@code ue-editor.md} §2): the schema — the kind of tree,
 * and its own settings inline — the context it hands every node, each read-only with a CONTEXT mark and its type; the tree's
 * parameters, evaluators and global tasks; the theme colours its states are drawn in.
 */
final class StateTreeAssetDetailsPanel extends UIElement {

    private final StateTreeEditorView host;
    private final Inspector inspector = new Inspector();
    /** A global struct's property brought into view and lit. */
    private final StateTreeFocus focus = new StateTreeFocus(inspector);

    private final StateTreeNodeEditor nodes;
    private final StateTreeParametersEditor parameters;
    private boolean rebuildRequested = true;
    /** The tree's parameters the panel was last made for ({@link #rootParameters}). */
    private List<Object> builtParameters = List.of();

    private List<Object> builtSchema = List.of();
    /** Display Nodes IDs as the panel was made: the global nodes' id rows. */
    private boolean builtIds;

    StateTreeAssetDetailsPanel(StateTreeEditorView host) {
        this.host = host;
        this.nodes = new StateTreeNodeEditor(host, this, () -> rebuildRequested = true);
        this.parameters = new StateTreeParametersEditor(host, this, () -> rebuildRequested = true);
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
        // the tree's parameters changed from elsewhere — a property in Details promoted to one — make it again, as
        // Unreal's
        // bag rows regenerate when the bag's struct changes; a value typed in a row does not
        host.document().onChanged(() -> {
            if (!rootParameters().equals(builtParameters)
                    || !schemaShape(host.document().data().schema).equals(builtSchema)) {
                rebuildRequested = true;
            }
        });
        addEventListener(UIEvents.TICK, e -> {
            if (rebuildRequested || builtIds != StateTreeEditorSettings.displayIds()) {
                rebuildRequested = false;
                rebuild();
            }
            focus.tick(rebuildRequested);
        });
    }

    /**
     * Unreal's {@code HandleModelBringBindingPathToFocus} for a global struct ({@code StateTreeEditorMode.cpp:544-973}): the
     * row {@link StateTreeFocus#rowFor} finds here.
     */
    void focusPath(PropertyBindingPath path, @Nullable String fallbackId) {
        focus.request(root -> StateTreeFocus.rowFor(root, path, fallbackId));
    }

    void clearLight() {
        focus.clearLight();
    }

    /**
     * What of the schema the panels show: its class, its context (each one's name and type — the owner's class among them)
     * and whether a state may have its own tick rate. Changed by a row of the schema's own, both Details panels are made
     * again — Unreal's Asset Details refreshes on any change under the schema ({@code StateTreeEditorDataDetails.cpp:275-290}).
     */
    static List<Object> schemaShape(@Nullable StateTreeSchema schema) {
        List<Object> out = new ArrayList<>();
        out.add(schema == null ? null : schema.getClass());
        if (schema != null) {
            for (StateTreeSchema.ContextDataDesc desc : schema.contextData()) {
                out.add(desc.name());
                out.add(desc.type());
            }
            out.add(schema.isScheduledTickAllowed());
        }
        return out;
    }

    /** The tree's parameters as the panel shows them: each one's id, name and type, in order. */
    private List<Object> rootParameters() {
        List<Object> out = new ArrayList<>();
        for (StateTreePropertyBag.Entry entry :
                host.document().data().rootParameters.entries()) {
            out.add(entry.id());
            out.add(entry.name());
            out.add(entry.type());
        }
        return out;
    }

    private void rebuild() {
        builtParameters = rootParameters();
        builtSchema = schemaShape(host.document().data().schema);
        builtIds = StateTreeEditorSettings.displayIds();
        // a change to a row built from the schema's own fields is recorded as it happens — the row's run of changes one
        // step
        inspector.inspect(new AssetDetails(), host::recordRowChange, () -> {});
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
            common.addConfigurators(new SelectorConfigurator<>(
                    "es.state_tree.editor.asset.schema",
                    () -> schemaId(host.document().data().schema),
                    id -> {
                        StateTreeSchemas.Type type = StateTreeSchemas.byId(id);
                        if (type == null || id.equals(schemaId(host.document().data().schema))) {
                            return;
                        }
                        host.edit(
                                "es.state_tree.editor.undo.set_schema",
                                () -> host.document().data().schema = type.create());
                        rebuildRequested = true;
                    },
                    currentId,
                    true,
                    ids,
                    id -> {
                        StateTreeSchemas.Type type = StateTreeSchemas.byId(id);
                        return type == null ? id : type.nameKey();
                    }));
            if (schema != null && !(schema instanceof StateTreeUnknownSchema)) {
                ConfiguratorParser.createConfigurators(common, schema);
            }
            // these rows write the schema's fields themselves: in a tree that cannot be written they only show them
            if (!host.document().writable) {
                common.configuratorContainer.setActive(false);
            }
            father.addConfigurators(common);

            if (schema != null) {
                ConfiguratorGroup context = new ConfiguratorGroup("es.state_tree.editor.asset.context", false);
                for (StateTreeSchema.ContextDataDesc desc : schema.contextData()) {
                    context.addConfigurators(contextRow(desc));
                }
                father.addConfigurators(context);
            }

            // Unreal's Parameters (StateTreeEditorDataDetails.cpp:151-213), when the schema has them
            if (schema == null || schema.allowGlobalParameters()) {
                ConfiguratorGroup group = new ConfiguratorGroup("es.state_tree.editor.asset.parameters", false);
                group.setId("es_st_category_root_parameters");
                StateTreeDetailsPanel.countTitle(
                        group,
                        "root_parameters",
                        StateTreeEditorSettings.PARAMETER,
                        () -> host.document().data().rootParameters.size());
                StateTreeParametersEditor.BagRef bag = StateTreeParametersEditor.BagRef.root();
                parameters.addHeaderButtons(group, bag);
                parameters.addRows(group, bag);
                father.addConfigurators(group);
            }

            // Unreal's Evaluators and Global Tasks (StateTreeEditorDataDetails.cpp:223-265), what the schema allows
            if (schema == null || schema.allowEvaluators()) {
                ConfiguratorGroup evaluators = new ConfiguratorGroup("es.state_tree.editor.asset.evaluators", false);
                StateTreeDetailsPanel.countTitle(
                        evaluators,
                        "evaluators",
                        StateTreeEditorSettings.EVALUATOR,
                        () -> host.document().data().evaluators.size());
                StateTreeNodeEditor.ListRef list =
                        StateTreeNodeEditor.ListRef.global(StateTreeNodeEditor.ListRef.Where.EVALUATORS);
                nodes.addListButtons(evaluators, list, true);
                nodes.addNodes(evaluators, list);
                father.addConfigurators(evaluators);
            }
            ConfiguratorGroup globalTasks = new ConfiguratorGroup("es.state_tree.editor.asset.global_tasks", false);
            StateTreeDetailsPanel.countTitle(
                    globalTasks,
                    "global_tasks",
                    StateTreeEditorSettings.TASK,
                    () -> host.document().data().globalTasks.size());
            StateTreeNodeEditor.ListRef tasks =
                    StateTreeNodeEditor.ListRef.global(StateTreeNodeEditor.ListRef.Where.GLOBAL_TASKS);
            nodes.addListButtons(globalTasks, tasks, true);
            if (schema == null || schema.allowTasksCompletion()) {
                globalTasks.addConfigurators(new SelectorConfigurator<>(
                        "es.state_tree.editor.details.tasks_completion",
                        () -> host.document().data().globalTasksCompletion,
                        value -> {
                            host.edit(
                                    "es.state_tree.editor.undo.set_property",
                                    () -> host.document().data().globalTasksCompletion = value);
                        },
                        TasksCompletion.ANY,
                        true,
                        List.of(TasksCompletion.values()),
                        StateTreeTexts::enumKey));
            }
            nodes.addNodes(globalTasks, tasks);
            father.addConfigurators(globalTasks);

            father.addConfigurators(themeCategory());
            // every row's name at most its share of the row, as in the state's Details
            StateTreeWidgets.capLabels(father);
        }

        /**
         * Unreal's Theme (folded) and its Colors set ({@code ue-editor.md} §2.7): "+" and the empty button on the set's
         * header beside how many there are; each colour its swatch — the picker without alpha, a drag of it one step — its
         * name, and its menu with Delete. A theme left with no colour gets the default one back, and a state whose colour is
         * gone goes back to the default ({@code StateTreeEditorValidation.fixColors}).
         */
        private ConfiguratorGroup themeCategory() {
            // the Inspector keeps the fold as the user left it when the panel is made again — after every colour edit
            ConfiguratorGroup theme = new ConfiguratorGroup("es.state_tree.editor.asset.theme", true);
            theme.setId("es_st_theme");
            ConfiguratorGroup colors = new ConfiguratorGroup("es.state_tree.editor.asset.colors", false);
            colors.setId("es_st_colors");
            int count = host.document().data().colors.size();
            Label elements = new Label();
            elements.setText(Component.translatable(
                    count == 1 ? "es.state_tree.editor.asset.set_element" : "es.state_tree.editor.asset.set_elements",
                    count));
            elements.textStyle(style -> style.adaptiveWidth(true).textAlignVertical(Vertical.CENTER));
            // on the group's header line, light in ore: the header's muted colour
            elements.addClass(StateTreeWidgets.HEADER_MUTED);
            StateTreeDetailsPanel.addToHeader(colors, StateTreeWidgets.yields(elements));
            if (host.document().writable) {
                Button add = StateTreeDetailsPanel.headerButton(
                        "+",
                        "es.state_tree.editor.asset.add_element",
                        e -> editColors(
                                "es.state_tree.editor.undo.add_child",
                                () -> StateTreeEditorOps.addColor(
                                        host.document().data())));
                add.setId("es_st_add_color");
                Button empty = StateTreeDetailsPanel.headerButton(
                        "✕",
                        "es.state_tree.editor.asset.remove_all_elements",
                        e -> editColors(
                                "es.state_tree.editor.undo.clear_children",
                                () -> host.document().data().colors.clear()));
                empty.setId("es_st_empty_colors");
                StateTreeDetailsPanel.addCategoryButton(colors, add);
                StateTreeDetailsPanel.addCategoryButton(colors, empty);
            }
            for (StateTreeEditorColor color : host.document().data().colors) {
                colors.addConfigurators(colorRow(color.id));
            }
            theme.addConfigurators(colors);
            return theme;
        }

        private void editColors(String undoKey, Runnable mutation) {
            host.edit(undoKey, mutation);
            rebuildRequested = true;
        }

        @Nullable
        private StateTreeEditorColor color(UUID id) {
            for (StateTreeEditorColor color : host.document().data().colors) {
                if (color.id.equals(id)) {
                    return color;
                }
            }
            return null;
        }

        /** Unreal's colour row ({@code StateTreeEditorColorDetails.cpp:76-118}): swatch, name, the element's menu. */
        private Configurator colorRow(UUID id) {
            Configurator row = new Configurator();
            row.setId("es_st_color_" + id);
            row.inlineContainer.layout(l -> {
                l.flexDirection(dev.vfyjxf.taffy.style.FlexDirection.ROW);
                l.alignItems(dev.vfyjxf.taffy.style.AlignItems.CENTER);
                l.gapAll(3);
            });
            Object source = new Object();
            ColorConfigurator swatch = new ColorConfigurator(
                    "",
                    () -> {
                        StateTreeEditorColor color = color(id);
                        return 0xFF000000 | (color == null ? StateTreeEditorColor.DEFAULT_RGB : color.rgb);
                    },
                    argb -> host.edit("es.state_tree.editor.undo.set_color_property", source, () -> {
                        StateTreeEditorColor color = color(id);
                        if (color != null) {
                            color.rgb = argb & 0xFFFFFF;
                        }
                    }),
                    0xFF000000 | StateTreeEditorOps.NEW_COLOR_RGB,
                    true);
            // Unreal's picker for a theme colour has no alpha (bUseAlpha = false)
            swatch.colorSelector.alphaSlider.setDisplay(false);
            swatch.layout(l -> l.width(24));
            Object nameSource = new Object();
            TextField name = StateTreeDetailsPanel.commitTextField(
                    () -> {
                        StateTreeEditorColor color = color(id);
                        return color == null ? "" : color.name;
                    },
                    typed -> host.edit("es.state_tree.editor.undo.set_property", nameSource, () -> {
                        StateTreeEditorColor color = color(id);
                        if (color != null) {
                            color.name = typed;
                        }
                    }));
            name.setId("es_st_color_name_" + id);
            row.addInlineChild(swatch);
            row.addInlineChild(name);
            if (host.document().writable) {
                // the item menu's glyph, as a node's and a transition's
                Button menu =
                        StateTreeDetailsPanel.headerButton("⋯", "es.state_tree.editor.asset.element_actions", e -> {
                            Editor editor = host.getEditor();
                            if (editor != null) {
                                var items = TreeBuilder.Menu.start();
                                items.leaf(
                                        Icons.DELETE,
                                        "es.state_tree.editor.menu.delete",
                                        () -> editColors("es.state_tree.editor.undo.delete_child", () -> host.document()
                                                .data()
                                                .colors
                                                .removeIf(c -> c.id.equals(id))));
                                editor.openMenu(e.x, e.y, items);
                            }
                        });
                menu.setId("es_st_color_menu_" + id);
                row.addInlineChild(menu);
            } else {
                row.inlineContainer.setActive(false);
            }
            return row;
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
            // the name as wide as it is (no more than half the row), the pill after it, the type at the end as the
            // ABP's
            // variable list — each clipped, rolling on hover
            Label name = StateTreeWidgets.cappedShare(new Label(), 50);
            name.setText(Component.literal(desc.name()));
            name.textStyle(style -> style.textAlignVertical(Vertical.CENTER));
            Label pill = StateTreeWidgets.pill(
                    StateTreeProperty.Usage.CONTEXT,
                    Component.translatable("es.state_tree.editor.pill.context"),
                    Component.translatable("es.state_tree.editor.pill.context.tips"));
            Label type = StateTreeWidgets.typeAtEnd(
                    Component.literal(desc.type().getSimpleName()), false, StateTreeWidgets.TYPE_SHARE_BESIDE_WORDS);
            type.setId("es_st_context_type_" + desc.name());
            row.inlineContainer.layout(l -> {
                l.flexDirection(dev.vfyjxf.taffy.style.FlexDirection.ROW);
                l.alignItems(dev.vfyjxf.taffy.style.AlignItems.CENTER);
                l.gapAll(3);
            });
            row.addInlineChild(name);
            row.addInlineChild(pill);
            row.addInlineChild(StateTreeWidgets.spacer());
            row.addInlineChild(type);
            return row;
        }
    }
}
