package com.lowdragmc.entitystudio.core.movement.graph;

import org.jetbrains.annotations.Nullable;

/**
 * How the solver finds a compiled movement graph by reference — {@code MontageAssets} for movement.
 *
 * <p>Handed in through {@link com.lowdragmc.entitystudio.core.movement.MoveEnv} rather than looked up from here: the
 * two sides of a single-player world deliberately answer differently ({@code ESAssets}), which a static resolver
 * cannot express, and it keeps {@code core} free of the editor's library, as the architecture guard enforces.
 *
 * <p>Null is ordinary, not an error: a body may run a move whose asset this side does not have, and that move should
 * contribute nothing and end rather than throw inside a solver halfway through a tick.
 */
public interface MoveGraphAssets {

    @Nullable
    CompiledMoveGraph graph(String ref);

    /** Answers nothing, for a host with no library. */
    MoveGraphAssets NONE = ref -> null;
}
