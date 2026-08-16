package com.lowdragmc.entitystudio.gui.editor.animgraph;

import com.lowdragmc.entitystudio.gui.editor.animgraph.abp.AnimationBlueprint;
import org.jetbrains.annotations.Nullable;

/**
 * A graph that knows which Animation Blueprint owns it, and therefore which variable table its
 * nodes resolve names against.
 *
 * <p>Only the two <b>root</b> graphs are attached (the Main Anim Graph and the Event Graph).
 * Everything nested — state bodies, transition rules — is created reflectively through a no-arg
 * constructor and finds the blueprint by walking up its parent graphs, so nothing has to remember
 * to propagate it at each of the several places a subgraph can be born.
 */
public interface BlueprintOwned {

    void attachBlueprint(AnimationBlueprint blueprint);

    @Nullable
    AnimationBlueprint blueprint();
}
