package com.lowdragmc.entitystudio.gui.editor.animgraph;

import com.lowdragmc.entitystudio.gui.editor.animgraph.abp.AnimationBlueprint;
import org.jetbrains.annotations.Nullable;

/**
 * A graph that knows which Animation Blueprint owns it, and therefore which variable table its nodes resolve names
 * against.
 *
 * <p>Only the root pose graphs are attached (the Main Anim Graph and each layer's body). Everything nested — state
 * bodies, transition rules — is created reflectively through a no-arg constructor and finds the blueprint by walking up
 * its parent graphs, so nothing has to propagate it at each of the places a subgraph can be born.
 */
public interface BlueprintOwned {

    void attachBlueprint(AnimationBlueprint blueprint);

    @Nullable
    AnimationBlueprint blueprint();
}
