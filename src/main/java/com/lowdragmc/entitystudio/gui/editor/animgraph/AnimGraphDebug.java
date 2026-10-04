package com.lowdragmc.entitystudio.gui.editor.animgraph;

import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.entitystudio.core.animgraph.nodes.AnimNode;
import com.lowdragmc.entitystudio.core.animgraph.nodes.PhasedPlayer;
import com.lowdragmc.entitystudio.core.animgraph.nodes.StateMachineNode;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * The bridge from a graph element on screen to the live evaluation it is debugging — what Unreal calls
 * debugging an Animation Blueprint. Every graph element can ask "how much pose weight is flowing through
 * the node I was compiled from right now", and the wires and state boxes render themselves from the
 * answer.
 *
 * <p>The evaluation is whatever {@link AnimDebugSource} the element sits inside: the blueprint editor's
 * preview, or a body in the world the debugger window has open. Resolution goes up the UI tree — see
 * {@link AnimDebugSource} for why.
 */
public final class AnimGraphDebug {

    /** Below this a branch is pruned by the runtime anyway — treat it as not flowing. */
    public static final float ACTIVE_EPS = 1e-3f;

    private AnimGraphDebug() {
    }

    /** The instance being debugged where {@code element} sits, or null. */
    @Nullable
    public static AnimGraphInstance instanceOf(UIElement element) {
        AnimDebugSource source = AnimDebugSource.of(element);
        return source == null ? null : source.debugInstance();
    }

    /** Whether it is advancing time (frozen overlays read as "paused", not "dead"). */
    public static boolean isPlaying(UIElement element) {
        AnimDebugSource source = AnimDebugSource.of(element);
        return source != null && source.isDebugPlaying();
    }

    /**
     * One state, as its popup says it — Unreal's {@code FStateMachineStateDebugData}: its weight within its
     * machine, and how long it has been active — which Unreal records for the machine's <b>current</b>
     * state only ({@code AnimNode_StateMachine.cpp:633}), so {@code seconds} is 0 for a state fading out.
     */
    public record LiveState(float weight, float seconds, boolean current) {
    }

    /** One crossfade in flight, between two editor state nodes, {@code alpha} of the way to {@code to}. */
    public record LiveTransition(UUID from, UUID to, float alpha) {
    }

    /**
     * A state's live reading, or null when nothing is being debugged, the state was compiled from nothing
     * here, or its machine did not run this frame — the side of a blend that is not showing still holds
     * the state it froze in, and saying it would be describing a moment that is gone.
     */
    @Nullable
    public static LiveState stateOf(@Nullable AnimGraphInstance instance, @Nullable UUID editorStateUid) {
        StateMachineNode machine = machineOf(instance, editorStateUid);
        if (machine == null) {
            return null;
        }
        int index = machine.machine().indexOf(editorStateUid);
        float weight = machine.stateWeight(instance, index);
        if (weight <= ACTIVE_EPS) {
            return null;
        }
        boolean current = machine.currentState(instance) == index;
        return new LiveState(weight, current ? machine.stateTime(instance, index) : 0f, current);
    }

    /** The crossfades in flight in the machine {@code anyStateUid} is a state of, oldest first. */
    public static List<LiveTransition> transitionsOf(@Nullable AnimGraphInstance instance,
                                                     @Nullable UUID anyStateUid) {
        StateMachineNode machine = machineOf(instance, anyStateUid);
        if (machine == null) {
            return List.of();
        }
        List<LiveTransition> live = new ArrayList<>();
        for (StateMachineNode.ActiveTransition transition : machine.activeTransitions(instance)) {
            UUID from = machine.machine().state(transition.from()).uid();
            UUID to = machine.machine().state(transition.to()).uid();
            if (from != null && to != null) {
                live.add(new LiveTransition(from, to, transition.alpha()));
            }
        }
        return live;
    }

    /**
     * The copy of the machine a state belongs to that <b>ran this frame</b> — a machine in a layer called
     * from two places is two machines, and the one on the branch not showing is frozen in an old state. Of
     * two that both ran, the one carrying more weight — the rule {@link #playheadOf} follows, so a popup and
     * a playhead on one graph read the same copy.
     */
    @Nullable
    private static StateMachineNode machineOf(@Nullable AnimGraphInstance instance, @Nullable UUID stateUid) {
        if (instance == null || stateUid == null) {
            return null;
        }
        StateMachineNode best = null;
        float bestWeight = -1f;
        for (StateMachineNode machine : instance.binding().graph().machinesOfState(stateUid)) {
            if (machine.updatedThisFrame(instance)) {
                // 0 for every copy while nothing records (F3+E reads without switching recording on): the first
                float weight = instance.debugWeightOf(machine);
                if (weight > bestWeight) {
                    best = machine;
                    bestWeight = weight;
                }
            }
        }
        return best;
    }

    /**
     * Where a player node's playhead is, 0..1 of its length — Unreal's sequence player record
     * ({@code SGraphNodeSequencePlayer.cpp:243}) — or {@code -1} when there is no such player being
     * debugged, or none of its copies was updated this frame. With several copies (a layer called twice),
     * the one carrying the most weight — the one on screen.
     */
    public static float playheadOf(@Nullable AnimGraphInstance instance, @Nullable UUID editorNodeUid) {
        if (instance == null || editorNodeUid == null || !instance.isDebugEnabled()) {
            return -1f;
        }
        PhasedPlayer best = null;
        float bestWeight = ACTIVE_EPS;
        for (AnimNode node : instance.binding().graph().debugNodes(editorNodeUid)) {
            if (node instanceof PhasedPlayer player) {
                // ⚠️ this frame's, not the player's own lastWeight: a copy on a branch that did not run
                // still holds the weight it last ran with
                float weight = instance.debugWeightOf(node);
                if (weight > bestWeight) {
                    best = player;
                    bestWeight = weight;
                }
            }
        }
        return best == null ? -1f : best.playbackRatio(instance);
    }

    /**
     * Pose weight currently flowing through the node that editor element was compiled from, or
     * {@code 0} when nothing is being debugged, the element compiled into no node, or the branch was
     * pruned this frame.
     */
    public static float weightOf(@Nullable AnimGraphInstance instance, @Nullable UUID editorNodeUid) {
        if (instance == null || editorNodeUid == null) {
            return 0f;
        }
        int slot = instance.binding().graph().debugSlot(editorNodeUid);
        return slot < 0 ? 0f : instance.debugWeight(slot);
    }
}
