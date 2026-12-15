package com.lowdragmc.entitystudio.client.prefab;

import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import java.util.function.Predicate;

/**
 * What an editor hides for the session ({@link PrefabRenderContext#hiddenInEditor}), with a count that moves whenever
 * that changes. A view draws a still tree from what it was found to draw ({@link StillDraws}) only while the count
 * stands: a bare predicate says nothing about when its answers change, and a tree it hides is walked as ever.
 */
public interface EditorHidden extends Predicate<ESObject> {

    int version();
}
