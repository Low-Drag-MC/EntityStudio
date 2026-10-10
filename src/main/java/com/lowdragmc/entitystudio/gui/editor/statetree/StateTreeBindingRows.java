package com.lowdragmc.entitystudio.gui.editor.statetree;

import com.lowdragmc.entitystudio.core.statetree.PropertyBindingPath;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorBindings;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorData;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorPropertyBinding;
import com.lowdragmc.entitystudio.runtime.asset.StateTreeCodec;
import com.lowdragmc.lowdraglib2.configurator.ui.ArrayConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.editor.ui.Editor;
import com.lowdragmc.lowdraglib2.gui.texture.Icons;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Dialog;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.data.TextWrap;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvent;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.function.Predicate;
import java.util.function.Supplier;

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
    private static final int ERROR = 0xFFFF5555;
    private static final int UNBOUND = 0xFF9A9A9A;

    private final StateTreeEditorView host;
    private final UIElement owner;
    private final Runnable rebuild;

    StateTreeBindingRows(StateTreeEditorView host, UIElement owner, Runnable rebuild) {
        this.host = host;
        this.owner = owner;
        this.rebuild = rebuild;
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
        if (StateTreeEditorBindings.target(data(), path) == null) {
            return;
        }
        String key = StateTreeBindingPicker.Entry.key(path);
        boolean writable = host.document().writable;
        Button button = new Button();
        button.setId("es_st_bind_" + key);
        button.layout(l -> {
            l.height(14);
            l.paddingHorizontal(2);
        });
        button.textStyle(style -> style.adaptiveWidth(true));
        Button reset = StateTreeDetailsPanel.headerButton("↺", "es.state_tree.binding.reset", e -> resetRow(path));
        reset.setId("es_st_bind_reset_" + key);
        int[] shownVersion = {Integer.MIN_VALUE};
        Runnable show = () -> {
            if (shownVersion[0] == host.document().version()) {
                return;
            }
            shownVersion[0] = host.document().version();
            StateTreeEditorBindings.Shown shown = StateTreeEditorBindings.shown(data(), path);
            button.setText(label(shown));
            button.style(style -> style.tooltips(StateTreeTexts.text(shown.tooltip())));
            boolean bound = shown.look() != StateTreeEditorBindings.Look.UNBOUND;
            // Unreal's value box folds while the exact path is bound; the button takes the row
            button.layout(l -> l.setFlexGrow(bound ? 1 : 0));
            fold(row, bound);
            reset.setDisplay(writable && (StateTreeEditorBindings.boundAtOrUnder(data(), path)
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
        row.lineContainer.addChildAt(reset, at < 0 ? row.lineContainer.getChildren().size() : at);
        row.lineContainer.addChildAt(button, at < 0 ? row.lineContainer.getChildren().size() - 1 : at);
        boolean exactlyBound = StateTreeEditorBindings.at(data(), path) != null;
        if (exactlyBound) {
            // while bound the row's own Copy and Paste are off (Unreal disables them, StateTreeBindingExtension.cpp:991-1006)
            row.setCopiable((Supplier<Supplier<?>>) null);
            row.setPastable((Predicate<Class<?>>) null, null);
        }
        row.addMenuContributor((clicked, menu) -> {
            if (clicked != row) {
                return;
            }
            menu.crossLine();
            StateTreeEditorPropertyBinding binding = StateTreeEditorBindings.at(data(), path);
            if (binding != null) {
                menu.leaf(Icons.COPY, Component.translatable("es.state_tree.binding.copy"), () -> copy(binding));
            } else {
                menu.disabledLeaf(Icons.COPY, Component.translatable("es.state_tree.binding.copy"));
            }
            StateTreeEditorPropertyBinding copied = clipboardBinding();
            if (copied != null && writable) {
                menu.leaf(Icons.PASTE, Component.translatable("es.state_tree.binding.paste"), () -> paste(copied, path));
            } else {
                menu.disabledLeaf(Icons.PASTE, Component.translatable("es.state_tree.binding.paste"));
            }
        });
    }

    /** The button's words: the type's mark alone, or the source with the mark before it — red when it does not fit. */
    private static Component label(StateTreeEditorBindings.Shown shown) {
        return switch (shown.look()) {
            case UNBOUND -> Component.literal("◆").withStyle(style -> style.withColor(UNBOUND));
            case BOUND -> Component.literal("◆ ").withStyle(style -> style.withColor(0xFF7CB7FF))
                    .append(StateTreeTexts.text(shown.text()).withStyle(ChatFormatting.WHITE));
            case MISMATCH, MISSING_SOURCE -> Component.literal("⚠ ").withStyle(style -> style.withColor(ERROR))
                    .append(StateTreeTexts.text(shown.text()).withStyle(ChatFormatting.WHITE));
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
                case REMOVE -> edit("es.state_tree.editor.undo.remove_binding",
                        () -> StateTreeEditorBindings.unbind(data(), path));
                case PROMOTE -> {
                    if (pick.destination() != null) {
                        edit("es.state_tree.editor.undo.promote_to_parameter",
                                () -> StateTreeEditorBindings.promote(data(), pick.destination(), path));
                    }
                }
                default -> {
                    if (pick.source() != null) {
                        edit("es.state_tree.editor.undo.set_binding",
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
            host.edit("es.state_tree.editor.undo.remove_binding", () -> StateTreeEditorBindings.unbindUnder(data(), path));
        }
        if (StateTreeEditorBindings.differsFromDefault(data(), path)) {
            host.edit("es.state_tree.editor.undo.reset_to_default",
                    () -> StateTreeEditorBindings.resetToDefault(data(), path));
        }
        rebuild.run();
    }

    // ---- copy and paste ----

    /** Copy Binding: the binding onto the clipboard as an editor-data fragment holding it alone. */
    private static void copy(StateTreeEditorPropertyBinding binding) {
        Minecraft.getInstance().keyboardHandler.setClipboard(
                StateTreeCodec.writeEditorData(List.of(), List.of(), List.of(binding)).toString());
    }

    /**
     * The binding on the clipboard — Unreal's Paste Binding is there only when the clipboard holds bindings and nothing else,
     * all into one struct ({@code StateTreeBindingExtension.cpp:936-986}) — or null.
     */
    @Nullable
    private static StateTreeEditorPropertyBinding clipboardBinding() {
        StateTreeCodec.EditorDataFragment fragment = StateTreeCodec.readEditorDataText(
                Minecraft.getInstance().keyboardHandler.getClipboard());
        if (fragment == null || !fragment.nodes().isEmpty() || !fragment.transitions().isEmpty()
                || fragment.bindings().isEmpty()) {
            return null;
        }
        StateTreeEditorPropertyBinding first = fragment.bindings().getFirst();
        for (StateTreeEditorPropertyBinding binding : fragment.bindings()) {
            if (!java.util.Objects.equals(binding.targetPath().structId(), first.targetPath().structId())) {
                return null;
            }
        }
        return first;
    }

    /** Paste Binding: checked as Unreal's — refused with its toast's words, or silently — then one step. */
    private void paste(StateTreeEditorPropertyBinding copied, PropertyBindingPath path) {
        StateTreeEditorBindings.PasteCheck check = StateTreeEditorBindings.checkPaste(data(), copied, path);
        if (check == null) {
            edit("es.state_tree.editor.undo.paste_binding", () -> StateTreeEditorBindings.paste(data(), copied, path));
            return;
        }
        MutableComponent message = switch (check.refusal()) {
            case NOT_ACCESSIBLE -> Component.translatable("es.state_tree.binding.paste.not_accessible",
                    StateTreeTexts.text(check.source()), StateTreeTexts.text(check.target()));
            case NOT_COMPATIBLE -> Component.translatable("es.state_tree.binding.paste.not_compatible",
                    StateTreeTexts.text(check.source()), StateTreeTexts.text(check.target()));
            case SILENT -> null;
        };
        Editor editor = host.getEditor();
        if (message == null || editor == null) {
            return;
        }
        Dialog dialog = new Dialog();
        dialog.setTitle("es.state_tree.editor.paste.refused");
        dialog.addContent(new Label().textStyle(style -> style.textWrap(TextWrap.WRAP).adaptiveHeight(true))
                .setText(message).layout(l -> l.widthPercent(100)));
        dialog.addButton(new Button().setOnClick(e -> dialog.close()).setText("ldlib.gui.tips.confirm")
                .addClass("__confirm-button__"));
        dialog.show(editor);
    }
}
