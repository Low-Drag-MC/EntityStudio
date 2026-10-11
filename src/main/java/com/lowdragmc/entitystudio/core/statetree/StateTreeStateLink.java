package com.lowdragmc.entitystudio.core.statetree;

import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.SelectionFallback;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.TransitionType;
import org.jetbrains.annotations.Nullable;

import java.util.UUID;

/**
 * <b>A reference to a state</b> — Unreal's {@code FStateTreeStateLink} ({@code StateTreeTypes.h:1290-1340}): what a
 * transition goes to, or a node's own "go there" property. Edited as a kind ({@link TransitionType}) and, for Goto State, a
 * state's id; the compiler fills in the handle and the fallback ({@code StateTreeCompiler.cpp:2326-2448}), also for links
 * inside a node's instance data or the node itself ({@code StateTreeCompiler.cpp:2563-2589}).
 */
@StateTreeStruct
public final class StateTreeStateLink {

    public TransitionType linkType = TransitionType.NONE;
    /** The state's id, for Goto State. */
    @Nullable
    public UUID id;
    /** The state's name, for messages. */
    public String name = "";
    /** Compiled. */
    public int stateHandle = StateTreeStateHandle.INVALID;
    /** Compiled. */
    public SelectionFallback fallback = SelectionFallback.NONE;

    public StateTreeStateLink() {
    }

    public StateTreeStateLink(TransitionType linkType) {
        this.linkType = linkType;
    }

    /** Goto {@code state} — Unreal's {@code GetLinkToState}. */
    public static StateTreeStateLink to(StateTreeEditorState state) {
        StateTreeStateLink link = new StateTreeStateLink(TransitionType.GOTO_STATE);
        link.id = state.id;
        link.name = state.name;
        return link;
    }

    @Override
    public String toString() {
        return linkType == TransitionType.GOTO_STATE ? "Goto " + name : linkType.toString();
    }
}
