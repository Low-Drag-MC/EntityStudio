package com.lowdragmc.entitystudio.gui.editor.statetree;

import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorData;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorOps;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorPropertyBinding;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorState;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorTransition;
import com.lowdragmc.entitystudio.runtime.asset.StateTreeCodec;
import com.lowdragmc.lowdraglib2.gui.texture.Icons;
import com.lowdragmc.lowdraglib2.gui.util.TreeBuilder;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/**
 * <b>What a transition's menu does</b> — the same in Details and on its chip in a States row (Unreal's
 * {@code StateTreeTransitionDetails.cpp:425-524} and the view model's chip operations,
 * {@code StateTreeViewModel.cpp:996-1248}): Copy and Copy All onto the clipboard with the bindings into them, Paste over it
 * (the rest after it), Duplicate above it, Delete, Delete All. Each one step of the history; the transition is looked for
 * again in it, as an undo makes every object anew.
 */
final class StateTreeTransitionActions {

    private final StateTreeEditorView host;
    private final Runnable afterEdit;

    StateTreeTransitionActions(StateTreeEditorView host, Runnable afterEdit) {
        this.host = host;
        this.afterEdit = afterEdit;
    }

    private StateTreeEditorData data() {
        return host.document().data();
    }

    @Nullable
    private StateTreeEditorTransition transition(UUID stateId, UUID id) {
        StateTreeEditorState state = data().findState(stateId);
        return state == null ? null : state.findTransition(id);
    }

    private void edit(String undoKey, Runnable mutation) {
        host.edit(undoKey, mutation);
        afterEdit.run();
    }

    /** Copy, Copy All, and for a tree that can be written Paste, Duplicate, Delete, Delete All. */
    void addEditLeaves(TreeBuilder.Menu menu, UUID stateId, UUID id) {
        menu.leaf(Icons.COPY, "es.state_tree.editor.menu.copy", () -> copy(stateId, List.of(id)));
        menu.leaf(Icons.COPY, "es.state_tree.editor.menu.copy_all", () -> {
            StateTreeEditorState state = data().findState(stateId);
            if (state != null) {
                copy(stateId, state.transitions.stream().map(t -> t.id).toList());
            }
        });
        if (!host.document().writable) {
            return;
        }
        menu.leaf(Icons.PASTE, "es.state_tree.editor.menu.paste", () -> paste(stateId, id));
        menu.leaf(Icons.COPY, "es.state_tree.editor.menu.duplicate", () -> duplicate(stateId, id));
        menu.leaf(
                Icons.DELETE,
                "es.state_tree.editor.menu.delete",
                () -> edit("es.state_tree.editor.undo.delete_transition", () -> {
                    StateTreeEditorState state = data().findState(stateId);
                    if (state != null) {
                        state.transitions.removeIf(t -> t.id.equals(id));
                    }
                }));
        menu.leaf(
                Icons.DELETE,
                "es.state_tree.editor.menu.delete_all",
                () -> edit("es.state_tree.editor.undo.delete_all_transitions", () -> {
                    StateTreeEditorState state = data().findState(stateId);
                    if (state != null) {
                        state.transitions.clear();
                    }
                }));
    }

    private void copy(UUID stateId, List<UUID> ids) {
        List<StateTreeEditorTransition> transitions = new ArrayList<>();
        for (UUID id : ids) {
            StateTreeEditorTransition transition = transition(stateId, id);
            if (transition != null) {
                transitions.add(transition);
            }
        }
        if (!transitions.isEmpty()) {
            Minecraft.getInstance()
                    .keyboardHandler
                    .setClipboard(StateTreeCodec.writeEditorData(
                                    List.of(),
                                    transitions,
                                    StateTreeEditorOps.bindingsIntoTransitions(data(), transitions))
                            .toString());
        }
    }

    /**
     * Paste on a transition ({@code StateTreeTransitionDetails.cpp:756-919}): the clicked one overwritten by the first copied,
     * the rest after it, each with new ids and the bindings into them. Refused with Unreal's message for a copy holding nodes
     * or conditions the tree cannot take; one with no transitions pastes nothing, as Unreal's.
     */
    private void paste(UUID stateId, UUID id) {
        StateTreeCodec.EditorDataFragment copies = StateTreeCodec.readEditorDataText(
                Minecraft.getInstance().keyboardHandler.getClipboard());
        if (copies == null) {
            return;
        }
        StateTreeEditorOps.PasteRefusal refusal =
                StateTreeEditorOps.canPasteTransitions(data().schema, copies.nodes(), copies.transitions());
        if (refusal != null) {
            StateTreeNodeEditor.refuse(host, refusal, Component.translatable("es.state_tree.editor.kind.transition"));
            return;
        }
        if (copies.transitions().isEmpty()) {
            return;
        }
        edit("es.state_tree.editor.undo.paste_transition", () -> {
            StateTreeEditorState state = data().findState(stateId);
            StateTreeEditorTransition at = transition(stateId, id);
            if (state == null || at == null) {
                return;
            }
            List<StateTreeEditorPropertyBinding> moved =
                    StateTreeEditorOps.reidentifyNodes(List.of(), copies.transitions(), copies.bindings());
            StateTreeEditorOps.pasteTransitions(state.transitions, state.transitions.indexOf(at), copies.transitions());
            moved.forEach(data()::addPropertyBinding);
        });
    }

    /** Duplicate ({@code StateTreeTransitionDetails.cpp:565-629}): a copy with new ids at its place — above it. */
    private void duplicate(UUID stateId, UUID id) {
        edit("es.state_tree.editor.undo.duplicate_transition", () -> {
            StateTreeEditorState state = data().findState(stateId);
            StateTreeEditorTransition at = transition(stateId, id);
            if (state == null || at == null) {
                return;
            }
            StateTreeCodec.EditorDataFragment copy = StateTreeCodec.readEditorData(StateTreeCodec.writeEditorData(
                    List.of(), List.of(at), StateTreeEditorOps.bindingsIntoTransitions(data(), List.of(at))));
            if (copy == null) {
                return;
            }
            List<StateTreeEditorPropertyBinding> moved =
                    StateTreeEditorOps.reidentifyNodes(List.of(), copy.transitions(), copy.bindings());
            state.transitions.addAll(state.transitions.indexOf(at), copy.transitions());
            moved.forEach(data()::addPropertyBinding);
        });
    }
}
