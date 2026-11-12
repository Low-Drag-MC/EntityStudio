package com.lowdragmc.entitystudio.gui.editor.statetree;

import com.lowdragmc.entitystudio.core.statetree.PropertyBindingPath;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorColor;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorData;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorNode;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorOps;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorState;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorStructs;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorTransition;
import com.lowdragmc.entitystudio.core.statetree.StateTreePropertyBag;
import com.lowdragmc.entitystudio.core.statetree.StateTreeSchema;
import com.lowdragmc.entitystudio.core.statetree.StateTreeStateLink;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.SelectionBehavior;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.StateType;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.TasksCompletion;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.TransitionPriority;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.TransitionTrigger;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.gui.editor.configurator.GameplayTagConfigurator;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.configurator.ui.BooleanConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.NumberConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.SelectorConfigurator;
import com.lowdragmc.lowdraglib2.editor.ui.Editor;
import com.lowdragmc.lowdraglib2.gui.ColorPattern;
import com.lowdragmc.lowdraglib2.gui.texture.Icons;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.data.Horizontal;
import com.lowdragmc.lowdraglib2.gui.ui.data.TextWrap;
import com.lowdragmc.lowdraglib2.gui.ui.data.Vertical;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Inspector;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.elements.TextField;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvent;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.gui.util.TreeBuilder;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.function.Function;
import java.util.function.IntSupplier;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

/**
 * <b>Details of the selected states</b> — Unreal's {@code FStateTreeStateDetails} ({@code ue-editor.md} §4–§5): the State,
 * Parameters, Enter Conditions, Selection Utility (when the parent chooses by utility), Tasks and Transitions categories.
 * What the schema forbids is not offered; a row that depends on another appears and goes with it.
 *
 * <p>Several states selected: their State rows, set on all of them (Unreal's Details edits several objects at once; here only
 * the simple rows do).
 */
final class StateTreeDetailsPanel extends UIElement {

    private final StateTreeEditorView host;
    private final Inspector inspector = new Inspector();
    /** A node, a transition or a property brought into view and lit. */
    private final StateTreeFocus focus = new StateTreeFocus(inspector);

    private final StateTreeNodeEditor nodes;
    private final StateTreeTransitionActions transitions;
    private final StateTreeParametersEditor parameters;
    private boolean rebuildRequested = true;
    /** What it was last made for ({@link #items}). */
    private List<Object> builtItems = List.of();
    /** Display Nodes IDs as the panel was made. */
    private boolean builtIds;

    StateTreeDetailsPanel(StateTreeEditorView host) {
        this.host = host;
        this.nodes = new StateTreeNodeEditor(host, this, this::requestRebuild);
        this.transitions = new StateTreeTransitionActions(host, this::requestRebuild);
        this.parameters = new StateTreeParametersEditor(host, this, this::requestRebuild);
        layout(l -> {
            l.widthPercent(100);
            l.heightPercent(100);
        });
        inspector.layout(l -> {
            l.widthPercent(100);
            l.heightPercent(100);
        });
        addChild(inspector);
        host.document().onSelectionChanged(this::requestRebuild);
        host.document().onReloaded(this::requestRebuild);
        // nodes or transitions of the shown states added, removed or moved from elsewhere — a chip's menu, a drag —
        // make it
        // again, as Unreal's HandleOnStateNodesChanged does (StateTreeEditorMode.h:73-79); a value typed in a row does
        // not
        host.document().onChanged(() -> {
            if (!items().equals(builtItems)) {
                requestRebuild();
            }
        });
        addEventListener(UIEvents.TICK, e -> {
            // Display Nodes IDs adds rows: made again when it is switched (Unreal's need the next re-customize)
            if (builtIds != StateTreeEditorSettings.displayIds()) {
                rebuildRequested = true;
            }
            if (rebuildRequested) {
                rebuildRequested = false;
                rebuild();
            }
            focus.tick(rebuildRequested);
        });
    }

    void requestRebuild() {
        rebuildRequested = true;
    }

    /** Unreal's {@code HandleModelBringNodeToFocus} ({@code StateTreeEditorMode.cpp}) for a node or transition shown here. */
    void focus(UUID id) {
        focus.request(root -> {
            UIElement group = StateTreeFocus.find(root, "es_st_node_" + id);
            return group != null ? group : StateTreeFocus.find(root, "es_st_transition_" + id);
        });
    }

    /**
     * Unreal's {@code HandleModelBringBindingPathToFocus} ({@code StateTreeEditorMode.cpp:544-973}) in a selected state's
     * Details: the row {@link StateTreeFocus#rowFor} finds.
     */
    void focusPath(PropertyBindingPath path, @Nullable String fallbackId) {
        focus.request(root -> StateTreeFocus.rowFor(root, path, fallbackId));
    }

    void clearLight() {
        focus.clearLight();
    }

    /**
     * What the panel was built for, to tell when it must be made again: the schema, the theme colours (the Color row lists
     * them — Unreal's {@code OnVisualThemeChanged}), and each shown state's type, what it links, its parameters' layout and
     * overrides — a linked state's follow what it links, as Unreal's rows are made again when the bag's struct changes
     * ({@code InstancedStructDetails.cpp:459-468}) — and the ids of its nodes and transitions, list by list.
     */
    private List<Object> items() {
        List<Object> out = new ArrayList<>(StateTreeAssetDetailsPanel.schemaShape(data().schema));
        for (StateTreeEditorColor color : data().colors) {
            out.add(color.id);
            out.add(color.name);
        }
        for (StateTreeEditorState state : host.document().selectedStates()) {
            out.add(state.id);
            out.add(state.type);
            out.add(state.linkedSubtree.id);
            out.add(state.linkedAsset);
            for (StateTreePropertyBag.Entry entry : state.parameters.entries()) {
                out.add(entry.id());
                out.add(entry.name());
                out.add(entry.type());
            }
            out.addAll(state.parameterOverrides);
            out.add(StateTreeStateNode.ROOT);
            for (List<StateTreeEditorNode<?>> list :
                    List.of(state.enterConditions, state.considerations, state.tasks)) {
                addIds(out, list);
            }
            out.add(state.singleTask == null ? null : state.singleTask.id);
            for (StateTreeEditorTransition transition : state.transitions) {
                out.add(transition.id);
                addIds(out, transition.conditions);
            }
            out.add(StateTreeStateNode.ROOT);
        }
        return out;
    }

    private static void addIds(List<Object> out, List<StateTreeEditorNode<?>> nodes) {
        for (StateTreeEditorNode<?> node : nodes) {
            out.add(node == null ? null : node.id);
        }
        out.add(StateTreeStateNode.ROOT);
    }

    private void rebuild() {
        builtItems = items();
        builtIds = StateTreeEditorSettings.displayIds();
        List<StateTreeEditorState> states = host.document().selectedStates();
        if (states.isEmpty()) {
            inspector.clear();
            return;
        }
        List<UUID> ids = states.stream().map(s -> s.id).toList();
        // a row LDLib2 built from a node's fields writes the field itself: recorded as it happens, a run of it one step
        inspector.inspect(new Details(ids), host::recordRowChange, () -> {});
    }

    private StateTreeDocument document() {
        return host.document();
    }

    private StateTreeEditorData data() {
        return host.document().data();
    }

    /** What the panel shows, built for the selection as it is now; rows look their states up by id every time. */
    private final class Details implements IConfigurable {
        private final List<UUID> ids;

        Details(List<UUID> ids) {
            this.ids = ids;
        }

        @Nullable
        private StateTreeEditorState first() {
            return data().findState(ids.getFirst());
        }

        private List<StateTreeEditorState> all() {
            List<StateTreeEditorState> out = new ArrayList<>();
            for (UUID id : ids) {
                StateTreeEditorState state = data().findState(id);
                if (state != null) {
                    out.add(state);
                }
            }
            return out;
        }

        /** A row's setter: each change one undo step — a run of them on this row one step (its own source). */
        private <T> java.util.function.Consumer<T> setAll(String undoKey, BiConsumer<StateTreeEditorState, T> setter) {
            Object row = new Object();
            return value -> host.edit(undoKey, row, () -> {
                for (StateTreeEditorState state : all()) {
                    setter.accept(state, value);
                }
            });
        }

        private <T> java.util.function.Supplier<T> get(Function<StateTreeEditorState, T> getter, T fallback) {
            return () -> {
                StateTreeEditorState state = first();
                return state == null ? fallback : getter.apply(state);
            };
        }

        @Override
        public void buildConfigurator(ConfiguratorGroup father) {
            StateTreeEditorState state = first();
            if (state == null) {
                return;
            }
            // a tree with no schema — its type is missing — forbids nothing here; it does not compile until it has one
            StateTreeSchema schema = data().schema != null ? data().schema : StateTreeSchema.DEFAULT;
            boolean single = ids.size() == 1;
            father.addConfigurators(stateCategory(state, schema, single));
            if (!single) {
                capCategories(father);
                Configurator many = new Configurator("es.state_tree.editor.details.multiple");
                // a sentence, not a row's name: it wraps in the pane
                StateTreeWidgets.wrap(many.label);
                father.addConfigurators(many);
                return;
            }
            father.addConfigurators(parametersCategory(state.id));
            if (schema.allowEnterConditions()) {
                father.addConfigurators(enterConditionsCategory(state.id));
            }
            if (schema.allowUtilityConsiderations()
                    && state.parent() != null
                    && (state.parent().selectionBehavior == SelectionBehavior.TRY_SELECT_CHILDREN_WITH_HIGHEST_UTILITY
                            || state.parent().selectionBehavior
                                    == SelectionBehavior.TRY_SELECT_CHILDREN_AT_RANDOM_WEIGHTED_BY_UTILITY)) {
                father.addConfigurators(utilityCategory(state.id));
            }
            if (state.type == StateType.STATE || state.type == StateType.SUBTREE) {
                father.addConfigurators(tasksCategory(schema, state.id));
            }
            father.addConfigurators(transitionsCategory(state));
            capCategories(father);
        }

        /** Every row's name in the categories at most its share of the row ({@link StateTreeWidgets#capLabels}). */
        private static void capCategories(ConfiguratorGroup father) {
            for (Configurator category : father.getConfigurators()) {
                if (category instanceof ConfiguratorGroup group) {
                    StateTreeWidgets.capLabels(group);
                }
            }
        }

        // ---- State ----

        private ConfiguratorGroup stateCategory(StateTreeEditorState state, StateTreeSchema schema, boolean single) {
            ConfiguratorGroup group = new ConfiguratorGroup("es.state_tree.editor.details.state", false);
            if (single) {
                group.addConfigurators(commitTextRow(
                        "es.state_tree.editor.details.name",
                        () -> {
                            StateTreeEditorState s = first();
                            return s == null ? "" : s.name;
                        },
                        name -> {
                            if (!name.isEmpty()) {
                                setAll(
                                                "es.state_tree.editor.undo.rename",
                                                (StateTreeEditorState s, String v) -> s.name = v)
                                        .accept(name);
                            }
                        }));
            }
            group.addConfigurators(new GameplayTagConfigurator(
                    "es.state_tree.editor.details.tag",
                    get(s -> s.tag.isValid() ? s.tag.name() : "", ""),
                    setAll("es.state_tree.editor.undo.set_property", (StateTreeEditorState s, String v) -> {
                        GameplayTag tag = v == null || v.isEmpty() ? null : GameplayTag.tryOf(v);
                        s.tag = tag == null ? GameplayTag.NONE : tag;
                    }),
                    true));
            List<UUID> colorIds = data().colors.stream().map(c -> c.id).toList();
            group.addConfigurators(new SelectorConfigurator<>(
                    "es.state_tree.editor.details.color",
                    get(s -> s.colorRef, StateTreeEditorColor.DEFAULT_ID),
                    setAll(
                            "es.state_tree.editor.undo.set_property",
                            (StateTreeEditorState s, UUID v) -> s.colorRef = v),
                    StateTreeEditorColor.DEFAULT_ID,
                    true,
                    colorIds,
                    this::colorName));
            if (schema.isScheduledTickAllowed()) {
                group.addConfigurators(new BooleanConfigurator(
                        "es.state_tree.editor.details.has_custom_tick_rate",
                        get(s -> s.hasCustomTickRate, false),
                        setAll(
                                "es.state_tree.editor.undo.set_property",
                                (StateTreeEditorState s, Boolean v) -> s.hasCustomTickRate = v),
                        false,
                        true));
                NumberConfigurator rate = new NumberConfigurator(
                        "es.state_tree.editor.details.custom_tick_rate",
                        get(s -> s.customTickRate, 0f),
                        setAll(
                                "es.state_tree.editor.undo.set_property",
                                (StateTreeEditorState s, Number v) -> s.customTickRate = Math.max(0f, v.floatValue())),
                        0f,
                        true);
                rate.setRange(0f, Float.MAX_VALUE);
                rate.setTips("es.state_tree.editor.details.custom_tick_rate.tips");
                group.addConfigurators(rate);
            }
            group.addConfigurators(commitTextRow(
                    "es.state_tree.editor.details.description",
                    get(s -> s.description, ""),
                    setAll(
                            "es.state_tree.editor.undo.set_property",
                            (StateTreeEditorState s, String v) -> s.description = v)));
            List<StateType> types = Arrays.stream(StateType.values())
                    .filter(schema::isStateTypeAllowed)
                    .toList();
            group.addConfigurators(new SelectorConfigurator<>(
                    "es.state_tree.editor.details.type",
                    get(s -> s.type, StateType.STATE),
                    value -> {
                        setAll(
                                        "es.state_tree.editor.undo.set_property",
                                        (StateTreeEditorState s, StateType v) ->
                                                StateTreeEditorOps.setType(data(), s, v))
                                .accept(value);
                        requestRebuild();
                    },
                    StateType.STATE,
                    true,
                    types,
                    StateTreeTexts::enumKey));
            if (state.type == StateType.STATE || state.type == StateType.SUBTREE) {
                List<SelectionBehavior> behaviors = Arrays.stream(SelectionBehavior.values())
                        .filter(schema::isStateSelectionAllowed)
                        .toList();
                group.addConfigurators(new SelectorConfigurator<>(
                        "es.state_tree.editor.details.selection_behavior",
                        get(s -> s.selectionBehavior, SelectionBehavior.TRY_SELECT_CHILDREN_IN_ORDER),
                        setAll(
                                "es.state_tree.editor.undo.set_property",
                                (StateTreeEditorState s, SelectionBehavior v) -> s.selectionBehavior = v),
                        SelectionBehavior.TRY_SELECT_CHILDREN_IN_ORDER,
                        true,
                        behaviors,
                        StateTreeTexts::enumKey));
            } else if (state.type == StateType.LINKED && single) {
                // Unreal's "Set {0}" (StateTreeStateLinkDetails.cpp:243)
                group.addConfigurators(linkRow(
                        "es.state_tree.editor.details.linked_subtree",
                        true,
                        () -> {
                            StateTreeEditorState s = first();
                            return s == null ? new StateTreeStateLink() : s.linkedSubtree;
                        },
                        link -> setAll(
                                        "es.state_tree.editor.undo.set_linked_subtree",
                                        (StateTreeEditorState s, StateTreeStateLink v) ->
                                                StateTreeEditorOps.setLinkedState(data(), s, v))
                                .accept(link)));
            } else if (state.type == StateType.LINKED_ASSET
                    && all().stream().allMatch(s -> s.type == StateType.LINKED_ASSET)) {
                // several Linked Asset states picked: one row, the first's tree shown, a tree set on every one of them
                // —
                // as Unreal's details show a property its objects share
                StateTreeLinkedAssetRow asset = new StateTreeLinkedAssetRow(
                        host,
                        get(s -> s.linkedAsset == null ? "" : s.linkedAsset, ""),
                        setAll(
                                "es.state_tree.editor.undo.set_property",
                                (StateTreeEditorState s, String v) -> StateTreeEditorOps.setLinkedStateAsset(
                                        data(), s, v == null || v.isEmpty() ? null : v)));
                asset.setId("es_st_linked_asset");
                if (!document().writable) {
                    asset.readOnly();
                }
                group.addConfigurators(asset);
                if (single) {
                    group.addConfigurators(overrideDisabledWarning(state.id, asset));
                }
            }
            if (single && StateTreeEditorSettings.displayIds()) {
                // Display Nodes IDs: the state's id, last in State (StateTreeStateDetails.cpp:117-121)
                group.addConfigurators(idRow(state.id));
            }
            return group;
        }

        /**
         * Unreal's warning under the Linked Asset row ({@code StateTreeStateDetails.cpp:274-285, 513-537}): the state's tree
         * will not be swapped by a tag's override at runtime, a binding touching its parameters
         * ({@link StateTreeEditorStructs#linkedAssetOverrideDisabled}) — shown while it is so; kept up to date from
         * {@code tickOn}'s tick, as a row not shown is not ticked.
         */
        private Configurator overrideDisabledWarning(UUID stateId, Configurator tickOn) {
            Configurator row = new Configurator();
            row.setId("es_st_linked_asset_warning");
            Label text = new Label();
            text.setText(Component.literal("⚠ ")
                    .append(Component.translatable("es.state_tree.editor.details.linked_asset_override_disabled")));
            text.textStyle(style -> style.textColor(StateTreeParametersEditor.WARNING_COLOR)
                    .textWrap(TextWrap.WRAP)
                    .adaptiveWidth(false)
                    .adaptiveHeight(true));
            text.layout(l -> l.flex(1));
            row.addInlineChild(text);
            int[] shownVersion = {Integer.MIN_VALUE};
            Runnable show = () -> {
                if (shownVersion[0] == document().version()) {
                    return;
                }
                shownVersion[0] = document().version();
                StateTreeEditorState s = data().findState(stateId);
                row.setDisplay(s != null && StateTreeEditorStructs.linkedAssetOverrideDisabled(data(), s));
            };
            show.run();
            tickOn.addEventListener(UIEvents.TICK, e -> show.run());
            return row;
        }

        private String colorName(UUID id) {
            for (StateTreeEditorColor color : data().colors) {
                if (color.id.equals(id)) {
                    return color.name;
                }
            }
            return StateTreeEditorColor.DEFAULT_NAME;
        }

        // ---- Parameters ----

        /**
         * Unreal's Parameters ({@code StateTreeStateDetails.cpp:287-369}): "+" and the empty button on the header — not for a
         * linked state's, whose layout is what it links ({@code :331-354}) — a row per parameter, then Copy Parameter Bindings
         * On Tick.
         */
        private ConfiguratorGroup parametersCategory(UUID stateId) {
            ConfiguratorGroup group = new ConfiguratorGroup("es.state_tree.editor.details.parameters", false);
            group.setId("es_st_category_state_parameters");
            countTitle(group, "state_parameters", StateTreeEditorSettings.PARAMETER, () -> {
                StateTreeEditorState s = data().findState(stateId);
                return s == null ? 0 : s.parameters.size();
            });
            StateTreeParametersEditor.BagRef bag = StateTreeParametersEditor.BagRef.of(stateId);
            if (!parameters.isFixedLayout(bag)) {
                parameters.addHeaderButtons(group, bag);
            }
            parameters.addRows(group, bag);
            BooleanConfigurator copyOnTick = new BooleanConfigurator(
                    "es.state_tree.editor.details.copy_parameter_bindings_on_tick",
                    get(s -> s.copyParameterBindingsOnTick, false),
                    setAll(
                            "es.state_tree.editor.undo.set_property",
                            (StateTreeEditorState s, Boolean v) -> s.copyParameterBindingsOnTick = v),
                    false,
                    true);
            copyOnTick.setTips("es.state_tree.editor.details.copy_parameter_bindings_on_tick.tips");
            group.addConfigurators(copyOnTick);
            return group;
        }

        // ---- Enter Conditions, Selection Utility, Tasks ----

        /** Unreal's Enter Conditions ({@code StateTreeStateDetails.cpp:371-401}): the conditions, the event, the check. */
        private ConfiguratorGroup enterConditionsCategory(UUID stateId) {
            ConfiguratorGroup group = new ConfiguratorGroup("es.state_tree.editor.details.enter_conditions", false);
            countTitle(group, "enter_conditions", StateTreeEditorSettings.CONDITION, () -> {
                StateTreeEditorState s = data().findState(stateId);
                return s == null ? 0 : s.enterConditions.size();
            });
            StateTreeNodeEditor.ListRef conditions =
                    StateTreeNodeEditor.ListRef.of(StateTreeNodeEditor.ListRef.Where.ENTER_CONDITIONS, stateId);
            nodes.addListButtons(group, conditions, true);
            nodes.addNodes(group, conditions);
            group.addConfigurators(new BooleanConfigurator(
                    "es.state_tree.editor.details.required_event",
                    get(s -> s.hasRequiredEventToEnter, false),
                    value -> {
                        setAll(
                                        "es.state_tree.editor.undo.set_property",
                                        (StateTreeEditorState s, Boolean v) -> s.hasRequiredEventToEnter = v)
                                .accept(value);
                        requestRebuild();
                    },
                    false,
                    true));
            StateTreeEditorState state = first();
            if (state != null && state.hasRequiredEventToEnter) {
                group.addConfigurators(new GameplayTagConfigurator(
                        "es.state_tree.editor.details.event_tag",
                        get(s -> s.requiredEventToEnter.tag.isValid() ? s.requiredEventToEnter.tag.name() : "", ""),
                        setAll("es.state_tree.editor.undo.set_property", (StateTreeEditorState s, String v) -> {
                            GameplayTag tag = v == null || v.isEmpty() ? null : GameplayTag.tryOf(v);
                            s.requiredEventToEnter.tag = tag == null ? GameplayTag.NONE : tag;
                        }),
                        true));
                // a new payload makes the panel again (StateTreeEventDescDetails.cpp:234-237): its fields are rows
                group.addConfigurators(StateTreePayloadRows.payloadRow(
                        ownerElement(),
                        document().writable,
                        get(s -> s.requiredEventToEnter.payloadStruct, null),
                        payload -> {
                            setAll(
                                            "es.state_tree.editor.undo.set_property",
                                            (StateTreeEditorState s, Class<?> v) ->
                                                    s.requiredEventToEnter.payloadStruct = v)
                                    .accept(payload);
                            requestRebuild();
                        },
                        "state"));
                group.addConfigurators(new BooleanConfigurator(
                        "es.state_tree.editor.details.consume_event",
                        get(s -> s.requiredEventToEnter.consumeEventOnSelect, true),
                        setAll(
                                "es.state_tree.editor.undo.set_property",
                                (StateTreeEditorState s, Boolean v) -> s.requiredEventToEnter.consumeEventOnSelect = v),
                        true,
                        true));
            }
            group.addConfigurators(new BooleanConfigurator(
                    "es.state_tree.editor.details.check_prerequisites",
                    get(s -> s.checkPrerequisitesWhenActivatingChildDirectly, true),
                    setAll(
                            "es.state_tree.editor.undo.set_property",
                            (StateTreeEditorState s, Boolean v) -> s.checkPrerequisitesWhenActivatingChildDirectly = v),
                    true,
                    true));
            return group;
        }

        /** Unreal's Selection Utility ({@code StateTreeStateDetails.cpp:403-433}): the considerations, then Weight. */
        private ConfiguratorGroup utilityCategory(UUID stateId) {
            ConfiguratorGroup group = new ConfiguratorGroup("es.state_tree.editor.details.selection_utility", false);
            countTitle(group, "selection_utility", StateTreeEditorSettings.UTILITY, () -> {
                StateTreeEditorState s = data().findState(stateId);
                return s == null ? 0 : s.considerations.size();
            });
            StateTreeNodeEditor.ListRef considerations =
                    StateTreeNodeEditor.ListRef.of(StateTreeNodeEditor.ListRef.Where.CONSIDERATIONS, stateId);
            nodes.addListButtons(group, considerations, true);
            nodes.addNodes(group, considerations);
            NumberConfigurator weight = new NumberConfigurator(
                    "es.state_tree.editor.details.weight",
                    get(s -> s.weight, 1f),
                    setAll(
                            "es.state_tree.editor.undo.set_property",
                            (StateTreeEditorState s, Number v) -> s.weight = Math.max(0f, v.floatValue())),
                    1f,
                    true);
            weight.setRange(0f, Float.MAX_VALUE);
            group.addConfigurators(weight);
            return group;
        }

        /** Unreal's Tasks ({@code StateTreeStateDetails.cpp:435-475}): how they complete the state, then the tasks. */
        private ConfiguratorGroup tasksCategory(StateTreeSchema schema, UUID stateId) {
            ConfiguratorGroup group = new ConfiguratorGroup("es.state_tree.editor.details.tasks", false);
            if (schema.allowMultipleTasks()) {
                // Unreal's single-task "Task" category has no count (StateTreeStateDetails.cpp:436-449)
                countTitle(group, "tasks", StateTreeEditorSettings.TASK, () -> {
                    StateTreeEditorState s = data().findState(stateId);
                    return s == null ? 0 : s.tasks.size();
                });
            }
            StateTreeNodeEditor.ListRef tasks =
                    StateTreeNodeEditor.ListRef.of(StateTreeNodeEditor.ListRef.Where.TASKS, stateId);
            nodes.addListButtons(group, tasks, true);
            if (schema.allowTasksCompletion()) {
                group.addConfigurators(new SelectorConfigurator<>(
                        "es.state_tree.editor.details.tasks_completion",
                        get(s -> s.tasksCompletion, TasksCompletion.ANY),
                        setAll(
                                "es.state_tree.editor.undo.set_property",
                                (StateTreeEditorState s, TasksCompletion v) -> s.tasksCompletion = v),
                        TasksCompletion.ANY,
                        true,
                        List.of(TasksCompletion.values()),
                        StateTreeTexts::enumKey));
            }
            nodes.addNodes(group, tasks);
            return group;
        }

        // ---- Transitions ----

        private ConfiguratorGroup transitionsCategory(StateTreeEditorState state) {
            ConfiguratorGroup group = new ConfiguratorGroup("es.state_tree.editor.details.transitions", false);
            UUID stateId = state.id;
            countTitle(group, "transitions", StateTreeEditorSettings.TRANSITION, () -> {
                StateTreeEditorState s = data().findState(stateId);
                return s == null ? 0 : s.transitions.size();
            });
            if (document().writable) {
                Button add = headerButton("+", "es.state_tree.editor.details.add_transition", e -> {
                    host.edit("es.state_tree.editor.undo.add_transition", () -> {
                        StateTreeEditorState s = data().findState(stateId);
                        if (s != null) {
                            StateTreeEditorOps.addTransition(s);
                        }
                    });
                    requestRebuild();
                });
                add.setId("es_st_add_transition");
                Button clear = headerButton("✕", "es.state_tree.editor.details.delete_all_transitions", e -> {
                    host.edit("es.state_tree.editor.undo.delete_all_transitions", () -> {
                        StateTreeEditorState s = data().findState(stateId);
                        if (s != null) {
                            s.transitions.clear();
                        }
                    });
                    requestRebuild();
                });
                addCategoryButton(group, add);
                addCategoryButton(group, clear);
            }
            for (StateTreeEditorTransition transition : state.transitions) {
                group.addConfigurators(transitionGroup(stateId, transition.id));
            }
            return group;
        }

        @Nullable
        private StateTreeEditorTransition transition(UUID stateId, UUID transitionId) {
            StateTreeEditorState state = data().findState(stateId);
            return state == null ? null : state.findTransition(transitionId);
        }

        private <T> java.util.function.Consumer<T> setTransition(
                UUID stateId, UUID id, BiConsumer<StateTreeEditorTransition, T> setter) {
            Object row = new Object();
            return value -> host.edit("es.state_tree.editor.undo.set_property", row, () -> {
                StateTreeEditorTransition transition = transition(stateId, id);
                if (transition != null) {
                    setter.accept(transition, value);
                }
            });
        }

        private <T> java.util.function.Supplier<T> getTransition(
                UUID stateId, UUID id, Function<StateTreeEditorTransition, T> getter, T fallback) {
            return () -> {
                StateTreeEditorTransition transition = transition(stateId, id);
                return transition == null ? fallback : getter.apply(transition);
            };
        }

        /**
         * One transition — Unreal's {@code FStateTreeTransitionDetails} ({@code ue-editor.md} §5): its header the sentence it
         * reads as, its menu ({@link StateTreeTransitionActions}, then Enabled), its rows trigger, event, target, then priority
         * and delay for a trigger that is not a completion.
         */
        private ConfiguratorGroup transitionGroup(UUID stateId, UUID id) {
            StateTreeEditorTransition current = transition(stateId, id);
            ConfiguratorGroup group = StateTreeNodeEditor.foldKey(new ConfiguratorGroup("", false), id);
            group.setId("es_st_transition_" + id);
            Label summary = new Label();
            summary.setText(current == null ? Component.empty() : StateTreeTexts.transition(data(), current, true));
            // the sentence takes what the header has left and rolls on hover, so the menu stays on the header — in the
            // header's colours (ore's header line is light), muted while the transition is off
            StateTreeWidgets.fit(summary);
            summary.textStyle(style -> style.textAlignVertical(Vertical.CENTER));
            summary.layout(l -> l.height(14));
            boolean[] on = {current != null && current.transitionEnabled};
            summary.addClass(on[0] ? StateTreeWidgets.HEADER_TEXT : StateTreeWidgets.HEADER_MUTED);
            summary.addEventListener(UIEvents.TICK, e -> {
                StateTreeEditorTransition t = transition(stateId, id);
                if (t != null) {
                    summary.setText(StateTreeTexts.transition(data(), t, true));
                    if (t.transitionEnabled != on[0]) {
                        on[0] = t.transitionEnabled;
                        summary.removeClass(on[0] ? StateTreeWidgets.HEADER_MUTED : StateTreeWidgets.HEADER_TEXT);
                        summary.addClass(on[0] ? StateTreeWidgets.HEADER_TEXT : StateTreeWidgets.HEADER_MUTED);
                    }
                }
            });
            // the group has no title of its own: the sentence fills the header from the left
            group.addInlineChild(summary);
            Button menu = headerButton(
                    "⋯", "es.state_tree.editor.details.item_actions", e -> openTransitionMenu(e, stateId, id));
            menu.setId("es_st_transition_menu_" + id);
            addToHeader(group, menu);

            if (StateTreeEditorSettings.displayIds()) {
                // Display Nodes IDs: the transition's id, its first row (StateTreeTransitionDetails.cpp:314-317)
                group.addConfigurators(idRow(id));
            }
            group.addConfigurators(new SelectorConfigurator<>(
                    "es.state_tree.editor.details.trigger",
                    getTransition(stateId, id, t -> t.trigger, TransitionTrigger.ON_STATE_COMPLETED),
                    value -> {
                        setTransition(
                                        stateId,
                                        id,
                                        (StateTreeEditorTransition t, Integer v) -> StateTreeEditorOps.setTrigger(t, v))
                                .accept(value);
                        requestRebuild();
                    },
                    TransitionTrigger.ON_STATE_COMPLETED,
                    true,
                    List.of(
                            TransitionTrigger.ON_STATE_COMPLETED,
                            TransitionTrigger.ON_STATE_SUCCEEDED,
                            TransitionTrigger.ON_STATE_FAILED,
                            TransitionTrigger.ON_TICK,
                            TransitionTrigger.ON_EVENT),
                    StateTreeTexts::triggerKey));
            if (current != null && current.trigger == TransitionTrigger.ON_EVENT) {
                group.addConfigurators(new GameplayTagConfigurator(
                        "es.state_tree.editor.details.event_tag",
                        getTransition(
                                stateId, id, t -> t.requiredEvent.tag.isValid() ? t.requiredEvent.tag.name() : "", ""),
                        setTransition(stateId, id, (StateTreeEditorTransition t, String v) -> {
                            GameplayTag tag = v == null || v.isEmpty() ? null : GameplayTag.tryOf(v);
                            t.requiredEvent.tag = tag == null ? GameplayTag.NONE : tag;
                        }),
                        true));
                group.addConfigurators(StateTreePayloadRows.payloadRow(
                        ownerElement(),
                        document().writable,
                        getTransition(stateId, id, t -> t.requiredEvent.payloadStruct, null),
                        payload -> {
                            setTransition(
                                            stateId,
                                            id,
                                            (StateTreeEditorTransition t, Class<?> v) ->
                                                    t.requiredEvent.payloadStruct = v)
                                    .accept(payload);
                            requestRebuild();
                        },
                        "transition_" + id));
                group.addConfigurators(new BooleanConfigurator(
                        "es.state_tree.editor.details.consume_event",
                        getTransition(stateId, id, t -> t.requiredEvent.consumeEventOnSelect, true),
                        setTransition(
                                stateId,
                                id,
                                (StateTreeEditorTransition t, Boolean v) -> t.requiredEvent.consumeEventOnSelect = v),
                        true,
                        true));
            }
            group.addConfigurators(linkRow(
                    "es.state_tree.editor.details.transition_to",
                    false,
                    () -> {
                        StateTreeEditorTransition t = transition(stateId, id);
                        return t == null ? new StateTreeStateLink() : t.state;
                    },
                    link -> {
                        host.edit("es.state_tree.editor.undo.set_transition_to", () -> {
                            StateTreeEditorTransition t = transition(stateId, id);
                            if (t != null) {
                                t.state = link;
                            }
                        });
                    }));
            if (current != null && (current.trigger & TransitionTrigger.ON_STATE_COMPLETED) == 0) {
                List<TransitionPriority> priorities = Arrays.stream(TransitionPriority.values())
                        .filter(p -> p != TransitionPriority.NONE)
                        .toList();
                group.addConfigurators(new SelectorConfigurator<>(
                        "es.state_tree.editor.details.priority",
                        getTransition(stateId, id, t -> t.priority, TransitionPriority.NORMAL),
                        setTransition(
                                stateId, id, (StateTreeEditorTransition t, TransitionPriority v) -> t.priority = v),
                        TransitionPriority.NORMAL,
                        true,
                        priorities,
                        StateTreeTexts::enumKey));
                group.addConfigurators(new BooleanConfigurator(
                        "es.state_tree.editor.details.delay_transition",
                        getTransition(stateId, id, t -> t.delayTransition, false),
                        value -> {
                            setTransition(
                                            stateId,
                                            id,
                                            (StateTreeEditorTransition t, Boolean v) -> t.delayTransition = v)
                                    .accept(value);
                            requestRebuild();
                        },
                        false,
                        true));
                if (current.delayTransition) {
                    NumberConfigurator duration = new NumberConfigurator(
                            "es.state_tree.editor.details.delay_duration",
                            getTransition(stateId, id, t -> t.delayDuration, 0f),
                            setTransition(
                                    stateId,
                                    id,
                                    (StateTreeEditorTransition t, Number v) ->
                                            t.delayDuration = Math.clamp(v.floatValue(), 0f, 25f)),
                            0f,
                            true);
                    duration.setRange(0f, 25f);
                    NumberConfigurator variance = new NumberConfigurator(
                            "es.state_tree.editor.details.delay_variance",
                            getTransition(stateId, id, t -> t.delayRandomVariance, 0f),
                            setTransition(
                                    stateId,
                                    id,
                                    (StateTreeEditorTransition t, Number v) ->
                                            t.delayRandomVariance = Math.clamp(v.floatValue(), 0f, 25f)),
                            0f,
                            true);
                    variance.setRange(0f, 25f);
                    group.addConfigurators(duration, variance);
                }
            }
            // Unreal's Conditions row: always open, its "+" the node picker (StateTreeTransitionDetails.cpp:378-415)
            ConfiguratorGroup conditions = new ConfiguratorGroup("es.state_tree.editor.details.conditions", false);
            conditions.setCanCollapse(false);
            StateTreeNodeEditor.ListRef conditionList = StateTreeNodeEditor.ListRef.transitionConditions(stateId, id);
            nodes.addListButtons(conditions, conditionList, false);
            nodes.addNodes(conditions, conditionList);
            group.addConfigurators(conditions);
            return group;
        }

        /** Unreal's transition menu ({@code StateTreeTransitionDetails.cpp:425-524}). */
        private void openTransitionMenu(UIEvent event, UUID stateId, UUID id) {
            Editor editor = host.getEditor();
            if (editor == null || !document().writable) {
                return;
            }
            StateTreeEditorTransition current = transition(stateId, id);
            var menu = TreeBuilder.Menu.start();
            transitions.addEditLeaves(menu, stateId, id);
            menu.crossLine();
            boolean enabled = current == null || current.transitionEnabled;
            menu.leaf(
                    enabled ? Icons.CHECKBOX_MARKED : Icons.CHECKBOX_BLANK,
                    "es.state_tree.editor.menu.transition_enabled",
                    () -> {
                        host.edit("es.state_tree.editor.undo.set_transition_enabled", () -> {
                            StateTreeEditorTransition t = transition(stateId, id);
                            if (t != null) {
                                t.transitionEnabled = !enabled;
                            }
                        });
                        requestRebuild();
                    });
            editor.openMenu(event.x, event.y, menu);
        }

        // ---- rows ----

        /** A target: the button reads where it goes — red when the state is gone — and opens the picker. */
        private Configurator linkRow(
                String nameKey,
                boolean subtreesOnly,
                java.util.function.Supplier<StateTreeStateLink> getter,
                java.util.function.Consumer<StateTreeStateLink> setter) {
            Configurator row = new Configurator(nameKey);
            // a state's name or a path: as wide as the row lets it, rolling on hover
            Button button = StateTreeWidgets.fit(new Button());
            button.setId("es_st_link_" + nameKey.substring(nameKey.lastIndexOf('.') + 1));
            Component[] shown = new Component[1];
            Runnable show = () -> {
                StateTreeStateLink link = getter.get();
                Component text = StateTreeTexts.target(data(), link);
                if (text.equals(shown[0])) {
                    return;
                }
                shown[0] = text;
                button.setText(text);
                button.style(style -> style.tooltips(
                        StateTreeTexts.isMissing(data(), link)
                                ? Component.translatable("es.state_tree.editor.details.state_missing")
                                : text));
            };
            show.run();
            button.addEventListener(UIEvents.TICK, e -> show.run());
            button.setOnClick(e -> {
                if (document().writable) {
                    StateTreeStatePicker.show(
                            this.ownerElement(), e.x, e.y, data(), subtreesOnly, getter.get(), setter);
                }
            });
            row.addInlineChild(button);
            return row;
        }

        private UIElement ownerElement() {
            return StateTreeDetailsPanel.this;
        }
    }

    // ---- shared rows ----

    /**
     * A text row that is one edit when it is done — Enter or leaving the field — not one per letter; Escape puts it back.
     * Unreal's Details commit a text box the same way.
     */
    static Configurator commitTextRow(
            String nameKey, java.util.function.Supplier<String> getter, java.util.function.Consumer<String> committer) {
        Configurator row = new Configurator(nameKey);
        row.addInlineChild(commitTextField(getter, committer));
        return row;
    }

    /** The field of {@link #commitTextRow}, for a row that has more on its line. */
    static TextField commitTextField(
            java.util.function.Supplier<String> getter, java.util.function.Consumer<String> committer) {
        TextField field = new TextField();
        field.setText(getter.get(), false);
        field.layout(l -> l.flex(1));
        boolean[] cancelled = new boolean[1];
        field.addEventListener(UIEvents.BLUR, e -> {
            if (cancelled[0]) {
                cancelled[0] = false;
                field.setText(getter.get(), false);
                return;
            }
            String typed = field.getText().trim();
            if (!typed.equals(getter.get())) {
                committer.accept(typed);
            }
        });
        field.addEventListener(UIEvents.KEY_DOWN, e -> {
            if (e.keyCode == GLFW.GLFW_KEY_ENTER) {
                field.blur();
                e.stopPropagation();
            } else if (e.keyCode == GLFW.GLFW_KEY_ESCAPE) {
                cancelled[0] = true;
                field.blur();
                e.stopPropagation();
            }
        });
        field.addEventListener(UIEvents.TICK, e -> {
            if (!field.isFocused() && !field.getText().equals(getter.get())) {
                field.setText(getter.get(), false);
            }
        });
        return field;
    }

    /**
     * A glyph button on a group's header line, square — no padding: the theme's (ore: 2, and 4 below) left a 12 px button
     * a few pixels for its glyph, drawn off-centre.
     */
    static Button headerButton(String glyph, String tooltipKey, java.util.function.Consumer<UIEvent> onClick) {
        Button button = new Button();
        button.setText(glyph);
        button.layout(l -> {
            l.width(StateTreeWidgets.HEADER_BUTTON);
            l.height(StateTreeWidgets.HEADER_BUTTON);
            l.paddingAll(0);
            l.flexShrink(0);
        });
        button.textStyle(style -> style.textAlignHorizontal(Horizontal.CENTER).textAlignVertical(Vertical.CENTER));
        button.style(style -> style.tooltips(Component.translatable(tooltipKey)));
        button.setOnClick(onClick::accept);
        // a header button must not also fold the group it sits on
        return StateTreeWidgets.keepsTheFold(button);
    }

    /**
     * Unreal's "(N)" after a category's title while Display Count has the category's bit
     * ({@code StateTreeStateDetails.cpp:287-485}, {@code StateTreeEditorDataDetails.cpp:151-258}): every item counted, a
     * switched-off one too. A label of its own beside the title — the Inspector keeps a category open or folded by its
     * title's words — kept up to date as items come and go and as the option changes (Unreal's is set when the panel is
     * made, and stays — doc 52 §3.9).
     */
    static void countTitle(ConfiguratorGroup group, String idPart, int bit, IntSupplier count) {
        Label counted = new Label();
        counted.setId("es_st_count_" + idPart);
        counted.textStyle(style -> style.adaptiveWidth(true).textAlignVertical(Vertical.CENTER));
        counted.layout(l -> {
            l.height(14);
            l.flexShrink(0);
        });
        // beside the title, in the header's colours
        counted.addClass(StateTreeWidgets.HEADER_MUTED);
        int at = group.lineContainer.getChildren().indexOf(group.label);
        group.lineContainer.addChildAt(counted, at < 0 ? 0 : at + 1);
        String[] shown = {null};
        Runnable show = () -> {
            String text = StateTreeEditorSettings.counts(bit) ? "(" + count.getAsInt() + ")" : "";
            if (!text.equals(shown[0])) {
                shown[0] = text;
                counted.setText(Component.literal(text));
                counted.setDisplay(!text.isEmpty());
            }
        };
        show.run();
        group.addEventListener(UIEvents.TICK, e -> show.run());
    }

    /**
     * Display Nodes IDs' row: the id as Unreal writes it (32 hex digits), only read — Unreal's row is the id property, which
     * no one should change by hand.
     */
    static Configurator idRow(UUID id) {
        Configurator row = new Configurator("es.state_tree.editor.details.id");
        row.setId("es_st_id_" + id);
        // 32 digits, wider than the pane often is: clipped, rolling on hover
        Label text = StateTreeWidgets.fit(new Label());
        text.setText(Component.literal(StateTreeStateRow.idText(id)));
        text.textStyle(style -> style.textAlignVertical(Vertical.CENTER).textColor(ColorPattern.LIGHT_GRAY.color));
        text.layout(l -> l.height(14));
        row.addInlineChild(text);
        return row;
    }

    /**
     * A category's "+" or empty on its header: the category's title gives way to it in a narrow pane (the ore theme's Asset
     * Details had them cut off the side).
     */
    static void addCategoryButton(ConfiguratorGroup group, Button button) {
        StateTreeWidgets.yields(group.label);
        addToHeader(group, button);
    }

    /** Puts {@code element} on a group's header line, before its help mark. */
    static void addToHeader(ConfiguratorGroup group, UIElement element) {
        int before = group.lineContainer.getChildren().indexOf(group.tip);
        if (before < 0) {
            group.lineContainer.addChild(element);
        } else {
            group.lineContainer.addChildAt(element, before);
        }
    }
}
