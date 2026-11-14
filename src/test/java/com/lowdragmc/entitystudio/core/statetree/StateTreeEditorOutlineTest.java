package com.lowdragmc.entitystudio.core.statetree;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.StateType;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.TransitionTrigger;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.TransitionType;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * The Outliner's rules ({@link StateTreeEditorOutline}) — Unreal's {@code SCompactTreeView} search
 * ({@code OnSearchBoxTextChanged}, {@code UpdateFilteredRoot}, {@code FilterStateItemChildren}) and
 * {@code FStateTreeViewModel::GetLinkStates}.
 */
class StateTreeEditorOutlineTest {

    /** Root ▸ Chase ▸ (Sprint, Walk), Idle ▸ Nap; Second ▸ Patrol. */
    private record Tree(
            StateTreeEditorData data,
            StateTreeEditorState root,
            StateTreeEditorState chase,
            StateTreeEditorState sprint,
            StateTreeEditorState walk,
            StateTreeEditorState idle,
            StateTreeEditorState nap,
            StateTreeEditorState second,
            StateTreeEditorState patrol) {}

    private static Tree tree() {
        StateTreeEditorData data = new StateTreeEditorData();
        StateTreeEditorState root = data.addSubTree("Root");
        StateTreeEditorState chase = root.addChildState("Chase");
        StateTreeEditorState sprint = chase.addChildState("Sprint");
        StateTreeEditorState walk = chase.addChildState("Walk");
        StateTreeEditorState idle = root.addChildState("Idle");
        StateTreeEditorState nap = idle.addChildState("Nap");
        StateTreeEditorState second = data.addSubTree("Second");
        StateTreeEditorState patrol = second.addChildState("Patrol");
        return new Tree(data, root, chase, sprint, walk, idle, nap, second, patrol);
    }

    private static Set<UUID> ids(StateTreeEditorState... states) {
        Set<UUID> out = new HashSet<>();
        for (StateTreeEditorState state : states) {
            out.add(state.id);
        }
        return out;
    }

    @Test
    void aSearchKeepsTheStatesWithAnyWordWithTheirSubtreesAndTheStatesAboveThem() {
        Tree t = tree();
        assertNull(StateTreeEditorOutline.search(t.data(), "   "), "no words: nothing filtered");
        assertEquals(
                ids(t.root(), t.chase(), t.sprint(), t.walk()),
                StateTreeEditorOutline.search(t.data(), "CHASE"),
                "case not minded; a match keeps all under it and all above it");
        assertEquals(
                ids(t.root(), t.idle(), t.nap(), t.second(), t.patrol()),
                StateTreeEditorOutline.search(t.data(), " nap   trol "),
                "any of the words, a part of a name");
        assertEquals(Set.of(), StateTreeEditorOutline.search(t.data(), "zzz"));
    }

    @Test
    void theLinksAreTheStatesGoingIntoTheSelectionAndThoseItGoesTo() {
        Tree t = tree();
        t.chase().addTransition(TransitionTrigger.ON_STATE_COMPLETED, TransitionType.GOTO_STATE, t.idle());
        t.chase().addTransition(TransitionTrigger.ON_TICK, TransitionType.GOTO_STATE, t.chase());
        StateTreeEditorTransition off =
                t.idle().addTransition(TransitionTrigger.ON_STATE_COMPLETED, TransitionType.GOTO_STATE, t.chase());
        off.transitionEnabled = false;
        t.patrol().type = StateType.LINKED;
        t.patrol().linkedSubtree.id = t.chase().id;
        // a linked state onto something else: its transitions count instead
        t.nap().type = StateType.LINKED;
        t.nap().linkedSubtree.id = t.second().id;
        t.nap().addTransition(TransitionTrigger.ON_STATE_COMPLETED, TransitionType.GOTO_STATE, t.chase());

        StateTreeEditorOutline.Links chase = StateTreeEditorOutline.links(t.data(), List.of(t.chase().id));
        assertEquals(
                ids(t.idle(), t.patrol(), t.nap()),
                chase.in(),
                "a transition into it — a switched-off one too — or a linked state onto it; not its own");
        assertEquals(ids(t.idle(), t.chase()), chase.out(), "every transition's target, its own included");

        StateTreeEditorOutline.Links nap = StateTreeEditorOutline.links(t.data(), List.of(t.nap().id));
        assertEquals(ids(t.second(), t.chase()), nap.out(), "a linked state goes to its subtree and its targets");

        StateTreeEditorOutline.Links idle = StateTreeEditorOutline.links(t.data(), List.of(t.idle().id));
        assertEquals(ids(t.chase()), idle.out(), "a switched-off transition goes out too");

        StateTreeEditorOutline.Links both = StateTreeEditorOutline.links(t.data(), List.of(t.chase().id, t.idle().id));
        assertEquals(ids(t.idle(), t.patrol(), t.nap(), t.chase()), both.in(), "joined over the selection");
    }
}
