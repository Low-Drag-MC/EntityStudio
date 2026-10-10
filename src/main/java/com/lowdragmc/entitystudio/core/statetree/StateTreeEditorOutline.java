package com.lowdragmc.entitystudio.core.statetree;

import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.StateType;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

/**
 * <b>The Outliner's rules</b> — Unreal's compact state tree ({@code SCompactTreeView}, {@code SCompactTreeEditorView}): which
 * states a search keeps, and which states link into a selection or are linked to by it.
 */
public final class StateTreeEditorOutline {

    private StateTreeEditorOutline() {
    }

    /**
     * The states a search keeps — Unreal's {@code SCompactTreeView} filter ({@code SCompactTreeView.cpp:268-362}): the text
     * split at white space, a state whose name contains any of the words (case not minded) kept with its whole subtree and
     * every state above it. Null when there are no words: nothing is filtered.
     */
    @Nullable
    public static Set<UUID> search(StateTreeEditorData data, String text) {
        List<String> words = new ArrayList<>();
        for (String word : text.trim().split("\\s+")) {
            if (!word.isEmpty()) {
                words.add(word.toLowerCase(Locale.ROOT));
            }
        }
        if (words.isEmpty()) {
            return null;
        }
        Set<UUID> kept = new LinkedHashSet<>();
        for (StateTreeEditorState top : data.subTrees) {
            if (top != null) {
                search(top, words, kept);
            }
        }
        return kept;
    }

    private static void search(StateTreeEditorState state, List<String> words, Set<UUID> kept) {
        String name = state.name.toLowerCase(Locale.ROOT);
        for (String word : words) {
            if (name.contains(word)) {
                // a match keeps all under it — and all above it
                keepAll(state, kept);
                for (StateTreeEditorState up = state.parent(); up != null; up = up.parent()) {
                    kept.add(up.id);
                }
                return;
            }
        }
        for (StateTreeEditorState child : state.children) {
            if (child != null) {
                search(child, words, kept);
            }
        }
    }

    private static void keepAll(StateTreeEditorState state, Set<UUID> kept) {
        kept.add(state.id);
        for (StateTreeEditorState child : state.children) {
            if (child != null) {
                keepAll(child, kept);
            }
        }
    }

    /** The states linking into a selection (Unreal's yellow) and those it links to (green). */
    public record Links(Set<UUID> in, Set<UUID> out) {
    }

    /**
     * Unreal's {@code GetLinkStates} for each selected state ({@code StateTreeViewModel.cpp:870-913}), joined: in = every
     * other state that is a Linked state onto it, or else has any transition — on or off — to it; out = its linked subtree
     * when it is a Linked state, and every transition's target (its own, when it goes to itself).
     */
    public static Links links(StateTreeEditorData data, Collection<UUID> selected) {
        Set<UUID> in = new LinkedHashSet<>();
        Set<UUID> out = new LinkedHashSet<>();
        for (UUID id : selected) {
            StateTreeEditorState state = data.findState(id);
            if (state == null) {
                continue;
            }
            data.forEachState(other -> {
                if (other.id.equals(id)) {
                    return;
                }
                if (other.type == StateType.LINKED && id.equals(other.linkedSubtree.id)) {
                    in.add(other.id);
                } else {
                    for (StateTreeEditorTransition transition : other.transitions) {
                        if (id.equals(transition.state.id)) {
                            in.add(other.id);
                        }
                    }
                }
            });
            if (state.type == StateType.LINKED && state.linkedSubtree.id != null) {
                out.add(state.linkedSubtree.id);
            }
            for (StateTreeEditorTransition transition : state.transitions) {
                if (transition.state.id != null) {
                    out.add(transition.state.id);
                }
            }
        }
        return new Links(in, out);
    }
}
