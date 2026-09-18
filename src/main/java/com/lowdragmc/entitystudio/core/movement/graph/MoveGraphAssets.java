package com.lowdragmc.entitystudio.core.movement.graph;

import org.jetbrains.annotations.Nullable;

/**
 * How the solver finds a compiled movement graph by reference — {@code MontageAssets} for movement.
 *
 * <p>An interface handed in through {@link com.lowdragmc.entitystudio.core.movement.MoveEnv} rather
 * than a lookup reached for from here, for the reason {@code PrefabAssets} gives at length: the two
 * sides of a single-player world deliberately answer differently, and a static resolver cannot
 * express that. It also keeps {@code core} free of the editor's library, which is what the
 * architecture guard enforces.
 *
 * <p>Answering null is ordinary, not an error: a body may be running a move whose asset this side
 * does not have, and the right behaviour is for that move to contribute nothing and end — not to
 * throw inside a solver that is halfway through a tick.
 */
public interface MoveGraphAssets {

    @Nullable
    CompiledMoveGraph graph(String ref);

    /** Answers nothing, for a host with no library. */
    MoveGraphAssets NONE = ref -> null;
}
