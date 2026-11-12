package com.lowdragmc.entitystudio.gui.editor.statetree;

import com.lowdragmc.entitystudio.core.statetree.PropertyBindingPath;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorBindings;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorData;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorNode;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorPropertyBinding;
import com.lowdragmc.entitystudio.runtime.asset.StateTreeCodec;
import com.lowdragmc.lowdraglib2.configurator.ui.ArrayConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.editor.ui.Editor;
import com.lowdragmc.lowdraglib2.gui.texture.Icons;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.data.TextWrap;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvent;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;
import java.util.function.Supplier;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import org.jetbrains.annotations.Nullable;

/**
 * <b>The binding column of a row</b> — Unreal's binding extension in Details ({@code 52-research/ue-binding-ui.md} §1, §7, §8,
 * §10), on every row {@link StateTreeEditorBindings#target} says can be bound: the button — the type's mark when nothing binds
 * the row, {@code Source.Path} when something does, the error mark when that no longer fits — opening the binding menu; the
 * reset arrow while the row or something under it is bound or its value is not its default; Copy Binding and Paste Binding
 * on the row's right-click menu. A bound row's own value folds away (and a bound struct or list is not opened), and its own
 * Copy and Paste go: the binding is what the row is.
 */
final class StateTreeBindingRows {

    /** The error mark's colour, and the colour of a mark nothing is bound to. */
    private static final int ERROR = 0xFFE04848;

    private static final int UNBOUND = 0xFF8A8A8A;
    /** The bound mark's blue — mid-dark, so that it reads on a light button face (ore's) as on a dark one. */
    private static final int BOUND = 0xFF3F86DA;

    /** What makes a property function's input rows — each with its binding column — into a group. */
    @FunctionalInterface
    interface FunctionRows {
        void add(ConfiguratorGroup into, StateTreeEditorNode<?> function);
    }

    private final StateTreeEditorView host;
    private final UIElement owner;
    private final Runnable rebuild;

    @Nullable
    private FunctionRows functionRows;
    /** The functions whose rows are being made, one inside another. */
    private final java.util.Set<java.util.UUID> buildingFunctions = new java.util.HashSet<>();

    StateTreeBindingRows(StateTreeEditorView host, UIElement owner, Runnable rebuild) {
        this.host = host;
        this.owner = owner;
        this.rebuild = rebuild;
    }

    /** Where a row bound to a property function gets the function's input rows from. */
    void setFunctionRows(FunctionRows functionRows) {
        this.functionRows = functionRows;
    }

    private StateTreeEditorData data() {
        return host.document().data();
    }

    /** One binding edit as one undo step under Unreal's name for it, the panel made again. */
    private void edit(String undoKey, Runnable mutation) {
        host.edit(undoKey, mutation);
        rebuild.run();
    }

    /** {@code row} as the property at {@code path}: its binding column, when the property can be bound. */
    void attach(Configurator row, PropertyBindingPath path) {
        attach(row, path, true);
    }

    /**
     * {@link #attach(Configurator, PropertyBindingPath)} for a row that may not be {@code editable} — a linked state's
     * parameter not overridden, whose binding button Unreal's edit condition switches off with its value
     * ({@code SDetailSingleItemRow.cpp:434-454}): its binding shown, not changed, not reset.
     */
    void attach(Configurator row, PropertyBindingPath path, boolean editable) {
        if (StateTreeEditorBindings.target(data(), path) == null) {
            return;
        }
        String key = StateTreeBindingPicker.Entry.key(path);
        boolean writable = host.document().writable && editable;
        Button button = new Button();
        button.setId("es_st_bind_" + key);
        button.layout(l -> {
            l.height(14);
            l.paddingHorizontal(2);
            l.minWidth(0);
        });
        button.setOverflowVisible(false);
        button.text.setOverflowVisible(false);
        button.text.layout(l -> {
            l.flex(1);
            l.minWidth(0);
        });
        Button reset = StateTreeDetailsPanel.headerButton("↺", "es.state_tree.binding.reset", e -> resetRow(path));
        reset.setId("es_st_bind_reset_" + key);
        int[] shownVersion = {Integer.MIN_VALUE};
        Runnable show = () -> {
            if (shownVersion[0] == host.document().version()) {
                return;
            }
            shownVersion[0] = host.document().version();
            StateTreeEditorBindings.Shown shown = StateTreeEditorBindings.shown(data(), path);
            StateTreeEditorPropertyBinding at = StateTreeEditorBindings.at(data(), path);
            button.setText(at != null && at.function() != null ? functionLabel(shown, at.function()) : label(shown));
            button.style(style -> style.tooltips(StateTreeTexts.text(shown.tooltip())));
            boolean bound = shown.look() != StateTreeEditorBindings.Look.UNBOUND;
            // Unreal's value box folds while the exact path is bound; the button takes the row, its path clipped there
            // and rolling on hover — unbound, it is as wide as its mark
            button.layout(l -> l.setFlexGrow(bound ? 1 : 0));
            button.textStyle(
                    style -> style.adaptiveWidth(!bound).textWrap(bound ? TextWrap.HOVER_ROLL : TextWrap.NONE));
            fold(row, bound);
            reset.setDisplay(writable
                    && (StateTreeEditorBindings.boundAtOrUnder(data(), path)
                            || StateTreeEditorBindings.differsFromDefault(data(), path)));
        };
        show.run();
        button.addEventListener(UIEvents.TICK, e -> show.run());
        button.setOnClick(e -> {
            if (writable) {
                openMenu(e, path);
            }
        });
        // on a list's or a struct's header: a click on the button is not a click to fold it
        button.addEventListener(UIEvents.MOUSE_DOWN, UIEvent::stopPropagation);
        button.addEventListener(UIEvents.MOUSE_UP, UIEvent::stopPropagation);
        button.addEventListener(UIEvents.CLICK, UIEvent::stopPropagation);
        button.setActive(writable);
        int at = row.lineContainer.getChildren().indexOf(row.tip);
        row.lineContainer.addChildAt(
                reset, at < 0 ? row.lineContainer.getChildren().size() : at);
        row.lineContainer.addChildAt(
                button, at < 0 ? row.lineContainer.getChildren().size() - 1 : at);
        StateTreeEditorPropertyBinding exactly = StateTreeEditorBindings.at(data(), path);
        if (exactly != null) {
            // while bound the row's own Copy and Paste are off (Unreal disables them,
            // StateTreeBindingExtension.cpp:991-1006)
            row.setCopiable((Supplier<Supplier<?>>) null);
            row.setPastable((Predicate<Class<?>>) null, null);
            if (exactly.function() != null) {
                addFunctionRows(row, exactly.function());
            }
        }
        row.addMenuContributor((clicked, menu) -> {
            // an element's row is its "=" and its value's own row: Unreal's element row is one row
            if (clicked != row
                    && !(row instanceof ArrayConfiguratorGroup<?>.ItemConfigurator item && clicked == item.inner)) {
                return;
            }
            menu.crossLine();
            StateTreeEditorPropertyBinding binding = StateTreeEditorBindings.at(data(), path);
            if (binding != null) {
                menu.leaf(
                        Icons.COPY,
                        Component.translatable("es.state_tree.binding.copy"),
                        () -> copy(StateTreeEditorBindings.copied(data(), binding)));
            } else {
                menu.disabledLeaf(Icons.COPY, Component.translatable("es.state_tree.binding.copy"));
            }
            List<StateTreeEditorPropertyBinding> copied = clipboardBinding();
            if (copied != null && writable) {
                menu.leaf(
                        Icons.PASTE, Component.translatable("es.state_tree.binding.paste"), () -> paste(copied, path));
            } else {
                menu.disabledLeaf(Icons.PASTE, Component.translatable("es.state_tree.binding.paste"));
            }
        });
    }

    /**
     * The inputs of the function bound to {@code row}, under it — Unreal's: the bound row's children become the function's
     * input rows ({@code StateTreeBindingExtension.cpp:745-800, 905-925}), each with its own binding button, which is how a
     * function is put into another; its header and its Output not shown. ⚠️ An untitled group in the row: an LDLib2 row has
     * no rows of its own.
     */
    private void addFunctionRows(Configurator row, StateTreeEditorNode<?> function) {
        // a function bound — by a file written by hand — into itself or one of its own gets its rows once (Unreal has
        // no
        // guard: StateTreeBindingExtension.cpp:950, "@todo: detect cyclic reference")
        if (functionRows == null || function.instanceData() == null || !buildingFunctions.add(function.id)) {
            return;
        }
        try {
            ConfiguratorGroup inputs = new ConfiguratorGroup("", false);
            inputs.setId("es_st_function_" + function.id);
            inputs.setCanCollapse(false);
            inputs.lineContainer.setDisplay(false);
            inputs.layout(l -> l.paddingLeft(10));
            functionRows.add(inputs, function);
            if (!inputs.getConfigurators().isEmpty()) {
                row.addChild(inputs);
            }
        } finally {
            buildingFunctions.remove(function.id);
        }
    }

    /**
     * {@code row} and the rows under it as the property at {@code path} and its members, each named by its field — a list's
     * elements by index ({@code Arr[i]}, and {@code Arr[i].X} under a struct element): each gets its binding column when it
     * can be bound, as Unreal's rows do at any depth under a Parameter or an Output.
     */
    void attachAll(Configurator row, PropertyBindingPath path) {
        attachAll(row, path, true);
    }

    /** {@link #attachAll(Configurator, PropertyBindingPath)} for rows that may not be {@code editable} ({@link #attach}). */
    void attachAll(Configurator row, PropertyBindingPath path, boolean editable) {
        attach(row, path, editable);
        if (row instanceof ArrayConfiguratorGroup<?> list) {
            attachElements(list, path, editable);
        } else if (row instanceof ConfiguratorGroup group) {
            attachMembers(group, path, editable);
        }
    }

    private void attachMembers(ConfiguratorGroup group, PropertyBindingPath path, boolean editable) {
        for (Configurator child : group.getConfigurators()) {
            Field field = child.getSourceField();
            if (field != null) {
                List<PropertyBindingPath.Segment> segments = new ArrayList<>(path.segments());
                segments.add(new PropertyBindingPath.Segment(field.getName(), -1));
                attachAll(child, path.withSegments(segments), editable);
            }
        }
    }

    /**
     * The binding column of each element of a list's row — Unreal binds {@code Arr[i]} from an element's own row
     * ({@code PropertyBindingExtension.cpp:166-235}). An element added, removed or moved makes the panel again, as Unreal
     * makes an array's rows again, so each column names its own index; a row LDLib2 makes again in its place for a new value
     * takes a column of its own.
     */
    private void attachElements(ArrayConfiguratorGroup<?> list, PropertyBindingPath listPath, boolean editable) {
        List<Configurator> attached = new ArrayList<>(items(list));
        for (int i = 0; i < attached.size(); i++) {
            attachElement(attached.get(i), elementPath(listPath, i), editable);
        }
        list.addEventListener(UIEvents.TICK, e -> {
            List<Configurator> now = items(list);
            if (now.size() != attached.size()) {
                rebuild.run();
                return;
            }
            for (int i = 0; i < now.size(); i++) {
                Configurator item = now.get(i);
                if (item == attached.get(i)) {
                    continue;
                }
                if (attached.contains(item)) {
                    rebuild.run();
                    return;
                }
                attached.set(i, item);
                attachElement(item, elementPath(listPath, i), editable);
            }
        });
    }

    private void attachElement(Configurator item, PropertyBindingPath path, boolean editable) {
        attach(item, path, editable);
        if (item instanceof ArrayConfiguratorGroup<?>.ItemConfigurator element
                && element.inner instanceof ConfiguratorGroup group
                && !(group instanceof ArrayConfiguratorGroup<?>)) {
            attachMembers(group, path, editable);
        }
    }

    private static PropertyBindingPath elementPath(PropertyBindingPath listPath, int index) {
        List<PropertyBindingPath.Segment> segments = new ArrayList<>(listPath.segments());
        segments.set(
                segments.size() - 1,
                new PropertyBindingPath.Segment(segments.getLast().name(), index));
        return listPath.withSegments(segments);
    }

    /** A list row's element rows, in order. */
    private static List<Configurator> items(ArrayConfiguratorGroup<?> list) {
        return list.getConfigurators().stream()
                .filter(row -> row instanceof ArrayConfiguratorGroup<?>.ItemConfigurator)
                .toList();
    }

    /**
     * A function binding's words: the function's icon in its colour, then what it works out — Unreal's
     * {@code GetPropertyFunctionImage} / {@code GetPropertyFunctionIconColor} ({@code StateTreeBindingExtension.cpp:692-718});
     * the error mark when it does not fit.
     */
    private static Component functionLabel(StateTreeEditorBindings.Shown shown, StateTreeEditorNode<?> function) {
        String glyph = function.getNode() == null ? "" : StateTreeNodeIcons.glyph(function.getNode());
        if (shown.look() != StateTreeEditorBindings.Look.BOUND || glyph.isEmpty()) {
            return label(shown);
        }
        int color = function.getNode().getIconColor();
        return Component.literal(glyph + " ")
                .withStyle(style -> style.withColor(color & 0xFFFFFF))
                .append(StateTreeTexts.text(shown.text()));
    }

    /**
     * The button's words: the type's mark alone, or the source with the mark before it — red when it does not fit. The
     * source in the button's own text colour, which the theme gives (dark on ore's light face): a white of its own vanished
     * there.
     */
    private static Component label(StateTreeEditorBindings.Shown shown) {
        return switch (shown.look()) {
            case UNBOUND -> Component.literal("◆").withStyle(style -> style.withColor(UNBOUND & 0xFFFFFF));
            case BOUND ->
                Component.literal("◆ ")
                        .withStyle(style -> style.withColor(BOUND & 0xFFFFFF))
                        .append(StateTreeTexts.text(shown.text()));
            case MISMATCH, MISSING_SOURCE ->
                Component.literal("⚠ ")
                        .withStyle(style -> style.withColor(ERROR & 0xFFFFFF))
                        .append(StateTreeTexts.text(shown.text()));
        };
    }

    /** A bound row's value folded away — and a list's or a struct's rows with it, as Unreal gives it no children. */
    private static void fold(Configurator row, boolean bound) {
        row.inlineContainer.setDisplay(!bound);
        if (row instanceof ConfiguratorGroup group) {
            if (bound) {
                group.configuratorContainer.setDisplay(false);
            } else {
                group.configuratorContainer.setDisplay(!group.isCollapse());
            }
            group.setCanCollapse(!bound);
            group.folderIcon.setDisplay(!bound);
            if (row instanceof ArrayConfiguratorGroup<?> list) {
                list.buttonGroup.setDisplay(!bound && !group.isCollapse());
            }
        }
    }

    // ---- the menu ----

    private void openMenu(UIEvent event, PropertyBindingPath path) {
        StateTreeBindingPicker.show(owner, event.x, event.y, data(), path, pick -> {
            switch (pick.kind()) {
                case REMOVE ->
                    edit(
                            "es.state_tree.editor.undo.remove_binding",
                            () -> StateTreeEditorBindings.unbind(data(), path));
                case PROMOTE -> {
                    if (pick.destination() != null) {
                        edit(
                                "es.state_tree.editor.undo.promote_to_parameter",
                                () -> StateTreeEditorBindings.promote(data(), pick.destination(), path));
                    }
                }
                default -> {
                    if (pick.source() != null && pick.function() != null) {
                        edit(
                                "es.state_tree.editor.undo.set_binding",
                                () -> StateTreeEditorBindings.bindFunction(
                                        data(), pick.function(), pick.source().segments(), path));
                    } else if (pick.source() != null) {
                        edit(
                                "es.state_tree.editor.undo.set_binding",
                                () -> StateTreeEditorBindings.bind(data(), pick.source(), path));
                    }
                }
            }
        });
    }

    /**
     * The reset arrow (Unreal's {@code PropertyBindingExtension.cpp:1530-1552}): the bindings to the row and under it removed
     * — one step, "Remove Binding" — then, when the value is not its default, the default put back — another, "Reset to
     * Default".
     */
    private void resetRow(PropertyBindingPath path) {
        if (StateTreeEditorBindings.boundAtOrUnder(data(), path)) {
            host.edit(
                    "es.state_tree.editor.undo.remove_binding",
                    () -> StateTreeEditorBindings.unbindUnder(data(), path));
        }
        if (StateTreeEditorBindings.differsFromDefault(data(), path)) {
            host.edit(
                    "es.state_tree.editor.undo.reset_to_default",
                    () -> StateTreeEditorBindings.resetToDefault(data(), path));
        }
        rebuild.run();
    }

    // ---- copy and paste ----

    /**
     * Copy Binding: the binding — and for a function's, the bindings into its inputs ({@link StateTreeEditorBindings#copied})
     * — onto the clipboard as an editor-data fragment holding them alone.
     */
    private static void copy(List<StateTreeEditorPropertyBinding> bindings) {
        Minecraft.getInstance()
                .keyboardHandler
                .setClipboard(StateTreeCodec.writeEditorData(List.of(), List.of(), bindings)
                        .toString());
    }

    /**
     * The binding on the clipboard — Unreal's Paste Binding is there only when the clipboard holds bindings and nothing else,
     * all into one struct ({@code StateTreeBindingExtension.cpp:936-986}), or a function binding and the bindings into its
     * functions — or null.
     */
    @Nullable
    private static List<StateTreeEditorPropertyBinding> clipboardBinding() {
        StateTreeCodec.EditorDataFragment fragment = StateTreeCodec.readEditorDataText(
                Minecraft.getInstance().keyboardHandler.getClipboard());
        if (fragment == null
                || !fragment.nodes().isEmpty()
                || !fragment.transitions().isEmpty()
                || fragment.bindings().isEmpty()) {
            return null;
        }
        StateTreeEditorPropertyBinding first = fragment.bindings().getFirst();
        java.util.Set<java.util.UUID> functions = new java.util.HashSet<>();
        for (StateTreeEditorPropertyBinding binding : fragment.bindings()) {
            if (binding.function() != null) {
                functions.add(binding.function().id);
            }
        }
        for (StateTreeEditorPropertyBinding binding : fragment.bindings()) {
            java.util.UUID into = binding.targetPath().structId();
            boolean intoFunction = binding != first && first.function() != null && functions.contains(into);
            if (!intoFunction
                    && !java.util.Objects.equals(into, first.targetPath().structId())) {
                return null;
            }
        }
        return first.function() != null ? fragment.bindings() : List.of(first);
    }

    /** Paste Binding: checked as Unreal's — refused with its toast's words, or silently — then one step. */
    private void paste(List<StateTreeEditorPropertyBinding> copied, PropertyBindingPath path) {
        StateTreeEditorBindings.PasteCheck check = StateTreeEditorBindings.checkPaste(data(), copied.getFirst(), path);
        if (check == null) {
            edit("es.state_tree.editor.undo.paste_binding", () -> StateTreeEditorBindings.paste(data(), copied, path));
            return;
        }
        MutableComponent message =
                switch (check.refusal()) {
                    case NOT_ACCESSIBLE ->
                        Component.translatable(
                                "es.state_tree.binding.paste.not_accessible",
                                StateTreeTexts.text(check.source()),
                                StateTreeTexts.text(check.target()));
                    case NOT_COMPATIBLE ->
                        Component.translatable(
                                "es.state_tree.binding.paste.not_compatible",
                                StateTreeTexts.text(check.source()),
                                StateTreeTexts.text(check.target()));
                    case SILENT -> null;
                };
        Editor editor = host.getEditor();
        if (message != null && editor != null) {
            StateTreeNodeEditor.showRefusal(editor, message);
        }
    }
}
