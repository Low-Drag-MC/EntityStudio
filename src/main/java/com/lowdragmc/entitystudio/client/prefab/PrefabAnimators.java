package com.lowdragmc.entitystudio.client.prefab;

import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponentType;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponents;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;

import java.util.Arrays;
import java.util.List;

/**
 * Which animator advances which kind of component, and the walk that runs them.
 *
 * <p>The frame-side twin of {@link PrefabDrawers}: same keying by {@link ESComponentType#localIndex()},
 * same "a kind with no entry simply does nothing". Between the two of them, everything a client does per frame is
 * declared here rather than inherited by every component from a base class.
 *
 * <p>The walk lives on this side too. It used to be {@code ESObject.updateSubtree}, which put a
 * frame-shaped traversal in {@code runtime} — reachable from a server that has no frames, and
 * calling a method every component had to carry whether or not it wanted one.
 */
public final class PrefabAnimators {

    private static IPrefabAnimator<?>[] byIndex = new IPrefabAnimator<?>[0];

    private PrefabAnimators() {
    }

    public static <T extends ESComponent> void register(ESComponentType type, IPrefabAnimator<T> animator) {
        int index = type.localIndex();
        if (index < 0) {
            throw new IllegalArgumentException(
                    "an animator was registered against the unregistered type '" + type.id()
                            + "' — register the type with ESComponents first, or it can never run");
        }
        if (index >= byIndex.length) {
            byIndex = Arrays.copyOf(byIndex, Math.max(index + 1, ESComponents.count()));
        }
        byIndex[index] = animator;
    }

    /**
     * Advances one component, if its kind has an animator.
     *
     * <p>Keyed by {@link ESComponentType#localIndex()} — an array subscript, for the same reason
     * {@link PrefabDrawers} is: this runs per component per frame per entity, and it used to hash
     * the type string every time.
     *
     * <p>The unchecked cast is confined here and safe by construction: an animator is registered
     * against the type its component reports, and a type maps to exactly one class.
     */
    @SuppressWarnings("unchecked")
    public static void update(ESComponent component, float partialTicks) {
        int index = component.componentType().localIndex();
        if (index < 0 || index >= byIndex.length) {
            return;
        }
        IPrefabAnimator<ESComponent> animator = (IPrefabAnimator<ESComponent>) byIndex[index];
        if (animator != null) {
            animator.update(component, partialTicks);
        }
    }

    /**
     * Advances every component in a subtree.
     *
     * <p>Prunes on {@code hasComponentsInSubtree} for the same reason the render walk does: a rig is
     * mostly bones, and a bone carries nothing — for 1744 entities the old traversal was visiting
     * 43,600 objects to run nothing.
     *
     * <p>A disabled object does not animate, which is the difference between switching something off
     * and hiding it: a hidden thing is still moving, and comes back where it would have been.
     *
     * <p>Per component the gate is {@link ESComponent#isActive()} — <b>the same one the tick pump
     * uses</b>. It used to be the component's own flag alone, which is nearly the same answer and not
     * quite: it says nothing about whether anybody owns the tree. Two clocks with two definitions of
     * "running" is a difference that costs nothing until the day it does, and this one is a field
     * read either way.
     */
    public static void updateSubtree(ESObject object, float partialTicks) {
        if (!object.isEnabled() || !object.hasComponentsInSubtree()) {
            return;
        }
        List<ESComponent> components = object.components();
        for (int i = 0; i < components.size(); i++) {
            if (components.get(i).isActive()) {
                update(components.get(i), partialTicks);
            }
        }
        List<ESObject> children = object.childObjects();
        for (int i = 0; i < children.size(); i++) {
            updateSubtree(children.get(i), partialTicks);
        }
    }
}
