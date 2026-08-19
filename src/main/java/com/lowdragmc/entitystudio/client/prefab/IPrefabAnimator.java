package com.lowdragmc.entitystudio.client.prefab;

import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;

/**
 * What drives a component from the <b>display's</b> clock — the frame counterpart of
 * {@link IPrefabDrawer}.
 *
 * <p>The split it enforces is between "advance this by {@code dt}" and "decide what {@code dt} is".
 * The first is simulation and lives on the component, where both sides can call it: sampling a clip
 * at a time is exactly what a server-authoritative montage needs, and it is the same code either
 * way. The second is a property of <i>how fast this machine is drawing</i>, and there is no honest
 * answer to it on a server — so {@code System.nanoTime()} lives here and nowhere else.
 *
 * <p>That is the whole reason components no longer have an {@code updateFrame}. A method named after
 * one side's clock, on a class the other side loads, was the thing that made the class two things at
 * once; a method named after an amount of time is not.
 *
 * <p>Animators are <b>stateless singletons</b>, like drawers. Per-component bookkeeping goes in a
 * weakly-keyed table so a component that leaves the tree takes its entry with it — no lifecycle hook
 * from {@code runtime} into {@code client}, which would be the dependency this design exists to
 * avoid.
 *
 * @param <T> the component type this advances
 */
public interface IPrefabAnimator<T extends ESComponent> {

    /**
     * @param partialTicks position between the last tick and the next, in [0, 1)
     */
    void update(T component, float partialTicks);
}
