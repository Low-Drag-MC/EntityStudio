package com.lowdragmc.entitystudio.gui.editor.statetree;

import com.lowdragmc.entitystudio.core.statetree.PropertyBindingPath;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorData;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorOps;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorState;
import com.lowdragmc.entitystudio.core.statetree.StateTreePropertyBag;
import com.lowdragmc.entitystudio.core.statetree.StateTreePropertyType;
import com.lowdragmc.entitystudio.core.statetree.StateTreeStructs;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.StateType;
import com.lowdragmc.entitystudio.runtime.statetree.StateTreeComponent;
import com.lowdragmc.entitystudio.runtime.statetree.StateTreeParameterRows;
import com.lowdragmc.lowdraglib2.configurator.ui.BooleanConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.editor.ui.Editor;
import com.lowdragmc.lowdraglib2.gui.ColorPattern;
import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import com.lowdragmc.lowdraglib2.gui.texture.Icons;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.data.Vertical;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.elements.TextField;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvent;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.gui.util.TreeBuilder;
import dev.vfyjxf.taffy.style.AlignItems;
import dev.vfyjxf.taffy.style.FlexDirection;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Supplier;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

/**
 * <b>A bag of parameters edited</b> — Unreal's property bag rows as a State Tree shows them ({@code ue-editor.md} §2.4): on the
 * category's header "+" adds a Bool called {@code NewProperty} and the empty button removes them all; each property is a row,
 * its name a button opening the type, Single or Array, Rename, Remove, Move Up and Move Down, and its value edited by its
 * type's editor. Each change one undo step under Unreal's name for it. The tree's parameters in Asset Details and a state's in
 * Details are the same rows.
 *
 * <p>A Linked or Linked Asset state's parameters are what it links ({@link #isFixedLayout}): Unreal's fixed layout — no "+",
 * no empty button, each name plain — and each row's override switch ({@code PropertyBagDetails.cpp:1566-1606}): off, the
 * value is the one it follows and neither it nor its binding can be changed.
 */
final class StateTreeParametersEditor {

    /** Unreal's warning on a property's row ({@code PropertyBagDetails.cpp:1545-1564}): yellow. */
    static final int WARNING_COLOR = 0xFFFFCC00;
    /** How wide a parameter's name may be before it is clipped and rolls — one column for every row. */
    static final int NAME_WIDTH = 120;

    private final StateTreeEditorView host;
    private final UIElement owner;
    private final Runnable rebuild;
    private final StateTreeBindingRows bindings;

    StateTreeParametersEditor(StateTreeEditorView host, UIElement owner, Runnable rebuild) {
        this.host = host;
        this.owner = owner;
        this.rebuild = rebuild;
        this.bindings = new StateTreeBindingRows(host, owner, rebuild);
        // a parameter bound to a property function: the function's inputs under it, as a node's property's are
        this.bindings.setFunctionRows(StateTreeNodeEditor.functionRows(host, owner, rebuild, bindings));
    }

    /** Which bag: the tree's ({@code stateId} null) or a state's — found again in the document for every edit and frame. */
    record BagRef(@Nullable UUID stateId) {

        static BagRef root() {
            return new BagRef(null);
        }

        static BagRef of(UUID stateId) {
            return new BagRef(stateId);
        }

        @Nullable
        StateTreePropertyBag resolve(StateTreeEditorData data) {
            if (stateId == null) {
                return data.rootParameters;
            }
            StateTreeEditorState state = data.findState(stateId);
            return state == null ? null : state.parameters;
        }

        /** The id bindings name the bag by. */
        @Nullable
        UUID bagId(StateTreeEditorData data) {
            if (stateId == null) {
                return data.rootParametersId;
            }
            StateTreeEditorState state = data.findState(stateId);
            return state == null ? null : state.parametersId;
        }

        String idPart() {
            return stateId == null ? "root" : "state";
        }
    }

    private StateTreeEditorData data() {
        return host.document().data();
    }

    @Nullable
    private StateTreePropertyBag.Entry entry(BagRef ref, UUID id) {
        StateTreePropertyBag bag = ref.resolve(data());
        return bag == null ? null : bag.entry(id);
    }

    /** One change to the bag as one undo step, the rows made again for it. */
    private void edit(Component name, Consumer<StateTreePropertyBag> mutation, BagRef ref) {
        host.edit(name, null, () -> {
            StateTreePropertyBag bag = ref.resolve(data());
            if (bag != null) {
                mutation.accept(bag);
            }
        });
        rebuild.run();
    }

    // =====================================================================================================================
    // the header
    // =====================================================================================================================

    /**
     * Unreal's {@code MakeAddPropertyWidget} ({@code PropertyBagDetails.cpp:3242-3304}): "+" — "Add Property", a Bool — and
     * the empty button — "Remove all Properties", no question asked.
     */
    void addHeaderButtons(ConfiguratorGroup group, BagRef ref) {
        if (!host.document().writable) {
            return;
        }
        Button add = StateTreeDetailsPanel.headerButton(
                "+",
                "es.state_tree.editor.parameters.add",
                e -> edit(
                        Component.translatable("es.state_tree.editor.undo.add_property"),
                        StateTreeEditorOps::addParameter,
                        ref));
        add.setId("es_st_add_parameter_" + ref.idPart());
        StateTreeDetailsPanel.addCategoryButton(group, add);
        Button empty = StateTreeDetailsPanel.headerButton(
                "✕",
                "es.state_tree.editor.parameters.empty",
                e -> edit(
                        Component.translatable("es.state_tree.editor.undo.remove_all_properties"),
                        StateTreePropertyBag::clear,
                        ref));
        empty.setId("es_st_empty_parameters_" + ref.idPart());
        StateTreeDetailsPanel.addCategoryButton(group, empty);
    }

    // =====================================================================================================================
    // the rows
    // =====================================================================================================================

    void addRows(ConfiguratorGroup group, BagRef ref) {
        StateTreePropertyBag bag = ref.resolve(data());
        if (bag == null) {
            return;
        }
        for (StateTreePropertyBag.Entry entry : bag.entries()) {
            group.addConfigurators(row(ref, entry));
        }
    }

    /**
     * Whether the bag's layout is what its state links — a Linked or Linked Asset state's: Unreal's {@code bFixedLayout},
     * here the type's (D2).
     */
    boolean isFixedLayout(BagRef ref) {
        StateTreeEditorState state = ref.stateId() == null ? null : data().findState(ref.stateId());
        return state != null && (state.type == StateType.LINKED || state.type == StateType.LINKED_ASSET);
    }

    /** Whether a fixed bag's property {@code id} has a value of its own. */
    private boolean isOverridden(BagRef ref, UUID id) {
        StateTreeEditorState state = ref.stateId() == null ? null : data().findState(ref.stateId());
        return state != null && state.parameterOverrides.contains(id);
    }

    /**
     * A property: a warning when there is one to give, its name's button, then its value — in a fixed bag, its override
     * switch and its plain name: the value and its binding are the state's to change only while it is overridden.
     */
    private Configurator row(BagRef ref, StateTreePropertyBag.Entry entry) {
        UUID id = entry.id();
        boolean fixed = isFixedLayout(ref);
        boolean editable = !fixed || isOverridden(ref, id);
        Configurator row = valueRow(ref, id, entry.type());
        row.setId("es_st_parameter_value_" + ref.idPart() + "_" + entry.name());
        int at = row.lineContainer.getChildren().indexOf(row.label) + 1;
        if (fixed) {
            row.lineContainer.addChildAt(
                    plainName(entry, "es_st_parameter_" + ref.idPart() + "_" + entry.name(), editable), at);
            addOverrideSwitch(row, ref, entry);
        } else {
            Component warning = warningOf(entry);
            if (warning != null) {
                Label mark = new Label();
                mark.setText(Component.literal("⚠"));
                mark.textStyle(style ->
                        style.adaptiveWidth(true).textColor(WARNING_COLOR).textAlignVertical(Vertical.CENTER));
                mark.style(style -> style.tooltips(warning));
                row.lineContainer.addChildAt(mark, at++);
            }
            // a name of the author's: a column no wider than NAME_WIDTH, clipped and rolling on hover past it
            Button name = StateTreeWidgets.fit(new Button());
            name.setText(Component.literal(entry.name()));
            name.layout(l -> {
                l.height(14);
                l.paddingHorizontal(3);
                l.maxWidth(NAME_WIDTH);
            });
            name.setId("es_st_parameter_" + ref.idPart() + "_" + entry.name());
            name.style(style -> style.tooltips(StateTreeTypeCatalog.nameOf(entry.type())));
            name.setOnClick(e -> openMenu(e, ref, id, row, name));
            // the button on a list's header must not also fold it
            name.addEventListener(UIEvents.MOUSE_DOWN, UIEvent::stopPropagation);
            name.addEventListener(UIEvents.MOUSE_UP, UIEvent::stopPropagation);
            name.addEventListener(UIEvents.CLICK, UIEvent::stopPropagation);
            row.lineContainer.addChildAt(name, at);
        }
        // a state's parameters take bindings (not a Subtree's), the tree's do not: the binding column says which
        UUID bagId = ref.bagId(data());
        if (bagId != null) {
            bindings.attachAll(
                    row,
                    new PropertyBindingPath(bagId, List.of(new PropertyBindingPath.Segment(entry.name(), -1))),
                    editable);
        }
        if (!host.document().writable || !editable) {
            row.inlineContainer.setActive(false);
            if (row instanceof ConfiguratorGroup list) {
                list.configuratorContainer.setActive(false);
            }
        }
        return row;
    }

    /**
     * A fixed bag's property's name — Unreal's plain one, with no menu ({@code PropertyBagDetails.cpp:1609}); grey while
     * it cannot be changed, as Unreal's row under an edit condition that is off.
     */
    private static Label plainName(StateTreePropertyBag.Entry entry, String id, boolean editable) {
        // the same column as an editable bag's name button
        Label name = StateTreeWidgets.fit(new Label());
        name.setText(Component.literal(entry.name()));
        name.textStyle(style -> {
            style.textAlignVertical(Vertical.CENTER);
            if (!editable) {
                style.textColor(0xFF808080);
            }
        });
        name.layout(l -> {
            l.height(14);
            l.paddingHorizontal(3);
            l.maxWidth(NAME_WIDTH);
        });
        name.setId(id);
        name.style(style -> style.tooltips(StateTreeTypeCatalog.nameOf(entry.type())));
        return name;
    }

    /**
     * Unreal's override switch before a fixed bag's property ({@code PropertyBagDetails.cpp:1566-1587, 2422-2453}): on, the
     * value is the state's own, the one shown kept; off, the value is the one it follows again and the binding into exactly
     * it goes ({@link StateTreeEditorOps#setParametersPropertyOverridden}). "Change Override for {0}", a step of its own.
     */
    private void addOverrideSwitch(Configurator row, BagRef ref, StateTreePropertyBag.Entry entry) {
        UUID id = entry.id();
        String name = entry.name();
        BooleanConfigurator overridden = StateTreeParameterRows.addOverrideSwitch(
                row,
                "es_st_parameter_override_" + ref.idPart() + "_" + name,
                Component.translatable("es.state_tree.editor.parameters.override.tips"),
                () -> isOverridden(ref, id),
                on -> {
                    host.edit(Component.translatable("es.state_tree.editor.undo.change_override", name), null, () -> {
                        StateTreeEditorState state = ref.stateId() == null ? null : data().findState(ref.stateId());
                        if (state != null && state.parameters.entry(id) != null) {
                            StateTreeEditorOps.setParametersPropertyOverridden(data(), state, id, on);
                        }
                    });
                    rebuild.run();
                });
        overridden.toggle.setActive(host.document().writable);
    }

    /**
     * Unreal's warning icon ({@code PropertyBagDetails.cpp:1545-1564}): a type that is gone — a file named a class this game
     * does not have, read back as {@code Object} — or a name with characters a name may not have.
     */
    @Nullable
    private static Component warningOf(StateTreePropertyBag.Entry entry) {
        StateTreePropertyType type = entry.type();
        Class<?> value = type.isContainer() ? type.elementType() : type.type();
        if (value == null || value == Object.class) {
            return Component.translatable("es.state_tree.editor.parameters.missing_type");
        }
        if (!StateTreeEditorOps.isParameterNameValid(entry.name())) {
            return Component.translatable("es.state_tree.editor.parameters.invalid_name");
        }
        return null;
    }

    /**
     * The value's editor — the one LDLib2 has for its type, told the type — or, for a type nothing edits (an entity: no file
     * can point at one), the type's name; the tree's own object or component parameter says where it is set instead — on
     * each State Tree component, which can point into its prefab (doc 52 §4.1.1, ruling 1). A list is edited in a copy and
     * handed back whole, so its change is one step.
     */
    private Configurator valueRow(BagRef ref, UUID id, StateTreePropertyType type) {
        if (!StateTreeParameterRows.hasEditor(type)) {
            Configurator row = new Configurator();
            boolean onComponent = ref.stateId() == null && StateTreeComponent.isPrefabReference(type);
            if (onComponent) {
                // a sentence: what the row has, clipped, rolling on hover
                Label where = StateTreeWidgets.fit(new Label());
                where.setText(Component.translatable("es.state_tree.editor.parameters.set_on_component"));
                where.textStyle(
                        style -> style.textColor(ColorPattern.LIGHT_GRAY.color).textAlignVertical(Vertical.CENTER));
                where.style(style -> style.tooltips(
                        Component.translatable("es.state_tree.editor.parameters.set_on_component.tips")));
                row.addInlineChild(where);
            } else {
                // the type at the end of the row, as the ABP's variable list
                row.inlineContainer.layout(l -> {
                    l.flexDirection(FlexDirection.ROW);
                    l.alignItems(AlignItems.CENTER);
                });
                row.addInlineChild(StateTreeWidgets.spacer());
                row.addInlineChild(StateTreeWidgets.typeAtEnd(StateTreeTypeCatalog.nameOf(type), false));
            }
            return row;
        }
        Object fallback = type.defaultValue();
        // the row is for one type: an undo that gives the parameter another lands before the panel is made again, and
        // until
        // then the row shows its own type's default and writes nothing — LDLib2's list row throws on a value not a list
        Supplier<Object> get = () -> {
            StateTreePropertyBag.Entry entry = entry(ref, id);
            return entry == null || !entry.type().equals(type) ? fallback : entry.value();
        };
        Object source = new Object();
        Consumer<Object> set = value -> {
            StateTreePropertyBag.Entry now = entry(ref, id);
            if (now == null || !now.type().equals(type)) {
                return;
            }
            host.edit("es.state_tree.editor.undo.set_property", source, () -> {
                StateTreePropertyBag bag = ref.resolve(data());
                StateTreePropertyBag.Entry entry = bag == null ? null : bag.entry(id);
                if (entry != null) {
                    bag.set(entry.name(), value);
                }
            });
        };
        return StateTreeNodeEditor.foldKey(StateTreeParameterRows.valueRow("", type, get, set), id);
    }

    // =====================================================================================================================
    // the name's menu
    // =====================================================================================================================

    /**
     * Unreal's {@code OnPropertyNameContent} ({@code PropertyBagDetails.cpp:2581-2660}): the type, then Rename and Remove,
     * then Move Up and Move Down.
     */
    private void openMenu(UIEvent event, BagRef ref, UUID id, Configurator row, Button nameButton) {
        Editor editor = host.getEditor();
        StateTreePropertyBag.Entry entry = entry(ref, id);
        if (editor == null || entry == null || !host.document().writable) {
            return;
        }
        StateTreePropertyType type = entry.type();
        Class<?> value = type.isContainer() && type.elementType() != null ? type.elementType() : type.type();
        StateTreeTypeCatalog.Choice choice = StateTreeTypeCatalog.of(value);
        var menu = TreeBuilder.Menu.start();
        // Unreal's pin type selector: the type, which opens the list of them, and whether it is one value or an array
        // of them
        menu.leaf(
                choice == null ? IGuiTexture.EMPTY : choice.icon(),
                choice == null ? Component.literal(value.getSimpleName()) : choice.name(),
                () -> pickType(event, ref, id));
        boolean array = type.isContainer();
        menu.leaf(
                array ? Icons.RADIOBOX_BLANK : Icons.RADIOBOX_MARKED,
                "es.state_tree.editor.parameters.single",
                () -> setContainer(ref, id, false));
        menu.leaf(
                array ? Icons.RADIOBOX_MARKED : Icons.RADIOBOX_BLANK,
                "es.state_tree.editor.parameters.array",
                () -> setContainer(ref, id, true));
        menu.crossLine();
        menu.leaf(Icons.EDIT_FILE, "es.state_tree.editor.menu.rename", () -> rename(ref, id, row, nameButton));
        menu.leaf(Icons.DELETE, "es.state_tree.editor.parameters.remove", () -> {
            StateTreePropertyBag.Entry at = entry(ref, id);
            if (at != null) {
                edit(
                        Component.translatable("es.state_tree.editor.undo.delete_property", at.name()),
                        bag -> bag.remove(at.name()),
                        ref);
            }
        });
        menu.crossLine();
        menu.leaf(Icons.UP, "es.state_tree.editor.parameters.move_up", () -> move(ref, id, -1));
        menu.leaf(Icons.DOWN, "es.state_tree.editor.parameters.move_down", () -> move(ref, id, 1));
        editor.openMenu(event.x, event.y, menu);
    }

    /** The type list ({@link StateTreeTypePicker}); an array stays an array of the type picked. */
    private void pickType(UIEvent event, BagRef ref, UUID id) {
        StateTreePropertyBag.Entry entry = entry(ref, id);
        if (entry == null) {
            return;
        }
        boolean array = entry.type().isContainer();
        Class<?> current = array ? entry.type().elementType() : entry.type().type();
        StateTreeTypePicker.show(owner, event.x, event.y, current, false, picked -> {
            if (picked != null) {
                retype(
                        ref,
                        id,
                        array
                                ? StateTreePropertyType.listOf(StateTreeStructs.box(picked))
                                : StateTreePropertyType.of(StateTreeTypeCatalog.unbox(picked)));
            }
        });
    }

    /** Single or Array, the type kept: Unreal's container switch beside the type. */
    private void setContainer(BagRef ref, UUID id, boolean array) {
        StateTreePropertyBag.Entry entry = entry(ref, id);
        if (entry == null || entry.type().isContainer() == array) {
            return;
        }
        Class<?> value = array ? entry.type().type() : entry.type().elementType();
        if (value == null) {
            return;
        }
        retype(
                ref,
                id,
                array
                        ? StateTreePropertyType.listOf(StateTreeStructs.box(value))
                        : StateTreePropertyType.of(StateTreeTypeCatalog.unbox(value)));
    }

    /** Unreal's "Changed property type: Speed" ({@code PropertyBagDetails.cpp:681-701}). */
    private void retype(BagRef ref, UUID id, StateTreePropertyType type) {
        StateTreePropertyBag.Entry entry = entry(ref, id);
        if (entry == null || entry.type().equals(type)) {
            return;
        }
        edit(
                Component.translatable("es.state_tree.editor.undo.change_property_type", entry.name()),
                bag -> StateTreeEditorOps.retypeParameter(bag, entry.name(), type),
                ref);
    }

    /** Unreal's Move Up / Down: "Move Property". */
    private void move(BagRef ref, UUID id, int delta) {
        StateTreePropertyBag.Entry entry = entry(ref, id);
        if (entry != null) {
            edit(
                    Component.translatable("es.state_tree.editor.undo.move_property"),
                    bag -> bag.move(entry.name(), delta),
                    ref);
        }
    }

    /**
     * Rename ({@code PropertyBagDetails.cpp:1662-1733}): the name edited in place, checked as it is typed — red, with the
     * reason, while Unreal would refuse it. Enter keeps a refused name in the field; leaving the field drops it, as Escape
     * does; a name it takes is committed as "Change property name: Old -> New", spaces and the like turned to {@code _}.
     */
    private void rename(BagRef ref, UUID id, Configurator row, Button nameButton) {
        StateTreePropertyBag.Entry entry = entry(ref, id);
        UIElement line = nameButton.getParent();
        if (entry == null || line == null) {
            return;
        }
        String oldName = entry.name();
        TextField field = new TextField().setText(oldName, false);
        field.setId("es_st_parameter_rename");
        field.layout(l -> {
            l.width(90);
            l.height(12);
        });
        int normal = field.getTextFieldStyle().textColor();
        boolean[] cancelled = new boolean[1];
        String[] shown = new String[1];
        field.addEventListener(UIEvents.TICK, e -> {
            String typed = field.getText();
            if (typed.equals(shown[0])) {
                return;
            }
            shown[0] = typed;
            Component refusal = refusalOf(ref, oldName, typed);
            field.textFieldStyle(style -> style.textColor(refusal == null ? normal : 0xFFFF5555));
            field.style(style -> style.tooltips(refusal == null ? new Component[0] : new Component[] {refusal}));
        });
        field.addEventListener(UIEvents.BLUR, e -> {
            String typed = field.getText();
            if (!cancelled[0] && refusalOf(ref, oldName, typed) == null) {
                UUID bagId = ref.bagId(data());
                String name = StateTreeEditorOps.sanitizeParameterName(typed);
                if (bagId != null && !name.equalsIgnoreCase(oldName)) {
                    host.edit(
                            Component.translatable("es.state_tree.editor.undo.change_property_name", oldName, name),
                            null,
                            () -> {
                                StateTreePropertyBag bag = ref.resolve(data());
                                if (bag != null) {
                                    StateTreeEditorOps.renameParameter(data(), bagId, bag, oldName, typed);
                                }
                            });
                }
            }
            rebuild.run();
        });
        field.addEventListener(UIEvents.KEY_DOWN, e -> {
            if (e.keyCode == GLFW.GLFW_KEY_ENTER) {
                if (refusalOf(ref, oldName, field.getText()) == null) {
                    field.blur();
                }
                e.stopPropagation();
            } else if (e.keyCode == GLFW.GLFW_KEY_ESCAPE) {
                cancelled[0] = true;
                field.blur();
                e.stopPropagation();
            }
        });
        int at = line.getChildren().indexOf(nameButton);
        line.removeChild(nameButton);
        line.addChildAt(field, Math.max(0, at));
        field.focus();
    }

    /** Unreal's reason for refusing a typed name, or null when it takes it. */
    @Nullable
    private Component refusalOf(BagRef ref, String oldName, String typed) {
        StateTreePropertyBag bag = ref.resolve(data());
        if (bag == null) {
            return null;
        }
        StateTreeEditorOps.NameRefusal refusal = StateTreeEditorOps.checkParameterName(bag, oldName, typed);
        if (refusal == null) {
            return null;
        }
        return Component.translatable(
                        switch (refusal) {
                            case EMPTY -> "es.state_tree.editor.parameters.name_empty";
                            case INVALID_CHARACTERS -> "es.state_tree.editor.parameters.name_invalid";
                            case NOT_UNIQUE -> "es.state_tree.editor.parameters.name_not_unique";
                        })
                .withStyle(ChatFormatting.RED);
    }
}
